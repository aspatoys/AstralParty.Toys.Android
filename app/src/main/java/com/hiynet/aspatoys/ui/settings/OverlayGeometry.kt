package com.hiynet.aspatoys.ui.settings

import com.hiynet.aspatoys.data.settings.OverlayGroup
import com.hiynet.aspatoys.data.settings.OverlayOptions
import kotlin.math.max
import kotlin.math.min

/**
 * 游戏里悬浮窗各部分的尺寸，单位是游戏界面的逻辑像素。
 *
 * 公式照搬 `mods/CesiumOverlayMod/ModEntry.cs` 的 `Build()` 和 `ApplyLayout()`，那边改了这里要跟着改。
 * 游戏界面按 1920×1080 设计、宽高里取较小的缩放比，所以手机横屏时逻辑高度就是 1080。
 */
internal class OverlayGeometry private constructor(
    val screenWidth: Float,
    val screenHeight: Float,
    /** 设计尺寸到逻辑像素的倍数。 */
    val unit: Float,
    /** 收起时方块的边长。 */
    val blob: Float,
    /** 收起时方块中心的高度。 */
    val restY: Float,
    val railWidth: Float,
    val railHeight: Float,
    val panelWidth: Float,
    val panelHeight: Float,
    val onRight: Boolean,
) {
    val blobRadius = blob * .30f
    val railRadius = 28 * unit
    val panelGap = 10 * unit

    /** 展开后长条和面板都在屏幕里竖直居中，所以面板比长条高或矮时，两头错开得一样多。 */
    val railTop: Float = top(screenHeight / 2, railHeight)
    val panelTop: Float = top(screenHeight / 2, panelHeight)

    /** 高 [height] 的一块以 [center] 为中心时的上边，上下至少留出边距。 */
    fun top(center: Float, height: Float): Float {
        val margin = Margin * unit
        return (center - height / 2).coerceIn(margin, max(margin, screenHeight - height - margin))
    }

    val railUnit = fitRailUnit(unit, railHeight)

    /** 第一个图标的上边，相对长条顶端。 */
    fun navTop(count: Int): Float = max((Pad + Logo + LogoGap) * railUnit, (railHeight - (count * Nav + (count - 1) * NavGap) * railUnit) / 2)

    companion object {
        const val Pad = 16f
        const val Logo = 56f
        const val LogoGap = 18f
        const val Nav = 56f
        const val NavGap = 8f
        private const val Margin = 12f
        internal const val Pages = 7

        private const val RailUnits = 2 * Pad + Logo + LogoGap + Pages * Nav + (Pages - 1) * NavGap
        internal fun fitRailUnit(unit: Float, height: Float) = min(unit, height / RailUnits)

        /** [displayWidth]、[displayHeight] 是手机屏幕的像素尺寸，横竖都行。 */
        fun of(displayWidth: Int, displayHeight: Int, options: OverlayOptions): OverlayGeometry {
            val long = max(displayWidth, displayHeight).coerceAtLeast(1).toFloat()
            val short = min(displayWidth, displayHeight).coerceAtLeast(1).toFloat()
            val factor = min(long / 1920f, short / 1080f)
            val width = long / factor
            val height = short / factor
            val unit = (min(width, height) / 600f).coerceIn(.4f, 1.5f)
            val blob = (min(width, height) * .09f).coerceIn(56 * unit, 88 * unit)
            val rail = max(blob, 96 * unit)
            // 平板上的长条更高一些。
            val extra = if (min(width, height) > 1200f) 72 * unit else 0f
            val railHeight = min(RailUnits * unit + extra, height - 2 * Margin * unit)
            val panel = min(400 * unit, width - rail - 36 * unit)
            val half = blob / 2
            val center = if (options.center >= 0f) options.center.coerceAtMost(1f) * height else height * .18f
            return OverlayGeometry(
                screenWidth = width,
                screenHeight = height,
                unit = unit,
                blob = blob,
                restY = center.coerceIn(Margin * unit + half, height - Margin * unit - half),
                railWidth = rail,
                railHeight = railHeight,
                panelWidth = min(panel * options.width.coerceIn(.65f, 1.6f), max(160 * unit, width - rail - (10 + Margin) * unit)),
                panelHeight = min(railHeight * options.height.coerceIn(.65f, 1.6f), height - 2 * Margin * unit),
                onRight = OverlayOptions.normalizeEdge(options.edge) == "right",
            )
        }
    }
}

/** 「模组配置」页里的一行：分组标题，或者一个模组。 */
internal data class OverlayPreviewRow(val text: String, val heading: Boolean)

/**
 * 「模组配置」页会显示的内容：先按分组，没分组的归到「其他」，空的分组不显示。
 *
 * @param mods 已装的模组，ID 和名称。还没读到时为空，这时按分组里写的 ID 显示。
 */
internal fun overlayPreviewRows(groups: List<OverlayGroup>, mods: List<Pair<String, String>>): List<OverlayPreviewRow> {
    val names = mods.filter { it.first != "CesiumOverlayMod" }.associate { it.first.lowercase() to it.second }
    val shown = mutableSetOf<String>()
    return buildList {
        for (group in groups) {
            val members = group.mods.filter { (names.isEmpty() || it.lowercase() in names) && shown.add(it.lowercase()) }
            if (members.isEmpty()) continue
            add(OverlayPreviewRow(group.name.ifBlank { "分组" }, heading = true))
            members.forEach { add(OverlayPreviewRow(names[it.lowercase()] ?: SampleNames[it] ?: it, heading = false)) }
        }
        val rest = names.filterKeys { it !in shown }.values
        if (rest.isNotEmpty()) {
            if (isNotEmpty()) add(OverlayPreviewRow("其他", heading = true))
            rest.forEach { add(OverlayPreviewRow(it, heading = false)) }
        }
    }
}

/** 默认分组里那几个官方模组的名称，还没连上游戏目录时用。 */
private val SampleNames = mapOf(
    "HideHudMod" to "隐藏 HUD",
    "AutoThanksMod" to "自动感谢",
    "ShopRelicPeekMod" to "商店和筹码看板",
    "PveWaveForecastMod" to "PVE 波次预告",
)
