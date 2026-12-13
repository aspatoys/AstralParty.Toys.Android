package com.hiynet.aspatoys.data.account

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 轻量零依赖 Google Protobuf Wire Format 读写器。
 *
 * 严格遵循 Protobuf 二进制规范：
 * - WT 0: Varint（含 ZigZag sint32/sint64、int32/int64、bool、enum）
 * - WT 1: 64-bit little-endian（fixed64 / sfixed64 / double）
 * - WT 2: Length-delimited（string / bytes / sub-message / packed repeated）
 * - WT 5: 32-bit little-endian（fixed32 / sfixed32 / float）
 */
internal class ProtoReader(
    private val data: ByteArray,
    private val start: Int = 0,
    private val end: Int = data.size,
) {
    private var pos = start

    fun hasNext(): Boolean = pos < end

    /** 读取下一个字段的 (fieldNumber, wireType)；若已读完返回 null。 */
    fun nextTag(): Long? {
        if (pos >= end) return null
        val tag = readVarint64()
        val fieldNumber = (tag ushr 3).toInt()
        if (fieldNumber <= 0) throw IllegalArgumentException("Invalid protobuf field number: $fieldNumber")
        return tag
    }

    fun readVarint64(): Long {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            if (pos >= end) throw IllegalArgumentException("Truncated varint")
            val b = data[pos++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        throw IllegalArgumentException("Malformed varint")
    }

    fun readInt32(): Int = readVarint64().toInt()

    fun readBool(): Boolean = readVarint64() != 0L

    /** ZigZag 解码 sint64。 */
    fun readSInt64(): Long {
        val raw = readVarint64()
        return (raw ushr 1) xor -(raw and 1L)
    }

    /** 32-bit little-endian (sfixed32 / fixed32)。 */
    fun readFixed32(): Int {
        if (pos + 4 > end) throw IllegalArgumentException("Truncated fixed32")
        val v = (data[pos].toInt() and 0xFF) or
            ((data[pos + 1].toInt() and 0xFF) shl 8) or
            ((data[pos + 2].toInt() and 0xFF) shl 16) or
            ((data[pos + 3].toInt() and 0xFF) shl 24)
        pos += 4
        return v
    }

    /** 64-bit little-endian (sfixed64 / fixed64)。 */
    fun readFixed64(): Long {
        if (pos + 8 > end) throw IllegalArgumentException("Truncated fixed64")
        var v = 0L
        for (i in 0 until 8) {
            v = v or ((data[pos + i].toLong() and 0xFFL) shl (i * 8))
        }
        pos += 8
        return v
    }

    fun readBytes(): ByteArray {
        val len = readVarint64().toInt()
        if (len < 0 || pos + len > end) throw IllegalArgumentException("Invalid length-delimited size: $len")
        val out = data.copyOfRange(pos, pos + len)
        pos += len
        return out
    }

    fun readString(): String {
        val len = readVarint64().toInt()
        if (len < 0 || pos + len > end) throw IllegalArgumentException("Invalid string length: $len")
        val str = String(data, pos, len, Charsets.UTF_8)
        pos += len
        return str
    }

    /** 零拷贝切片视图，用于读取嵌套消息或 packed repeated。 */
    fun readSlice(): ProtoReader {
        val len = readVarint64().toInt()
        if (len < 0 || pos + len > end) throw IllegalArgumentException("Invalid slice length: $len")
        val sub = ProtoReader(data, pos, pos + len)
        pos += len
        return sub
    }

    fun readPackedFixed32(target: MutableList<Int>) {
        val slice = readSlice()
        while (slice.hasNext()) {
            target += slice.readFixed32()
        }
    }

    fun skip(wireType: Int) {
        when (wireType) {
            WIRE_VARINT -> readVarint64()
            WIRE_64BIT -> {
                if (pos + 8 > end) throw IllegalArgumentException("Truncated 64-bit field")
                pos += 8
            }
            WIRE_LENGTH -> {
                val len = readVarint64().toInt()
                if (len < 0 || pos + len > end) throw IllegalArgumentException("Invalid skip length: $len")
                pos += len
            }
            WIRE_32BIT -> {
                if (pos + 4 > end) throw IllegalArgumentException("Truncated 32-bit field")
                pos += 4
            }
            else -> throw IllegalArgumentException("Unsupported protobuf wire type: $wireType")
        }
    }

    companion object {
        const val WIRE_VARINT = 0
        const val WIRE_64BIT = 1
        const val WIRE_LENGTH = 2
        const val WIRE_32BIT = 5

        fun fieldNumber(tag: Long): Int = (tag ushr 3).toInt()
        fun wireType(tag: Long): Int = (tag and 0x7L).toInt()
    }
}

internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun writeVarintField(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, ProtoReader.WIRE_VARINT)
        writeRawVarint64(value)
    }

    fun writeBoolField(fieldNumber: Int, value: Boolean) {
        if (!value) return
        writeTag(fieldNumber, ProtoReader.WIRE_VARINT)
        out.write(1)
    }

    fun writeFixed32Field(fieldNumber: Int, value: Int) {
        writeTag(fieldNumber, ProtoReader.WIRE_32BIT)
        val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()
        out.write(buf)
    }

    fun writeFixed64Field(fieldNumber: Int, value: Long) {
        writeTag(fieldNumber, ProtoReader.WIRE_64BIT)
        val buf = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(value).array()
        out.write(buf)
    }

    fun writePackedFixed64Field(fieldNumber: Int, values: List<Long>) {
        if (values.isEmpty()) return
        val payload = ByteBuffer.allocate(values.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (v in values) payload.putLong(v)
        writeBytesField(fieldNumber, payload.array())
    }

    fun writeBytesField(fieldNumber: Int, bytes: ByteArray) {
        writeTag(fieldNumber, ProtoReader.WIRE_LENGTH)
        writeRawVarint64(bytes.size.toLong())
        out.write(bytes)
    }

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun writeTag(fieldNumber: Int, wireType: Int) {
        writeRawVarint64((fieldNumber.toLong() shl 3) or (wireType.toLong() and 0x7L))
    }

    private fun writeRawVarint64(value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }
}
