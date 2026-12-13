package com.hiynet.aspatoys.ui.customize

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.MotionDurations
import com.hiynet.aspatoys.ui.motion.MotionEasing
import com.hiynet.aspatoys.ui.motion.RollingNumber
import androidx.compose.ui.unit.IntOffset

/**
 * 多选勾选圈：未选是描边空心圆，选中后填主色，并像笔画一样把对勾从左到右「画」出来
 * （原版 demo-04 的 SVG `pathLength` 0→1，180ms）。取消时对勾倒着收回。
 *
 * 只在资源 MOD / 字体页的多选里用，所以留在本目录、不进公共动效库。
 */
@Composable
internal fun DrawnCheck(checked: Boolean, modifier: Modifier = Modifier) {
    val reduced = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (checked) scheme.primary else scheme.surface, label = "check-fill")
    val ring by animateColorAsState(if (checked) scheme.primary else scheme.outline, label = "check-ring")
    val mark = scheme.onPrimary
    val progress = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked, reduced) {
        val target = if (checked) 1f else 0f
        if (reduced) progress.snapTo(target) else progress.animateTo(target, tween(MotionDurations.Enter, easing = MotionEasing.Standard))
    }
    val path = remember { Path() }
    val measure = remember { PathMeasure() }
    val segment = remember { Path() }
    Canvas(modifier.size(22.dp)) {
        val stroke = 1.6.dp.toPx()
        drawCircle(fill)
        drawCircle(ring, radius = size.minDimension / 2 - stroke / 2, style = Stroke(stroke))
        val p = progress.value
        if (p <= 0f) return@Canvas
        // 原版 12×12 视窗里的对勾 M2.5 6.2 L5 8.7 L9.7 3.5，按画布等比放大。
        val unit = size.minDimension / 12f
        path.reset()
        path.moveTo(2.5f * unit, 6.2f * unit)
        path.lineTo(5f * unit, 8.7f * unit)
        path.lineTo(9.7f * unit, 3.5f * unit)
        measure.setPath(path, false)
        segment.reset()
        measure.getSegment(0f, measure.length * p, segment, true)
        drawPath(segment, mark, alpha = p.coerceIn(0f, 1f),
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/**
 * 多选顶栏：没选东西时显示 [idle]（列表标题、统计之类）；选中任意一项后平滑态变成
 * 「N 已选 + 批量操作」，背景从面板色过渡到次要容器色（原版 demo-04 的 Recent files → N selected）。
 * 已选数量用按位滚动数字，增减方向自动感知。
 */
@Composable
internal fun SelectionTopBar(
    count: Int,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    idle: @Composable RowScope.() -> Unit,
    actions: @Composable RowScope.() -> Unit,
) {
    val reduced = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val selecting = count > 0
    var lastSelection by remember { mutableIntStateOf(count) }
    SideEffect { if (selecting) lastSelection = count }
    val background by animateColorAsState(
        if (selecting) scheme.secondaryContainer else scheme.surfaceContainerLow, label = "selection-bar",
    )
    val content = if (selecting) scheme.onSecondaryContainer else scheme.onSurface
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(background).heightIn(min = 48.dp)
        .padding(horizontal = 12.dp, vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
        AnimatedContent(
            targetState = selecting,
            transitionSpec = {
                if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                else {
                    // 进入多选：新顶栏从下往上推入；退出时反向。
                    val dir = if (targetState) 1 else -1
                    val slide = MotionSprings.Spec360x30.spec(IntOffset(1, 1))
                    (slideInVertically(slide) { it / 2 * dir } + fadeIn(tween(MotionDurations.Fade))) togetherWith
                        (slideOutVertically(slide) { -it / 2 * dir } + fadeOut(tween(MotionDurations.Swap)))
                }
            },
            label = "selection-bar-content",
        ) { active ->
            val scroll = rememberScrollState()
            val row = if (active) Modifier.fillMaxWidth().horizontalScroll(scroll) else Modifier.fillMaxWidth()
            Row(row, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (active) {
                    RollingNumber("${if (selecting) count else lastSelection}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = scheme.onSecondaryContainer)
                    Text(" 已选", style = MaterialTheme.typography.titleMedium, color = content)
                    if (selecting) actions()
                    TextButton(onClick = onClear) { Text("取消") }
                } else idle()
            }
        }
    }
}
