package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme

/*
 * demo-07 胶片显影：灰度底层 + 彩色顶层，彩色区域自下而上推进，交界处一条显影扫光线。
 * 原版在 rAF 里直接改 DOM clip-path 做到零重渲染；这里同理——进度在绘制阶段读取，推进时不触发重组。
 */

/** 显影推进曲线：照原版 42%/s 基速 + 前 15% ×0.78、15–88% ×1.08、最后 12% ×0.68 的速度系数折算成分段线性。 */
val FilmRevealEasing: Easing = Easing { t ->
    // 三段用时占比：0.458s / 1.609s / 0.420s，共 ≈2.49s。
    val t1 = 0.184f
    val t2 = 0.830f
    when {
        t <= t1 -> 0.15f * (t / t1)
        t <= t2 -> 0.15f + 0.73f * ((t - t1) / (t2 - t1))
        else -> 0.88f + 0.12f * ((t - t2) / (1f - t2))
    }.coerceIn(0f, 1f)
}

private val GrayscalePaint = Paint().apply {
    colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
}

/**
 * 灰度 → 彩色自下而上显影。可挂在任何内容上（Image、带背景的 Box 都行）：
 * 交界线以上画成灰度，以下是原色；`progress` 为 1 时就是原样内容，0 时整体灰度。
 *
 * 进度用 lambda 传入并在绘制阶段读取，推进时只重绘、不重组。一般配合 [rememberFilmRevealState]：
 * `Modifier.filmReveal({ reveal.progress })`。
 *
 * 灰度用 [ColorMatrix] 饱和度 0 的离屏层实现，全版本可用。
 *
 * @param hairlineColor 交界处显影扫光线的颜色；[Color.Unspecified] 时不画线。
 */
fun Modifier.filmReveal(
    progress: () -> Float,
    hairlineColor: Color = Color.Unspecified,
): Modifier = drawWithContent {
    val p = progress().coerceIn(0f, 1f)
    if (p >= 1f) {
        drawContent()
        return@drawWithContent
    }
    val edge = size.height * (1f - p)
    // 上半：灰度（只给未显影区域开离屏层，省一份全尺寸合成）。
    if (edge > 0f) {
        clipRect(bottom = edge) {
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(0f, 0f, size.width, edge), GrayscalePaint)
                this@drawWithContent.drawContent()
                canvas.restore()
            }
        }
    }
    // 下半：原色。
    if (p > 0f) clipRect(top = edge) { this@drawWithContent.drawContent() }
    // 显影扫光线：原版 1% < p < 99.5% 时可见。
    if (hairlineColor != Color.Unspecified && p > 0.01f && p < 0.995f) {
        val glow = 10.dp.toPx()
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.5f to hairlineColor.copy(alpha = 0.35f),
                1f to Color.Transparent,
                startY = edge - glow,
                endY = edge + glow,
            ),
            topLeft = Offset(0f, edge - glow),
            size = androidx.compose.ui.geometry.Size(size.width, glow * 2f),
        )
        val core = 1.5.dp.toPx()
        drawRect(hairlineColor, topLeft = Offset(0f, edge - core / 2f), size = androidx.compose.ui.geometry.Size(size.width, core))
    }
}

/**
 * 显影进度状态。[progress] 是 0..1 的当前进度（Compose 状态，可直接给 RollingPercent / 进度条用），
 * [isRevealing] 表示正在推进（原版据此显示 Importing 胶囊、锁住 Save 按钮）。
 */
@Stable
class FilmRevealState internal constructor(initialProgress: Float) {
    private val animatable = Animatable(initialProgress)

    /** 当前进度 0..1。 */
    val progress: Float get() = animatable.value

    /** 是否正在显影。 */
    val isRevealing: Boolean get() = animatable.isRunning

    /** 从 0 开始显影到 1（挂起直到完成或被取消）。 */
    suspend fun reveal(durationMillis: Int = MotionDurations.FilmReveal) {
        animatable.snapTo(0f)
        animatable.animateTo(1f, tween(durationMillis, easing = FilmRevealEasing))
    }

    /** 直接跳到某个进度（例如真实导入进度驱动时，或减弱动画时跳到 1）。 */
    suspend fun snapTo(progress: Float) = animatable.snapTo(progress.coerceIn(0f, 1f))
}

/**
 * 记住一个显影状态：`trigger` 每变一次（且不为 null）就从 0 重新显影；首次组合默认直接是彩色（进度 1），
 * 传 `revealOnFirstComposition = true` 则一出现就显影。减弱动画时直接跳到 1。
 *
 * @param waitUntil 若传入，开始显影前先停在灰度（`0f`）并等待该条件完成（例如等前景弹窗关掉）。
 */
@Composable
fun rememberFilmRevealState(
    trigger: Any?,
    revealOnFirstComposition: Boolean = false,
    durationMillis: Int = MotionDurations.FilmReveal,
    waitUntil: (suspend () -> Unit)? = null,
): FilmRevealState {
    val reduced = rememberMotionReduced()
    val animate = revealOnFirstComposition && !reduced
    val state = remember { FilmRevealState(if (animate) 0f else 1f) }
    val gate = remember(reduced) { TriggerGate() }
    LaunchedEffect(trigger, reduced) {
        val fire = gate.fire(trigger) || (animate && state.progress == 0f)
        if (!fire || reduced) {
            state.snapTo(1f)
        } else {
            state.snapTo(0f)
            waitUntil?.invoke()
            state.reveal(durationMillis)
        }
    }
    return state
}

/**
 * 带胶片显影的图片：等同于 `Image(...)` 外加 [filmReveal]，扫光线默认用 primary（跟随主题）。
 * 换图后让 [state] 的 trigger 跟着变（比如传图片的 uri / 版本号），就会重新显影。
 */
@Composable
fun FilmRevealImage(
    painter: Painter,
    contentDescription: String?,
    state: FilmRevealState,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    hairlineColor: Color = MaterialTheme.colorScheme.primary,
) {
    Image(
        painter = painter,
        contentDescription = contentDescription,
        modifier = modifier.filmReveal({ state.progress }, hairlineColor),
        alignment = alignment,
        contentScale = contentScale,
    )
}

/** [FilmRevealImage] 的 [ImageBitmap] 版本。 */
@Composable
fun FilmRevealImage(
    bitmap: ImageBitmap,
    contentDescription: String?,
    state: FilmRevealState,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    alignment: Alignment = Alignment.Center,
    hairlineColor: Color = MaterialTheme.colorScheme.primary,
) {
    val painter = remember(bitmap) { BitmapPainter(bitmap) }
    FilmRevealImage(painter, contentDescription, state, modifier, contentScale, alignment, hairlineColor)
}

@Preview(showBackground = true, name = "胶片显影")
@Composable
private fun FilmRevealPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var imports by remember { mutableIntStateOf(0) }
        val reveal = rememberFilmRevealState(imports)
        val colors = MaterialTheme.colorScheme
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .filmReveal({ reveal.progress }, colors.primary)
                    .background(Brush.linearGradient(listOf(colors.primary, colors.tertiary, colors.secondary))),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { imports++ }, enabled = !reveal.isRevealing) { Text("导入") }
                RollingPercent(reveal.progress)
            }
        }
    }
}
