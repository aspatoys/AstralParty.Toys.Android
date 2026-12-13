package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import kotlinx.coroutines.delay

/*
 * demo-02：错码横向抖动 + 逐格级联着色。
 */

/** demo-02 抖动关键帧 x: [0, -8, 8, -5, 5, -2, 2, 0]（以 8 归一化），每段 ease-in-out。 */
private val ShakeFrames = floatArrayOf(0f, -1f, 1f, -0.625f, 0.625f, -0.25f, 0.25f, 0f)

/** 抖动进度 0..1 → 横向偏移系数 -1..1。 */
internal fun shakeOffset(progress: Float): Float {
    if (progress <= 0f || progress >= 1f) return 0f
    val segments = ShakeFrames.size - 1
    val scaled = progress * segments
    val index = scaled.toInt().coerceAtMost(segments - 1)
    val local = MotionEasing.InOut.transform(scaled - index)
    return lerp(ShakeFrames[index], ShakeFrames[index + 1], local)
}

/**
 * 关键帧横向阻尼抖动（demo-02 错码）：`trigger` 每变一次（且不为 null）就抖一次 0.42s，首次组合不抖。
 *
 * 典型用法：错误计数器 `var errors by remember { mutableIntStateOf(0) }`，校验失败时 `errors++`，
 * 然后 `Modifier.shake(errors)`。抖动只走 graphicsLayer 位移，不影响布局。
 *
 * 减弱动画时不抖（错误态请同时用颜色 / 文字表达）。
 *
 * @param amplitude 最大偏移，原版 8px。
 */
fun Modifier.shake(
    trigger: Any?,
    amplitude: Dp = 8.dp,
    durationMillis: Int = MotionDurations.Shake,
): Modifier = composed {
    val reduced = rememberMotionReduced()
    val progress = remember { Animatable(1f) }
    val gate = remember(reduced) { TriggerGate() }
    LaunchedEffect(trigger, reduced) {
        if (!gate.fire(trigger) || reduced) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis, easing = LinearEasing))
    }
    graphicsLayer { translationX = shakeOffset(progress.value) * amplitude.toPx() }
}

/**
 * 逐项级联着色（demo-02 验证通过时 6 格依次泛绿）：`active` 变为 true 时，第 [index] 项延迟
 * `index × staggerMillis` 后渐变到 [activeColor]；变回 false 时所有项同时褪回。
 *
 * 颜色变化帮助理解状态，所以减弱动画时照常（只是不弹缩放，见 [cascadePop]）。
 */
@Composable
fun rememberCascadeColor(
    index: Int,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    staggerMillis: Int = MotionDurations.CascadeStagger,
    durationMillis: Int = MotionDurations.CascadeItem,
): State<Color> = animateColorAsState(
    targetValue = if (active) activeColor else inactiveColor,
    animationSpec = tween(durationMillis, delayMillis = if (active) index * staggerMillis else 0),
    label = "cascade-color",
)

/**
 * 与 [rememberCascadeColor] 配套的逐项「弹一下」（scale 1 → 1.06 → 1）：`active` 变为 true 时按 index 错峰触发。
 * 首次组合即为 true 时不弹；减弱动画时不弹。
 */
fun Modifier.cascadePop(
    index: Int,
    active: Boolean,
    peakScale: Float = 1.06f,
    staggerMillis: Int = MotionDurations.CascadeStagger,
    durationMillis: Int = MotionDurations.CascadeItem,
): Modifier = composed {
    val reduced = rememberMotionReduced()
    val progress = remember { Animatable(1f) }
    val gate = remember(reduced) { TriggerGate() }
    LaunchedEffect(active, reduced) {
        if (!gate.fire(active) || !active || reduced) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        delay((index * staggerMillis).toLong())
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis, easing = LinearEasing))
    }
    graphicsLayer {
        val p = progress.value
        // 两段 ease-in-out：0→0.5 涨到峰值，0.5→1 回落。
        val up = if (p < 0.5f) MotionEasing.InOut.transform(p * 2f) else MotionEasing.InOut.transform((1f - p) * 2f)
        val s = 1f + (peakScale - 1f) * up
        scaleX = s
        scaleY = s
    }
}

/** 跳过首次组合的触发门：第一次调用只记住初值并返回 false，之后返回 true；trigger 为 null 也返回 false。 */
internal class TriggerGate {
    private var initialized = false

    fun fire(trigger: Any?): Boolean {
        if (!initialized) {
            initialized = true
            return false
        }
        return trigger != null
    }
}

@Preview(showBackground = true, name = "抖动 + 级联着色")
@Composable
private fun ShakeCascadePreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var errors by remember { mutableIntStateOf(0) }
        var verified by remember { mutableStateOf(false) }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.shake(errors), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                "204816".forEachIndexed { i, c ->
                    val bg by rememberCascadeColor(i, verified, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.surfaceContainerHigh)
                    Box(
                        Modifier
                            .cascadePop(i, verified)
                            .size(40.dp)
                            .background(bg, RoundedCornerShape(10.dp))
                            .border(1.dp, if (errors > 0 && !verified) MaterialTheme.colorScheme.error else Color.Transparent, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Text(c.toString(), style = MaterialTheme.typography.titleMedium) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { verified = false; errors++ }) { Text("错码") }
                OutlinedButton(onClick = { verified = !verified }) { Text(if (verified) "重置" else "正确") }
            }
        }
    }
}
