package com.hiynet.aspatoys.installer.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLProtocolException

class WirelessFailureTest {
    private fun kindOf(stage: AdbStage, cause: Throwable) = wirelessFailureOf(AdbStageException(stage, cause)).kind

    @Test
    fun sameDisconnectMeansDifferentThingsAtDifferentStages() {
        val eof = EOFException()
        assertEquals(WirelessFailureKind.PAIR_WINDOW_CLOSED, kindOf(AdbStage.PAIR_CONNECT, ConnectException("refused")))
        assertEquals(WirelessFailureKind.PAIR_PORT_WRONG, kindOf(AdbStage.PAIR_TLS, SSLHandshakeException("closed")))
        assertEquals(WirelessFailureKind.SYSTEM_UNSUPPORTED, kindOf(AdbStage.PAIR_KEYS, NoSuchMethodException("exportKeyingMaterial")))
        assertEquals(WirelessFailureKind.CODE_REJECTED, kindOf(AdbStage.PAIR_CODE, eof))
        assertEquals(WirelessFailureKind.CODE_REJECTED, kindOf(AdbStage.PAIR_CODE, AdbInvalidPairingCodeException()))
        assertEquals(WirelessFailureKind.DEBUGGING_UNREACHABLE, kindOf(AdbStage.CONNECT, ConnectException("refused")))
        assertEquals(WirelessFailureKind.DEBUGGING_UNREACHABLE, kindOf(AdbStage.CONNECT, eof))
        assertEquals(WirelessFailureKind.AUTH_REJECTED, kindOf(AdbStage.AUTH, SSLProtocolException("CERTIFICATE_UNKNOWN")))
        assertEquals(WirelessFailureKind.SERVICE_START, kindOf(AdbStage.SHELL, eof))
    }

    @Test
    fun timeoutsNeverBlameTheCodeOrThePairing() {
        val timeout = SocketTimeoutException("Read timed out")
        listOf(AdbStage.PAIR_TLS, AdbStage.PAIR_CODE, AdbStage.CONNECT, AdbStage.AUTH).forEach {
            assertEquals(it.name, WirelessFailureKind.TIMEOUT, kindOf(it, timeout))
        }
    }

    @Test
    fun knownReasonsWinOverGuessingAndUnknownOnesStayRecoverable() {
        val known = IOException("wrapper", WirelessException(WirelessFailureKind.NO_WIFI))
        assertEquals(WirelessFailureKind.NO_WIFI, wirelessFailureOf(known).kind)
        assertEquals(WirelessFailureKind.UNKNOWN, wirelessFailureOf(IllegalStateException("?")).kind)
        assertEquals(WirelessRecovery.RETRY, WirelessFailureKind.UNKNOWN.recovery)
    }

    @Test
    fun recoveryActionSolvesTheProblemItIsAttachedTo() {
        assertEquals(WirelessRecovery.REENTER_CODE, WirelessFailureKind.CODE_REJECTED.recovery)
        assertEquals(WirelessRecovery.RESET_PAIRING, WirelessFailureKind.AUTH_REJECTED.recovery)
        assertEquals(WirelessRecovery.OPEN_WIRELESS_DEBUGGING, WirelessFailureKind.DEBUGGING_UNREACHABLE.recovery)
        assertEquals(WirelessRecovery.OPEN_WIRELESS_DEBUGGING, WirelessFailureKind.AUTO_ENABLE_BLOCKED.recovery)
        assertEquals(WirelessRecovery.ENTER_PORT, WirelessFailureKind.PORT_NOT_FOUND.recovery)
        assertEquals(WirelessRecovery.CONNECT_WIFI, WirelessFailureKind.NO_WIFI.recovery)
        assertEquals(WirelessRecovery.SWITCH_CHANNEL, WirelessFailureKind.SYSTEM_UNSUPPORTED.recovery)
    }

    @Test
    fun usersNeverSeeExceptionTextOrJargon() {
        val failure = wirelessFailureOf(AdbStageException(AdbStage.AUTH, SSLProtocolException("SSLV3_ALERT_CERTIFICATE_UNKNOWN")))
        assertTrue("SSLV3_ALERT" in failure.detail)
        assertFalse("SSLV3_ALERT" in failure.summary)
        val jargon = Regex("ADB|TLS|mDNS|uid|PID|握手|守护|广播|密钥|token", RegexOption.IGNORE_CASE)
        WirelessFailureKind.entries.forEach {
            assertFalse(it.name, jargon.containsMatchIn(it.title + it.message + it.recovery.label))
        }
    }

    // ---- 真的连一次本机端口，确认客户端把失败标在正确的阶段上 ----

    @Test
    fun closedPortsAreReportedAsClosed() {
        val port = ServerSocket(0, 1, InetAddress.getByName(Host)).use { it.localPort }
        assertEquals(WirelessFailureKind.PAIR_WINDOW_CLOSED, failureOf { AdbPairingClient(Host, port, "123456", key(), 1000).use { it.start() } })
        assertEquals(WirelessFailureKind.DEBUGGING_UNREACHABLE, failureOf { AdbClient(Host, port, key(), 1000).use { it.connect() } })
    }

    @Test
    fun pairingAgainstSomethingElseIsReportedAsTheWrongPort() = serving({ it.close() }) { port ->
        assertEquals(WirelessFailureKind.PAIR_PORT_WRONG, failureOf { AdbPairingClient(Host, port, "123456", key(), 1500).use { it.start() } })
    }

    @Test
    fun silentPortIsATimeout() = serving({ Thread.sleep(1500) }) { port ->
        assertEquals(WirelessFailureKind.TIMEOUT, failureOf { AdbClient(Host, port, key(), 300).use { it.connect() } })
    }

    @Test
    fun droppingTheConnectionDuringAuthenticationAsksForANewPairing() = serving({ socket ->
        val input = DataInputStream(socket.getInputStream())
        // CNXN + "host::\0"
        input.readFully(ByteArray(AdbMessage.HEADER_LENGTH + 7))
        socket.getOutputStream().write(AdbMessage(AdbProtocol.A_STLS, AdbProtocol.A_STLS_VERSION, 0, null as ByteArray?).toByteArray())
        socket.getOutputStream().flush()
        input.readFully(ByteArray(AdbMessage.HEADER_LENGTH))
        socket.close()
    }) { port ->
        assertEquals(WirelessFailureKind.AUTH_REJECTED, failureOf { AdbClient(Host, port, key(), 1500).use { it.connect() } })
    }

    private fun key() = AdbKey(object : AdbKeyStore {
        private var bytes: ByteArray? = null
        override fun put(bytes: ByteArray) { this.bytes = bytes }
        override fun get(): ByteArray? = bytes
        override fun clear() { bytes = null }
    })

    private fun failureOf(block: () -> Unit): WirelessFailureKind {
        try {
            block()
        } catch (error: Throwable) {
            return wirelessFailureOf(error).kind
        }
        fail("expected a failure")
        error("unreachable")
    }

    private fun serving(handle: (Socket) -> Unit, block: (Int) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName(Host)).use { server ->
            Thread { runCatching { server.accept().use(handle) } }.apply { isDaemon = true; start() }
            block(server.localPort)
        }
    }

    private companion object {
        const val Host = "127.0.0.1"
    }
}
