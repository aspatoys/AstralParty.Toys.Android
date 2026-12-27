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

    @Test
    fun redactSensitiveConfigProtectsCredentialsWhilePreservingHotkeysAndSettings() {
        val input = """
            {
              "Enabled": true,
              "ToggleKey": "F8",
              "SpeedUpKey": "Equals",
              "Language": "zh-Hans",
              "auth": "bearer-abc",
              "watchCode": "ROOM-998877",
              "ApiKey": "sk-12345",
              "key": "raw-secret"
            }
        """.trimIndent()

        val redacted = DiagnosticExporter.redactSensitiveConfig(input)

        assertTrue(redacted.contains("\"ToggleKey\": \"F8\""))
        assertTrue(redacted.contains("\"SpeedUpKey\": \"Equals\""))
        assertTrue(redacted.contains("\"Language\": \"zh-Hans\""))
        assertTrue(redacted.contains("\"auth\": \"[REDACTED]\""))
        assertTrue(redacted.contains("\"watchCode\": \"[REDACTED]\""))
        assertTrue(redacted.contains("\"ApiKey\": \"[REDACTED]\""))
        assertTrue(redacted.contains("\"key\": \"[REDACTED]\""))
        assertFalse(redacted.contains("bearer-abc"))
        assertFalse(redacted.contains("ROOM-998877"))
        assertFalse(redacted.contains("sk-12345"))
        assertFalse(redacted.contains("raw-secret"))
    }

    @Test
    fun collectModEntriesPackagesInventorySidecarsAndRedactedConfigsWithoutDlls() {
        val root = "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader"
        val fs = InMemoryLoaderFs()
        fs.makeDirectories("$root/mods/CombatOddsMod")
        fs.writeText("$root/mods/CombatOddsMod/CombatOddsMod.dll", "MZ_FAKE_DLL")
        fs.writeText("$root/mods/CombatOddsMod/CombatOddsMod.json", """{"name":"CombatOddsMod","version":"2.9.1","sdkVersion":"4.2.4"}""")
        fs.writeText("$root/mods/CombatOddsMod/config.json", """{"Enabled":true,"ToggleKey":"F6","token":"secret-tok"}""")

        fs.makeDirectories("$root/disabled_mods/CardSkinMod")
        fs.writeText("$root/disabled_mods/CardSkinMod/CardSkinMod.dll", "MZ_FAKE_DLL")
        fs.writeText("$root/disabled_mods/CardSkinMod/config.json", """{"Enabled":false,"ActiveSkin":"custom"}""")

        val entries = DiagnosticExporter.collectModEntries(root, fs).associateBy { it.path }

        assertTrue("summary must be emitted", "loader/mods-summary.txt" in entries)
        val summary = entries.getValue("loader/mods-summary.txt").bytes.toString(Charsets.UTF_8)
        assertTrue(summary.contains("CombatOddsMod [v2.9.1 sdk=4.2.4]"))
        assertTrue(summary.contains("CardSkinMod"))

        assertTrue("enabled sidecar included", "loader/mods/CombatOddsMod/CombatOddsMod.json" in entries)
        assertTrue("enabled config included", "loader/mods/CombatOddsMod/config.json" in entries)
        assertTrue("disabled config included", "loader/disabled_mods/CardSkinMod/config.json" in entries)
        assertFalse("dll binaries must be excluded", entries.keys.any { it.endsWith(".dll") })

        val combatCfg = entries.getValue("loader/mods/CombatOddsMod/config.json").bytes.toString(Charsets.UTF_8)
        assertTrue(combatCfg.contains("\"ToggleKey\":\"F6\""))
        assertTrue(combatCfg.contains("\"token\":\"[REDACTED]\""))
        assertFalse(combatCfg.contains("secret-tok"))
    }

    @Test
    fun stickerIdentityIsRemovedFromEveryEntry() {
        val id = "3f0c9a52-7d1e-4b53-9a1c-0d6c5b1e2f34"
        val binary = byteArrayOf(0x1f, 0x8b.toByte(), 0, 0xff.toByte())
        val entries = listOf(
            DiagnosticExporter.ZipEntryInput("summary.txt", "正常内容".toByteArray()),
            DiagnosticExporter.ZipEntryInput("logs/logcat-toys.txt", "x-forge-voter: $id\n再来 ${id.uppercase()}".toByteArray()),
            DiagnosticExporter.ZipEntryInput("raw.bin", binary),
        )
        val cleaned = DiagnosticExporter.redactIdentity(entries, id)
        assertEquals("正常内容", cleaned[0].bytes.toString(Charsets.UTF_8))
        assertEquals("x-forge-voter: [已隐藏]\n再来 [已隐藏]", cleaned[1].bytes.toString(Charsets.UTF_8))
        assertTrue(binary.contentEquals(cleaned[2].bytes))
        assertEquals(entries, DiagnosticExporter.redactIdentity(entries, null))
    }

    @Test
    fun operationsRetainsLastTranscriptEvenAfterPanelDismissed() {
        com.hiynet.aspatoys.ui.components.Operations.recordTranscript("安装资源「测试」v1.0\n正在写入内容包 11 / 5333\n—— 安装失败：提权通道已断开")
        val transcript = com.hiynet.aspatoys.ui.components.Operations.latestTranscript()
        assertTrue(transcript.orEmpty().contains("正在写入内容包 11 / 5333"))
        assertTrue(transcript.orEmpty().contains("提权通道已断开"))
    }
}
