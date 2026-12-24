package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.core.HttpCancelledException
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.MarketModSummary
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.ResourceSummary
import com.hiynet.aspatoys.data.mods.ModEntry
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
        assertEquals(RowAction.INSTALL, rowActionOf(item("", platforms = listOf("windows", "android"))))
    }

    @Test
    fun windowsOnlyModsCanBeInstalled() {
        val windows = rowActionOf(MarketListItem(MarketModSummary(id = "M", latestVersion = "1", platforms = listOf("windows")), "", true))
        assertEquals("可安装", windows.label)
        assertTrue(windows.clickable)
        val resource = ResourceListItem(ResourceSummary(id = "R", latestVersion = "1", platforms = listOf("windows")))
        assertEquals(RowAction.WINDOWS_ONLY, rowActionOf(resource))
        assertEquals(RowAction.INSTALLED, rowActionOf(resource.copy(installedVersion = "1")))
    }

    @Test
    fun aWindowsOnlyReleaseNeverReplacesAnAndroidOne() {
        val windows = listOf("windows")
        val both = listOf("windows", "android")
        fun action(installed: List<String>, latest: List<String>, version: String = "1.0.0", builtIn: Boolean = false) =
            rowActionOf(MarketListItem(MarketModSummary(id = "M", latestVersion = "2.0.0", platforms = latest), version, true, builtIn, installed))
        // 装着的能在手机上用（或没声明）：新版只支持 Windows 时不当成更新。
        assertEquals(RowAction.INSTALLED, action(installed = both, latest = windows))
        assertEquals(RowAction.INSTALLED, action(installed = listOf("android"), latest = windows))
        assertEquals(RowAction.INSTALLED, action(installed = emptyList(), latest = windows))
        // 装着的本来就是仅 Windows：照常更新，换成支持安卓的更可以。
        assertEquals(RowAction.UPDATE, action(installed = windows, latest = windows))
        assertEquals(RowAction.UPDATE, action(installed = windows, latest = both))
        assertEquals(RowAction.UPDATE, action(installed = both, latest = both))
        assertEquals(RowAction.INSTALLED, action(installed = windows, latest = windows, version = "2.0.0"))
        assertEquals(RowAction.BUILT_IN, action(installed = windows, latest = windows, builtIn = true))
    }

    @Test
    fun updateAllFollowsTheSameRule() {
        val windows = listOf("windows")
        fun entry(name: String, platforms: List<String> = emptyList(), version: String = "1.0") =
            ModEntry(name, "$name.dll", name, 1, 0, id = name, version = version, platforms = platforms)
        val catalog = listOf("WinToWin" to windows, "AndroidToWin" to windows, "UnknownToWin" to windows, "WinToBoth" to listOf("windows", "android"),
            "Plain" to emptyList(), "BuiltIn" to windows, "Deleting" to emptyList(), "Current" to windows)
            .associate { (id, platforms) -> id.lowercase() to MarketModSummary(id = id, latestVersion = "2.0", platforms = platforms) }
        val installed = listOf(entry("WinToWin", windows), entry("AndroidToWin", listOf("android")), entry("UnknownToWin"), entry("WinToBoth", windows),
            entry("Plain"), entry("BuiltIn", windows), entry("Deleting"), entry("Current", windows, "2.0"), entry("NotInMarket", windows))
        assertEquals(setOf("WinToWin", "WinToBoth", "Plain"), modUpdates(installed, setOf("Deleting"), catalog, setOf("builtin")).keys)
    }

    /** 目录是旧的、刚读到的最新版变成仅 Windows 时，安装前按同一条规则再拦一次；没装过的不拦。 */
    @Test
    fun theFreshlyReadVersionIsCheckedAgain() {
        fun item(version: String, platforms: List<String>) = MarketListItem(MarketModSummary(id = "M", latestVersion = "2.0"), version, true, installedPlatforms = platforms)
        assertFalse(item("1.0", emptyList()).accepts(listOf("windows")))
        assertTrue(item("1.0", listOf("windows")).accepts(listOf("windows")))
        assertTrue(item("", emptyList()).accepts(listOf("windows")))
    }

    @Test
    fun theWindowsTagMovesOutOfTheWayBeforeTheNameIsSqueezed() {
        assertEquals(TagPlace.BESIDE, windowsTagPlace(width = 700f, fontScale = 1f))
        assertEquals(TagPlace.DETAIL_LINE, windowsTagPlace(width = 312f, fontScale = 1f))
        assertEquals(TagPlace.OWN_LINE, windowsTagPlace(width = 312f, fontScale = 1.3f))
    }
}
