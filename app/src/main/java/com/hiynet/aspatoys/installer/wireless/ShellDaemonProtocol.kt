package com.hiynet.aspatoys.installer.wireless

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class DaemonInfo(
    val protocolVersion: Int,
    val uid: Int,
    val pid: Int,
)

/**
 * Binary framed IPC protocol shared by [ShellDaemon] (running as uid 2000)
 * and [BuiltinRemoteProcess] / [WirelessShellManager] (running inside APT).
 *
 * Pure JVM (no Android framework dependencies) so it can be thoroughly unit-tested
 * end-to-end over loopback sockets.
 */
internal object ShellDaemonProtocol {
    const val MAGIC: Int = 0x41505453 // "APTS"
    const val PROTOCOL_VERSION: Int = 1
    const val TOKEN_BYTES: Int = 32

    const val CMD_PING: Byte = 1
    const val CMD_EXEC: Byte = 2
    const val CMD_SHUTDOWN: Byte = 3

    const val STATUS_OK: Byte = 0
    const val STATUS_ERR: Byte = 1

    const val FRAME_STDIN: Byte = 1
    const val FRAME_STDIN_EOF: Byte = 2
    const val FRAME_KILL: Byte = 3
    const val FRAME_STDOUT: Byte = 4
    const val FRAME_STDERR: Byte = 5
    const val FRAME_EXIT: Byte = 6

    const val MAX_SCRIPT_BYTES: Int = 4 * 1024 * 1024
    const val MAX_FRAME_BYTES: Int = 256 * 1024
    const val STDOUT_CHUNK_BYTES: Int = 128 * 1024
    const val STDIN_CHUNK_BYTES: Int = 128 * 1024
    const val SOCKET_IN_BUFFER_BYTES: Int = 64 * 1024
    // Keep strictly larger than 5 + max chunk bytes so BufferedOutputStream coalesces header + payload into one write.
    const val SOCKET_OUT_BUFFER_BYTES: Int = STDOUT_CHUNK_BYTES + 1024

    fun writeRequestHeader(out: DataOutputStream, token: ByteArray, command: Byte) {
        require(token.size == TOKEN_BYTES) { "Invalid auth token length: ${token.size}" }
        out.writeInt(MAGIC)
        out.writeInt(PROTOCOL_VERSION)
        out.write(token)
        out.writeByte(command.toInt())
        out.flush()
    }

    fun writeFrame(out: DataOutputStream, type: Byte, payload: ByteArray, offset: Int = 0, length: Int = payload.size) {
        out.writeByte(type.toInt())
        out.writeInt(length)
        if (length > 0) {
            out.write(payload, offset, length)
        }
        out.flush()
    }

    fun writeEmptyFrame(out: DataOutputStream, type: Byte) {
        out.writeByte(type.toInt())
        out.writeInt(0)
        out.flush()
    }

    fun writeExitFrame(out: DataOutputStream, exitCode: Int) {
        out.writeByte(FRAME_EXIT.toInt())
        out.writeInt(4)
        out.writeInt(exitCode)
        out.flush()
    }

    fun readFrameHeader(inp: DataInputStream): Pair<Byte, Int>? {
        val type = try {
            inp.readByte()
        } catch (_: EOFException) {
            return null
        }
        val length = inp.readInt()
        if (length < 0 || length > MAX_FRAME_BYTES) {
            throw IOException("帧长度越界：$length")
        }
        return type to length
    }

    fun readPingResponse(inp: DataInputStream): DaemonInfo {
        val status = inp.readByte()
        if (status != STATUS_OK) {
            val msgLen = inp.readInt().coerceIn(0, 4096)
            val msg = ByteArray(msgLen).also { inp.readFully(it) }.toString(Charsets.UTF_8)
            throw IOException("内置服务鉴权或状态校验失败：$msg")
        }
        val version = inp.readInt()
        val uid = inp.readInt()
        val pid = inp.readInt()
        return DaemonInfo(version, uid, pid)
    }

    /**
     * Server-side handler for one authenticated client connection.
     */
    fun serveConnection(
        rawIn: InputStream,
        rawOut: OutputStream,
        expectedToken: ByteArray,
        uid: Int,
        pid: Int,
        shellCommandFactory: (String) -> List<String> = { script -> listOf("sh", "-c", script) },
        onAuthorizedExec: () -> Unit = {},
        onShutdown: () -> Unit = {},
    ) {
        val inp = DataInputStream(BufferedInputStream(rawIn, SOCKET_IN_BUFFER_BYTES))
        val out = DataOutputStream(BufferedOutputStream(rawOut, SOCKET_OUT_BUFFER_BYTES))
        val magic = try {
            inp.readInt()
        } catch (_: EOFException) {
            return
        }
        if (magic != MAGIC) return
        val clientVersion = inp.readInt()
        val token = ByteArray(TOKEN_BYTES)
        inp.readFully(token)
        val command = inp.readByte()

        if (!MessageDigest.isEqual(token, expectedToken)) {
            writeError(out, "unauthorized")
            return
        }
        if (clientVersion != PROTOCOL_VERSION && command != CMD_SHUTDOWN && command != CMD_PING) {
            writeError(out, "protocol version mismatch: server=$PROTOCOL_VERSION client=$clientVersion")
            return
        }

        when (command) {
            CMD_PING -> {
                out.writeByte(STATUS_OK.toInt())
                out.writeInt(PROTOCOL_VERSION)
                out.writeInt(uid)
                out.writeInt(pid)
                out.flush()
            }

            CMD_SHUTDOWN -> {
                out.writeByte(STATUS_OK.toInt())
                out.flush()
                onShutdown()
            }

            CMD_EXEC -> {
                handleExec(inp, out, shellCommandFactory, onAuthorizedExec)
            }
            else -> writeError(out, "unknown command: $command")
        }
    }

    private fun handleExec(
        inp: DataInputStream,
        out: DataOutputStream,
        shellCommandFactory: (String) -> List<String>,
        onAuthorizedExec: () -> Unit,
    ) {
        val scriptLen = inp.readInt()
        if (scriptLen < 0 || scriptLen > MAX_SCRIPT_BYTES) {
            writeError(out, "invalid script length: $scriptLen")
            return
        }
        val scriptBytes = ByteArray(scriptLen)
        inp.readFully(scriptBytes)
        val script = scriptBytes.toString(Charsets.UTF_8)
        onAuthorizedExec()

        val process = try {
            ProcessBuilder(shellCommandFactory(script)).start()
        } catch (error: Throwable) {
            writeError(out, "spawn failed: ${error.message ?: error.javaClass.simpleName}")
            return
        }

        val outLock = Any()
        synchronized(outLock) {
            out.writeByte(STATUS_OK.toInt())
            out.flush()
        }

        val stdoutThread = Thread {
            pumpProcessOutput(process.inputStream, FRAME_STDOUT, out, outLock, STDOUT_CHUNK_BYTES)
        }.apply { isDaemon = true; start() }

        val stderrThread = Thread {
            pumpProcessOutput(process.errorStream, FRAME_STDERR, out, outLock, 8 * 1024)
        }.apply { isDaemon = true; start() }

        val stdinThread = Thread {
            var scratch = ByteArray(0)
            try {
                while (true) {
                    val header = readFrameHeader(inp) ?: break
                    val (type, length) = header
                    when (type) {
                        FRAME_STDIN -> {
                            if (length > 0) {
                                if (scratch.size < length) scratch = ByteArray(length)
                                inp.readFully(scratch, 0, length)
                                try {
                                    process.outputStream.write(scratch, 0, length)
                                    process.outputStream.flush()
                                } catch (_: IOException) {
                                    // Child closed stdin early; keep draining frames until exit.
                                }
                            }
                        }
                        FRAME_STDIN_EOF -> {
                            runCatching { process.outputStream.close() }
                        }
                        FRAME_KILL -> {
                            runCatching { process.destroyForcibly() }
                            break
                        }
                        else -> break
                    }
                }
            } catch (_: IOException) {
                // Client disconnected unexpectedly; terminate child process so nothing leaks.
                runCatching { process.destroyForcibly() }
            } finally {
                runCatching { process.outputStream.close() }
            }
        }.apply { isDaemon = true; start() }

        val exitCode = try {
            process.waitFor()
        } catch (_: InterruptedException) {
            runCatching { process.destroyForcibly() }
            -1
        }
        // Do not report success if backpressure prevented delivery of the tail.
        stdoutThread.join(10_000)
        stderrThread.join(10_000)
        if (stdoutThread.isAlive || stderrThread.isAlive) return
        synchronized(outLock) {
            runCatching { writeExitFrame(out, exitCode) }
        }
        runCatching { process.waitFor(1, TimeUnit.SECONDS) }
        stdinThread.interrupt()
    }

    private fun pumpProcessOutput(
        source: InputStream,
        frameType: Byte,
        out: DataOutputStream,
        outLock: Any,
        bufferSize: Int,
    ) {
        val buf = ByteArray(bufferSize)
        try {
            source.use { stream ->
                while (true) {
                    val count = stream.read(buf)
                    if (count < 0) break
                    if (count == 0) continue
                    synchronized(outLock) {
                        writeFrame(out, frameType, buf, 0, count)
                    }
                }
            }
        } catch (_: IOException) {
            // Socket closed or child terminated.
        }
    }

    private fun writeError(out: DataOutputStream, message: String) {
        val bytes = message.toByteArray(Charsets.UTF_8)
        runCatching {
            out.writeByte(STATUS_ERR.toInt())
            out.writeInt(bytes.size)
            out.write(bytes)
            out.flush()
        }
    }
}
