package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

/**
 * 把一段懒加载的行画成一整块面板：背景在绘制阶段按可见行的位置画，滚动时不触发重组。
 * 首行、末行滚出屏幕后，对应的圆角也跟着移出去。面板左右各留 20dp。
 */
@Composable
fun Modifier.lazyRowsPanel(state: LazyListState, firstRow: Int, rowCount: Int): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    if (rowCount == 0) return this
    return drawBehind {
        val layout = state.layoutInfo
        val visible = layout.visibleItemsInfo.filter { it.index in firstRow until firstRow + rowCount }
        val first = visible.firstOrNull() ?: return@drawBehind
        val last = visible.last()
        val radius = 20.dp.toPx()
        val inset = 4.dp.toPx()
        val origin = -layout.viewportStartOffset
        val top = origin + first.offset - if (first.index == firstRow) inset else radius * 2
        val bottom = origin + last.offset + last.size + if (last.index == firstRow + rowCount - 1) inset else radius * 2
        val side = 20.dp.toPx()
        drawRoundRect(color, Offset(side, top), Size(size.width - side * 2, bottom - top), CornerRadius(radius))
    }
}
