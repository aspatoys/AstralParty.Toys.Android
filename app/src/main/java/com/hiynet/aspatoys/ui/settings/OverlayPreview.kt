package com.hiynet.aspatoys.ui.settings

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.OverlayOptions
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.theme.OverlayPalette
import com.hiynet.aspatoys.ui.theme.isDark
import com.hiynet.aspatoys.ui.theme.rememberSavedThemeColor
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 悬浮窗在游戏里的样子，按真实比例画：收起是贴边的方块，展开是图标长条加详情面板。
 *
 * 图标、头像和颜色都用游戏里的那一份，展开和收起的动画也照 `ModEntry.cs`。
 * 大小和文字只影响面板，变淡只影响收起的方块。点画面切换。
 *
 * @param mods 已装的模组，ID 和名称。
 */
@Composable
internal fun OverlayPreview(
    options: OverlayOptions,
    mods: List<Pair<String, String>>,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.isDark
    val reduced = rememberReducedMotion()
    val display = context.resources.displayMetrics
    val geometry = remember(display.widthPixels, display.heightPixels, options) { OverlayGeometry.of(display.widthPixels, display.heightPixels, options) }
    val rows = remember(options.groups, mods) { overlayPreviewRows(options.groups, mods) }
    val themeColor by rememberSavedThemeColor(remember(context) { AppSettings(context) })
    val colors = remember(context, dark, themeColor) { OverlayPalette.colors(context, dark) }
    val art by produceState<OverlayArt?>(null, context) { value = withContext(Dispatchers.IO) { OverlayArt.load(context) } }
    val measurer = rememberTextMeasurer(cacheSize = 64)

    val open = updateTransition(expanded, label = "overlay-preview")
    @Composable
    fun part(openMillis: Int, openEasing: Easing, openDelay: Int = 0, closeMillis: Int = 260, closeEasing: Easing = CubicIn) = open.animateFloat(
        transitionSpec = {
            when {
                reduced -> snap()
                targetState -> tween(openMillis, openDelay, openEasing)
                else -> tween(closeMillis, easing = closeEasing)
            }
        },
        label = "overlay-part",
    ) { if (it) 1f else 0f }
    val grow by part(340, QuartOut)
    val rise by part(400, QuartOut)
    val corner by part(180, SineInOut, closeMillis = 180, closeEasing = SineInOut)
    val nav by part(240, CubicOut, openDelay = 160, closeMillis = 100, closeEasing = LinearEasing)
    val panel by part(300, QuartOut, openDelay = 220, closeMillis = 120)

    // 收起后先停一下再变淡，看得出是闲置才变的。
    var asleep by remember { mutableStateOf(false) }
    LaunchedEffect(expanded, reduced) {
        asleep = false
        if (!expanded) {
            if (!reduced) delay(900)
            asleep = true
        }
    }
    val blobAlpha by animateFloatAsState(
        if (asleep && options.idleSeconds > 0f) options.idleOpacity else 1f,
        if (reduced) snap() else tween(250),
        label = "overlay-idle",
    )

    Column(Modifier.fillMaxWidth().toysPanel()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .aspectRatio(PreviewAspect)
                .clipToBounds()
                .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = if (expanded) "收起" else "展开") {
                    onExpandedChange(!expanded)
                }
                .semantics {
                    contentDescription = "悬浮窗预览"
                    stateDescription = if (expanded) "已展开" else "已收起"
                },
        ) {
            drawRect(Sky)
            // 只画悬浮窗所在的那半边屏幕，字才看得清。
            val scale = size.height / geometry.screenHeight
            val painter = OverlayPainter(this, measurer, geometry, colors, scale, width = size.width / scale)
            art?.scene?.let(painter::scene)
            painter.blob(art, grow, rise, corner, nav, blobAlpha)
            if (panel > .01f) painter.panel(art, rows, panel, panel * options.opacity, options.fontScale)
        }
        Row(
            Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RollingReel(previewCaption(options, expanded), modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart, label = "overlay-caption") {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SlidingPillSegmentedRow(
                options = listOf(false, true),
                selected = expanded,
                onSelect = onExpandedChange,
                equalWidth = false,
                onPanel = true,
            ) { value, _ -> Text(if (value) "展开" else "收起", style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        }
    }
}

private fun previewCaption(options: OverlayOptions, expanded: Boolean): String = when {
    expanded -> "点开后的样子"
    options.idleSeconds > 0f -> "平时的样子，闲置后变淡"
    else -> "平时的样子"
}

/** 预览里用到的图：游戏里悬浮窗自己的头像和图标，以及一张地图当背景。 */
private class OverlayArt(val logo: ImageBitmap?, val icons: List<ImageBitmap?>, val scene: ImageBitmap?) {
    companion object {
        private const val Root = "cesium/mods/CesiumOverlayMod"

        /** 顺序和游戏里长条上的七页一致，见 `OverlayPresentation.cs`。 */
        private val Icons = listOf("apps", "speed", "tune", "keyboard", "settings", "terminal", "info")

        fun load(context: Context): OverlayArt {
            fun image(path: String) = runCatching { context.assets.open(path).use(BitmapFactory::decodeStream)?.asImageBitmap() }.getOrNull()
            return OverlayArt(image("$Root/overlay.png"), Icons.map { image("$Root/icons/$it.png") }, image("account/maps/81005.webp"))
        }
    }
}

/** 「模组配置」在长条上的位置；分组就显示在这一页。 */
private const val ConfigPage = 2

/** 按逻辑像素画悬浮窗；[scale] 是逻辑像素到画布像素的倍数，[width] 是画布能容纳的逻辑宽度。 */
private class OverlayPainter(
    private val scope: DrawScope,
    private val measurer: TextMeasurer,
    private val geometry: OverlayGeometry,
    private val colors: Map<String, Color>,
    private val scale: Float,
    private val width: Float,
) {
    private val unit = geometry.unit
    private fun color(name: String) = colors.getValue(name)

    /** 贴着左边量的横坐标；停在右边时镜像过去。[w] 是这个东西的宽。 */
    private fun side(x: Float, w: Float) = if (geometry.onRight) width - x - w else x

    fun scene(image: ImageBitmap) {
        // 地图放在悬浮窗对面，露出大半，像游戏里的画面。
        val edge = geometry.screenHeight * 1.05f
        picture(image, side(width - edge * .78f, edge), geometry.screenHeight * .02f, edge, 1f, null)
    }

    fun blob(art: OverlayArt?, grow: Float, rise: Float, corner: Float, nav: Float, alpha: Float) {
        val w = lerp(geometry.blob, geometry.railWidth, grow)
        val h = lerp(geometry.blob, geometry.railHeight, rise)
        val x = side(0f, w)
        val y = geometry.top(lerp(geometry.restY, geometry.screenHeight / 2, rise), h)
        val radius = min(lerp(geometry.blobRadius, geometry.railRadius, corner), min(w, h) / 2)
        // 贴边的一侧是直角。
        val inner = CornerRadius(radius * scale)
        val (left, right) = if (geometry.onRight) inner to CornerRadius.Zero else CornerRadius.Zero to inner
        scope.drawPath(
            Path().apply { addRoundRect(RoundRect(Rect(Offset(x, y) * scale, Size(w, h) * scale), left, right, right, left)) },
            color("surfaceContainerHigh"),
            alpha,
        )
        val logo = lerp(geometry.blob * .58f, OverlayGeometry.Logo * geometry.railUnit, rise)
        val logoX = lerp(geometry.blob / 2, geometry.railWidth / 2, rise)
        val logoY = lerp(geometry.blob / 2, (OverlayGeometry.Pad + OverlayGeometry.Logo / 2) * geometry.railUnit, rise)
        art?.logo?.let { picture(it, x + logoX - logo / 2, y + logoY - logo / 2, logo, alpha, null) }
        if (nav <= .01f) return
        val cell = OverlayGeometry.Nav * geometry.railUnit
        val icons = art?.icons.orEmpty()
        icons.forEachIndexed { index, icon ->
            val top = y + geometry.navTop(icons.size) + index * (OverlayGeometry.Nav + OverlayGeometry.NavGap) * geometry.railUnit
            val start = x + (geometry.railWidth - cell) / 2
            val selected = index == ConfigPage
            if (selected) block(start, top, cell, cell, cell / 2, color("primaryContainer"), nav)
            val inset = (cell - 24 * geometry.railUnit) / 2
            if (icon != null) picture(icon, start + inset, top + inset, 24 * geometry.railUnit, nav, color(if (selected) "onPrimaryContainer" else "onSurfaceVariant"))
        }
    }

    /** [shown] 是出现的进度，[alpha] 是再乘上不透明度之后的结果；游戏里每一层各自半透明。 */
    fun panel(art: OverlayArt?, rows: List<OverlayPreviewRow>, shown: Float, alpha: Float, fontScale: Float) {
        val w = geometry.panelWidth
        val h = geometry.panelHeight
        val x = side(geometry.railWidth + geometry.panelGap + (1 - shown) * 24 * unit, w)
        val y = geometry.panelTop
        fun font(design: Float) = design * unit * fontScale.coerceIn(.8f, 1.4f)
        block(x, y, w, h, 24 * unit, color("surfaceContainer"), alpha)
        art?.icons?.getOrNull(ConfigPage)?.let { picture(it, x + 20 * unit, y + 16 * unit, 24 * unit, alpha, color("primary")) }
        text("模组配置", font(20f), x + 52 * unit, y + 10 * unit, 200 * unit, 36 * unit, color("onSurface"), alpha)

        val left = x + 16 * unit
        val inner = w - 32 * unit
        val top = y + 64 * unit
        val bottom = y + h - 24 * unit
        scope.clipRect(left * scale, top * scale, (left + inner) * scale, bottom * scale) {
            var at = top
            text("点按进入实时配置、开关与按键映射", font(12f), left, at, inner, 22 * unit, color("onSurfaceVariant"), alpha)
            at += 28 * unit
            rows.forEachIndexed { index, row ->
                if (at > bottom) return@clipRect
                if (row.heading) {
                    if (index > 0) at += 6 * unit
                    text(row.text, font(13f), left, at, inner, 24 * unit, color(if (row.text == "其他") "onSurfaceVariant" else "primary"), alpha)
                    at += 28 * unit
                } else {
                    block(left, at, inner, 58 * unit, 14 * unit, color("surfaceContainerHigh"), alpha)
                    text(row.text, font(15f), left + 14 * unit, at + 4 * unit, inner - 60 * unit, 28 * unit, color("onSurface"), alpha, middle = false)
                    text("运行中", font(11f), left + 14 * unit, at + 30 * unit, inner - 60 * unit, 20 * unit, color("onSurfaceVariant"), alpha)
                    text("›", font(16f), left + inner - 40 * unit, at + 14 * unit, 32 * unit, 30 * unit, color("onSurfaceVariant"), alpha)
                    at += 64 * unit
                }
            }
        }
    }

    private fun block(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Color, alpha: Float) =
        scope.drawRoundRect(color, Offset(x, y) * scale, Size(w, h) * scale, CornerRadius(radius * scale), alpha = alpha)

    private fun picture(image: ImageBitmap, x: Float, y: Float, side: Float, alpha: Float, tint: Color?) = scope.drawImage(
        image,
        dstOffset = IntOffset((x * scale).roundToInt(), (y * scale).roundToInt()),
        dstSize = IntSize((side * scale).roundToInt(), (side * scale).roundToInt()),
        alpha = alpha,
        colorFilter = tint?.let(ColorFilter::tint),
        filterQuality = FilterQuality.Medium,
    )

    /** 一行字；太长时和游戏里一样缩小字号，不截断。 */
    private fun text(value: String, size: Float, x: Float, y: Float, w: Float, h: Float, color: Color, alpha: Float, middle: Boolean = true) {
        fun measure(units: Float) = measurer.measure(value, with(scope) { TextStyle(color = color, fontSize = (units * scale).toSp()) }, softWrap = false, maxLines = 1)
        val full = measure(size)
        val layout = if (full.size.width > w * scale) measure(size * w * scale / full.size.width) else full
        val top = if (middle) y * scale + (h * scale - layout.size.height) / 2 else y * scale
        scope.drawText(layout, topLeft = Offset(x * scale, top), alpha = alpha)
    }
}

/** 假装是游戏画面的底色。不跟主题走：真实的游戏画面也不会跟着变，悬浮窗的半透明要在它上面才看得出来。 */
private val Sky = Brush.verticalGradient(listOf(Color(0xFF4F74B0), Color(0xFF8FB0DE)))

/** 预览只画悬浮窗所在的半边屏幕，取 4:3。 */
private const val PreviewAspect = 4f / 3f

// 和 `OverlayMotion.cs` 里的缓动一致。
private val QuartOut = Easing { 1 - (1 - it) * (1 - it) * (1 - it) * (1 - it) }
private val CubicOut = Easing { 1 - (1 - it) * (1 - it) * (1 - it) }
private val CubicIn = Easing { it * it * it }
private val SineInOut = Easing { -(cos(PI.toFloat() * it) - 1) / 2 }
