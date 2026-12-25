package com.hiynet.aspatoys.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import com.hiynet.aspatoys.data.settings.BackgroundTone

/**
 * 设了背景图时整个应用的半透明蒙版。没设背景图时 [LocalGlass] 是 null，一切照旧。
 *
 * 做法是换配色，不是逐个页面写透明度：[scheme] 和 [solid] 是同一套颜色，只是所有「底色」角色变成半透明，
 * 页面照常用 `surfaceContainerLow`、`rowHighlight`、`secondaryContainer`，自然就透了。
 * - 面板一层是面板色 × 不透明度；
 * - 面板里再分的层（`rowHighlight`、分段器轨道、骨架）是很淡的一层，叠上去仍然是透的；
 * - 标签、次要按钮保留自己的颜色，比面板略实一点；主按钮不透明。
 * 浮在内容上面的东西（弹窗、底部面板、菜单、提示条）用 [ToysFloating] 换回 [solid]，不和下面的内容糊在一起。
 *
 * 图和面板之间还有一层页面底色 [veil]。平时只有薄薄一层，图和文字颜色太接近时才加厚，保证字看得清。
 */
internal class Glass(val solid: ColorScheme, val scheme: ColorScheme, val veil: Color, val opacity: Float) {
    /** 底栏和侧栏：下面有内容滚过去，至少盖住 [NavigationOpacity]。 */
    fun navigation(base: Color): Color = base.copy(alpha = maxOf(opacity, NavigationOpacity))

    /** 盖在页面上面的整块面板，铺在毛玻璃上（[toysBackdrop]）。透明度调得很高时也留一定厚度，才看得出是上面一层。 */
    val sheet: Color get() = solid.surfaceContainerLow.copy(alpha = maxOf(opacity, SheetOpacity))
}

internal val LocalGlass = staticCompositionLocalOf<Glass?> { null }

private const val NavigationOpacity = 0.78f
private const val SheetOpacity = 0.72f

/** 页面底色蒙层相对面板的厚度，和 Win 版一致。 */
private const val VeilShare = 0.55f

/** 正文在面板上的最低对比度是 4.5，留一点余量给取整和按格取平均的误差。 */
private const val TextContrast = 4.7f

/** 图标、主题色文字在面板上的最低对比度。 */
private const val AccentContrast = 3.1f

/** 直接写在背景上的说明文字；它们另外还有一圈光晕（[onPage]）。 */
private const val PageContrast = 3.1f

/** [solid] 是没有背景图时的配色，[transparency] 0–60，[tone] 是背景图露出部分的明暗。 */
internal fun glassOf(solid: ColorScheme, transparency: Int, tone: BackgroundTone): Glass {
    val dark = solid.isDark
    val opacity = 1f - transparency / 100f
    val base = solid.background
    val panel = solid.surfaceContainerLow
    // 图上的文字比平时更靠近纯黑、纯白，蒙版就不用盖那么厚。
    val ink = lerp(solid.onSurface, if (dark) Color.White else Color.Black, 0.4f)
    val soft = lerp(solid.onSurfaceVariant, ink, 0.55f)

    fun opaque(rgb: Int) = Color(rgb or (0xFF shl 24))
    val hardest = opaque(if (dark) tone.lightest else tone.darkest)
    val hard = opaque(if (dark) tone.light else tone.dark)
    fun readable(veil: Float): Boolean {
        val page = base.copy(alpha = veil)
        return contrast(soft, stack(hardest, page, panel.copy(alpha = opacity))) >= TextContrast &&
            contrast(soft, stack(hard, page)) >= PageContrast
    }
    var veil = opacity * VeilShare
    if (!readable(veil)) {
        var low = veil
        var high = 1f
        repeat(10) { val middle = (low + high) / 2; if (readable(middle)) high = middle else low = middle }
        veil = high
    }
    val behind = stack(hardest, base.copy(alpha = veil), panel.copy(alpha = opacity))

    fun glass(color: Color) = color.copy(alpha = opacity)
    fun tag(color: Color) = color.copy(alpha = 0.35f + 0.65f * opacity)
    fun layer(share: Float, alpha: Float) = lerp(panel, ink, share).copy(alpha = alpha)
    val low = if (dark) layer(0.30f, 0.32f) else layer(0.13f, 0.40f)
    val high = if (dark) layer(0.42f, 0.34f) else layer(0.20f, 0.44f)
    val scheme = solid.copy(
        primary = readableAccent(solid.primary, behind, dark),
        tertiary = readableAccent(solid.tertiary, behind, dark),
        error = readableAccent(solid.error, behind, dark),
        onBackground = ink,
        onSurface = ink,
        onSurfaceVariant = soft,
        surface = glass(solid.surface),
        surfaceContainerLowest = if (dark) glass(solid.surfaceContainerLowest) else solid.surfaceContainerLowest.copy(alpha = 0.72f),
        surfaceContainerLow = glass(panel),
        surfaceContainer = if (dark) glass(solid.surfaceContainer) else low,
        surfaceContainerHigh = low,
        surfaceContainerHighest = high,
        surfaceVariant = high,
        primaryContainer = tag(solid.primaryContainer),
        secondaryContainer = tag(solid.secondaryContainer),
        tertiaryContainer = tag(solid.tertiaryContainer),
        errorContainer = tag(solid.errorContainer),
        outline = soft.copy(alpha = 0.7f),
        // 描边各处自己再调淡，这里给不透明的。
        outlineVariant = lerp(panel, ink, 0.32f),
    )
    return Glass(solid, scheme, base.copy(alpha = veil), opacity)
}

/** 主题色在 [behind] 上看不清时，只改明度阶，色相不变。 */
private fun readableAccent(color: Color, behind: Color, dark: Boolean): Color {
    if (contrast(color, behind) >= AccentContrast) return color
    val tint = color.tint()
    var tone = tint.tone
    while (if (dark) tone < 95 else tone > 10) {
        tone += if (dark) 1.5 else -1.5
        val next = toneColor(tint.hue, tint.chroma, tone)
        if (contrast(next, behind) >= AccentContrast) return next
    }
    return toneColor(tint.hue, tint.chroma, tone)
}

/** 放在页面上、不在面板里的控件底色：等于先铺一层面板再放它，颜色和在面板里一致。没有背景图时就是它自己。 */
internal fun ColorScheme.onPage(color: Color): Color = color.compositeOver(surfaceContainerLow)

/** 直接写在背景图上的文字加一圈页面底色的光晕；没有背景图、或者在弹窗里时不变。 */
@Composable
internal fun TextStyle.onPage(): TextStyle {
    val glass = LocalGlass.current ?: return this
    return copy(shadow = Shadow(glass.solid.background.copy(alpha = 0.9f), blurRadius = PageHalo))
}

private const val PageHalo = 14f

/** 浮在内容上面的东西（弹窗、底部面板、菜单、提示条）用不透明的配色。 */
@Composable
internal fun ToysFloating(content: @Composable () -> Unit) {
    val glass = LocalGlass.current
    val scheme = glass?.solid ?: MaterialTheme.colorScheme
    val text = if (glass != null) scheme.onSurface else LocalContentColor.current
    MaterialTheme(colorScheme = scheme, shapes = MaterialTheme.shapes, typography = MaterialTheme.typography) {
        CompositionLocalProvider(LocalGlass provides null, LocalContentColor provides text, content = content)
    }
}
