package com.hiynet.aspatoys.installer.wireless

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal object AdbProtocol {
    const val A_SYNC = 0x434e5953
    const val A_CNXN = 0x4e584e43
    const val A_AUTH = 0x48545541
    const val A_OPEN = 0x4e45504f
    const val A_OKAY = 0x59414b4f
    const val A_CLSE = 0x45534c43
    const val A_WRTE = 0x45545257
    const val A_STLS = 0x534c5453

    const val A_VERSION = 0x01000000
    const val A_MAXDATA = 4096
    const val A_STLS_VERSION = 0x01000000

    const val ADB_AUTH_TOKEN = 1
    const val ADB_AUTH_SIGNATURE = 2
    const val ADB_AUTH_RSAPUBLICKEY = 3
}

internal class AdbMessage(
    val command: Int,
    val arg0: Int,
    val arg1: Int,
    val dataLength: Int,
    val dataChecksum: Int,
    val magic: Int,
    val data: ByteArray?,
) {
    constructor(command: Int, arg0: Int, arg1: Int, data: String) : this(
        command,
        arg0,
        arg1,
        "$data\u0000".toByteArray(Charsets.UTF_8),
    )

    constructor(command: Int, arg0: Int, arg1: Int, data: ByteArray?) : this(
        command = command,
        arg0 = arg0,
        arg1 = arg1,
        dataLength = data?.size ?: 0,
        dataChecksum = checksum(data),
        magic = (command.toLong() xor 0xffffffffL).toInt(),
        data = data,
    )

    fun isValid(): Boolean {
        if (command != (magic xor -1)) return false
        if (dataLength < 0) return false
        if (dataLength != 0 && checksum(data) != dataChecksum) return false
        return true
    }

    fun validateOrThrow() {
        require(isValid()) { "无效的 ADB 消息：cmd=0x${command.toUInt().toString(16)} len=$dataLength" }
    }

    fun toByteArray(): ByteArray {
        val len = HEADER_LENGTH + (data?.size ?: 0)
        return ByteBuffer.allocate(len).apply {
            order(ByteOrder.LITTLE_ENDIAN)
            putInt(command)
            putInt(arg0)
            putInt(arg1)
            putInt(dataLength)
            putInt(dataChecksum)
            putInt(magic)
            if (data != null) put(data)
        }.array()
    }

    companion object {
        const val HEADER_LENGTH = 24

        fun checksum(data: ByteArray?): Int {
            if (data == null) return 0
            var sum = 0
            for (b in data) {
                sum += b.toInt() and 0xff
            }
            return sum
        }
    }
}
