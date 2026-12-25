package com.hiynet.aspatoys.data.settings

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageUsageTest {
    @get:Rule val temp = TemporaryFolder()
    private val now = 1_700_000_000_000L

    private fun file(path: String, bytes: Int, ageMinutes: Long = 60) = File(temp.root, path).apply {
        parentFile!!.mkdirs()
        writeBytes(ByteArray(bytes))
        setLastModified(now - ageMinutes * 60_000)
    }

    private fun usage(own: Boolean = true) = StorageUsage(
        cacheDir = File(temp.root, "cache"),
        imageDirs = listOf(File(temp.root, "cache/market/covers")),
        downloadsDir = File(temp.root, "downloads"),
        ownsDownloads = own,
        now = { now },
    )

    @Test
    fun eachKindClearsOnlyItsOwnFiles() {
        val cover = file("cache/market/covers/a.webp", 100, ageMinutes = 0)
        val apk = file("cache/updates/apks/update.apk", 200)
        val zip = file("downloads/Mod-1.zip", 300)
        val part = file("downloads/.resume/x.part", 40)
        val note = file("downloads/readme.txt", 5)
        val profile = file("state/mod-profiles.json", 7)
        val usage = usage()
        assertEquals(listOf(100L, 340L, 200L), StorageKind.entries.map(usage::sizeOf))
        assertEquals(200L, usage.clear(StorageKind.TEMPORARY))
        assertTrue(cover.exists() && zip.exists() && !apk.exists())
        assertFalse(File(temp.root, "cache/updates").exists())
        assertEquals(340L, usage.clear(StorageKind.PACKAGES))
        assertFalse(zip.exists() || part.exists())
        assertEquals(100L, usage.clear(StorageKind.IMAGES))
        assertTrue(note.exists() && profile.exists())
        assertEquals(listOf(0L, 0L, 0L), StorageKind.entries.map(usage::sizeOf))
    }

    @Test
    fun filesInUseAreLeftAlone() {
        val busy = file("cache/contentpatcher/import.zip", 50, ageMinutes = 2)
        val downloading = file("downloads/New-2.zip", 60, ageMinutes = 1)
        assertEquals(0L, usage().clear(StorageKind.TEMPORARY) + usage().clear(StorageKind.PACKAGES))
        assertTrue(busy.exists() && downloading.exists())
    }

    @Test
    fun aSharedDownloadFolderKeepsOtherZips() {
        val someoneElses = file("downloads/照片.zip", 300)
        file("downloads/.resume/x.part", 40)
        assertEquals(40L, usage(own = false).clear(StorageKind.PACKAGES))
        assertTrue(someoneElses.exists())
    }
}
