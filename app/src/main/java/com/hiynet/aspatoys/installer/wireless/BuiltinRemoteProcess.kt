package com.hiynet.aspatoys.installer.wireless

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * [Process] implementation backed by a single multiplexed stream to [ShellDaemon].
 *
 * - `stdout` uses a bounded chunk queue (~4 MiB) so large `tar` streams stay memory-bounded with natural backpressure.
 * - `stderr` uses an independently buffered queue (capped at 512 KiB, excess dropped) so callers like `ShizukuShell.execBytes`
 *   that drain `stdout` completely before reading `stderr` can never deadlock on stderr output.
 */
internal class BuiltinRemoteProcess(
    private val connection: Closeable,
    rawIn: InputStream,
    rawOut: OutputStream,
    token: ByteArray,
    script: String,
    onAccepted: () -> Unit = {},
) : Process() {

    private val inp = DataInputStream(BufferedInputStream(rawIn, ShellDaemonProtocol.SOCKET_IN_BUFFER_BYTES))
    private val out = DataOutputStream(BufferedOutputStream(rawOut, ShellDaemonProtocol.SOCKET_OUT_BUFFER_BYTES))
    private val writeLock = Any()

    // 32 * 128 KiB keeps peak buffered stdout around 4 MiB while matching the larger frame size.
    private val stdoutStream = ChunkQueueInputStream(ArrayBlockingQueue(32))
    private val stderrStream = CappedQueueInputStream(maxBytes = 512 * 1024)
    private val stdinStream = FramedStdinOutputStream()

    private val exitLatch = CountDownLatch(1)
    private val exitCode = AtomicInteger(-1)
    private val finished = AtomicBoolean(false)

    init {
        try {
            val scriptBytes = script.toByteArray(Charsets.UTF_8)
            synchronized(writeLock) {
                ShellDaemonProtocol.writeRequestHeader(out, token, ShellDaemonProtocol.CMD_EXEC)
                out.writeInt(scriptBytes.size)
                out.write(scriptBytes)
                out.flush()
            }
            val status = inp.readByte()
            if (status != ShellDaemonProtocol.STATUS_OK) {
                val len = inp.readInt().coerceIn(0, 4096)
                val msg = ByteArray(len).also { inp.readFully(it) }.toString(Charsets.UTF_8)
                throw IOException("内置服务无法启动命令：$msg")
            }
            onAccepted()
        } catch (error: Throwable) {
            runCatching { connection.close() }
            throw error
        }

        Thread(::readLoop, "aspatoys-shell-reader").apply {
            isDaemon = true
            start()
        }
    }

    private fun readLoop() {
        var code = -1
        try {
            while (true) {
                val header = ShellDaemonProtocol.readFrameHeader(inp) ?: break
                val (type, length) = header
                when (type) {
                    ShellDaemonProtocol.FRAME_STDOUT -> {
                        val chunk = ByteArray(length)
                        if (length > 0) inp.readFully(chunk)
                        stdoutStream.offerChunk(chunk)
                    }
                    ShellDaemonProtocol.FRAME_STDERR -> {
                        val chunk = ByteArray(length)
                        if (length > 0) inp.readFully(chunk)
                        stderrStream.offerChunk(chunk)
                    }
                    ShellDaemonProtocol.FRAME_EXIT -> {
                        if (length == 4) {
                            code = inp.readInt()
                        } else if (length > 0) {
                            inp.skipBytes(length)
                        }
                        break
                    }
                    else -> {
                        if (length > 0) inp.skipBytes(length)
                    }
                }
            }
        } catch (_: Throwable) {
            // Connection dropped before FRAME_EXIT; keep exitCode = -1.
        } finally {
            stdoutStream.finish()
            stderrStream.finish()
            exitCode.set(code)
            finished.set(true)
            exitLatch.countDown()
            runCatching { connection.close() }
        }
    }

    override fun getOutputStream(): OutputStream = stdinStream

    override fun getInputStream(): InputStream = stdoutStream

    override fun getErrorStream(): InputStream = stderrStream

    override fun waitFor(): Int {
        exitLatch.await()
        return exitCode.get()
    }

    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean =
        exitLatch.await(timeout, unit)

    override fun exitValue(): Int {
        if (!finished.get()) throw IllegalThreadStateException("process has not exited")
        return exitCode.get()
    }

    override fun isAlive(): Boolean = !finished.get()

    override fun destroy() {
        if (finished.get()) return
        synchronized(writeLock) {
            runCatching { ShellDaemonProtocol.writeEmptyFrame(out, ShellDaemonProtocol.FRAME_KILL) }
        }
        runCatching { connection.close() }
    }

    override fun destroyForcibly(): Process {
        destroy()
        return this
    }

    private inner class FramedStdinOutputStream : OutputStream() {
        private val closed = AtomicBoolean(false)

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (closed.get()) throw IOException("stdin already closed")
            if (len == 0) return
            var pos = off
            var remaining = len
            while (remaining > 0) {
                val chunkLen = minOf(remaining, STDIN_CHUNK_SIZE)
                synchronized(writeLock) {
                    ShellDaemonProtocol.writeFrame(out, ShellDaemonProtocol.FRAME_STDIN, b, pos, chunkLen)
                }
                pos += chunkLen
                remaining -= chunkLen
            }
        }

        override fun flush() {
            if (closed.get()) return
            synchronized(writeLock) { out.flush() }
        }

        override fun close() {
            if (!closed.compareAndSet(false, true)) return
            synchronized(writeLock) {
                runCatching { ShellDaemonProtocol.writeEmptyFrame(out, ShellDaemonProtocol.FRAME_STDIN_EOF) }
            }
        }
    }

    private class ChunkQueueInputStream(
        private val queue: BlockingQueue<ByteArray>,
    ) : InputStream() {
        private val closed = AtomicBoolean(false)
        private var current: ByteArray? = null
        private var offset = 0

        fun offerChunk(chunk: ByteArray) {
            if (chunk.isEmpty() || closed.get()) return
            try {
                while (!closed.get()) {
                    if (queue.offer(chunk, 100, TimeUnit.MILLISECONDS)) return
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        fun finish() {
            // Put EOF sentinel without blocking indefinitely if consumer already closed.
            while (!closed.get()) {
                if (queue.offer(EOF_MARKER, 100, TimeUnit.MILLISECONDS)) return
            }
        }

        override fun read(): Int {
            val single = ByteArray(1)
            val n = read(single, 0, 1)
            return if (n < 0) -1 else single[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (true) {
                val cur = current
                if (cur != null) {
                    if (cur === EOF_MARKER) return -1
                    val avail = cur.size - offset
                    if (avail > 0) {
                        val take = minOf(avail, len)
                        cur.copyInto(b, off, offset, offset + take)
                        offset += take
                        if (offset >= cur.size) {
                            current = null
                            offset = 0
                        }
                        return take
                    }
                    current = null
                    offset = 0
                }
                if (closed.get()) return -1
                val next = try {
                    queue.take()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return -1
                }
                if (next === EOF_MARKER) {
                    current = EOF_MARKER
                    return -1
                }
                current = next
                offset = 0
            }
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                queue.clear()
                queue.offer(EOF_MARKER)
            }
        }
    }

    /** Non-blocking stderr queue capped at [maxBytes] so stderr never blocks stdout reading. */
    private class CappedQueueInputStream(private val maxBytes: Int) : InputStream() {
        private val queue = LinkedBlockingQueue<ByteArray>()
        private val bufferedBytes = AtomicInteger(0)
        private val closed = AtomicBoolean(false)
        private var current: ByteArray? = null
        private var offset = 0

        fun offerChunk(chunk: ByteArray) {
            if (chunk.isEmpty() || closed.get()) return
            val after = bufferedBytes.addAndGet(chunk.size)
            if (after > maxBytes) {
                bufferedBytes.addAndGet(-chunk.size)
                return
            }
            queue.offer(chunk)
        }

        fun finish() {
            queue.offer(EOF_MARKER)
        }

        override fun read(): Int {
            val single = ByteArray(1)
            val n = read(single, 0, 1)
            return if (n < 0) -1 else single[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            while (true) {
                val cur = current
                if (cur != null) {
                    if (cur === EOF_MARKER) return -1
                    val avail = cur.size - offset
                    if (avail > 0) {
                        val take = minOf(avail, len)
                        cur.copyInto(b, off, offset, offset + take)
                        offset += take
                        if (offset >= cur.size) {
                            current = null
                            offset = 0
                        }
                        return take
                    }
                    current = null
                    offset = 0
                }
                if (closed.get()) return -1
                val next = try {
                    queue.take()
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return -1
                }
                if (next === EOF_MARKER) {
                    current = EOF_MARKER
                    return -1
                }
                bufferedBytes.addAndGet(-next.size)
                current = next
                offset = 0
            }
        }

        override fun close() {
            if (closed.compareAndSet(false, true)) {
                queue.clear()
                queue.offer(EOF_MARKER)
            }
        }
    }

    companion object {
        private const val STDIN_CHUNK_SIZE = ShellDaemonProtocol.STDIN_CHUNK_BYTES
        private val EOF_MARKER = ByteArray(0)
    }
}
