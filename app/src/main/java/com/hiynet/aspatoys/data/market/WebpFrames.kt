package com.hiynet.aspatoys.data.market

import java.io.ByteArrayOutputStream

/**
 * 从动图 WebP 里取一帧，包成能单独解码的静态 WebP。
 *
 * 系统只能解出动图的第一帧，而有些贴纸的角色是后来才入画的，第一帧几乎是空的，静止显示时看不出是什么。
 */
internal object WebpFrames {
    /** 最靠近中间、铺满画布且不依赖前一帧的那一帧；不是动图或者没有这样的帧时返回 null。 */
    fun middle(bytes: ByteArray): ByteArray? {
        if (!MarketClient.isWebp(bytes)) return null
        val frames = mutableListOf<IntRange>()
        var canvas = 0 to 0
        chunks(bytes, 12, bytes.size) { tag, start, end ->
            if (tag == "VP8X" && end - start >= 10) canvas = u24(bytes, start + 4) to u24(bytes, start + 7)
            if (tag == "ANMF" && end - start > FrameHeader) frames += start until end
        }
        val usable = frames.indices.filter { index ->
            val at = frames[index].first
            val fullSize = u24(bytes, at) == 0 && u24(bytes, at + 3) == 0 && (u24(bytes, at + 6) to u24(bytes, at + 9)) == canvas
            // 第 2 位为 1：直接覆盖，不和前一帧混合。
            fullSize && (bytes[at + 15].toInt() and 0x02) != 0
        }
        val index = usable.minByOrNull { kotlin.math.abs(it - frames.size / 2) } ?: return null
        return still(bytes, frames[index], canvas)
    }

    private fun still(bytes: ByteArray, frame: IntRange, canvas: Pair<Int, Int>): ByteArray? {
        val body = ByteArrayOutputStream()
        // 扩展头：声明带透明通道，尺寸和画布一致。
        body.write("VP8X".toByteArray())
        body.write(byteArrayOf(10, 0, 0, 0, 0x10, 0, 0, 0))
        for (size in listOf(canvas.first, canvas.second)) repeat(3) { body.write(size shr (8 * it)) }
        var image = false
        chunks(bytes, frame.first + FrameHeader, frame.last + 1) { tag, start, end ->
            if (tag == "ALPH" || tag == "VP8 " || tag == "VP8L") {
                body.write(bytes, start - 8, end - start + 8)
                if ((end - start) % 2 == 1) body.write(0)
                if (tag != "ALPH") image = true
            }
        }
        if (!image) return null
        val size = body.size() + 4
        return "RIFF".toByteArray() + ByteArray(4) { (size shr (8 * it)).toByte() } + "WEBP".toByteArray() + body.toByteArray()
    }

    private inline fun chunks(bytes: ByteArray, from: Int, until: Int, visit: (tag: String, start: Int, end: Int) -> Unit) {
        var at = from
        while (at + 8 <= until) {
            val size = u24(bytes, at + 4) or ((bytes[at + 7].toInt() and 0xFF) shl 24)
            if (size < 0 || size > until - at - 8) return
            visit(String(bytes, at, 4, Charsets.ISO_8859_1), at + 8, at + 8 + size)
            at += 8 + size + (size and 1)
        }
    }

    private fun u24(bytes: ByteArray, at: Int): Int =
        (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8) or ((bytes[at + 2].toInt() and 0xFF) shl 16)

    private const val FrameHeader = 16
}
