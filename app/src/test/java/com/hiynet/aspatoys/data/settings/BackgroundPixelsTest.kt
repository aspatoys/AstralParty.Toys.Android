package com.hiynet.aspatoys.data.settings

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundPixelsTest {
    private val black = 0xFF000000.toInt()
    private val white = 0xFFFFFFFF.toInt()

    private fun edge(size: Int) = IntArray(size * size) { if (it % size < size / 2) black else white }

    @Test
    fun `flat colour stays flat, including the borders`() {
        val pixels = IntArray(30 * 20) { 0xFF336699.toInt() }
        BackgroundPixels.blur(pixels, 30, 20, 3f)
        assertTrue(pixels.all { it == 0xFF336699.toInt() })
    }

    @Test
    fun `more blur spreads a hard edge further`() {
        fun softness(sigma: Float) = edge(40).also { BackgroundPixels.blur(it, 40, 40, sigma) }.slice(20 * 40 until 21 * 40).count { it and 0xFF in 5..250 }
        assertEquals(0, softness(0f))
        val steps = listOf(0.4f, 1f, 2f, 4f).map(::softness)
        assertTrue("$steps", steps.zipWithNext().all { (a, b) -> b > a })
    }

    @Test
    fun `transparent pixels do not bleed their colour`() {
        val pixels = IntArray(20 * 20) { if (it % 20 < 10) 0x00FF0000 else white }
        BackgroundPixels.blur(pixels, 20, 20, 2f)
        assertTrue(pixels.filter { it ushr 24 > 0 }.all { it and 0xFFFFFF == 0xFFFFFF })
    }

    @Test
    fun `tone finds the extremes and ignores a lone speck`() {
        val cells = IntArray(100) { 0xFF808080.toInt() }
        cells[3] = white
        val tone = BackgroundTone.of(cells)
        assertEquals(0xFFFFFF, tone.lightest)
        assertEquals(0x808080, tone.light)
        assertEquals(0x808080, tone.darkest)
        // 透明的地方露出页面底色，不算亮也不算暗。
        assertEquals(BackgroundTone(0, 0, 0xFFFFFF, 0xFFFFFF), BackgroundTone.of(IntArray(4)))
    }

    @Test
    fun `tone reads back`() {
        val tone = BackgroundTone(0xFFEEDD, 0x102030, 0x000001, 0)
        assertEquals(tone, BackgroundTone.decode(tone.encode()))
        assertNull(BackgroundTone.decode("1,2,3"))
        assertNull(BackgroundTone.decode("x,y,z,w"))
    }

    @Test
    fun `blurring nothing changes nothing`() {
        val pixels = edge(8)
        BackgroundPixels.blur(pixels, 8, 8, 0f)
        assertArrayEquals(edge(8), pixels)
    }
}
