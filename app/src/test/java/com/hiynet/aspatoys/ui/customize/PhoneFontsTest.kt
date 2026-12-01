package com.hiynet.aspatoys.ui.customize

import java.nio.ByteBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneFontsTest {
    @Test fun readsLocalizedNamesFromSelectedCollectionFace() {
        val b = ByteBuffer.allocate(220)
        b.putInt(0, 0x74746366)
        b.putInt(8, 2)
        b.putInt(12, 32)
        b.putInt(16, 64)
        b.putShort(68, 1)
        b.putInt(76, 0x6e616d65)
        b.putInt(84, 100)
        b.putInt(88, 90)
        b.putShort(102, 2)
        b.putShort(104, 30)
        var offset = 0
        for ((i, value) in listOf("Example", "黑体").withIndex()) {
            val row = 106 + 12 * i
            val name = value.toByteArray(Charsets.UTF_16BE)
            b.putShort(row, 3)
            b.putShort(row + 4, if (i == 0) 0x409 else 0x804)
            b.putShort(row + 6, 4)
            b.putShort(row + 8, name.size.toShort())
            b.putShort(row + 10, offset.toShort())
            b.position(130 + offset)
            b.put(name)
            offset += name.size
        }
        assertEquals(listOf("黑体", "Example"), PhoneFonts.faceNames(b, 1))
        assertTrue(PhoneFonts.faceNames(b, 0).isEmpty())
        b.putInt(88, 12)
        assertTrue(PhoneFonts.faceNames(b, 1).isEmpty())
    }
}
