package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.data.mods.InstalledMods
import com.hiynet.aspatoys.data.mods.ModLayout
import com.hiynet.aspatoys.installer.LoaderOwnership
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 两段合并脚本都在真正的 POSIX shell 里跑，文件也是真的。 */
class ModBatchScriptTest {
    @get:Rule val temp = TemporaryFolder()
    private val shell = listOf("/bin/sh", "C:/Program Files/Git/bin/bash.exe").map(::File).firstOrNull { it.isFile }
    private val root get() = temp.root.resolve("loader")
    private val posixRoot get() = root.absolutePath.replace('\\', '/')

    @Before fun needsShell() = assumeTrue("POSIX shell unavailable", shell != null)

    private fun run(script: String): String {
        val source = temp.newFile().apply { writeText(script) }
        val process = ProcessBuilder(shell!!.absolutePath, source.name).directory(temp.root).start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        val errors = process.errorStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(errors, 0, process.waitFor())
        return output
    }

    private fun file(path: String, text: String = "x") = root.resolve(path).apply { parentFile.mkdirs() }.writeText(text)
    private fun exists(path: String) = root.resolve(path).exists()
    private fun move(vararg moves: ModMove): Set<String> = ModMoveScript.parse(moves.toList(), run(ModMoveScript.build(posixRoot, moves.toList(), null)))

    @Test
    fun movesPlainModsBothWaysInOneRun() {
        file("mods/A/A.dll"); file("mods/A/config.json", "a"); file("mods/A/assets/pic.png")
        file("disabled_mods/B 模组's/B.dll"); file("mods/C/C.dll")
        val done = move(ModMove("A", "A", false), ModMove("B 模组's", "B", true))
        assertEquals(setOf("A", "B 模组's"), done)
        assertEquals("a", root.resolve("disabled_mods/A/config.json").readText())
        assertTrue(exists("disabled_mods/A/assets/pic.png"))
        assertTrue(exists("mods/B 模组's/B.dll"))
        assertFalse(exists("mods/A"))
        assertTrue(exists("mods/C/C.dll"))
    }

    @Test
    fun leavesAnythingUnusualAlone() {
        // 两边都有、只有配置没有主体、旧平铺 DLL、根本没装、已经在那一边。
        file("mods/Both/Both.dll"); file("disabled_mods/Both/Both.dll")
        file("mods/Bare/config.json")
        file("mods/Flat/Flat.dll"); file("disabled_mods/Flat.dll")
        file("disabled_mods/There/There.dll")
        val done = move(
            ModMove("Both", "Both", false), ModMove("Bare", "Bare", false), ModMove("Flat", "Flat", false),
            ModMove("Gone", "Gone", true), ModMove("There", "There", false), ModMove("../evil", "evil", true),
        )
        assertEquals(emptySet<String>(), done)
        assertTrue(exists("mods/Both/Both.dll") && exists("disabled_mods/Both/Both.dll"))
        assertTrue(exists("mods/Bare/config.json") && exists("mods/Flat/Flat.dll") && exists("disabled_mods/There/There.dll"))
    }

    @Test
    fun missingTargetFolderIsCreatedAndOwnersAreChecked() {
        file("mods/A/A.dll")
        assertEquals(setOf("A"), move(ModMove("A", "A", false)))
        // 能改属主的通道：chown 没成功就不能搬，留给逐个处理的那条路报错。
        val script = ModMoveScript.build(posixRoot, listOf(ModMove("A", "A", true)), LoaderOwnership.Ids(10331, 1078))
        assertTrue(script.contains("chown -R 10331:1078"))
        assertFalse(script.contains("chmod"))
        assertEquals(emptySet<String>(), ModMoveScript.parse(listOf(ModMove("A", "A", true)), run(script)))
        assertTrue(exists("disabled_mods/A/A.dll"))
    }

    @Test
    fun onlyExplicitConfirmationsCount() {
        val moves = listOf(ModMove("A", "A", true), ModMove("B", "B", true))
        assertEquals(setOf("B"), ModMoveScript.parse(moves, "noise\nOK 1\nOK 9\nOK x\n"))
        assertEquals(emptySet<String>(), ModMoveScript.parse(moves, null))
    }

    @Test
    fun scanReadsBothFoldersAndMatchesTheFileByFileScan() {
        file("mods/A/A.dll", "12345"); file("mods/A/A.json", "{\n  \"id\": \"mod.a\", \"name\": \"甲\", \"version\": \"1.2.0\"\n}\n")
        file("mods/NoSidecar/NoSidecar.dll"); file("mods/OnlyConfig/config.json")
        file("mods/Old.dll", "ab"); file("mods/Old.json", """{"name":"旧"}""")
        file("disabled_mods/A/A.dll", "stale"); file("disabled_mods/Off/Off.dll"); file("disabled_mods/Off/Off.json", """{"version":"3"}""")
        val scanned = ModScanScript.parse(run(ModScanScript.build("$posixRoot/mods", "$posixRoot/disabled_mods")))!!
        val fs = object : LoaderFs by InMemoryLoaderFs() {
            override fun scanMods(modsRoot: String, disabledRoot: String) = scanned
        }
        val layout = ModLayout(root)
        val entries = InstalledMods.scanRemote(layout, fs)
        assertEquals(listOf("A", "NoSidecar", "Off", "Old"), entries.map { it.name })
        // 和直接读文件的那一套逐项对得上（时间精度到秒）。
        val direct = InstalledMods.scan(layout).sortedBy { it.name.lowercase() }
        fun comparable(list: List<com.hiynet.aspatoys.data.mods.ModEntry>) = list.map { it.copy(modifiedEpochMs = it.modifiedEpochMs / 1000) }
        assertEquals(comparable(direct), comparable(entries))
        assertEquals("甲", entries.first().displayName)
        assertTrue(entries.first().enabled)
    }

    @Test
    fun emptyOrMissingFoldersAreNotAnErrorButTruncatedOutputIs() {
        root.mkdirs()
        val output = run(ModScanScript.build("$posixRoot/mods", "$posixRoot/disabled_mods"))
        assertEquals(emptyList<ScannedMod>(), ModScanScript.parse(output))
        assertNull(ModScanScript.parse(null))
        assertNull(ModScanScript.parse("\u001EMA\n5 1\n{"))
    }
}
