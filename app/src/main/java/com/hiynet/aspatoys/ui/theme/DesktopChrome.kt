package com.hiynet.aspatoys.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import kotlin.math.ceil

/** Desktop motion.css timing. Compose animations still honor the system animator scale. */
object ToysMotion {
    const val Fast = 120
    const val Enter = 220
    const val Exit = 140
    val Easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)
}

/**
 * 整个应用最底下的一层：页面底色，设了背景图就画图，再盖一层薄薄的页面底色（见 [Glass.veil]）。
 *
 * 虚化在 [Appearance] 里提前算好，这里只是画一张静态的图，滚动和切页都不会重新计算，
 * Android 9–11 上也一样有效。
 */
@Composable
fun ToysBackdrop(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val appearance = remember(context) { Appearance.get(context) }
    Box(modifier.fillMaxSize().onSizeChanged { appearance.resize(it.width, it.height, density) }.toysBackdrop())
}

/**
 * 画和 [ToysBackdrop] 一样的底，并且对齐到窗口里的同一个位置，看上去就像直接透到最下面。
 *
 * 浮在页面上、又不该露出下面内容的整块东西（市场详情、底栏后面的渐隐）用它，
 * 上面再铺 [tint]（面板色）就和页面里的面板一样。没有背景图时只画 [tint]，不透明。
 *
 * 盖在页面上面的面板把 [frosted] 设成 1：底图换成毛玻璃，和后面那张清楚的图分得开。中间的值是两张叠着过渡。
 */
@Composable
internal fun Modifier.toysBackdrop(tint: Color = Color.Transparent, frosted: () -> Float = { 0f }): Modifier {
    val context = LocalContext.current
    val appearance = remember(context) { Appearance.get(context) }
    val base = MaterialTheme.colorScheme.background
    val veil = LocalGlass.current?.veil
    val place = remember { BackdropPlace() }
    return this
        .onGloballyPositioned { place.update(it) }
        .drawBehind {
            drawRect(base)
            val picture = appearance.shown
            if (veil != null) {
                val window = place.window
                if (picture != null && window != IntSize.Zero) {
                    val frost = frosted().coerceIn(0f, 1f)
                    translate(-place.offset.x, -place.offset.y) {
                        if (frost < 1f) drawCovering(picture.bitmap, window)
                        if (frost > 0f) drawCovering(picture.frosted, window, frost)
                    }
                }
                drawRect(veil)
            }
            if (tint.alpha > 0f) drawRect(tint)
        }
}

/**
 * 弹层后面的遮罩，[strength] 是 0–1。页面在安全区里面，这里往外画满整个窗口，状态栏、刘海和侧栏一起变暗。
 *
 * 淡入淡出改 [strength]，不要套 `fadeIn`：半透明的层会把画到自己外面的部分裁掉。
 */
@Composable
internal fun Modifier.windowScrim(strength: () -> Float): Modifier {
    val color = MaterialTheme.colorScheme.scrim
    val place = remember { BackdropPlace() }
    return this
        .onGloballyPositioned { place.update(it) }
        .drawBehind { drawRect(color, -place.offset, place.window.toSize(), alpha = ScrimOpacity * strength()) }
}

private const val ScrimOpacity = 0.32f

/** 这一块在窗口里的位置。只在绘制时读，位置变了只重画，不重组。 */
private class BackdropPlace {
    var offset by mutableStateOf(Offset.Zero)
        private set
    var window by mutableStateOf(IntSize.Zero)
        private set

    fun update(coordinates: LayoutCoordinates) {
        offset = coordinates.positionInRoot()
        window = coordinates.findRootCoordinates().size
    }
}

/** 居中铺满 [area]，不变形、不露边。图已经按屏幕比例裁好，正常情况下就是一比一放上去。 */
private fun DrawScope.drawCovering(image: ImageBitmap, area: IntSize, alpha: Float = 1f) {
    val scale = maxOf(area.width.toFloat() / image.width, area.height.toFloat() / image.height)
    val width = ceil(image.width * scale).toInt()
    val height = ceil(image.height * scale).toInt()
    drawImage(
        image,
        dstOffset = IntOffset((area.width - width) / 2, (area.height - height) / 2),
        dstSize = IntSize(width, height),
        alpha = alpha,
        filterQuality = FilterQuality.Low,
    )
}

/** Cosmetic only: leaves click handling, hit targets and accessibility semantics with the caller. */
@Composable
fun Modifier.toysPressFeedback(interactionSource: MutableInteractionSource): Modifier {
    if (rememberReducedMotion()) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(ToysMotion.Fast, easing = ToysMotion.Easing),
        label = "toys-press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** 分组面板：没有描边，靠 [layered] 换过的底色和页面分开。单独成块的列表项传 [ToysShape.Medium]。 */
@Composable
fun Modifier.toysPanel(shape: Shape = ToysShape.Large): Modifier = this
    .clip(shape)
    .background(MaterialTheme.colorScheme.surfaceContainerLow)

/** 面板里再分一层时用的浅灰底；面板里不要再套一个 [toysPanel]，两层同色会糊在一起。 */
@Composable
fun Modifier.toysInset(shape: Shape = ToysShape.Medium): Modifier = this
    .clip(shape)
    .background(MaterialTheme.colorScheme.rowHighlight)

/** 选中项的主题色描边。没选中时什么都不画，和 [toysPanel] 的形状保持一致。 */
@Composable
fun Modifier.toysSelected(selected: Boolean, shape: Shape = ToysShape.Large): Modifier =
    if (selected) border(2.dp, MaterialTheme.colorScheme.primary, shape) else this
