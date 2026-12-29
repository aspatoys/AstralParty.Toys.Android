package com.hiynet.aspatoys.installer.wireless

import com.hiynet.aspatoys.installer.wireless.AdbProtocol.ADB_AUTH_RSAPUBLICKEY
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.ADB_AUTH_SIGNATURE
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.ADB_AUTH_TOKEN
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_AUTH
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_CLSE
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_CNXN
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_MAXDATA
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_OKAY
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_OPEN
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_STLS
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_STLS_VERSION
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_VERSION
import com.hiynet.aspatoys.installer.wireless.AdbProtocol.A_WRTE
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.net.ssl.SSLSocket

/**
 * Lightweight local ADB-over-TLS client used only to bootstrap [ShellDaemon] on Android 11+.
 */
internal class AdbClient(
    private val host: String,
    private val port: Int,
    private val key: AdbKey,
    private val timeoutMs: Int = 8000,
) : Closeable {

    private var socket: Socket? = null
    private var tlsSocket: SSLSocket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null

    fun connect() {
        val raw = Socket()
        socket = raw
        val first = adbStage(AdbStage.CONNECT) {
            raw.tcpNoDelay = true
            raw.soTimeout = timeoutMs
            raw.connect(InetSocketAddress(host, port), timeoutMs)
            input = DataInputStream(raw.getInputStream())
            output = DataOutputStream(raw.getOutputStream())
            write(A_CNXN, A_VERSION, A_MAXDATA, "host::")
            read()
        }
        adbStage(AdbStage.AUTH) { authenticate(raw, first) }
    }

    private fun authenticate(raw: Socket, first: AdbMessage) {
        var msg = first
        when (msg.command) {
            A_STLS -> {
                write(A_STLS, A_STLS_VERSION, 0)
                val ssl = key.sslContext.socketFactory.createSocket(raw, host, port, true) as SSLSocket
                tlsSocket = ssl
                ssl.soTimeout = timeoutMs
                ssl.startHandshake()
                input = DataInputStream(ssl.inputStream)
                output = DataOutputStream(ssl.outputStream)
                // With TLS 1.3 an unknown client certificate only surfaces on this first read.
                msg = read()
            }
            A_AUTH -> {
                check(msg.arg0 == ADB_AUTH_TOKEN) { "意外的 ADB 认证类型：${msg.arg0}" }
                write(A_AUTH, ADB_AUTH_SIGNATURE, 0, key.sign(msg.data))
                msg = read()
                if (msg.command != A_CNXN) {
                    write(A_AUTH, ADB_AUTH_RSAPUBLICKEY, 0, key.adbPublicKey)
                    msg = read()
                }
            }
        }
        check(msg.command == A_CNXN) { "ADB 握手未通过（请先完成无线调试配对）" }
    }

    fun shellCommand(command: String): String = adbStage(AdbStage.SHELL) { runShell(command) }

    private fun runShell(command: String): String {
        val localId = 1
        write(A_OPEN, localId, 0, "shell:$command")
        val collected = ByteArrayOutputStream()

        var msg = read()
        when (msg.command) {
            A_OKAY -> {
                while (true) {
                    msg = read()
                    val remoteId = msg.arg0
                    when (msg.command) {
                        A_WRTE -> {
                            msg.data?.let { if (it.isNotEmpty()) collected.write(it) }
                            write(A_OKAY, localId, remoteId)
                        }
                        A_CLSE -> {
                            write(A_CLSE, localId, remoteId)
                            break
                        }
                        else -> error("意外的 ADB shell 响应：0x${msg.command.toUInt().toString(16)}")
                    }
                }
            }
            A_CLSE -> write(A_CLSE, localId, msg.arg0)
            else -> error("打开 ADB shell 通道失败：0x${msg.command.toUInt().toString(16)}")
        }
        return collected.toString(Charsets.UTF_8.name())
    }

    private fun write(command: Int, arg0: Int, arg1: Int, data: ByteArray? = null) {
        val out = checkNotNull(output) { "ADB 尚未连接" }
        out.write(AdbMessage(command, arg0, arg1, data).toByteArray())
        out.flush()
    }

    private fun write(command: Int, arg0: Int, arg1: Int, data: String) {
        val out = checkNotNull(output) { "ADB 尚未连接" }
        out.write(AdbMessage(command, arg0, arg1, data).toByteArray())
        out.flush()
    }

    private fun read(): AdbMessage {
        val inp = checkNotNull(input) { "ADB 尚未连接" }
        val header = ByteArray(AdbMessage.HEADER_LENGTH)
        inp.readFully(header)
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buf.int
        val arg0 = buf.int
        val arg1 = buf.int
        val dataLength = buf.int
        val checksum = buf.int
        val magic = buf.int
        require(dataLength in 0..MAX_PACKET_PAYLOAD) { "ADB 载荷大小异常：$dataLength" }
        val data = if (dataLength > 0) ByteArray(dataLength).also { inp.readFully(it) } else null
        return AdbMessage(command, arg0, arg1, dataLength, checksum, magic, data).apply {
            validateOrThrow()
        }
    }

    override fun close() {
        runCatching { tlsSocket?.close() }
        runCatching { socket?.close() }
        tlsSocket = null
        socket = null
        input = null
        output = null
    }

    companion object {
        private const val MAX_PACKET_PAYLOAD = 1024 * 1024
    }
}
