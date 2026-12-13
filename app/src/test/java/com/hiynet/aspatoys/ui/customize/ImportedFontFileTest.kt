package com.hiynet.aspatoys.ui.customize

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImportedFontFileTest {
    @get:Rule val temp = TemporaryFolder()
    private val digest = "a9".repeat(32)

    @Test
    fun acceptsOnlyContentNamedFontFilesWithinImports() {
        val root = temp.newFolder("font-imports")
        for (extension in listOf("ttf", "ttc", "otf")) {
            val name = "$digest.$extension"
            val file = File(root, name).apply { createNewFile() }
            assertEquals(file.canonicalFile, importedFontFile(root, name))
        }
    }

    @Test
    fun rejectsPathsTemporaryFilesAndDirectories() {
        val root = temp.newFolder("font-imports")
        val name = "$digest.ttf"
        File(root, name).mkdir()
        for (source in listOf(name, "../$digest.otf", "/system/fonts/$digest.ttc", ".", "..", "$digest.tmp", "test.ttf", "$name#0")) {
            assertThrows(IllegalArgumentException::class.java) { importedFontFile(root, source) }
        }
    }
}
