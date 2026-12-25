package com.hiynet.aspatoys.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/** 对比度，1–21（WCAG 2）。两个颜色都要不透明。 */
internal fun contrast(a: Color, b: Color): Float {
    val first = a.luminance() + 0.05f
    val second = b.luminance() + 0.05f
    return if (first > second) first / second else second / first
}

/** 在不透明的 [base] 上依次叠一到两层之后看到的颜色。 */
internal fun stack(base: Color, over: Color, top: Color = Color.Transparent): Color = top.compositeOver(over.compositeOver(base))

/** 颜色的色相（角度）、鲜艳程度（OKLCH 的 C）和明度阶（0 黑、100 白，等于 CIE L*）。 */
internal class Tint(val hue: Double, val chroma: Double, val tone: Double)

internal fun Color.tint(): Tint {
    val r = linear(red.toDouble())
    val g = linear(green.toDouble())
    val b = linear(blue.toDouble())
    val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
    val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
    val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
    val x = 1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s
    val y = 0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
    val hue = (atan2(y, x) * 180 / PI + 360) % 360
    return Tint(hue, hypot(x, y), toneOf(0.2126 * r + 0.7152 * g + 0.0722 * b))
}

/**
 * 指定色相、鲜艳程度和明度阶的颜色。
 *
 * 明度阶直接对应亮度，所以两个阶之间的对比度和色相无关：阶差 50 以上就有 4.5:1，配色只要挑阶就行。
 * 屏幕显示不了那么鲜艳时降低 [chroma]，不动色相和明度阶。
 */
internal fun toneColor(hue: Double, chroma: Double, tone: Double): Color {
    if (tone <= 0.0) return Color.Black
    if (tone >= 100.0) return Color.White
    val target = luminanceOf(tone)
    val angle = hue * PI / 180
    fun at(c: Double): DoubleArray {
        // 色相和鲜艳程度固定时，亮度随 OKLCH 的 L 单调增加，二分就能找到。
        var low = 0.0
        var high = 1.0
        repeat(18) {
            val middle = (low + high) / 2
            val rgb = oklab(middle, c * cos(angle), c * sin(angle))
            if (0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2] < target) low = middle else high = middle
        }
        return oklab((low + high) / 2, c * cos(angle), c * sin(angle))
    }
    fun DoubleArray.fits() = all { it in -0.0005..1.0005 }
    var best = at(chroma)
    if (!best.fits()) {
        var low = 0.0
        var high = chroma
        repeat(14) {
            val middle = (low + high) / 2
            if (at(middle).fits()) low = middle else high = middle
        }
        best = at(low)
    }
    return Color(encoded(best[0]), encoded(best[1]), encoded(best[2]))
}

private fun oklab(l: Double, a: Double, b: Double): DoubleArray {
    val x = (l + 0.3963377774 * a + 0.2158037573 * b).pow(3)
    val y = (l - 0.1055613458 * a - 0.0638541728 * b).pow(3)
    val z = (l - 0.0894841775 * a - 1.2914855480 * b).pow(3)
    return doubleArrayOf(
        4.0767416621 * x - 3.3077115913 * y + 0.2309699292 * z,
        -1.2684380046 * x + 2.6097574011 * y - 0.3413193965 * z,
        -0.0041960863 * x - 0.7034186147 * y + 1.7076147010 * z,
    )
}

private fun linear(value: Double) = if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)

private fun encoded(value: Double): Float {
    val v = value.coerceIn(0.0, 1.0)
    return (if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1 / 2.4) - 0.055).toFloat()
}

private fun toneOf(luminance: Double) =
    if (luminance <= 216.0 / 24389) luminance * 24389 / 27 else 116 * cbrt(luminance) - 16

private fun luminanceOf(tone: Double) =
    if (tone <= 8) tone * 27 / 24389 else ((tone + 16) / 116).pow(3)
