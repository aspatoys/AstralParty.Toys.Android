package com.hiynet.aspatoys.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.floor
import kotlin.math.max

/**
 * 粒子弧线：从一个控件中心抛出一颗小粒子，沿二次贝塞尔弧线飞进另一个控件（比如 [SegmentedProgressRing]）。
 * 用来把「这一项做完了」和「总进度往前走了一格」连成因果。
 *
 * 用法：在页面根部叠一层 [ParticleArcOverlay]（铺满、不拦截触摸），需要时调 [ParticleArcState.launch]，
 * 起止点都用根坐标（[LayoutCoordinates.centerInRoot]）。粒子只是装饰，调用方自己按
 * [ParticleArcState.FlightMillis] 之类的节奏安排「落入后」的状态变化；减少动画时调用方直接别发射即可。
 *
 * 轨迹照原版：控制点 `cx = max(x0, x2) + 26`、`cy = (y0 + y2) * 0.45 - 12`（单位 dp），
 * 在曲线上均匀取 12 段关键帧，每段套 cubic-bezier(0.22, 0.8, 0.32, 1)；缩放 0.85 → 1.15 → 0.95 → 0.5，最后一段淡出。
 */
@Stable
class ParticleArcState {
    internal val particles = mutableStateListOf<ArcParticle>()
    internal var overlayOrigin: Offset = Offset.Zero
    private var nextId = 0L

    /** 从 [fromInRoot] 抛向 [toInRoot]（都是根坐标，像素）。 */
    fun launch(fromInRoot: Offset, toInRoot: Offset) {
        particles += ArcParticle(id = nextId++, from = fromInRoot, to = toInRoot)
    }

    companion object {
        /** 一颗粒子从发射到淡出的时长。 */
        const val FlightMillis = 460

        /** 粒子基本到位、可以去填进度的时刻（原版在 380ms 填段）。 */
        const val LandMillis = 380L
    }
}

internal class ArcParticle(val id: Long, val from: Offset, val to: Offset) {
    val progress = Animatable(0f)
}

@Composable
fun rememberParticleArcState(): ParticleArcState = remember { ParticleArcState() }

/**
 * 粒子覆盖层。放在页面最外层 Box 的最后一个子项，铺满整个页面；它不处理触摸，不影响下面的控件。
 * 颜色默认跟主题 primary 走。
 */
@Composable
fun ParticleArcOverlay(
    state: ParticleArcState,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    particleSize: Dp = 7.dp,
) {
    // 每颗粒子各起一个协程跑完自己的航程，跑完就移除。
    state.particles.forEach { particle ->
        key(particle.id) {
            LaunchedEffect(Unit) {
                particle.progress.animateTo(
                    1f,
                    tween(ParticleArcState.FlightMillis, easing = LinearEasing),
                )
                state.particles.remove(particle)
            }
        }
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { state.overlayOrigin = it.positionInRoot() },
    ) {
        if (state.particles.isEmpty()) return@Canvas
        val dp = density
        val radius = particleSize.toPx() / 2f
        for (particle in state.particles) {
            val t = particle.progress.value
            val from = particle.from - state.overlayOrigin
            val to = particle.to - state.overlayOrigin
            val control = Offset(
                x = max(from.x, to.x) + 26f * dp,
                y = (from.y + to.y) * 0.45f - 12f * dp,
            )
            val u = keyframeProgress(t, PathFrames)
            val point = quadratic(from, control, to, u)
            val scale = keyframes(t, ScaleFrames)
            val alpha = keyframes(t, AlphaFrames).coerceIn(0f, 1f)
            val r = radius * scale
            // 原版带一圈 10px 的同色光晕。
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = 0.55f * alpha), Color.Transparent),
                    center = point,
                    radius = r + 10f * dp,
                ),
                radius = r + 10f * dp,
                center = point,
            )
            drawCircle(color = color, radius = r, center = point, alpha = alpha)
        }
    }
}

/** 控件中心的根坐标（不受父级裁剪影响，滚到一半也能取到真实中心）。 */
fun LayoutCoordinates.centerInRoot(): Offset =
    localToRoot(Offset(size.width / 2f, size.height / 2f))

private const val PathFrames = 12
private val ScaleFrames = floatArrayOf(0.85f, 1.15f, 0.95f, 0.5f)
private val AlphaFrames = floatArrayOf(1f, 1f, 1f, 0f)
private val FlightEasing: Easing = CubicBezierEasing(0.22f, 0.8f, 0.32f, 1f)

/**
 * framer-motion 的关键帧在只给一个 ease 时，是把这条缓动分别套在每一段上的；这里照做。
 * 返回 0..1 内、按 [segments] 段分别缓动后的进度。
 */
private fun keyframeProgress(t: Float, segments: Int): Float {
    val scaled = t.coerceIn(0f, 1f) * segments
    val index = floor(scaled).toInt().coerceAtMost(segments - 1)
    val local = FlightEasing.transform(scaled - index)
    return (index + local) / segments
}

private fun keyframes(t: Float, frames: FloatArray): Float {
    val segments = frames.size - 1
    val scaled = t.coerceIn(0f, 1f) * segments
    val index = floor(scaled).toInt().coerceAtMost(segments - 1)
    val local = FlightEasing.transform(scaled - index)
    return frames[index] + (frames[index + 1] - frames[index]) * local
}

private fun quadratic(p0: Offset, c: Offset, p2: Offset, t: Float): Offset {
    val u = 1f - t
    return Offset(
        x = u * u * p0.x + 2f * u * t * c.x + t * t * p2.x,
        y = u * u * p0.y + 2f * u * t * c.y + t * t * p2.y,
    )
}
