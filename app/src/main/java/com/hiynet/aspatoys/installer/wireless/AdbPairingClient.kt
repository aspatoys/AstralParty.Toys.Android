package com.hiynet.aspatoys.installer.wireless

import android.annotation.SuppressLint
import android.net.ssl.SSLSockets
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

internal class AdbInvalidPairingCodeException : IllegalStateException("配对码不正确或已过期，请核对后重试")

/**
 * Android 11+ wireless ADB pairing client (TLS 1.3 + RFC 5705 key exporter + SPAKE2-Ed25519 + AES-128-GCM).
 * Zero native `.so` dependencies: uses platform TLS 1.3 + pure-Kotlin [Spake25519] & [PairingCipher].
 */
@RequiresApi(Build.VERSION_CODES.R)
internal class AdbPairingClient(
    private val host: String,
    private val port: Int,
    private val pairCode: String,
    private val key: AdbKey,
    private val timeoutMs: Int = 10_000,
) : Closeable {

    private var socket: Socket? = null
    private var sslSocket: SSLSocket? = null

    /** Completes pairing or throws; every failure is tagged with the [AdbStage] it happened in. */
    fun start() {
        val raw = Socket()
        socket = raw
        adbStage(AdbStage.PAIR_CONNECT) {
            raw.tcpNoDelay = true
            raw.soTimeout = timeoutMs
            raw.connect(InetSocketAddress(host, port), timeoutMs)
        }

        val ssl = adbStage(AdbStage.PAIR_TLS) {
            (key.sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket).also {
                sslSocket = it
                it.soTimeout = timeoutMs
                it.startHandshake()
            }
        }
        val exportedKey = adbStage(AdbStage.PAIR_KEYS) { exportKeyingMaterial(ssl) }
        adbStage(AdbStage.PAIR_CODE) { exchange(ssl, exportedKey) }
    }

    private fun exchange(ssl: SSLSocket, exportedKey: ByteArray) {
        val inp = DataInputStream(ssl.inputStream)
        val out = DataOutputStream(ssl.outputStream)
        val codeBytes = pairCode.trim().toByteArray(Charsets.UTF_8)
        val password = ByteArray(codeBytes.size + exportedKey.size)
        codeBytes.copyInto(password, 0)
        exportedKey.copyInto(password, codeBytes.size)

        val spake = Spake25519.forAdbClient()
        val ourMsg = spake.generateMessage(password)

        // Step 1: Exchange SPAKE2 messages
        writePacket(out, TYPE_SPAKE2_MSG, ourMsg)
        val theirMsg = readPacket(inp, TYPE_SPAKE2_MSG)
        val sharedKey = spake.processMessage(theirMsg) ?: throw AdbInvalidPairingCodeException()
        val cipher = PairingCipher(sharedKey)

        // Step 2: Exchange encrypted PeerInfo (8192 bytes: type=0 + NUL-terminated adb public key)
        val ourPeerInfo = ByteArray(PEER_INFO_SIZE)
        ourPeerInfo[0] = PEER_INFO_RSA_PUB_KEY
        val pub = key.adbPublicKey
        pub.copyInto(ourPeerInfo, destinationOffset = 1, startIndex = 0, endIndex = minOf(pub.size, PEER_INFO_SIZE - 1))
        writePacket(out, TYPE_PEER_INFO, cipher.encrypt(ourPeerInfo))

        val decrypted = cipher.decrypt(readPacket(inp, TYPE_PEER_INFO)) ?: throw AdbInvalidPairingCodeException()
        check(decrypted.size == PEER_INFO_SIZE) { "Unexpected peer info size ${decrypted.size}" }
    }

    private fun readPacket(inp: DataInputStream, type: Byte): ByteArray {
        val header = checkNotNull(readHeader(inp)) { "Malformed pairing packet header" }
        check(header.type == type) { "Unexpected pairing packet type ${header.type}" }
        return ByteArray(header.payloadSize).also(inp::readFully)
    }

    private fun writePacket(out: DataOutputStream, type: Byte, payload: ByteArray) {
        val header = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.BIG_ENDIAN).apply {
            put(PROTOCOL_VERSION)
            put(type)
            putInt(payload.size)
        }.array()
        out.write(header)
        out.write(payload)
        out.flush()
    }

    private fun readHeader(inp: DataInputStream): PacketHeader? {
        val bytes = ByteArray(HEADER_SIZE)
        inp.readFully(bytes)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val version = buf.get()
        val type = buf.get()
        val size = buf.int
        if (version != PROTOCOL_VERSION) return null
        if (type != TYPE_SPAKE2_MSG && type != TYPE_PEER_INFO) return null
        if (size <= 0 || size > MAX_PAYLOAD_SIZE) return null
        return PacketHeader(version, type, size)
    }

    private data class PacketHeader(val version: Byte, val type: Byte, val payloadSize: Int)

    override fun close() {
        runCatching { sslSocket?.close() }
        runCatching { socket?.close() }
        sslSocket = null
        socket = null
    }

    companion object {
        private const val PROTOCOL_VERSION: Byte = 1
        private const val TYPE_SPAKE2_MSG: Byte = 0
        private const val TYPE_PEER_INFO: Byte = 1
        private const val PEER_INFO_RSA_PUB_KEY: Byte = 0
        private const val HEADER_SIZE = 6
        private const val PEER_INFO_SIZE = 8192
        private const val MAX_PAYLOAD_SIZE = PEER_INFO_SIZE * 2
        private const val EXPORTED_KEY_LABEL = "adb-label\u0000"
        private const val EXPORTED_KEY_SIZE = 64

        @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
        private fun exportKeyingMaterial(sslSocket: SSLSocket): ByteArray {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return SSLSockets.exportKeyingMaterial(sslSocket, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE)
                    ?: error("系统 TLS 无法导出配对密钥材料")
            }
            // Android 11 (API 30): SSLSockets.exportKeyingMaterial was added in API 31;
            // fall back to platform Conscrypt socket/static helper.
            runCatching {
                val method = sslSocket.javaClass.getMethod(
                    "exportKeyingMaterial",
                    String::class.java,
                    ByteArray::class.java,
                    Int::class.javaPrimitiveType,
                )
                return (method.invoke(sslSocket, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE) as? ByteArray)
                    ?: error("Conscrypt 导出返回空")
            }
            val conscryptClass = Class.forName("com.android.org.conscrypt.Conscrypt")
            val method = conscryptClass.getMethod(
                "exportKeyingMaterial",
                SSLSocket::class.java,
                String::class.java,
                ByteArray::class.java,
                Int::class.javaPrimitiveType,
            )
            return (method.invoke(null, sslSocket, EXPORTED_KEY_LABEL, null, EXPORTED_KEY_SIZE) as? ByteArray)
                ?: error("Android 11 Conscrypt 无法导出配对密钥材料")
        }
    }
}
