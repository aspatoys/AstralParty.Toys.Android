package com.hiynet.aspatoys.data.loader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModStatePreserverTest {
    private val root = "/game/CesiumLoader"

    private fun fs() = InMemoryLoaderFs().apply {
        files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1)
        files["$root/mods/AutoThanksMod/AutoThanksMod.dll"] = byteArrayOf(1)
        files["$root/mods/AutoThanksMod/config.json"] = """{"enabled":true,"text":"谢谢"}""".toByteArray()
        files["$root/disabled_mods/TurnClockMod/TurnClockMod.dll"] = byteArrayOf(2)
        files["$root/disabled_mods/TurnClockMod/config.json"] = """{"seconds":30}""".toByteArray()
        files["$root/disabled_mods/OldFlat/OldFlat.dll"] = byteArrayOf(3)
        files["$root/disabled_mods/OldFlat/mod.cfg"] = "a=1".toByteArray()
        files.keys.toList().forEach { makeDirectories(it.substringBeforeLast('/')) }
    }

    @Test
    fun undoesStateAndConfigChangesMadeByAnUpdate() {
        val fs = fs()
        val preserver = ModStatePreserver(fs)
        val log = mutableListOf<String>()
        preserver.preserve(root, { log += it }) {
            // 模拟一次「不规矩」的更新：停用的模组被放回 mods/，配置被包内默认值覆盖，mod.cfg 丢失，还新增一个内置模组。
            fs.move("$root/disabled_mods/TurnClockMod", "$root/mods/TurnClockMod")
            fs.writeText("$root/mods/TurnClockMod/config.json", """{"seconds":10}""")
            fs.writeText("$root/mods/AutoThanksMod/config.json", """{"enabled":true}""")
            fs.delete("$root/disabled_mods/OldFlat/mod.cfg")
            fs.writeText("$root/mods/NewMod/NewMod.dll", "x")
        }
        assertTrue(fs.exists("$root/disabled_mods/TurnClockMod/TurnClockMod.dll"))
        assertFalse(fs.exists("$root/mods/TurnClockMod/TurnClockMod.dll"))
        assertEquals("""{"seconds":30}""", fs.readText("$root/disabled_mods/TurnClockMod/config.json"))
        assertEquals("""{"enabled":true,"text":"谢谢"}""", fs.readText("$root/mods/AutoThanksMod/config.json"))
        assertEquals("a=1", fs.readText("$root/disabled_mods/OldFlat/mod.cfg"))
        assertTrue("新增的内置模组保持安装器给的状态", fs.exists("$root/mods/NewMod/NewMod.dll"))
        assertTrue(log.any { it.contains("已继承") })
    }

    @Test
    fun untouchedStateNeedsNoFixes() {
        val fs = fs()
        val preserver = ModStatePreserver(fs)
        val snapshot = preserver.capture(root)
        assertEquals(3, snapshot.entries.size)
        assertEquals(0, preserver.restore(root, snapshot))
    }

    @Test
    fun failedOperationsStillRestoreAndRethrow() {
        val fs = fs()
        val error = runCatching {
            ModStatePreserver(fs).preserve(root, {}) {
                fs.writeText("$root/mods/AutoThanksMod/config.json", "{}")
                error("boom")
            }
        }.exceptionOrNull()
        assertEquals("boom", error?.message)
        assertEquals("""{"enabled":true,"text":"谢谢"}""", fs.readText("$root/mods/AutoThanksMod/config.json"))
    }
}
