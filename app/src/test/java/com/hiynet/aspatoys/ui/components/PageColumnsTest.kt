package com.hiynet.aspatoys.ui.components

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class PageColumnsTest {

    private fun spans(vararg full: Int, count: Int) = BooleanArray(count) { it in full }

    @Test
    fun blocksGoToTheShorterColumn() {
        val sides = PageColumns().assign(800, spans(0, count = 5), intArrayOf(56, 100, 300, 80, 80), gap = 16)
        assertArrayEquals(intArrayOf(FullSpan, 0, 1, 0, 0), sides)
    }

    @Test
    fun expandingARowKeepsEveryBlockInItsColumn() {
        val columns = PageColumns()
        val spans = spans(0, count = 4)
        val before = columns.assign(800, spans, intArrayOf(56, 100, 120, 80), gap = 16).copyOf()
        val after = columns.assign(800, spans, intArrayOf(56, 500, 120, 80), gap = 16)
        assertArrayEquals(before, after)
    }

    @Test
    fun aNewBlockStartsOver() {
        val columns = PageColumns()
        columns.assign(800, spans(0, count = 3), intArrayOf(56, 100, 100), gap = 16)
        assertArrayEquals(
            intArrayOf(FullSpan, FullSpan, 0, 1),
            columns.assign(800, spans(0, 1, count = 4), intArrayOf(56, 40, 100, 100), gap = 16),
        )
    }

    @Test
    fun fullWidthBlocksStartBelowBothColumns() {
        val sides = intArrayOf(FullSpan, 0, 1, FullSpan, 0)
        assertArrayEquals(intArrayOf(0, 66, 66, 276, 336), stackColumns(sides, intArrayOf(56, 100, 200, 50, 80), gap = 10))
    }

    @Test
    fun oneColumnIsAPlainStack() {
        val sides = IntArray(3) { FullSpan }
        assertArrayEquals(intArrayOf(0, 30, 60), stackColumns(sides, intArrayOf(20, 20, 20), gap = 10))
    }
}
