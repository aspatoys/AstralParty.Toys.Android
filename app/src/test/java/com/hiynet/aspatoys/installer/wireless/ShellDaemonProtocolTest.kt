package com.hiynet.aspatoys.installer.wireless

import com.hiynet.aspatoys.installer.ProcessStreamWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.SequenceInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ShellDaemonProtocolTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun withLoopbackDaemon(
        token: ByteArray = ByteArray(ShellDaemonProtocol.TOKEN_BYTES) { (it + 1).toByte() },
        shellFactory: (String) -> List<String>,
        block: (port: Int, token: ByteArray) -> Unit,
    ) {
        val server = ServerSocket(0, 16, InetAddress.getLoopbackAddress())
        val running = AtomicBoolean(true)
        val pool = Executors.newCachedThreadPool()
        val acceptThread = Thread {
            while (running.get()) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    break
                }
                pool.execute {
                    client.use { sock ->
                        ShellDaemonProtocol.serveConnection(
                            rawIn = sock.getInputStream(),
                            rawOut = sock.getOutputStream(),
                            expectedToken = token,
                            uid = 2000,
                            pid = 12345,
                            shellCommandFactory = shellFactory,
                            onShutdown = {
                                running.set(false)
                                runCatching { server.close() }
                            },
                        )
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            block(server.localPort, token)
        } finally {
            running.set(false)
            runCatching { server.close() }
            acceptThread.join(2000)
            pool.shutdownNow()
        }
    }

    private fun crossPlatformEchoFactory(script: String): List<String> {
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        return if (isWindows) {
            listOf("powershell.exe", "-NoProfile", "-Command", script)
        } else {
            listOf("sh", "-c", script)
        }
    }

    @Test
    fun pingAuthenticatesAndRejectsWrongToken() {
        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            Socket(InetAddress.getLoopbackAddress(), port).use { s ->
                ShellDaemonProtocol.writeRequestHeader(DataOutputStream(s.getOutputStream()), token, ShellDaemonProtocol.CMD_PING)
                val info = ShellDaemonProtocol.readPingResponse(DataInputStream(s.getInputStream()))
                assertEquals(ShellDaemonProtocol.PROTOCOL_VERSION, info.protocolVersion)
                assertEquals(2000, info.uid)
                assertEquals(12345, info.pid)
            }

            val wrongToken = ByteArray(ShellDaemonProtocol.TOKEN_BYTES) { 0x55 }
            val rejected = runCatching {
                Socket(InetAddress.getLoopbackAddress(), port).use { s ->
                    ShellDaemonProtocol.writeRequestHeader(DataOutputStream(s.getOutputStream()), wrongToken, ShellDaemonProtocol.CMD_PING)
                    ShellDaemonProtocol.readPingResponse(DataInputStream(s.getInputStream()))
                }
            }.isFailure
            assertTrue("Wrong token must be rejected", rejected)
        }
    }

    @Test
    fun remoteProcessSeparatesStdoutStderrPropagatesStdinAndExitCode() {
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val script = if (isWindows) {
            "[Console]::Error.Write('err-line'); [Console]::Out.Write('out-line'); exit 7"
        } else {
            "printf 'err-line' >&2; printf 'out-line'; exit 7"
        }

        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            val socket = Socket(InetAddress.getLoopbackAddress(), port)
            val proc = BuiltinRemoteProcess(socket, socket.getInputStream(), socket.getOutputStream(), token, script)
            val out = proc.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            val err = proc.errorStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            val code = proc.waitFor()
            assertEquals("out-line", out)
            assertEquals("err-line", err)
            assertEquals(7, code)
        }
    }

    @Test
    fun remoteProcessStreamsBinaryStdinThroughProcessStreamWriter() {
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val payload = ByteArray(100_000) { (it * 31 and 0xff).toByte() }
        val script = if (isWindows) {
            "\$ms = New-Object System.IO.MemoryStream; [Console]::OpenStandardInput().CopyTo(\$ms); [Console]::Out.Write('OK ' + \$ms.Length)"
        } else {
            "bytes=\$(wc -c | tr -d ' '); printf 'OK %s\\n' \"\$bytes\""
        }

        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            val socket = Socket(InetAddress.getLoopbackAddress(), port)
            val proc = BuiltinRemoteProcess(socket, socket.getInputStream(), socket.getOutputStream(), token, script)
            val reply = ProcessStreamWriter.writeBatch(proc, ByteArrayInputStream(payload))
            assertTrue("Expected OK 100000, got: $reply", reply.trim() == "OK ${payload.size}")
        }
    }

    @Test
    fun serviceStoppedByRestoreFailsRealLoopbackRecheck() {
        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            fun ping() = Socket(InetAddress.getLoopbackAddress(), port).use {
                ShellDaemonProtocol.writeRequestHeader(DataOutputStream(it.getOutputStream()), token, ShellDaemonProtocol.CMD_PING)
                ShellDaemonProtocol.readPingResponse(DataInputStream(it.getInputStream()))
            }
            val before = ping()
            var stopped = false
            val failure = runCatching {
                verifyWirelessSession(before, restored = true, pause = {
                    if (!stopped) {
                        Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                            socket.soTimeout = 2000
                            ShellDaemonProtocol.writeRequestHeader(
                                DataOutputStream(socket.getOutputStream()), token, ShellDaemonProtocol.CMD_SHUTDOWN,
                            )
                            assertEquals(0, socket.getInputStream().read())
                            assertEquals(-1, socket.getInputStream().read())
                        }
                        stopped = true
                    }
                }) { runCatching { ping() }.getOrNull() }
            }.exceptionOrNull()
            assertTrue(stopped)
            assertEquals(WirelessFailureKind.LOST_AFTER_RESTORE, (failure as WirelessException).kind)
        }
    }

    @Test(timeout = 30000)
    fun reconnectAndStreamMoreThanTheEntireStdoutQueueWhileProbing() {
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        val copy = if (windows) {
            "[Console]::OpenStandardInput().CopyTo([Console]::OpenStandardOutput()); [Console]::Error.Write('done')"
        } else {
            "cat; printf done >&2"
        }
        val payload = ByteArray(6 * 1024 * 1024 + 13) { (it * 31).toByte() }
        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            fun connect() = Socket(InetAddress.getLoopbackAddress(), port)
            fun ping() = connect().use {
                ShellDaemonProtocol.writeRequestHeader(DataOutputStream(it.getOutputStream()), token, ShellDaemonProtocol.CMD_PING)
                ShellDaemonProtocol.readPingResponse(DataInputStream(it.getInputStream()))
            }
            val before = ping()
            val socket = connect()
            val proc = BuiltinRemoteProcess(socket, socket.getInputStream(), socket.getOutputStream(), token, copy)
            val writer = java.util.concurrent.FutureTask { proc.outputStream.use { it.write(payload) } }
            Thread(writer).apply { isDaemon = true; start() }
            assertEquals(before, ping())
            assertArrayEquals(payload, proc.inputStream.use { it.readBytes() })
            writer.get()
            assertEquals("done", proc.errorStream.use { it.readBytes() }.decodeToString())
            assertEquals(0, proc.waitFor())
            assertEquals(before, ping())
        }
    }

    @Test
    fun remoteProcessPreservesRawBinaryStdoutBytes() {
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val script = if (isWindows) {
            "\$b = [byte[]](0,1,2,10,13,255,128,42); [Console]::OpenStandardOutput().Write(\$b,0,\$b.Length)"
        } else {
            "printf '\\000\\001\\002\\012\\015\\377\\200\\052'"
        }

        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            val socket = Socket(InetAddress.getLoopbackAddress(), port)
            val proc = BuiltinRemoteProcess(socket, socket.getInputStream(), socket.getOutputStream(), token, script)
            val received = proc.inputStream.use { it.readBytes() }
            assertEquals(0, proc.waitFor())
            assertArrayEquals(
                byteArrayOf(0, 1, 2, 10, 13, 255.toByte(), 128.toByte(), 42),
                received,
            )
        }
    }

    @Test
    fun remoteProcessStreamsFragmentedStdinAndLargeStdoutBeyondChunkBoundary() {
        val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")
        val fragments = (0 until 400).map { i ->
            ByteArray(512 + (i % 7) * 73) { ((i * 17 + it) and 0xff).toByte() }
        }
        val expected = fragments.fold(ByteArray(0)) { acc, part -> acc + part }
        val script = if (isWindows) {
            "[Console]::OpenStandardInput().CopyTo([Console]::OpenStandardOutput())"
        } else {
            "cat"
        }

        withLoopbackDaemon(shellFactory = ::crossPlatformEchoFactory) { port, token ->
            val socket = Socket(InetAddress.getLoopbackAddress(), port)
            val proc = BuiltinRemoteProcess(socket, socket.getInputStream(), socket.getOutputStream(), token, script)
            val seq = SequenceInputStream(Collections.enumeration<InputStream>(fragments.map { ByteArrayInputStream(it) }))
            val echoed = java.io.ByteArrayOutputStream()
            val reader = Thread {
                proc.inputStream.use { it.copyTo(echoed) }
            }.apply { isDaemon = true; start() }

            java.io.BufferedOutputStream(proc.outputStream, 64 * 1024).use { out ->
                seq.copyTo(out, 64 * 1024)
                out.flush()
            }
            assertEquals(0, proc.waitFor())
            reader.join(10_000)
            assertArrayEquals(expected, echoed.toByteArray())
        }
    }

    @Test
    fun bufferedSocketOutputCoalescesFrameHeaderAndChunkIntoSingleWrite() {
        val writes = AtomicInteger()
        val sink = object : OutputStream() {
            override fun write(b: Int) {
                writes.incrementAndGet()
            }

            override fun write(b: ByteArray, off: Int, len: Int) {
                writes.incrementAndGet()
            }
        }
        val payload = ByteArray(ShellDaemonProtocol.STDOUT_CHUNK_BYTES) { (it and 0xff).toByte() }
        val out = DataOutputStream(BufferedOutputStream(sink, ShellDaemonProtocol.SOCKET_OUT_BUFFER_BYTES))
        ShellDaemonProtocol.writeFrame(out, ShellDaemonProtocol.FRAME_STDOUT, payload)
        assertEquals("Frame header and full chunk must coalesce into one underlying write", 1, writes.get())
    }

    @Test
    fun acquireDaemonLockReusesMatchingTokenAndReplacesStaleTokenSafely() {
        val lockFile = temp.newFile("aspatoys-lock-test.lock")
        java.io.RandomAccessFile(lockFile, "rw").use { raf ->
            // 1) Matching token reuses existing daemon without terminating it.
            val signals = mutableListOf<Pair<Int, Boolean>>()
            val reused = acquireDaemonLock(
                readEndpoint = { "41234 5555" },
                expectedProcessName = "aspatoys_shell_10068",
                myPid = 6666,
                tryLock = { null },
                canReuse = { port, pid -> port == 41234 && pid == 5555 },
                isOurProcess = { _, _ -> true },
                terminateProcess = { pid, force -> signals += pid to force },
                pause = {},
            )
            assertEquals(DaemonLockResult.Reused("41234 5555"), reused)
            assertTrue(signals.isEmpty())

            // 2) Mismatched token + verified cmdline terminates old daemon and acquires lock.
            var released = false
            val replaced = acquireDaemonLock(
                readEndpoint = { "41234 5555" },
                expectedProcessName = "aspatoys_shell_10068",
                myPid = 6666,
                tryLock = { if (released) raf.channel.tryLock() else null },
                canReuse = { _, _ -> false },
                isOurProcess = { pid, name -> pid == 5555 && name == "aspatoys_shell_10068" },
                terminateProcess = { pid, force ->
                    signals += pid to force
                    released = true
                },
                pause = {},
            )
            assertTrue(replaced is DaemonLockResult.Acquired)
            (replaced as DaemonLockResult.Acquired).lock.release()
            assertEquals(listOf(5555 to false), signals)

            // 3) Mismatched token + unrelated cmdline NEVER signals the PID.
            signals.clear()
            val refused = acquireDaemonLock(
                readEndpoint = { "41234 5555" },
                expectedProcessName = "aspatoys_shell_10068",
                myPid = 6666,
                tryLock = { null },
                canReuse = { _, _ -> false },
                isOurProcess = { _, _ -> false },
                terminateProcess = { pid, force -> signals += pid to force },
                pause = {},
            )
            assertEquals(DaemonLockResult.Unavailable, refused)
            assertTrue(signals.isEmpty())
        }
    }

    @Test
    fun matchesProcessCmdlineChecksExactArgv0() {
        assertTrue(matchesProcessCmdline("aspatoys_shell_10068\u0000--extra".toByteArray(), "aspatoys_shell_10068"))
        assertTrue(!matchesProcessCmdline("aspatoys_shell_10069\u0000".toByteArray(), "aspatoys_shell_10068"))
        assertTrue(!matchesProcessCmdline("sh\u0000-c\u0000aspatoys_shell_10068".toByteArray(), "aspatoys_shell_10068"))
        assertEquals(45678 to 1234, parseEndpointLine("45678 1234\n"))
        assertEquals(null, parseEndpointLine("0 1234"))
    }
}
