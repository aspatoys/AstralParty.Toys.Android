package com.hiynet.aspatoys.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * 从一个种子色生成整套配色，分层和对比度照 Material 3 的明度阶。
 *
 * 种子的色相管全部颜色：主色保留它的鲜艳程度，次要色和底色只带一点，第三色错开 60°。
 * 种子的明度在看得清的范围里也保留，所以选深蓝和选浅蓝得到的主色不一样。
 * [primary] 用来钉死主色（Win 版的粉在深色、浅色下各有一个固定值）。
 */
internal fun seedScheme(seed: Color, dark: Boolean, primary: Color? = null): ColorScheme {
    val tint = seed.tint()
    val hue = tint.hue
    val vivid = tint.chroma
    fun accent(tone: Int) = toneColor(hue, vivid, tone.toDouble())
    // 主色的容器（次要按钮、选中的标签）面积大，收一点鲜艳度，免得青、绿变成荧光色。
    fun container(tone: Int) = toneColor(hue, minOf(vivid, if (dark) 0.11 else 0.07), tone.toDouble())
    fun second(tone: Int) = toneColor(hue, vivid * 0.36, tone.toDouble())
    fun third(tone: Int) = toneColor(hue + 60, vivid * 0.6, tone.toDouble())
    fun base(tone: Int) = toneColor(hue, (vivid * 0.09).coerceAtMost(0.014), tone.toDouble())
    fun soft(tone: Int) = toneColor(hue, (vivid * 0.16).coerceAtMost(0.026), tone.toDouble())
    fun error(tone: Int) = toneColor(ErrorHue, ErrorChroma, tone.toDouble())
    val main = primary ?: toneColor(hue, vivid, if (dark) tint.tone.coerceIn(68.0, 84.0) else tint.tone.coerceIn(34.0, 45.0))
    // 主色上的字：浅色下是白，深色下是同色相的近黑，两头都够 4.5:1。
    val onMain = if (dark) accent(8) else Color.White
    return if (dark) darkColorScheme(
        primary = main, onPrimary = onMain, primaryContainer = container(30), onPrimaryContainer = accent(91), inversePrimary = accent(40),
        secondary = second(80), onSecondary = second(20), secondaryContainer = second(30), onSecondaryContainer = second(91),
        tertiary = third(80), onTertiary = third(20), tertiaryContainer = third(30), onTertiaryContainer = third(91),
        background = base(6), onBackground = base(92), surface = base(6), onSurface = base(92),
        surfaceVariant = soft(30), onSurfaceVariant = soft(80), surfaceTint = main,
        inverseSurface = base(92), inverseOnSurface = base(20),
        error = error(80), onError = error(20), errorContainer = error(30), onErrorContainer = error(91),
        outline = soft(60), outlineVariant = soft(30), scrim = Color.Black,
        surfaceBright = base(24), surfaceDim = base(6), surfaceContainerLowest = base(4), surfaceContainerLow = base(10),
        surfaceContainer = base(12), surfaceContainerHigh = base(17), surfaceContainerHighest = base(22),
    ) else lightColorScheme(
        primary = main, onPrimary = onMain, primaryContainer = container(90), onPrimaryContainer = accent(18), inversePrimary = accent(80),
        secondary = second(40), onSecondary = Color.White, secondaryContainer = second(90), onSecondaryContainer = second(18),
        tertiary = third(40), onTertiary = Color.White, tertiaryContainer = third(90), onTertiaryContainer = third(18),
        background = base(98), onBackground = base(10), surface = base(98), onSurface = base(10),
        surfaceVariant = soft(90), onSurfaceVariant = soft(30), surfaceTint = main,
        inverseSurface = base(20), inverseOnSurface = base(95),
        error = error(40), onError = Color.White, errorContainer = error(90), onErrorContainer = error(18),
        outline = soft(50), outlineVariant = soft(80), scrim = Color.Black,
        surfaceBright = base(98), surfaceDim = base(87), surfaceContainerLowest = Color.White, surfaceContainerLow = base(96),
        surfaceContainer = base(94), surfaceContainerHigh = base(92), surfaceContainerHighest = base(90),
    )
}

private const val ErrorHue = 27.0
private const val ErrorChroma = 0.19

/** 图里最显眼的颜色：按色相分组，越鲜艳占的分量越重，太黑太白的不算。整张图都是灰的就取平均色。 */
internal fun imageSeed(pixels: IntArray): Color {
    val weight = DoubleArray(HueBins)
    val sums = Array(HueBins) { DoubleArray(3) }
    val all = DoubleArray(4)
    for (pixel in pixels) {
        val alpha = (pixel ushr 24) / 255.0
        if (alpha < 0.5) continue
        val color = Color(pixel or (0xFF shl 24))
        all[0] += color.red.toDouble(); all[1] += color.green.toDouble(); all[2] += color.blue.toDouble(); all[3] += 1.0
        val tint = color.tint()
        if (tint.chroma < 0.04 || tint.tone !in 15.0..96.0) continue
        val bin = (tint.hue / 360 * HueBins).toInt() % HueBins
        val share = tint.chroma * tint.chroma
        weight[bin] += share
        sums[bin][0] += color.red * share
        sums[bin][1] += color.green * share
        sums[bin][2] += color.blue * share
    }
    if (all[3] == 0.0) return Color.Gray
    // 相邻两格一起算，颜色落在分界上时不会被拆成两半。
    fun around(bin: Int) = listOf(bin + HueBins - 1, bin, bin + 1).map { it % HueBins }
    val best = (0 until HueBins).maxBy { bin -> around(bin).sumOf { weight[it] } }
    val total = around(best).sumOf { weight[it] }
    // 彩色的部分太少，说明图基本是黑白的。
    if (total < all[3] * 0.0004) return Color((all[0] / all[3]).toFloat(), (all[1] / all[3]).toFloat(), (all[2] / all[3]).toFloat())
    fun channel(index: Int) = (around(best).sumOf { sums[it][index] } / total).toFloat()
    return Color(channel(0), channel(1), channel(2))
}

private const val HueBins = 24
