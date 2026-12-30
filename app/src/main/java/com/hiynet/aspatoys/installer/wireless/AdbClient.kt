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
            write(A_CNXN, A_VERSION, A_MAXDATA, "host::features=shell_v2")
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

    fun shellCommand(command: String, stdin: ByteArray = byteArrayOf()): String =
        adbStage(AdbStage.SHELL) { runShell(command, stdin) }

    private fun runShell(command: String, stdin: ByteArray): String {
        val localId = 1
        // Without v2 even exec: may be converted to a raw-mode PTY by adbd.
        write(A_OPEN, localId, 0, "shell,v2,raw:$command")
        val collected = ByteArrayOutputStream()

        var msg = read()
        when (msg.command) {
            A_OKAY -> {
                // Never put the token in the command line (adbd logs shell commands).
                if (stdin.isNotEmpty()) {
                    require(stdin.size <= A_MAXDATA - 10)
                    val frame = ByteBuffer.allocate(10 + stdin.size).order(ByteOrder.LITTLE_ENDIAN)
                        .put(0).putInt(stdin.size).put(stdin) // stdin
                        .put(4).putInt(0).array() // close stdin, without closing stdout/stderr
                    write(A_WRTE, localId, msg.arg0, frame)
                }
                while (true) {
                    msg = read()
                    val remoteId = msg.arg0
                    when (msg.command) {
                        A_WRTE -> {
                            msg.data?.let {
                                require(collected.size() + it.size <= 64 * 1024) { "ADB 启动响应过长" }
                                collected.write(it)
                            }
                            write(A_OKAY, localId, remoteId)
                        }
                        A_OKAY -> Unit // stdin acknowledged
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
        // A_WRTE boundaries need not coincide with shell v2 frame boundaries.
        val frames = ByteBuffer.wrap(collected.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        val stdout = ByteArrayOutputStream()
        while (frames.hasRemaining()) {
            val id = frames.get().toInt()
            val size = frames.int
            require(size in 0..frames.remaining()) { "ADB shell 数据不完整" }
            when (id) {
                1 -> stdout.write(frames.array(), frames.position(), size)
                2 -> Unit // stderr can contain private paths or command text
                3 -> check(size == 1 && frames.get(frames.position()).toInt() == 0) { "启动脚本执行失败" }
            }
            frames.position(frames.position() + size)
        }
        return stdout.toString(Charsets.UTF_8.name())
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
