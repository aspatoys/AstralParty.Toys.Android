package com.hiynet.aspatoys.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class FastScrollerTest {
    @Test
    fun headerAndDynamicItemsDoNotShiftTheDragAnchor() {
        assertEquals(0f, scrollFraction(6, 6, 20, true))
        assertEquals(0f, scrollFraction(2, 6, 20, true))
        for (header in listOf(6, 8, 16)) {
            for (row in 0..19) {
                val fraction = scrollFraction(header + row, header, 20, true)
                assertEquals(row, scrollIndex(fraction, 20))
            }
        }
        assertEquals(1f, scrollFraction(21, 6, 20, false))
        assertEquals(0, scrollIndex(1f, 1))
        assertEquals(0f, scrollFraction(0, 0, 0, false))
    }
}
