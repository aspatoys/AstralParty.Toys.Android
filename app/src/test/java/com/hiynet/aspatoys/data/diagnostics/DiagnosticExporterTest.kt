package com.hiynet.aspatoys.data.diagnostics

import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class DiagnosticExporterTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun sanitizeEntryNameRejectsTraversalAndControlChars() {
        assertEquals("bootstrap-20261213-001122.log", DiagnosticExporter.sanitizeEntryName("bootstrap-20261213-001122.log"))
        assertNull(DiagnosticExporter.sanitizeEntryName(""))
        assertNull(DiagnosticExporter.sanitizeEntryName("."))
        assertNull(DiagnosticExporter.sanitizeEntryName(".."))
        assertNull(DiagnosticExporter.sanitizeEntryName("../secret.txt"))
        assertNull(DiagnosticExporter.sanitizeEntryName("nested/file.log"))
        assertNull(DiagnosticExporter.sanitizeEntryName("bad\\name.log"))
        assertNull(DiagnosticExporter.sanitizeEntryName("bad\u0000name.log"))
    }

    @Test
    fun clipTailKeepsRecentBytesAndAddsTruncationHeader() {
        val raw = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ".repeat(4).toByteArray(Charsets.UTF_8)
        val clipped = DiagnosticExporter.clipTail(raw, 80)

        assertEquals(80, clipped.size)
        val text = clipped.toString(Charsets.UTF_8)
        assertTrue(text.startsWith("[truncated: kept last 80 of ${raw.size} bytes]\n"))
        assertTrue(text.endsWith("XYZ"))
    }

    @Test
    fun collectRemoteLogEntriesCapsFileCountAndTotalBytes() {
        val root = "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader"
        val fs = InMemoryLoaderFs()
        fs.makeDirectories("$root/logs")
        fs.writeText("$root/logs/bootstrap-20261210-100000.log", "A".repeat(300))
        fs.writeText("$root/logs/bootstrap-20261211-100000.log", "B".repeat(300))
        fs.writeText("$root/logs/bootstrap-20261212-100000.log", "C".repeat(300))

        val collected = DiagnosticExporter.collectRemoteLogEntries(
            loaderRoot = root,
            fs = fs,
            maxFiles = 2,
            maxSingleBytes = 120,
            maxTotalBytes = 200,
        )

        assertEquals(2, collected.size)
        assertEquals("loader/logs/bootstrap-20261212-100000.log", collected[0].path)
        assertEquals("loader/logs/bootstrap-20261211-100000.log", collected[1].path)
        assertEquals(120, collected[0].bytes.size)
        assertEquals(80, collected[1].bytes.size)
        assertTrue(collected.sumOf { it.bytes.size } <= 200)
    }

    @Test
    fun writeZipAtomicCreatesValidArchiveAndRejectsInvalidEntryPath() {
        val archive = File(temp.root, "aspatoys-diagnostics-test.zip")
        DiagnosticExporter.writeZipAtomic(
            archive,
            listOf(
                DiagnosticExporter.ZipEntryInput("summary.txt", "hello diagnostics".toByteArray()),
                DiagnosticExporter.ZipEntryInput("loader/logs/boot.log", "ok".toByteArray()),
            ),
        )

        assertTrue(archive.isFile)
        assertFalse(File(temp.root, "${archive.name}.tmp").exists())
        ZipFile(archive).use { zip ->
            assertEquals("hello diagnostics", zip.getInputStream(zip.getEntry("summary.txt")).readBytes().toString(Charsets.UTF_8))
            assertEquals("ok", zip.getInputStream(zip.getEntry("loader/logs/boot.log")).readBytes().toString(Charsets.UTF_8))
        }

        val badTarget = File(temp.root, "bad.zip")
        assertThrows(IllegalArgumentException::class.java) {
            DiagnosticExporter.writeZipAtomic(
                badTarget,
                listOf(DiagnosticExporter.ZipEntryInput("../escape.txt", "nope".toByteArray())),
            )
        }
        assertFalse(badTarget.exists())
        assertFalse(File(temp.root, "${badTarget.name}.tmp").exists())
    }

    @Test
    fun pruneOldArchivesKeepsNewestFilesAndIgnoresOthers() {
        val dir = temp.newFolder("diag")
        val f1 = File(dir, "aspatoys-diagnostics-20261210-010000.zip").apply { writeText("1"); setLastModified(1000L) }
        val f2 = File(dir, "aspatoys-diagnostics-20261211-010000.zip").apply { writeText("2"); setLastModified(2000L) }
        val f3 = File(dir, "aspatoys-diagnostics-20261212-010000.zip").apply { writeText("3"); setLastModified(3000L) }
        val other = File(dir, "notes.txt").apply { writeText("keep") }

        DiagnosticExporter.pruneOldArchives(dir, keep = 2)

        assertFalse(f1.exists())
        assertTrue(f2.exists())
        assertTrue(f3.exists())
        assertTrue(other.exists())
    }
}
