package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight

/**
 * 把一段懒加载的行画成一整块面板：背景在绘制阶段按可见行的位置画，滚动时不触发重组。
 * 首行、末行滚出屏幕后，对应的圆角也跟着移出去。面板左右各留 20dp。[alpha] 在绘制时读，淡入淡出用。
 */
@Composable
fun Modifier.lazyRowsPanel(state: LazyListState, firstRow: Int, rowCount: Int, alpha: () -> Float = { 1f }): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    if (rowCount == 0) return this
    return drawBehind {
        val layout = state.layoutInfo
        val endExclusive = firstRow + rowCount
        var first: androidx.compose.foundation.lazy.LazyListItemInfo? = null
        var last: androidx.compose.foundation.lazy.LazyListItemInfo? = null
        for (item in layout.visibleItemsInfo) {
            if (item.index in firstRow until endExclusive) {
                if (first == null) first = item
                last = item
            }
        }
        val firstItem = first ?: return@drawBehind
        val lastItem = last ?: return@drawBehind
        val radius = 20.dp.toPx()
        val inset = 4.dp.toPx()
        val origin = -layout.viewportStartOffset
        val top = origin + firstItem.offset - if (firstItem.index == firstRow) inset else radius * 2
        val bottom = origin + lastItem.offset + lastItem.size + if (lastItem.index == endExclusive - 1) inset else radius * 2
        val side = 20.dp.toPx()
        drawRoundRect(color, Offset(side, top), Size(size.width - side * 2, bottom - top), CornerRadius(radius), alpha = alpha())
    }
}

/** [lazyRowsPanel] 的网格版：[keys] 是连成一块面板的那些条目，每个都占满一整行。左右边距由网格的 contentPadding 决定。 */
@Composable
fun Modifier.lazyGridPanel(state: LazyGridState, keys: List<Any>): Modifier {
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    if (keys.isEmpty()) return this
    val rows = remember(keys) { keys.toSet() }
    return drawBehind {
        val layout = state.layoutInfo
        var first: androidx.compose.foundation.lazy.grid.LazyGridItemInfo? = null
        var last: androidx.compose.foundation.lazy.grid.LazyGridItemInfo? = null
        for (item in layout.visibleItemsInfo) {
            if (item.key in rows) {
                if (first == null || item.offset.y < first.offset.y) first = item
                if (last == null || item.offset.y > last.offset.y) last = item
            }
        }
        val firstItem = first ?: return@drawBehind
        val lastItem = last ?: return@drawBehind
        val radius = 20.dp.toPx()
        val inset = 4.dp.toPx()
        val origin = -layout.viewportStartOffset
        val top = origin + firstItem.offset.y - if (firstItem.key == keys.first()) inset else radius * 2
        val bottom = origin + lastItem.offset.y + lastItem.size.height + if (lastItem.key == keys.last()) inset else radius * 2
        val side = 20.dp.toPx()
        drawRoundRect(color, Offset(side, top), Size(size.width - side * 2, bottom - top), CornerRadius(radius))
    }
}

/**
 * 一长串行画在同一块面板里，上面可以放几块普通内容（[headers]）。
 *
 * 行数多到不能一次组合时用它；几行以内用 [ToysGroup]。按住哪一行，浅灰底板就用弹簧滑到哪一行（demo-09）。
 * 行里用 [ToysLazyRow]，把 [row] 给的 modifier 和 onActive 传进去。
 */
@Composable
fun <T : Any> ToysLazyList(
    rows: List<T>,
    rowKey: (T) -> String,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    extraBottom: Dp = 20.dp,
    headers: List<@Composable () -> Unit> = emptyList(),
    row: @Composable (item: T, modifier: Modifier, onActive: (Boolean) -> Unit) -> Unit,
) {
    val insets = rememberPageInsets(bottomInset)
    var active by remember { mutableStateOf<String?>(null) }
    SlidingHighlightBox(
        selectedKey = active,
        modifier = modifier.fillMaxSize().padding(bottom = insets.viewport).clipToBounds().lazyRowsPanel(state, headers.size, rows.size),
        highlight = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.rowHighlight, ToysShape.Medium)) },
        spring = MotionSprings.Surface,
    ) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = insets.content + extraBottom),
        ) {
            headers.forEachIndexed { index, header ->
                item(key = "header:$index", contentType = "header") {
                    Box(Modifier.padding(horizontal = 20.dp).padding(bottom = 16.dp)) { header() }
                }
            }
            items(rows, key = { "row:" + rowKey(it) }, contentType = { "row" }) { item ->
                val key = rowKey(item)
                row(item, Modifier.padding(horizontal = 24.dp).highlightAnchor(key)) { pressed ->
                    if (pressed) active = key else if (active == key) active = null
                }
            }
        }
    }
}

/** [ToysLazyList] 里的一行。没有 [onClick] 时整行不可点，只当容器用。 */
@Composable
fun ToysLazyRow(
    modifier: Modifier,
    onActive: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    LaunchedEffect(pressed || focused) { onActive(pressed || focused) }
    DisposableEffect(Unit) { onDispose { onActive(false) } }
    Row(
        modifier
            .fillMaxWidth()
            .clip(ToysShape.Medium)
            .then(
                if (onClick == null) Modifier
                else Modifier.combinedClickable(interactions, indication = null, enabled = enabled, role = Role.Button, onLongClick = onLongClick, onClick = onClick),
            )
            .heightIn(min = 58.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

/** 行里的标题和一句说明，占满剩下的宽度。 */
@Composable
fun RowScope.ToysRowText(title: String, subtitle: String? = null, titleMaxLines: Int = 1, subtitleMaxLines: Int = 2, error: Boolean = false) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = titleMaxLines, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = subtitleMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
