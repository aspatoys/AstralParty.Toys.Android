package com.hiynet.aspatoys.data.settings

import kotlin.math.pow

/**
 * 背景图露出的那一块有多亮、多暗，都是 RGB 颜色。蒙版要盖多厚由它决定：图越接近文字的颜色，盖得越厚。
 *
 * 按大约一个字大小的方格取平均再比较，零星的亮点不算。
 * [lightest] 和 [darkest] 是最极端的一格，[light] 和 [dark] 是比 85% 的格子更亮、更暗的那一格。
 */
data class BackgroundTone(val lightest: Int, val light: Int, val dark: Int, val darkest: Int) {

    fun encode(): String = listOf(lightest, light, dark, darkest).joinToString(",") { "%06X".format(it and 0xFFFFFF) }

    companion object {
        /** 还没量过时按最坏的情况算。 */
        val Unknown = BackgroundTone(0xFFFFFF, 0xFFFFFF, 0, 0)

        fun decode(value: String): BackgroundTone? {
            val parts = value.split(',').map { it.toIntOrNull(16) ?: return null }
            return if (parts.size == 4) BackgroundTone(parts[0], parts[1], parts[2], parts[3]) else null
        }

        fun of(cells: IntArray): BackgroundTone {
            if (cells.isEmpty()) return Unknown
            // 透明的地方会露出页面底色，那总是看得清的：量最亮时当成黑，量最暗时当成白。
            val onBlack = cells.map { flatten(it, 0) }.sortedBy(::luminance)
            val onWhite = cells.map { flatten(it, 255) }.sortedBy(::luminance)
            fun List<Int>.at(share: Float) = this[((size - 1) * share).toInt()]
            return BackgroundTone(onBlack.last(), onBlack.at(0.85f), onWhite.at(0.15f), onWhite.first())
        }

        private fun flatten(argb: Int, under: Int): Int {
            val alpha = argb ushr 24
            fun channel(shift: Int) = ((argb shr shift and 0xFF) * alpha + under * (255 - alpha) + 127) / 255
            return channel(16) shl 16 or (channel(8) shl 8) or channel(0)
        }

        private fun luminance(rgb: Int): Double {
            fun linear(shift: Int) = ((rgb shr shift and 0xFF) / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
            return 0.2126 * linear(16) + 0.7152 * linear(8) + 0.0722 * linear(0)
        }
    }
}
