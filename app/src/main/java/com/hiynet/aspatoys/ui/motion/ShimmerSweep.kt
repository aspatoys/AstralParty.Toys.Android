package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme

/** 三关键帧（0 / 0.5 / 1）插值，每段套 [MotionEasing.Standard]，对应 framer 多值 keyframes + 单一 ease。 */
private fun keyframes3(progress: Float, a: Float, b: Float, c: Float): Float =
    if (progress < 0.5f) lerp(a, b, MotionEasing.Standard.transform(progress * 2f))
    else lerp(b, c, MotionEasing.Standard.transform((progress - 0.5f) * 2f))

/**
 * 复制扫光（demo-03 Copy 后代码块上掠过的一层淡色高光）：`trigger` 每变一次（且不为 null）就扫一次，首次组合不扫。
 *
 * 一整层横向渐变（两端 [edgeAlpha]、中间 [peakAlpha]）在 0.75s 内从 -20% → 5% → 25% 平移，
 * 不透明度 0 → 0.95 → 0，超出元素的部分被裁掉；画在内容**之上**、不拦截触摸。
 *
 * 用法：`var copies by remember { mutableIntStateOf(0) }`，复制成功时 `copies++`，
 * 日志框挂 `Modifier.shimmerSweep(copies, shape = MaterialTheme.shapes.medium)`；按钮文字 / 颜色态变自己做。
 *
 * 减弱动画时不扫（「已复制」的文字反馈照常）。
 *
 * @param color 高光色，默认 primary（跟随主题与深浅色）。原版是浅蓝 #BFDBFE 叠在白底。
 * @param shape 元素外形，扫光按它裁切（圆角卡片就传同样的圆角）。
 */
fun Modifier.shimmerSweep(
    trigger: Any?,
    color: Color = Color.Unspecified,
    shape: Shape = RectangleShape,
    edgeAlpha: Float = 0.07f,
    peakAlpha: Float = 0.24f,
    durationMillis: Int = MotionDurations.Sweep,
): Modifier = composed {
    val tint = color.takeOrElse { MaterialTheme.colorScheme.primary }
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
    drawWithContent {
        drawContent()
        val p = progress.value
        if (p <= 0f || p >= 1f) return@drawWithContent
        val opacity = keyframes3(p, 0f, 0.95f, 0f)
        val x = keyframes3(p, -0.2f, 0.05f, 0.25f) * size.width
        val brush = Brush.horizontalGradient(
            0f to tint.copy(alpha = edgeAlpha),
            0.5f to tint.copy(alpha = peakAlpha),
            1f to tint.copy(alpha = edgeAlpha),
            startX = x,
            endX = x + size.width,
        )
        val outline = shape.createOutline(size, layoutDirection, this)
        clipRect(left = x.coerceAtLeast(0f), right = (x + size.width).coerceAtMost(size.width)) {
            drawOutline(outline, brush, alpha = opacity)
        }
    }
}

@Preview(showBackground = true, name = "复制扫光")
@Composable
private fun ShimmerSweepPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var copies by remember { mutableIntStateOf(0) }
        val shape = RoundedCornerShape(12.dp)
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "[12:00:01] 安装加载器…\n[12:00:03] 校验通过\n[12:00:04] 完成",
                Modifier
                    .fillMaxWidth()
                    .shimmerSweep(copies, shape = shape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
                    .padding(12.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = { copies++ }) { Text(if (copies > 0) "已复制" else "复制日志") }
        }
    }
}
