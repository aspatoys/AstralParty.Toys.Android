package com.hiynet.aspatoys.ui.customize

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionDurations
import com.hiynet.aspatoys.ui.motion.MotionEasing
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.theme.ToysShape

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
 * 多选时出现的操作条：「N 已选」加批量操作（demo-04）。已选数量按位滚动。
 * 出现和收起由外面的 `MotionExpandable` 负责，收起途中 [count] 已经是 0，继续显示最后的数字。
 */
@Composable
internal fun SelectionTopBar(count: Int, onClear: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var shown by remember { mutableIntStateOf(count) }
    SideEffect { if (count > 0) shown = count }
    Row(
        modifier
            .fillMaxWidth()
            .clip(ToysShape.Medium)
            .background(scheme.secondaryContainer)
            .heightIn(min = 52.dp)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RollingNumber("${if (count > 0) count else shown}", style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer)
        Text(" 个已选", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer)
        actions()
        TextButton(onClick = onClear) { Text("取消") }
    }
}
