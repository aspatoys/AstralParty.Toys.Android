package com.hiynet.aspatoys.data.updates

import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import com.hiynet.aspatoys.data.loader.PayloadArchive
import com.hiynet.aspatoys.data.loader.PayloadBatch
import com.hiynet.aspatoys.data.loader.PayloadScript
import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ProcessStreamWriter
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ManagedBatchTest {
    @get:Rule val temp = TemporaryFolder()
    private val root = "./game/files/CesiumLoader"
    private val sdk = "sdk/CesiumLoader.SDK.dll"
    private val bootstrap = ManagedLoaderUpdate.BOOTSTRAP_RELATIVE
    private val legacy = listOf("disabled_mods/Foo.dll", "disabled_mods/Foo.json")
    private val names = listOf(sdk, "disabled_mods/Foo/Foo.dll", bootstrap, "installed.json")
    private val base get() = File(temp.root, root)

    @Test fun eightyFilesUseOneTransferAndOneDirectorySnapshotOnBothChannels() {
        val game = "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader"
        val mods = (1..19).map { "TestMod$it" }
        val paths = mods.flatMap { id ->
            listOf("$id.dll", "$id.json", "icons/hover.png", "icons/default.png").map { "mods/$id/$it" }
        } + listOf(sdk, "CesiumLoader-LICENSE.txt", bootstrap, "installed.json")
        val files = paths.associate { name -> "$game/$name" to temp.newFile().apply { writeText(name) } }
        val hashes = files.mapValues { GitHubUpdates.hash(it.value) }
        val flat = mods.flatMap { id ->
            listOf("mods", "disabled_mods").flatMap { side -> listOf("$game/$side/$id.dll", "$game/$side/$id.json") }
        }
        for (uid in listOf(0, 2000)) {
            var queries = 0
            var transfers = 0
            val owner = LoaderOwnership(exec = { queries++; if (it == "id -u") uid.toString() else "10331 1078" })
            val batch = PayloadBatch(InMemoryLoaderFs(), game, owner, { 1L }, { queries++; "\u0000" }, true) { script, stream ->
                transfers++
                assertEquals(uid == 0, "chown 10331:1078" in script)
                assertTrue("trap finish EXIT" in script)
                assertEquals(80 * 1024 + 1024, stream.readBytes().size)
                "READY 80\n" + paths.indices.joinToString("\n") { "OK $it" }
            }
            batch.update(files, hashes, flat)
            assertEquals(1, transfers)
            assertEquals(if (uid == 0) 4 else 3, queries + transfers)
        }
    }

    @Test fun snapshotMapsDisabledResourcesAndLeavesConflictsAlone() {
        val game = "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader"
        assertEquals(game, PayloadBatch.normalizeRoot(game.replace("/sdcard", "/storage/emulated/0")))
        val files = listOf(sdk, "mods/Foo/Foo.dll", "mods/Foo/res/x", "mods/Both/Both.dll").associateWith { temp.newFile() }
        val pkg = ManagedLoaderUpdate.Package("4.5.3", files, listOf("Foo", "Both"))
        val memory = InMemoryLoaderFs()
        val batch = PayloadBatch(memory, game, LoaderOwnership(exec = { "2000" }), { 1L }, {
            "$game/disabled_mods/Foo.dll\u0000$game/mods/Both/Both.dll\u0000$game/disabled_mods/Both.dll\u0000\u0000$game/mods/Both\u0000"
        }, existingOnly = true) { _, _ -> error("probe only") }
        val plan = ManagedLoaderUpdate(memory).plan(game, pkg, batch)
        assertEquals(listOf("Both"), plan.skipped)
        assertEquals(listOf(sdk, "disabled_mods/Foo/Foo.dll", "disabled_mods/Foo/res/x"), plan.files.keys.toList())
        assertEquals(listOf("mods/Foo.dll", "mods/Foo.json") + legacy, plan.legacy)
    }

    @Test fun rejectsEarlyIndexAndUnsafeLegacyPaths() {
        val script = PayloadScript(root, null)
        val digest = "a".repeat(64)
        assertThrows(IllegalArgumentException::class.java) {
            script.update(linkedMapOf("$root/installed.json" to digest, "$root/$sdk" to digest), emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            script.update(mapOf("$root/installed.json" to digest), listOf("$root/../other"))
        }
    }

    private fun runUpdate(inject: String = "", corrupt: Boolean = false): String {
        val sh = listOf("/bin/sh", "C:/Program Files/Git/bin/bash.exe").map(::File).firstOrNull { it.isFile }
        assumeTrue("POSIX shell unavailable", sh != null)
        for (name in legacy + listOf(sdk, bootstrap, "installed.json")) {
            File(base, name).apply { parentFile!!.mkdirs(); writeText("old:$name") }
        }
        val files = names.associate { name -> "$root/$name" to temp.newFile().apply { writeText("new:$name") } }
        val hashes = files.mapValues { GitHubUpdates.hash(it.value) }
        if (corrupt) files.getValue("$root/$bootstrap").writeText("wrong")
        val script = PayloadScript(root, null).update(hashes, legacy.map { "$root/$it" })
        val source = temp.newFile().apply {
            writeText("mv() {\n  printf '%s\\n' \"\$*\" >> ../moves\n$inject\n  command mv \"\$@\"\n}\n$script\n")
        }
        val child = ProcessBuilder(sh!!.absolutePath, source.name).directory(temp.root).start()
        return ProcessStreamWriter.writeBatch(child, PayloadArchive.fileStream(files.values))
    }

    private val failIndex = $$"""case "$*" in *stage/3\ ./installed.json) return 1;; esac"""
    private fun transactions() = base.listFiles()!!.filter { it.name.startsWith(".toys-loader-update-") }
    private fun assertRestored() {
        for (name in legacy + listOf(sdk, bootstrap, "installed.json")) {
            assertEquals("old:$name", File(base, name).readText())
        }
        assertFalse(File(base, names[1]).exists())
        assertTrue(transactions().isEmpty())
    }

    @Test fun publishesIndexLastAfterLegacyBackups() {
        assertEquals("READY 4\nOK 0\nOK 1\nOK 2\nOK 3", runUpdate().trim())
        val moves = File(base.parentFile, "moves").readLines()
        assertTrue(moves.first().startsWith("./disabled_mods/Foo.dll "))
        assertTrue(moves.last().endsWith("stage/3 ./installed.json"))
        for (name in names) assertEquals("new:$name", File(base, name).readText())
        for (name in legacy) assertFalse(File(base, name).exists())
        assertTrue(transactions().isEmpty())
    }

    @Test fun corruptedStageNeverBacksUpOrPublishes() {
        try { runUpdate(corrupt = true); fail("expected hash failure") }
        catch (e: IllegalStateException) { assertTrue(e.message.orEmpty(), e.message!!.contains("SHA-256")) }
        assertFalse(File(base.parentFile, "moves").exists())
        assertRestored()
    }

    @Test fun failedIndexRestoresBootstrapSdkAndLegacyAndRemovesNewFiles() {
        try { runUpdate(failIndex); fail("expected publish failure") }
        catch (e: IllegalStateException) { assertTrue(e.message.orEmpty(), e.message!!.contains("mv ./installed.json")) }
        assertRestored()
    }

    @Test fun finalVerificationFailureAlsoRollsBackIndex() {
        val damage = $$"""case "$*" in *stage/3\ ./installed.json) echo damaged > ./sdk/CesiumLoader.SDK.dll;; esac"""
        try { runUpdate(damage); fail("expected post-publish failure") }
        catch (e: IllegalStateException) { assertTrue(e.message.orEmpty(), e.message!!.contains("SHA-256")) }
        assertRestored()
    }

    @Test fun failedRestoreKeepsTransactionAndReportsDirectory() {
        val failRestore = $$"""case "$*" in *backup/./sdk/CesiumLoader.SDK.dll\ ./sdk/*) return 1;; esac"""
        try { runUpdate("$failIndex\n$failRestore"); fail("expected rollback failure") }
        catch (e: IllegalStateException) {
            val tx = transactions().single()
            assertTrue(e.message.orEmpty(), e.message!!.contains(tx.name))
            assertEquals("old:$sdk", File(tx, "backup/$sdk").readText())
            assertEquals("old:$bootstrap", File(base, bootstrap).readText())
        }
    }
}
