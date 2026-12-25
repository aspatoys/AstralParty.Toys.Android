package com.hiynet.aspatoys.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundFrameTest {
    private val phone = 1080f / 2400

    @Test
    fun `no saved frame means centred and covering`() {
        assertEquals(BackgroundFrame(), BackgroundFrame.decode(null))
        val wide = BackgroundFrame().crop(2000, 1000, phone)
        assertEquals(1000f, wide.height, 0.5f)
        assertEquals(450f, wide.width, 0.5f)
        assertEquals(775f, wide.left, 0.5f)
        val tall = BackgroundFrame().crop(500, 4000, phone)
        assertEquals(500f, tall.width, 0.5f)
        assertEquals((4000 - 500 / phone) / 2, tall.top, 0.5f)
    }

    @Test
    fun `crop always keeps the screen shape and never leaves the image`() {
        for (aspect in listOf(phone, 1 / phone, 1f, 0.75f)) for (x in listOf(0f, 0.2f, 1f)) for (y in listOf(0f, 0.7f, 1f)) for (zoom in listOf(1f, 1.7f, 5f)) {
            for ((w, h) in listOf(1600 to 900, 700 to 2000, 512 to 512)) {
                val crop = BackgroundFrame(x, y, zoom).crop(w, h, aspect)
                assertEquals(aspect, crop.width / crop.height, 0.01f)
                assertTrue(crop.left >= 0 && crop.top >= 0 && crop.left + crop.width <= w + 0.1f && crop.top + crop.height <= h + 0.1f)
            }
        }
    }

    @Test
    fun `turning the phone keeps the same centre when there is room`() {
        val frame = BackgroundFrame(0.5f, 0.4f, 2f)
        for (aspect in listOf(phone, 1 / phone)) {
            val crop = frame.crop(1500, 1500, aspect)
            assertEquals(750f, crop.left + crop.width / 2, 1f)
            assertEquals(600f, crop.top + crop.height / 2, 1f)
        }
    }

    @Test
    fun `dragging past the edge does not build up slack`() {
        val settled = BackgroundFrame(-3f, 0.5f, 1f).settled(2000, 1000, phone)
        assertEquals(225f / 2000, settled.centerX, 0.001f)
    }

    @Test
    fun `saved frame reads back, damaged text falls back`() {
        val frame = BackgroundFrame(0.25f, 0.75f, 2.5f)
        assertEquals(frame, BackgroundFrame.decode(frame.encode()))
        listOf("", "1,2", "a,b,c", "NaN,0.5,1", "0.5,0.5,1,9").forEach { assertEquals(BackgroundFrame(), BackgroundFrame.decode(it)) }
        assertEquals(BackgroundFrame(1f, 0f, 5f), BackgroundFrame.decode("7,-1,99"))
    }
}
