package com.hiynet.aspatoys.ui.motion

import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme

/**
 * 交叉淡入切换（demo-03/05 的 BlurSwap / 位移淡入）：内容变化时旧内容上移淡出、新内容自下方 [yOffset] 淡入，
 * 同时缩放 0.985 → 1，过渡中途带一点模糊；容器尺寸用 smooth 弹簧过渡（demo-03 代码块高度连续变化）。
 *
 * - 模糊只在 Android 12（API 31）及以上生效（RenderEffect）；更低版本自动退化为纯位移淡入；
 * - [sequential] = true 时先出后进（原版 `AnimatePresence mode="wait"`），默认同时进行（交叉）；
 * - 减弱动画时直接替换内容，尺寸也不过渡。
 *
 * @param targetState 驱动切换的状态（变了才切换，用 equals 比较）。
 * @param durationMillis 淡入淡出时长，默认 [MotionDurations.Swap]（原版 `ease(.15)`）。
 */
@Composable
fun <T> BlurSwap(
    targetState: T,
    modifier: Modifier = Modifier,
    yOffset: Dp = 4.dp,
    blurRadius: Dp = 4.dp,
    sequential: Boolean = false,
    durationMillis: Int = MotionDurations.Swap,
    contentAlignment: Alignment = Alignment.TopStart,
    label: String = "blur-swap",
    content: @Composable (T) -> Unit,
) {
    val reduced = rememberMotionReduced()
    val offsetPx = with(LocalDensity.current) { yOffset.roundToPx() }
    val blurPx = with(LocalDensity.current) { blurRadius.toPx() }
    AnimatedContent(
        targetState = targetState,
        modifier = modifier,
        contentAlignment = contentAlignment,
        transitionSpec = {
            if (reduced) {
                EnterTransition.None togetherWith ExitTransition.None using SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() }
            } else {
                val enterDelay = if (sequential) durationMillis else 0
                val enter = fadeIn(tween(durationMillis, enterDelay, MotionEasing.Standard)) +
                    slideInVertically(tween(durationMillis, enterDelay, MotionEasing.Standard)) { offsetPx } +
                    scaleIn(tween(durationMillis, enterDelay, MotionEasing.Standard), initialScale = 0.985f)
                val exit = fadeOut(tween(durationMillis, easing = MotionEasing.Standard)) +
                    slideOutVertically(tween(durationMillis, easing = MotionEasing.Standard)) { -offsetPx } +
                    scaleOut(tween(durationMillis, easing = MotionEasing.Standard), targetScale = 0.985f)
                enter togetherWith exit using SizeTransform(clip = false) { _, _ ->
                    MotionSprings.Smooth.spec(IntSize(1, 1))
                }
            }
        },
        label = label,
    ) { state ->
        val blurAmount = transition.animateFloat(
            transitionSpec = {
                val delay = if (sequential && targetState == EnterExitState.Visible) durationMillis else 0
                tween(durationMillis, delayMillis = delay, easing = MotionEasing.Standard)
            },
            label = "blur-swap-blur",
        ) { if (it == EnterExitState.Visible) 0f else 1f }
        val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !reduced && blurPx > 0f) {
            Modifier.graphicsLayer {
                val r = blurAmount.value * blurPx
                renderEffect = if (r > 0.5f) BlurEffect(r, r, TileMode.Decal) else null
            }
        } else Modifier
        Box(blurModifier) { content(state) }
    }
}

@Preview(showBackground = true, name = "BlurSwap")
@Composable
private fun BlurSwapPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var index by remember { mutableIntStateOf(0) }
        val texts = listOf("Shizuku 已授权，可以直接安装。", "Root 模式：首次使用需要在授权弹窗里允许。\n安装完成后建议重启游戏。")
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BlurSwap(index) { i -> Text(texts[i % texts.size], style = MaterialTheme.typography.bodyMedium) }
            OutlinedButton(onClick = { index++ }) { Text("切换") }
        }
    }
}
