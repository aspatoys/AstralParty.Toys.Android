package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.core.HttpCancelledException
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.MarketModSummary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ModUpdateBatchTest {
    private fun run(vararg mods: String, update: suspend (String) -> Unit) =
        runBlocking { updateEach(mods.toList(), { it }) { _, mod -> update(mod) } }

    @Test
    fun oneFailureDoesNotStopTheRest() {
        val visited = mutableListOf<String>()
        val summary = run("甲", "乙", "丙") {
            visited += it
            check(it != "乙") { "哈希不符。" }
        }
        assertEquals(listOf("甲", "乙", "丙"), visited)
        assertEquals(listOf("甲", "丙"), summary.done)
        assertEquals(listOf("乙" to "哈希不符。"), summary.failed)
        assertFalse(summary.success)
        assertEquals("已更新 2 个，1 个没完成。乙：哈希不符。", summary.text())
    }

    @Test
    fun cancellingStopsAtTheCurrentMod() {
        val visited = mutableListOf<String>()
        val summary = run("甲", "乙", "丙") {
            visited += it
            if (it == "乙") throw HttpCancelledException()
        }
        assertEquals(listOf("甲", "乙"), visited)
        assertTrue(summary.cancelled)
        assertEquals("已取消，已更新 1 个。", summary.text())
    }

    @Test
    fun leavingTheWorkspaceIsNotReportedAsAFailure() {
        assertThrows(CancellationException::class.java) { run("甲") { throw CancellationException("工作区已切换") } }
    }

    @Test
    fun successTextNamesASingleMod() {
        assertEquals("「甲」已更新。完全重启游戏后生效。", run("甲") {}.text())
        assertEquals("已更新 2 个模组。完全重启游戏后生效。", run("甲", "乙") {}.text())
    }

    @Test
    fun installingSaysInstalledNotUpdated() {
        fun install(vararg mods: String, step: suspend (String) -> Unit) =
            runBlocking { updateEach(mods.toList(), { it }, "安装") { _, mod -> step(mod) } }.text()
        assertEquals("「甲」已安装。完全重启游戏后生效。", install("甲") {})
        assertEquals("已取消，没有写入加载器。", install("甲") { throw HttpCancelledException() })
        assertEquals("已安装 1 个，1 个没完成。乙：哈希不符。", install("甲", "乙") { check(it == "甲") { "哈希不符" } })
        assertFalse("更新" in install("甲", "乙") {})
    }

    @Test
    fun theVerbAndTheRowButtonFollowWhatIsInstalled() {
        fun item(installed: String, latest: String = "2.0.0", platforms: List<String> = emptyList(), builtIn: Boolean = false) =
            MarketListItem(MarketModSummary(id = "M", latestVersion = latest, platforms = platforms), installed, true, builtIn)
        assertEquals("安装", MarketController.installVerb(listOf(item(""))))
        assertEquals("更新", MarketController.installVerb(listOf(item("1.0.0"), item("1.5.0"))))
        assertEquals(RowAction.INSTALL, rowActionOf(item("")))
        assertEquals(RowAction.UPDATE, rowActionOf(item("1.0.0")))
        assertEquals(RowAction.INSTALLED, rowActionOf(item("2.0.0")))
        assertEquals(RowAction.BUILT_IN, rowActionOf(item("1.0.0", builtIn = true)))
        val windows = rowActionOf(item("", platforms = listOf("windows")))
        assertEquals(RowAction.UNSUPPORTED, windows)
        assertFalse(windows.clickable)
        assertEquals(RowAction.INSTALL, rowActionOf(item("", platforms = listOf("windows", "android"))))
    }
}
