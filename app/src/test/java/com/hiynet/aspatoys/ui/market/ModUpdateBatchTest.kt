package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.core.HttpCancelledException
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
}
