package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import kotlin.math.roundToInt

/** [RollingNumber] 的滚动方向。 */
enum class RollDirection {
    /** 按数值增减自动判断：变大往上滚（新数字从下方进），变小往下滚。解析不出数值时沿用上一次方向。 */
    Auto,

    /** 总是往上滚。 */
    Up,

    /** 总是往下滚。 */
    Down,
}

/**
 * 里程表式数字（demo-05 / demo-14 的 RollingNumber）：每一位数字独立纵向滚动，非数字字符（`%`、`.`、单位、空格）原地不动。
 *
 * - 位按「从右往左」对齐：`99 → 100` 时个位、十位滚动，最高位新长出来（从空白滚入），整体宽度用弹簧过渡；
 * - 方向见 [RollDirection]；
 * - 强制等宽数字（`tnum`），滚动时不会左右晃；
 * - 读屏只读完整文本，不会念出每一位。
 *
 * 减弱动画时直接显示新文本。
 *
 * @param text 要显示的文本，如 `"42%"`、`"12 个模组"`、`"1.5 MB"`。
 * @param style 文本样式，默认 [LocalTextStyle]。
 * @param color 文字颜色；Unspecified 时取样式 / LocalContentColor。
 * @param animationSpec 每位滚动用的弹簧，默认 [MotionSprings.Digit]。
 */
@Composable
fun RollingNumber(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    direction: RollDirection = RollDirection.Auto,
    animationSpec: MotionSpring = MotionSprings.Digit,
) {
    val digitStyle = remember(style) { style.merge(TextStyle(fontFeatureSettings = "tnum")) }
    if (rememberMotionReduced()) {
        Text(text, modifier, color = color, style = digitStyle)
        return
    }

    // 方向：只在数值真的变化时更新，其余时候沿用上一次。
    val tracker = remember { DirectionTracker() }
    val sign = tracker.update(text, direction)

    // 首次组合时已有的位不做入场动画；之后新长出来的位从空白滚入。
    val composed = remember { ComposedFlag() }
    SideEffect { composed.value = true }

    val chars = text.toList()
    val slideSpec = animationSpec.spec(visibilityThreshold = IntOffset(1, 1))
    val sizeSpec = animationSpec.spec(visibilityThreshold = IntSize(1, 1))
    val fadeSpec = animationSpec.spec<Float>()
    val currentSign by rememberUpdatedState(sign)

    Row(
        modifier
            .animateContentSize(sizeSpec)
            .clearAndSetSemantics { contentDescription = text },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        chars.forEachIndexed { index, char ->
            val position = chars.size - 1 - index
            if (char.isDigit()) {
                key("d$position") {
                    DigitSlot(char, digitStyle, color, rollIn = composed.value, sign = { currentSign }, slideSpec = slideSpec, fadeSpec = fadeSpec)
                }
            } else {
                key("s$position$char") { Text(char.toString(), color = color, style = digitStyle) }
            }
        }
    }
}

/** 整数便捷版：`RollingNumber(count)`。 */
@Composable
fun RollingNumber(
    value: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    direction: RollDirection = RollDirection.Auto,
) = RollingNumber(value.toString(), modifier, style, color, direction)

/** 百分比便捷版：`RollingPercent(0.42f)` 显示 `42%`（四舍五入、夹在 0..100）。 */
@Composable
fun RollingPercent(
    fraction: Float,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
) = RollingNumber("${roundPercent(fraction)}%", modifier, style, color, RollDirection.Auto)

/**
 * 滚轮式文字切换（demo-10 月份滚轮）：旧内容沿垂直方向滑出、新内容从反方向滑入，
 * 裁切在自身边界窗口内（`clipToBounds()`），采用与数字滚轮一致的弹簧（默认 [MotionSprings.Digit]，
 * 对应原版 `spring(500, 36, mass=0.72)`），不加模糊或缩放。
 *
 * - [direction] 返回 `>= 0` 时向上滚（新内容从下方 `+100%` 滚入、旧内容向上 `-100%` 滚出）；
 *   返回 `< 0` 时向下滚（新内容从上方 `-100%` 滚入、旧内容向下 `+100%` 滚出）。
 * - 减弱动画时直接渲染新内容，不做过渡。
 */
@Composable
fun <T> RollingReel(
    targetState: T,
    direction: (initial: T, target: T) -> Int = { _, _ -> 1 },
    modifier: Modifier = Modifier,
    animationSpec: MotionSpring = MotionSprings.Digit,
    sizeSpec: MotionSpring = MotionSprings.Smooth,
    contentAlignment: Alignment = Alignment.CenterStart,
    label: String = "rolling-reel",
    content: @Composable (T) -> Unit,
) {
    if (rememberMotionReduced()) {
        Box(modifier, contentAlignment = contentAlignment) { content(targetState) }
        return
    }
    val slideSpec = animationSpec.spec(visibilityThreshold = IntOffset(1, 1))
    val fadeSpec = animationSpec.spec<Float>()
    val containerSizeSpec = sizeSpec.spec(visibilityThreshold = IntSize(1, 1))
    AnimatedContent(
        targetState = targetState,
        modifier = modifier.clipToBounds(),
        contentAlignment = contentAlignment,
        transitionSpec = {
            val dir = if (direction(initialState, targetState) >= 0) 1 else -1
            (slideInVertically(slideSpec) { h -> dir * h } + fadeIn(fadeSpec)) togetherWith
                (slideOutVertically(slideSpec) { h -> -dir * h } + fadeOut(fadeSpec)) using
                SizeTransform(clip = true) { _, _ -> containerSizeSpec }
        },
        label = label,
    ) { state ->
        content(state)
    }
}

@Composable
private fun DigitSlot(
    digit: Char,
    style: TextStyle,
    color: Color,
    rollIn: Boolean,
    sign: () -> Int,
    slideSpec: FiniteAnimationSpec<IntOffset>,
    fadeSpec: FiniteAnimationSpec<Float>,
) {
    // rollIn：这一位是后来长出来的，先显示空白再滚到 digit。
    var shown by remember { mutableStateOf<Char?>(if (rollIn) null else digit) }
    LaunchedEffect(digit) { shown = digit }

    Box(Modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        // 隐形占位：决定这一位的宽高（等宽数字下每位一样宽）。
        Text(digit.toString(), Modifier.alpha(0f), color = color, style = style)
        AnimatedContent(
            targetState = shown,
            transitionSpec = {
                val s = sign()
                (slideInVertically(slideSpec) { h -> s * h } + fadeIn(fadeSpec)) togetherWith
                    (slideOutVertically(slideSpec) { h -> -s * h } + fadeOut(fadeSpec)) using
                    SizeTransform(clip = false)
            },
            contentAlignment = Alignment.Center,
            label = "rolling-digit",
        ) { value ->
            if (value != null) Text(value.toString(), color = color, style = style)
        }
    }
}

private class ComposedFlag { var value = false }

private class DirectionTracker {
    private var last: Double? = null
    private var sign = 1

    fun update(text: String, direction: RollDirection): Int {
        val value = parseRollingNumber(text)
        when (direction) {
            RollDirection.Up -> sign = 1
            RollDirection.Down -> sign = -1
            RollDirection.Auto -> {
                val previous = last
                if (value != null && previous != null && value != previous) sign = if (value > previous) 1 else -1
            }
        }
        if (value != null) last = value
        return sign
    }
}

private val FIRST_NUMBER_REGEX = Regex("-?\\d+(?:\\.\\d+)?")

internal fun parseRollingNumber(text: String): Double? =
    FIRST_NUMBER_REGEX.find(text)?.value?.toDoubleOrNull()

internal fun roundPercent(fraction: Float): Int =
    (fraction * 100f).roundToInt().coerceIn(0, 100)

@Preview(showBackground = true, name = "RollingNumber")
@Composable
private fun RollingNumberPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var step by remember { mutableIntStateOf(0) }
        val values = listOf(7, 42, 99, 100, 58, 3)
        val value = values[step % values.size]
        Column(Modifier.padding(16.dp)) {
            RollingNumber("$value%", style = MaterialTheme.typography.displaySmall)
            RollingNumber("$value 个模组", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Button(onClick = { step++ }) { Text("下一个") }
        }
    }
}
