package com.hiynet.aspatoys.ui.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RollingNumberTest {
    @Test
    fun parseRollingNumberExtractsOnlyFirstNumber() {
        assertEquals(2.0, parseRollingNumber("  第 2 / 10 页 · 共 88 个  "))
        assertEquals(42.5, parseRollingNumber("进度 42.5%"))
        assertEquals(-12.0, parseRollingNumber("-12 ms"))
        assertNull(parseRollingNumber("暂无数字"))
    }

    @Test
    fun roundPercentRoundsHalfUpAndClamps() {
        assertEquals(0, roundPercent(-0.15f))
        assertEquals(0, roundPercent(0f))
        assertEquals(55, roundPercent(0.554f))
        assertEquals(56, roundPercent(0.556f))
        assertEquals(100, roundPercent(1.25f))
    }
}
