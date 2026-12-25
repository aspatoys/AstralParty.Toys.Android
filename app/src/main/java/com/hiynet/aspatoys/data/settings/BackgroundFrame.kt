package com.hiynet.aspatoys.data.settings

import java.util.Locale

/** 原图里的一块矩形，单位是原图像素。 */
data class CropRect(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * 背景图露出哪一块。只记取景，不改原图，随时能重新调整。
 *
 * [centerX]、[centerY] 是取景中心在原图里的位置（0–1），[zoom] 是在「刚好铺满屏幕」的基础上再放大多少倍。
 * 这样同一份取景换个屏幕比例（转屏、分屏）也成立：还是以这个中心铺满，不变形、不露边。
 */
data class BackgroundFrame(val centerX: Float = 0.5f, val centerY: Float = 0.5f, val zoom: Float = 1f) {

    /** 屏幕宽高比是 [aspect] 时露出的那一块。中心太靠边时往回收，保证不超出原图。 */
    fun crop(imageWidth: Int, imageHeight: Int, aspect: Float): CropRect {
        val fullWidth = minOf(imageWidth.toFloat(), imageHeight * aspect)
        val scale = zoom.coerceIn(MinZoom, MaxZoom)
        val width = fullWidth / scale
        val height = (fullWidth / aspect) / scale
        return CropRect(
            left = (centerX * imageWidth - width / 2).coerceIn(0f, (imageWidth - width).coerceAtLeast(0f)),
            top = (centerY * imageHeight - height / 2).coerceIn(0f, (imageHeight - height).coerceAtLeast(0f)),
            width = width,
            height = height,
        )
    }

    /** 把中心收到 [crop] 真正用的位置，拖到边上再往回拖时不会有一段没反应。 */
    fun settled(imageWidth: Int, imageHeight: Int, aspect: Float): BackgroundFrame {
        val rect = crop(imageWidth, imageHeight, aspect)
        return BackgroundFrame(
            (rect.left + rect.width / 2) / imageWidth,
            (rect.top + rect.height / 2) / imageHeight,
            zoom.coerceIn(MinZoom, MaxZoom),
        )
    }

    fun encode(): String = String.format(Locale.ROOT, "%.5f,%.5f,%.4f", centerX, centerY, zoom)

    companion object {
        const val MinZoom = 1f
        const val MaxZoom = 5f

        /** 没存过、读不懂都按居中铺满。 */
        fun decode(value: String?): BackgroundFrame {
            val parts = value.orEmpty().split(',').map { it.toFloatOrNull()?.takeIf(Float::isFinite) ?: return BackgroundFrame() }
            if (parts.size != 3) return BackgroundFrame()
            return BackgroundFrame(parts[0].coerceIn(0f, 1f), parts[1].coerceIn(0f, 1f), parts[2].coerceIn(MinZoom, MaxZoom))
        }
    }
}
