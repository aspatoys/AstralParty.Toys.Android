package com.hiynet.aspatoys.data.resources

import android.content.Context
import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ResourcePacksEditTest {
    private val id = "0f8fad5b-d9cb-469f-a165-70867728950e"

    private fun library(): Pair<ResourcePacks, File> {
        val root = Files.createTempDirectory("packs").toFile()
        val dir = File(root, id).apply { mkdirs() }
        File(dir, "name.txt").writeText("旧名字")
        File(dir, "a".repeat(32) + ".bundle").writeBytes(byteArrayOf(1))
        File(dir, "b".repeat(32) + ".bundle").writeBytes(byteArrayOf(2))
        return ResourcePacks(ContextWrapper(null as Context?), root) to root
    }

    @Test
    fun renameRemoveBundleAndDelete() {
        val (packs, root) = library()
        packs.rename(id, "  新名字 ")
        assertEquals("新名字", packs.list().single().name)

        packs.removeBundle(id, "a".repeat(32) + ".bundle")
        assertEquals(listOf("b".repeat(32) + ".bundle"), packs.list().single().bundles.map { it.name })
        // 最后一个替换包不能移除，只能删整个 MOD
        assertNotNull(runCatching { packs.removeBundle(id, "b".repeat(32) + ".bundle") }.exceptionOrNull())

        packs.delete(id)
        assertTrue(packs.list().isEmpty())
        assertFalse(File(root, id).exists())
    }

    @Test
    fun rejectsTraversalAndUnknownIds() {
        val (packs, _) = library()
        assertNotNull(runCatching { packs.removeBundle(id, "../name.txt") }.exceptionOrNull())
        assertNotNull(runCatching { packs.rename("../x", "y") }.exceptionOrNull())
        assertNotNull(runCatching { packs.delete("0f8fad5b-d9cb-469f-a165-000000000000") }.exceptionOrNull())
        assertNotNull(runCatching { packs.rename(id, " ") }.exceptionOrNull())
    }
}
