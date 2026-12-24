package com.hiynet.aspatoys.ui.settings

import com.hiynet.aspatoys.data.settings.OverlayGroup
import com.hiynet.aspatoys.data.settings.OverlayOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGeometryTest {

    private val options = OverlayOptions()
    private fun phone(options: OverlayOptions = this.options) = OverlayGeometry.of(1080, 2400, options)

    @Test
    fun phoneMatchesTheGame() {
        // 1920×1080 设计、横屏 20:9：逻辑高度 1080，倍数封顶 1.5。
        val g = phone()
        assertEquals(1080f, g.screenHeight, .01f)
        assertEquals(2400f, g.screenWidth, .01f)
        assertEquals(1.5f, g.unit, .001f)
        assertEquals(97.2f, g.blob, .01f)
        assertEquals(144f, g.railWidth, .01f)
        assertEquals(819f, g.railHeight, .01f)
        assertEquals(7, OverlayGeometry.Pages)
        val compressed = OverlayGeometry.fitRailUnit(1.5f, 420f)
        assertEquals(420f, (16 + 56 + 18 + 7 * 56 + 6 * 8 + 16) * compressed, .01f)
        assertEquals(g.railHeight - 16 * g.unit, g.navTop(7) + (7 * 56 + 6 * 8) * g.railUnit, .01f)
        assertEquals(600f, g.panelWidth, .01f)
        assertEquals(819f, g.panelHeight, .01f)
        // 默认大小时面板和长条等高，上下都对齐。
        assertEquals(130.5f, g.railTop, .01f)
        assertEquals(130.5f, g.panelTop, .01f)
        assertEquals(1080 * .18f, g.restY, .01f)
        assertFalse(g.onRight)
    }

    @Test
    fun orientationOfTheDisplayDoesNotMatter() {
        assertEquals(OverlayGeometry.of(2400, 1080, options).panelWidth, phone().panelWidth, .001f)
    }

    @Test
    fun sizeOnlyChangesThePanel() {
        val big = phone(options.copy(width = 1.6f, height = 1.6f))
        assertEquals(960f, big.panelWidth, .01f)
        // 高度封顶在屏幕减去上下边距。
        assertEquals(1044f, big.panelHeight, .01f)
        assertEquals(phone().blob, big.blob, .001f)
        assertEquals(phone().railHeight, big.railHeight, .001f)
    }

    @Test
    fun panelSharesTheCentreOfTheRail() {
        for (height in listOf(.65f, 1f, 1.25f, 1.6f)) {
            val g = phone(options.copy(height = height))
            assertEquals(g.railTop + g.railHeight / 2, g.panelTop + g.panelHeight / 2, .01f)
            // 再大也不会伸出屏幕，上下至少留 12 个设计单位。
            assertTrue(g.panelTop >= 18f - .01f)
            assertTrue(g.panelTop + g.panelHeight <= g.screenHeight - 18f + .01f)
        }
    }

    @Test
    fun tabletGetsATallerRail() {
        // 4:3 平板按宽度缩放，逻辑高度 1440。
        val g = OverlayGeometry.of(2048, 1536, options)
        assertEquals(1440f, g.screenHeight, .01f)
        assertEquals(927f, g.railHeight, .01f)
    }

    @Test
    fun savedPositionAndEdgeAreUsed() {
        val g = phone(options.copy(center = 1f, edge = "right"))
        assertTrue(g.onRight)
        // 不会贴到屏幕外面。
        assertEquals(1080 - 18 - 97.2f / 2, g.restY, .01f)
    }

    @Test
    fun rowsFollowTheGroups() {
        val groups = listOf(OverlayGroup("功能类", listOf("A", "Gone")), OverlayGroup("空的", listOf("Gone")), OverlayGroup("战斗", listOf("B")))
        val mods = listOf("a" to "甲", "B" to "乙", "C" to "丙", "CesiumOverlayMod" to "工具箱")
        assertEquals(
            listOf("功能类" to true, "甲" to false, "战斗" to true, "乙" to false, "其他" to true, "丙" to false),
            overlayPreviewRows(groups, mods).map { it.text to it.heading },
        )
        // 没有任何分组时是一个平铺的列表，没有「其他」标题。
        assertEquals(listOf("甲", "乙", "丙"), overlayPreviewRows(emptyList(), mods).map { it.text })
    }

    @Test
    fun rowsStillShowBeforeTheModListLoads() {
        assertEquals(listOf("功能类", "隐藏 HUD", "MyMod"), overlayPreviewRows(listOf(OverlayGroup("功能类", listOf("HideHudMod", "MyMod"))), emptyList()).map { it.text })
    }
}
