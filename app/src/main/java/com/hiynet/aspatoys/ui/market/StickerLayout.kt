package com.hiynet.aspatoys.ui.market

/**
 * 列表行里的一排贴纸放得下几枚。放不全时要给「+N」留位置，[trailing] 是行尾「添加」按钮的宽度，单位都是像素。
 *
 * @param widths 每一枚的宽度，不含间距。
 * @param overflowWidth 「+N」的宽度，参数是 N。
 */
internal fun stickersThatFit(widths: List<Int>, gap: Int, available: Int, trailing: Int, overflowWidth: (Int) -> Int): Int {
    fun used(count: Int) = widths.take(count).sumOf { it + gap } + trailing
    if (used(widths.size) <= available) return widths.size
    for (count in widths.size - 1 downTo 1) {
        if (used(count) + overflowWidth(widths.size - count) + gap <= available) return count
    }
    return 0
}

/** 自动换行时前 [maxLines] 行能放下几枚；全放得下时返回总数。每枚后面都带着间距。 */
internal fun stickersInLines(widths: List<Int>, gap: Int, available: Int, maxLines: Int): Int {
    var line = 1
    var x = 0
    widths.forEachIndexed { index, width ->
        val step = width + gap
        if (x > 0 && x + step > available) {
            line++
            x = 0
            if (line > maxLines) return index
        }
        x += step
    }
    return widths.size
}

/** 自动换行时实际占几行，超过 [maxLines] 按 [maxLines] 算；一枚都没有时是 0。 */
internal fun stickerLineCount(widths: List<Int>, gap: Int, available: Int, maxLines: Int): Int {
    if (widths.isEmpty()) return 0
    return (1..maxLines).firstOrNull { stickersInLines(widths, gap, available, it) == widths.size } ?: maxLines
}
