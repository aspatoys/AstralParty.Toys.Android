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
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    fun start(): Boolean {
        val raw = Socket()
        raw.tcpNoDelay = true
        raw.soTimeout = timeoutMs
        raw.connect(InetSocketAddress(host, port), timeoutMs)
        socket = raw

        val ssl = key.sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
        ssl.soTimeout = timeoutMs
        ssl.startHandshake()
        sslSocket = ssl

        val inp = DataInputStream(ssl.inputStream)
        val out = DataOutputStream(ssl.outputStream)
        input = inp
        output = out

        val exportedKey = exportKeyingMaterial(ssl)
        val codeBytes = pairCode.trim().toByteArray(Charsets.UTF_8)
        val password = ByteArray(codeBytes.size + exportedKey.size)
        codeBytes.copyInto(password, 0)
        exportedKey.copyInto(password, codeBytes.size)

        val spake = Spake25519.forAdbClient()
        val ourMsg = spake.generateMessage(password)

        // Step 1: Exchange SPAKE2 messages
        writePacket(out, TYPE_SPAKE2_MSG, ourMsg)
        val theirSpakeHeader = readHeader(inp) ?: return false
        if (theirSpakeHeader.type != TYPE_SPAKE2_MSG) return false
        val theirMsg = ByteArray(theirSpakeHeader.payloadSize)
        inp.readFully(theirMsg)

        val sharedKey = spake.processMessage(theirMsg) ?: return false
        val cipher = PairingCipher(sharedKey)

        // Step 2: Exchange encrypted PeerInfo (8192 bytes: type=0 + NUL-terminated adb public key)
        val ourPeerInfo = ByteArray(PEER_INFO_SIZE)
        ourPeerInfo[0] = PEER_INFO_RSA_PUB_KEY
        val pub = key.adbPublicKey
        pub.copyInto(ourPeerInfo, destinationOffset = 1, startIndex = 0, endIndex = minOf(pub.size, PEER_INFO_SIZE - 1))

        val encryptedPeerInfo = cipher.encrypt(ourPeerInfo)
        writePacket(out, TYPE_PEER_INFO, encryptedPeerInfo)

        val theirPeerHeader = readHeader(inp) ?: return false
        if (theirPeerHeader.type != TYPE_PEER_INFO) return false
        val theirEncrypted = ByteArray(theirPeerHeader.payloadSize)
        inp.readFully(theirEncrypted)

        val decrypted = cipher.decrypt(theirEncrypted) ?: throw AdbInvalidPairingCodeException()
        return decrypted.size == PEER_INFO_SIZE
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
        input = null
        output = null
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
