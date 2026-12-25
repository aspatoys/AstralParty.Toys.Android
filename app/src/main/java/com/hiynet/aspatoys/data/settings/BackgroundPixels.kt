package com.hiynet.aspatoys.data.settings

import android.graphics.Bitmap
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt

/** 背景图的像素处理：缩小、模糊、量明暗。全部在后台线程调用。 */
internal object BackgroundPixels {
    /** 缩小后的图上，模糊最多铺这么多像素；再大就把图缩小一半，看起来一样，算得更快。 */
    private const val MaxSigma = 4f

    /** 模糊图的长边上限。模糊之后没有细节，不需要全尺寸。 */
    private const val MaxBlurredSide = 1280

    /** 模糊 [sigma]（按 [source] 自己的像素算）。不改 [source]；返回的图通常小得多，画的时候放大。 */
    fun blur(source: Bitmap, sigma: Float): Bitmap {
        if (sigma <= 0f) return source
        var divisor = 1
        while (sigma / divisor > MaxSigma || maxOf(source.width, source.height) / divisor > MaxBlurredSide) divisor *= 2
        val small = shrink(source, (source.width / divisor).coerceAtLeast(1), (source.height / divisor).coerceAtLeast(1))
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        blur(pixels, small.width, small.height, sigma / divisor)
        val result = Bitmap.createBitmap(small.width, small.height, Bitmap.Config.ARGB_8888)
        result.setHasAlpha(source.hasAlpha())
        result.setPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        if (small !== source) small.recycle()
        return result
    }

    /** 原地高斯模糊：先横后竖，边缘用最外圈的像素补。 */
    fun blur(pixels: IntArray, width: Int, height: Int, sigma: Float) {
        val radius = ceil(sigma * 3f).toInt()
        if (radius < 1) return
        val weights = FloatArray(radius * 2 + 1) { val d = it - radius; exp(-d * d / (2f * sigma * sigma)) }
        val total = weights.sum()
        for (i in weights.indices) weights[i] /= total
        val line = IntArray(maxOf(width, height))
        for (y in 0 until height) blurLine(pixels, y * width, 1, width, weights, radius, line)
        for (x in 0 until width) blurLine(pixels, x, width, height, weights, radius, line)
    }

    private fun blurLine(pixels: IntArray, start: Int, step: Int, count: Int, weights: FloatArray, radius: Int, line: IntArray) {
        for (i in 0 until count) line[i] = pixels[start + i * step]
        for (i in 0 until count) {
            var a = 0f
            var r = 0f
            var g = 0f
            var b = 0f
            for (k in weights.indices) {
                val at = i + k - radius
                val pixel = line[if (at < 0) 0 else if (at >= count) count - 1 else at]
                // 透明像素的颜色没有意义，按不透明度折算，免得边上渗出黑边。
                val alpha = weights[k] * (pixel ushr 24)
                a += alpha
                r += alpha * (pixel shr 16 and 0xFF)
                g += alpha * (pixel shr 8 and 0xFF)
                b += alpha * (pixel and 0xFF)
            }
            pixels[start + i * step] = if (a < 0.5f) 0
            else (a + 0.5f).toInt().coerceAtMost(255) shl 24 or ((r / a + 0.5f).toInt() shl 16) or ((g / a + 0.5f).toInt() shl 8) or (b / a + 0.5f).toInt()
        }
    }

    /** 一次最多缩一半，缩得多时不会漏掉细节。尺寸没变时返回 [source] 本身。 */
    fun shrink(source: Bitmap, width: Int, height: Int): Bitmap {
        var current = source
        while (current.width > width * 2 && current.height > height * 2) {
            val next = Bitmap.createScaledBitmap(current, (current.width + 1) / 2, (current.height + 1) / 2, true)
            if (current !== source) current.recycle()
            current = next
        }
        if (current.width == width && current.height == height) return current
        val last = Bitmap.createScaledBitmap(current, width, height, true)
        if (current !== source && last !== current) current.recycle()
        return last
    }

    /** 把图分成 [columns] 列左右的方格，量出最亮、最暗的颜色。 */
    fun tone(source: Bitmap, columns: Int): BackgroundTone {
        val width = columns.coerceIn(1, source.width)
        val height = (source.height * width.toFloat() / source.width).roundToInt().coerceIn(1, source.height)
        val cells = shrink(source, width, height)
        val pixels = IntArray(width * height)
        cells.getPixels(pixels, 0, width, 0, 0, width, height)
        if (cells !== source) cells.recycle()
        return BackgroundTone.of(pixels)
    }

    /** 取色用的一小份像素。 */
    fun sample(source: Bitmap): IntArray {
        val scale = minOf(1f, 96f / maxOf(source.width, source.height))
        val small = shrink(source, (source.width * scale).roundToInt().coerceAtLeast(1), (source.height * scale).roundToInt().coerceAtLeast(1))
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        if (small !== source) small.recycle()
        return pixels
    }
}
