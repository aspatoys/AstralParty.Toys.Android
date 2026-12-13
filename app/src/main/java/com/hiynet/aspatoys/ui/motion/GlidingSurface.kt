package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme

/** [GlidingSurfaceColumn] 的作用域：既是 Column，又能给行挂 [highlightAnchor]。 */
interface GlidingSurfaceScope : SlidingHighlightScope, ColumnScope

private class GlidingSurfaceScopeImpl(
    highlight: SlidingHighlightScope,
    column: ColumnScope,
) : GlidingSurfaceScope, SlidingHighlightScope by highlight, ColumnScope by column

/**
 * 游走高亮底板列表（demo-09 手风琴）：选中 / 展开的那一行身后有一块圆角浅底，
 * 切换时底板以 340/32/m.95 弹簧在行间滑移，并随该行展开内容的高度自适应拉伸。
 *
 * 给每一行（整行，包括它的展开内容）挂 `Modifier.highlightAnchor(key)`；展开内容用 [MotionExpandable]，
 * 底板会跟着它的高度动画一起变高。适合设置分类列表、问题报告展开项、配置分节。
 *
 * 和 [SlidingHighlightBox] 一样，请放在滚动内容里面。
 *
 * @param selectedKey 当前选中 / 展开的行 key；null 时底板淡出。
 * @param color 底板颜色，默认 surfaceContainerHigh（跟随深浅色）。
 */
@Composable
fun GlidingSurfaceColumn(
    selectedKey: Any?,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    shape: Shape = RoundedCornerShape(16.dp),
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    spring: MotionSpring = MotionSprings.Surface,
    content: @Composable GlidingSurfaceScope.() -> Unit,
) {
    SlidingHighlightBox(
        selectedKey = selectedKey,
        modifier = modifier,
        highlight = { Box(Modifier.fillMaxSize().background(color, shape)) },
        spring = spring,
    ) {
        val highlightScope = this
        Column(verticalArrangement = verticalArrangement, horizontalAlignment = horizontalAlignment) {
            val scope = remember(highlightScope, this) { GlidingSurfaceScopeImpl(highlightScope, this) }
            scope.content()
        }
    }
}

/**
 * 弹簧展开 / 收起的内容区（demo-09 答案区）：高度 0→auto 用 [MotionSprings.Surface]，
 * 同时内容 0.16s 轻微下移淡入；收起时高度回弹收拢并淡出。减弱动画时直接显隐。
 */
@Composable
fun MotionExpandable(
    expanded: Boolean,
    modifier: Modifier = Modifier,
    spring: MotionSpring = MotionSprings.Surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reduced = rememberMotionReduced()
    val offsetPx = with(LocalDensity.current) { 6.dp.roundToPx() }
    AnimatedVisibility(
        visible = expanded,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else
            expandVertically(spring.spec(IntSize.VisibilityThreshold), expandFrom = Alignment.Top) +
                fadeIn(tween(MotionDurations.Fade, easing = MotionEasing.Standard)) +
                slideInVertically(tween(MotionDurations.Fade, easing = MotionEasing.Standard)) { -offsetPx },
        exit = if (reduced) ExitTransition.None else
            shrinkVertically(spring.spec(IntSize.VisibilityThreshold), shrinkTowards = Alignment.Top) +
                fadeOut(tween(MotionDurations.Fade, easing = MotionEasing.Standard)),
        label = "motion-expandable",
    ) {
        Column(content = content)
    }
}

/** 展开箭头旋转（demo-09 `rotate: 0 → 180`，snappy 弹簧）。减弱动画时直接转到位。 */
fun Modifier.rotateOnExpand(expanded: Boolean, degrees: Float = 180f): Modifier = composed {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) degrees else 0f,
        animationSpec = motionSpec(MotionSprings.Snappy),
        label = "expand-rotation",
    )
    graphicsLayer { rotationZ = rotation }
}

private val IntSize.Companion.VisibilityThreshold get() = IntSize(1, 1)

@Preview(showBackground = true, name = "游走高亮底板 + 手风琴")
@Composable
private fun GlidingSurfacePreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var open by remember { mutableStateOf<String?>("加载器") }
        val items = listOf(
            "加载器" to "检查 Shizuku / Root 权限，安装或更新加载器。",
            "悬浮窗" to "调整游戏内悬浮窗的分组、透明度和位置。",
            "背景" to "导入一张自己的图片作为应用背景。",
        )
        GlidingSurfaceColumn(open, Modifier.padding(12.dp)) {
            items.forEach { (title, body) ->
                val isOpen = open == title
                Column(
                    Modifier
                        .fillMaxWidth()
                        .highlightAnchor(title)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { open = if (isOpen) null else title }
                        .padding(14.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        ExpandChevron(Modifier.rotateOnExpand(isOpen))
                    }
                    MotionExpandable(isOpen) {
                        Text(body, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 预览 / 画廊用的向下箭头（项目没有引入 material-icons）。 */
@Composable
internal fun ExpandChevron(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.size(16.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.25f, size.height * 0.38f)
            lineTo(size.width * 0.5f, size.height * 0.62f)
            lineTo(size.width * 0.75f, size.height * 0.38f)
        }
        drawPath(path, color, style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round))
    }
}
