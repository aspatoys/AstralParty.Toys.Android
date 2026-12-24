package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.ui.platform.LocalDensity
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

/** 普通页面的外框：竖向滚动，左右 20dp，块与块之间 16dp。[extraBottom] 用来给浮在底部的操作条留位置。 */
@Composable
fun ToysPage(
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    extraBottom: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val insets = rememberPageInsets(bottomInset)
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(bottom = insets.viewport)
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = insets.content + extraBottom),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}
