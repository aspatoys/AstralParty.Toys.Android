package com.hiynet.aspatoys.data.market

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class StickerModelsTest {
    private val catalog = StickerCatalog(
        listOf(
            Sticker("UT_Item_Emoji_101_01", "/stickers/101/1.webp", "101", "帕露南", animated = false),
            Sticker("VEmoji_101_09", "/stickers/101/9.webp", "101", "帕露南", animated = true),
            Sticker("VEmoji_102_10", "/stickers/102/10.webp", "102", "芬妮", animated = true),
        ),
    )

    private fun find(category: StickerCategory, search: String = "", recent: List<String> = emptyList(), favorites: List<String> = emptyList()) =
        catalog.filter(category, search, recent, favorites).map { it.id.takeLast(6) }

    @Test
    fun `categories pick their own stickers in order`() {
        assertEquals(3, find(StickerCategory.All).size)
        assertEquals(listOf("101_01", "101_09"), find(StickerCategory.Group("101")))
        assertEquals(listOf("102_10", "101_01"), find(StickerCategory.Recent, recent = listOf("VEmoji_102_10", "gone", "UT_Item_Emoji_101_01")))
        assertTrue(find(StickerCategory.Favorites).isEmpty())
    }

    @Test
    fun `search needs every word and ignores the category`() {
        assertEquals(listOf("101_09"), find(StickerCategory.Favorites, "帕露南 动图"))
        assertEquals(listOf("101_01"), find(StickerCategory.All, " 静态  "))
        assertEquals(listOf("102_10"), find(StickerCategory.All, "vemoji 102"))
        assertEquals(listOf("101_09", "102_10"), find(StickerCategory.Group("101"), "ANIMATED"))
        assertTrue(find(StickerCategory.All, "芬妮 静态").isEmpty())
    }

    @Test
    fun `counts go up and down and vanish at zero`() {
        val state = StickerState("M", listOf(StickerCount("A", "a", 2, false), StickerCount("B", "b", 1, true)))
        assertEquals(StickerCount("A", "a", 3, true), state.with("A", "a", true).stickers.first())
        assertSame(state, state.with("B", "b", true))
        assertEquals(listOf("A"), state.with("B", "b", false).stickers.map { it.stickerId })
        assertEquals(listOf("C", "A", "B"), state.with("C", "c", true).stickers.map { it.stickerId })
        // 服务端数据不一致时也不会出现负数。
        assertTrue(StickerState("M", listOf(StickerCount("A", "a", 0, true))).with("A", "a", false).stickers.isEmpty())
    }

    @Test
    fun `targets ignore case but not kind`() {
        assertEquals(StickerTarget(StickerKind.MOD, "FontMod"), StickerTarget(StickerKind.MOD, "fontmod"))
        assertTrue(StickerTarget(StickerKind.MOD, "X") != StickerTarget(StickerKind.RESOURCE, "X"))
    }

    @Test
    fun `a middle full frame can be lifted out of an animated webp`() {
        fun le(value: Int, bytes: Int) = ByteArray(bytes) { (value shr (8 * it)).toByte() }
        fun chunk(tag: String, data: ByteArray) = tag.toByteArray() + le(data.size, 4) + data + ByteArray(data.size % 2)
        fun frame(x: Int, blend: Boolean, payload: Int) =
            chunk("ANMF", le(x, 3) + le(0, 3) + le(63, 3) + le(63, 3) + le(80, 3) + le(if (blend) 0 else 2, 1) + chunk("VP8L", ByteArray(3) { payload.toByte() }))
        fun file(body: ByteArray) = "RIFF".toByteArray() + le(body.size + 4, 4) + "WEBP".toByteArray() + body
        val header = chunk("VP8X", le(0x12, 4) + le(63, 3) + le(63, 3))
        val still = chunk("VP8X", le(0x10, 4) + le(63, 3) + le(63, 3))

        // 第 2 帧要叠在前一帧上，第 3 帧不满幅，都不能单独拿出来。
        val animated = file(header + frame(0, false, 1) + frame(0, false, 2) + frame(0, true, 3) + frame(4, false, 4))
        assertArrayEquals(file(still + chunk("VP8L", ByteArray(3) { 2 })), WebpFrames.middle(animated))
        assertNull(WebpFrames.middle(file(header + frame(0, true, 1))))
        assertNull(WebpFrames.middle(file(chunk("VP8L", ByteArray(3)))))
        for (length in animated.indices) WebpFrames.middle(animated.copyOf(length))
    }
}
