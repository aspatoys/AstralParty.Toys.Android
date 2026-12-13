package com.hiynet.aspatoys.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * 分段进度环：每一段代表一项任务，完成一项就把下一段沿弧线「画」满（pathLength 式填充）。
 * 段是按顺时针依次填的——[filled] 是已完成的数量，不绑定具体哪一项，任务乱序完成也照样一段接一段地长。
 *
 * - [filled] 增加时，新填的那段弹簧长满，整个环轻轻一胀（1.0 → 1.1 → 1.0），呼应粒子落入。
 * - [complete] 为 true 时，环弹性收起、换成实心圆 + 对勾（对勾按笔画画出来）。
 * - [reducedMotion] 为 true 时所有变化直接切换，不做位移/缩放/描画。
 *
 * 几何照原版 40×40 的 SVG：半径 15.5、线宽 3.2，每段两头各留 11° 空隙（段太少时按比例收窄）。
 */
@Composable
fun SegmentedProgressRing(
    segments: Int,
    filled: Int,
    complete: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.outlineVariant,
    onActiveColor: Color = MaterialTheme.colorScheme.onPrimary,
    reducedMotion: Boolean = rememberReducedMotion(),
) {
    val count = segments.coerceAtLeast(1)
    val clampedFilled = filled.coerceIn(0, count)

    // 每段各自的填充进度：弹簧对应原版 spring(300, 28)。
    val fills = (0 until count).map { index ->
        animateFloatAsState(
            targetValue = if (index < clampedFilled) 1f else 0f,
            animationSpec = if (reducedMotion) snap() else framerSpring(300f, 28f),
            label = "segment-$index",
        )
    }

    // 填进一段时整环一胀：spring "snappy"(520, 36, mass 0.72)，鼓起保持约 170ms。
    val pulse = remember { Animatable(1f) }
    var previousFilled by remember { mutableIntStateOf(clampedFilled) }
    LaunchedEffect(clampedFilled, reducedMotion) {
        val grew = clampedFilled > previousFilled
        previousFilled = clampedFilled
        if (!grew || reducedMotion) {
            pulse.snapTo(1f)
            return@LaunchedEffect
        }
        launch {
            pulse.animateTo(1.1f, framerSpring(520f, 36f, 0.72f))
        }
        delay(170)
        pulse.animateTo(1f, framerSpring(520f, 36f, 0.72f))
    }

    // 环 → 实心对勾：弹簧对应 spring(350, 32)，允许轻微过冲；对勾笔画单独 320ms 画出。
    val done by animateFloatAsState(
        targetValue = if (complete) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else framerSpring(350f, 32f),
        label = "ring-complete",
    )
    val checkStroke = remember { Animatable(if (complete) 1f else 0f) }
    LaunchedEffect(complete, reducedMotion) {
        when {
            !complete -> checkStroke.snapTo(0f)
            reducedMotion -> checkStroke.snapTo(1f)
            else -> checkStroke.animateTo(1f, tween(320, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)))
        }
    }

    val checkPath = remember { Path() }
    val checkSegment = remember { Path() }
    val measure = remember { PathMeasure() }

    Canvas(
        modifier = modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            }
            .semantics { contentDescription = "已完成 $clampedFilled / $count" },
    ) {
        val unit = size.minDimension / 40f
        val center = Offset(size.width / 2f, size.height / 2f)

        // —— 分段环（完成时缩小淡出）——
        val ringAlpha = (1f - done).coerceIn(0f, 1f)
        if (ringAlpha > 0f) {
            val ringScale = 1f - 0.22f * done.coerceIn(0f, 1f)
            scale(ringScale, pivot = center) {
                val radius = 15.5f * unit
                val stroke = Stroke(width = 3.2f * unit, cap = StrokeCap.Round)
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2, radius * 2)
                val sweep = 360f / count
                val pad = if (count == 1) 0f else minOf(11f, sweep * 0.3f)
                for (index in 0 until count) {
                    val start = -90f + index * sweep + pad
                    val length = if (count == 1) 359.9f else sweep - pad * 2
                    drawArc(
                        color = trackColor,
                        startAngle = start,
                        sweepAngle = length,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = stroke,
                        alpha = ringAlpha,
                    )
                    val fraction = fills[index].value.coerceIn(0f, 1f)
                    if (fraction > 0.001f) {
                        drawArc(
                            color = activeColor,
                            startAngle = start,
                            sweepAngle = length * fraction,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = stroke,
                            // 原版 opacity 跟 pathLength 一起走，避免 0 长度时圆头留下一个点。
                            alpha = ringAlpha * fraction,
                        )
                    }
                }
            }
        }

        // —— 实心圆 + 对勾 ——
        val circleAlpha = done.coerceIn(0f, 1f)
        if (circleAlpha > 0f) {
            val circleScale = 0.65f + 0.35f * done
            scale(circleScale, pivot = center) {
                drawCircle(color = activeColor, radius = 20f * unit, center = center, alpha = circleAlpha)
                val progress = checkStroke.value
                if (progress > 0f) {
                    checkPath.reset()
                    checkPath.moveTo(center.x - 5f * unit, center.y + 0.4f * unit)
                    checkPath.lineTo(center.x - 1.6f * unit, center.y + 3.8f * unit)
                    checkPath.lineTo(center.x + 5.2f * unit, center.y - 3.4f * unit)
                    measure.setPath(checkPath, false)
                    checkSegment.reset()
                    measure.getSegment(0f, measure.length * progress, checkSegment, true)
                    drawPath(
                        path = checkSegment,
                        color = onActiveColor,
                        alpha = circleAlpha,
                        style = Stroke(width = 2.3f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
            }
        }
    }
}

/**
 * 把 framer-motion 的 spring(stiffness, damping, mass) 换成 Compose 的 spring：
 * Compose 默认质量为 1，所以 stiffness 取 k/m，阻尼比 ζ = c / (2√(k·m))。
 */
internal fun <T> framerSpring(stiffness: Float, damping: Float, mass: Float = 1f) = spring<T>(
    dampingRatio = damping / (2f * sqrt(stiffness * mass)),
    stiffness = stiffness / mass,
)

