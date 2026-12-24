package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 页面底部要让开的高度，拆成两份：[viewport] 从可滚动区域外面减掉，[content] 加在滚动内容末尾。
 *
 * 平时全在 [content] 里，内容能从底栏下面滚过去；键盘弹出时换成 [viewport]，
 * 可滚动区域跟着变矮，正在输入的框才会自动滚到键盘上方。
 */
@Immutable
class ToysPageInsets internal constructor(val viewport: Dp, val content: Dp) {
    /** 懒加载列表的 contentPadding，边距和 [ToysPage] 一致。[extra] 是内容末尾额外留的空。 */
    fun listPadding(extra: Dp = 20.dp) = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = content + extra)
}

/** @param bottomInset 底栏或键盘占掉的高度，取两者中大的，由外壳给出。 */
@Composable
fun rememberPageInsets(bottomInset: Dp): ToysPageInsets {
    val keyboard = with(LocalDensity.current) { WindowInsets.ime.getBottom(this).toDp() }
    val typing = keyboard > 0.dp && keyboard >= bottomInset
    return remember(bottomInset, typing) {
        if (typing) ToysPageInsets(viewport = bottomInset, content = 0.dp) else ToysPageInsets(viewport = 0.dp, content = bottomInset)
    }
}

/** [ToysPage] 的作用域。 */
interface ToysPageScope {
    /** 宽屏分两栏时，让这一块横跨整页。第一块（顶栏）总是横跨，不用加。 */
    fun Modifier.fullWidth(): Modifier
}

private object ToysPageScopeImpl : ToysPageScope {
    override fun Modifier.fullWidth(): Modifier = layoutId(FullWidthBlock)
}

/**
 * 普通页面的外框：竖向滚动，左右 20dp，块与块之间 16dp。[extraBottom] 用来给浮在底部的操作条留位置。
 *
 * 横屏和平板上够宽时分成两栏。每一块在哪一栏第一次就定下来，之后展开、收起只推动同一栏里的内容，
 * 不会有别的块跳到另一边。
 */
@Composable
fun ToysPage(
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    extraBottom: Dp = 20.dp,
    content: @Composable ToysPageScope.() -> Unit,
) {
    val insets = rememberPageInsets(bottomInset)
    val columns = remember { PageColumns() }
    Layout(
        content = { ToysPageScopeImpl.content() },
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = insets.viewport)
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = insets.content + extraBottom),
    ) { blocks, constraints ->
        val gap = BlockGap.roundToPx()
        val width = constraints.maxWidth
        val half = (width - gap) / 2
        val spans = BooleanArray(blocks.size) { it == 0 || blocks[it].layoutId == FullWidthBlock }
        // 只有一块内容时分栏会空出半边，不分。
        val split = width >= TwoColumnWidth.roundToPx() && spans.count { !it } > 1
        val placed = blocks.mapIndexed { index, block ->
            block.measure(Constraints(maxWidth = if (split && !spans[index]) half else width))
        }
        val sides = if (split) columns.assign(width, spans, IntArray(placed.size) { placed[it].height }, gap) else IntArray(placed.size) { FullSpan }
        val tops = stackColumns(sides, IntArray(placed.size) { placed[it].height }, gap)
        val height = placed.indices.maxOfOrNull { tops[it] + placed[it].height } ?: 0
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            placed.forEachIndexed { index, block -> block.placeRelative(if (sides[index] == 1) half + gap else 0, tops[index]) }
        }
    }
}

/** 记住每一块放在哪一栏；块数、宽度或横跨关系变了才重新分。 */
internal class PageColumns {
    private var key: Pair<Int, List<Boolean>>? = null
    private var sides = IntArray(0)

    fun assign(width: Int, spans: BooleanArray, heights: IntArray, gap: Int): IntArray {
        val next = width to spans.toList()
        if (next != key) {
            key = next
            val bottoms = IntArray(2)
            sides = IntArray(spans.size) { index ->
                if (spans[index]) {
                    bottoms.fill(maxOf(bottoms[0], bottoms[1]) + heights[index] + gap)
                    FullSpan
                } else {
                    // 放进现在比较短的那一栏，一样高就放左边。
                    val side = if (bottoms[1] < bottoms[0]) 1 else 0
                    bottoms[side] += heights[index] + gap
                    side
                }
            }
        }
        return sides
    }
}

/** 按 [sides] 给的栏位往下排，返回每一块的上边位置。横跨的块从两栏里较低的那一边开始。 */
internal fun stackColumns(sides: IntArray, heights: IntArray, gap: Int): IntArray {
    val bottoms = IntArray(2)
    return IntArray(sides.size) { index ->
        val side = sides[index]
        val top = if (side == FullSpan) maxOf(bottoms[0], bottoms[1]) else bottoms[side]
        val bottom = top + heights[index] + gap
        if (side == FullSpan) bottoms.fill(bottom) else bottoms[side] = bottom
        top
    }
}

/** 横跨整页的块。 */
internal const val FullSpan = -1

private object FullWidthBlock

private val BlockGap = 16.dp

/** 内容区至少这么宽才分两栏。 */
private val TwoColumnWidth = 640.dp
