package com.hiynet.aspatoys.installer.wireless

import com.hiynet.aspatoys.installer.ProcessStreamWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class ShellDaemonProtocolTest {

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
}
