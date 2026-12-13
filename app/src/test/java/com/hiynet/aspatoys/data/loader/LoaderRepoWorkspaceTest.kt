package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.data.mods.ModLayout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoaderRepoWorkspaceTest {
    @Test
    fun pendingOperationsNeverFollowAnotherPackagesRoot() {
        val fs = InMemoryLoaderFs()
        val a = ModLayout(File("package-a").absoluteFile)
        val b = ModLayout(File("package-b").absoluteFile)
        for (layout in listOf(a, b)) {
            fs.writeText("${layout.modsRoot.absolutePath}/Same/Same.dll", "same")
            fs.writeText(layout.modConfigFile("Same").absolutePath, "original")
        }
        var selected = a
        val repo = LoaderRepo({ selected }, File("."), fs)
        val entry = repo.scan().entries.single()
        selected = b
        repo.writeConfig("Same", "edited")
        assertEquals("original", fs.readText(b.modConfigFile("Same").absolutePath))
        assertEquals("edited", fs.readText(a.modConfigFile("Same").absolutePath))
        repo.deleteMod(entry)
        // LoaderFs 使用设备端分隔符；JVM 测试的 File 可能使用 Windows 分隔符。
        assertTrue(fs.exists("${b.modsRoot.absolutePath}/Same/Same.dll"))
        assertFalse(fs.exists("${a.modsRoot.absolutePath}/Same/Same.dll"))
    }

    @Test
    fun replacementDuringUndoWindowRequiresFreshConfirmation() {
        val fs = InMemoryLoaderFs()
        val layout = ModLayout(File("example").absoluteFile)
        val dll = "${layout.modsRoot.absolutePath}/Same/Same.dll"
        fs.writeText(dll, "old")
        val repo = LoaderRepo({ layout }, File("."), fs)
        val entry = repo.scan().entries.single()
        fs.writeText(dll, "replacement")
        assertTrue(runCatching { repo.deleteMod(entry) }.isFailure)
        assertEquals(0, fs.deletes)
    }
}
