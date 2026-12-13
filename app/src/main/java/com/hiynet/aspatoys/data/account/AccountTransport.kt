package com.hiynet.aspatoys.data.account

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong

/**
 * 游戏服务器 TCP 35 字节大端帧传输层（与桌面版 `AccountTransport.cs` 字节级一致）。
 *
 * 帧结构：
 * - `0..3`   Int32 BE : payloadLength（上限 8 MB）
 * - `4..11`  Int64 BE : sessionId
 * - `12..13` Int16 BE : command (cmdId)
 * - `14`     UInt8    : version1（C2S 写 1）
 * - `15`     UInt8    : version2（C2S 写 0）
 * - `16`     UInt8    : 0
 * - `17..24` Int64 BE : upsn（从 101 递增）
 * - `25..32` 8 bytes  : 0
 * - `33..34` Int16 BE : error（C2S 写 0）
 * - `35..`   N bytes  : Protobuf 载荷
 */
internal class AccountTransport(
    private val host: String,
    private val port: Int,
    private val expectedProtocolV1: Int,
    private val expectedProtocolV2: Int,
    private val connectTimeoutMs: Int = 10_000,
    private val rpcTimeoutMs: Int = 20_000,
) : Closeable {

    data class Frame(
        val sessionId: Long,
        val command: Int,
        val version1: Int,
        val version2: Int,
        val upsn: Long,
        val error: Int,
        val payload: ByteArray,
    )

    private val lock = Any()
    private val seq = AtomicLong(100L)

    @Volatile
    private var socket: Socket? = null
    private var input: BufferedInputStream? = null
    private var output: BufferedOutputStream? = null

    @Volatile
    var sessionId: Long = 0L

    @Volatile
    var closed: Boolean = false
        private set

    fun open() {
        synchronized(lock) {
            if (closed) throw AccountQueryException("disconnected", "连接已关闭。")
            val s = Socket()
            try {
                s.tcpNoDelay = true
                s.soTimeout = rpcTimeoutMs
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                socket = s
                input = BufferedInputStream(s.getInputStream(), 32 * 1024)
                output = BufferedOutputStream(s.getOutputStream(), 16 * 1024)
            } catch (e: SocketTimeoutException) {
                runCatching { s.close() }
                throw AccountQueryException("connect_timeout", "连接游戏服务器超时（$host:$port）。", cause = e)
            } catch (e: IOException) {
                runCatching { s.close() }
                throw AccountQueryException("connect_failed", "无法连接游戏服务器（$host:$port）：${e.message ?: "网络错误"}", cause = e)
            }
        }
    }

    /** 串行发送一次 RPC 并等待匹配的响应帧（响应 command = requestCommand + 1 且 upsn 匹配）。 */
    fun request(command: Int, payload: ByteArray): Frame {
        synchronized(lock) {
            if (closed) throw AccountQueryException("disconnected", "连接已断开。")
            val out = output ?: throw AccountQueryException("disconnected", "尚未建立服务器连接。")
            val inp = input ?: throw AccountQueryException("disconnected", "尚未建立服务器连接。")

            val upsn = seq.incrementAndGet()
            val frameBytes = encodeFrame(
                sessionId = sessionId,
                command = command,
                upsn = upsn,
                payload = payload,
            )
            try {
                out.write(frameBytes)
                out.flush()
            } catch (e: IOException) {
                close()
                throw AccountQueryException("io_error", "向服务器发送请求失败，连接已中断。", command = command, cause = e)
            }

            val expectedResponseCmd = command + 1
            val deadline = System.currentTimeMillis() + rpcTimeoutMs
            while (true) {
                val remaining = (deadline - System.currentTimeMillis()).toInt()
                if (remaining <= 0) {
                    close()
                    throw AccountQueryException("rpc_timeout", "等待服务器响应超时（cmd=$command）。", command = command)
                }
                try {
                    socket?.soTimeout = remaining.coerceAtLeast(100)
                } catch (_: Exception) {
                }

                val frame = try {
                    readFrame(inp)
                } catch (e: SocketTimeoutException) {
                    close()
                    throw AccountQueryException("rpc_timeout", "等待服务器响应超时（cmd=$command）。", command = command, cause = e)
                } catch (e: EOFException) {
                    close()
                    throw AccountQueryException("disconnected", "服务器主动断开了连接。", command = command, cause = e)
                } catch (e: IOException) {
                    close()
                    throw AccountQueryException("io_error", "读取服务器响应失败，连接已中断。", command = command, cause = e)
                }

                if (frame.command == CMD_KICK) {
                    close()
                    throw AccountQueryException(
                        "server_kick",
                        "账号已在其他设备或游戏客户端登录，当前连接已被服务器踢下线。",
                        command = CMD_KICK,
                    )
                }

                if (frame.version1 > expectedProtocolV1 ||
                    (frame.version1 == expectedProtocolV1 && frame.version2 > expectedProtocolV2)
                ) {
                    close()
                    throw AccountQueryException(
                        "resource_version",
                        "凭据记录的资源版本（$expectedProtocolV1.$expectedProtocolV2）落后于服务器（${frame.version1}.${frame.version2}），请更新并重新进游戏导出凭据。",
                        command = frame.command,
                    )
                }

                if (frame.upsn == upsn && frame.command == expectedResponseCmd) {
                    if (frame.error != 0) {
                        throw AccountQueryException(
                            "server_rejected",
                            serverErrorMessage(frame.command, frame.error),
                            command = frame.command,
                            serverError = frame.error,
                        )
                    }
                    return frame
                }
                // 服务端异步推送帧：跳过，继续等待本次请求的匹配响应。
            }
        }
    }

    override fun close() {
        closed = true
        runCatching { input?.close() }
        runCatching { output?.close() }
        runCatching { socket?.close() }
        input = null
        output = null
        socket = null
    }

    companion object {
        const val HEADER_SIZE = 35
        const val MAX_PAYLOAD_BYTES = 8 * 1024 * 1024
        const val CMD_KICK = 1001

        internal fun encodeFrame(
            sessionId: Long,
            command: Int,
            upsn: Long,
            payload: ByteArray,
            version1: Int = 1,
            version2: Int = 0,
            error: Int = 0,
        ): ByteArray {
            val buf = ByteBuffer.allocate(HEADER_SIZE + payload.size).order(ByteOrder.BIG_ENDIAN)
            buf.putInt(payload.size)
            buf.putLong(sessionId)
            buf.putShort(command.toShort())
            buf.put(version1.toByte())
            buf.put(version2.toByte())
            buf.put(0.toByte())
            buf.putLong(upsn)
            buf.putLong(0L)
            buf.putShort(error.toShort())
            buf.put(payload)
            return buf.array()
        }

        internal fun readFrame(input: java.io.InputStream): Frame {
            val header = readExact(input, HEADER_SIZE)
            val buf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
            val payloadLen = buf.int
            if (payloadLen < 0 || payloadLen > MAX_PAYLOAD_BYTES) {
                throw IOException("Invalid frame payload length: $payloadLen")
            }
            val sessionId = buf.long
            val command = buf.short.toInt() and 0xFFFF
            val v1 = buf.get().toInt() and 0xFF
            val v2 = buf.get().toInt() and 0xFF
            buf.get() // reserved
            val upsn = buf.long
            buf.long // reserved 8 bytes
            val error = buf.short.toInt()
            val payload = if (payloadLen > 0) readExact(input, payloadLen) else ByteArray(0)
            return Frame(sessionId, command, v1, v2, upsn, error, payload)
        }

        private fun readExact(input: java.io.InputStream, count: Int): ByteArray {
            val buf = ByteArray(count)
            var offset = 0
            while (offset < count) {
                val read = input.read(buf, offset, count - offset)
                if (read < 0) throw EOFException("Unexpected EOF after $offset / $count bytes")
                offset += read
            }
            return buf
        }

        private fun serverErrorMessage(command: Int, error: Int): String = when {
            command == 5002 -> "服务器拒绝登录（错误码 $error）。凭据可能已失效，请重新进游戏导出后再试。"
            error == 12013 -> "玩家数据正在加载（错误码 12013），请稍后重试。"
            else -> "服务器拒绝请求（cmd=$command，错误码 $error）。"
        }
    }
}
