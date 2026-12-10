package com.hiynet.aspatoys.data.mods

import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ModListFilterTest {
    private fun mod(
        name: String,
        displayName: String = "",
        id: String = name,
        author: String = "",
        description: String = "",
        enabled: Boolean = true,
        modifiedEpochMs: Long = 0L,
    ) = ModEntry(
        name = name,
        fileName = "$name.dll",
        directoryName = name,
        sizeBytes = 1024L,
        modifiedEpochMs = modifiedEpochMs,
        id = id,
        displayName = displayName,
        author = author,
        description = description,
        enabled = enabled,
        disabledFolder = !enabled,
    )

    private val sample = listOf(
        mod("SpeedHackMod", displayName = "变速", author = "yume", description = "游戏加速控制", enabled = true, modifiedEpochMs = 1_700_000_000_000L),
        mod("AlphaMod", displayName = "Alpha 助手", author = "alice", description = "PVE 统计面板", enabled = false, modifiedEpochMs = 1_730_000_000_000L),
        mod("ZetaMod", displayName = "Zeta 工具", author = "bob", description = "帧率解锁", enabled = true, modifiedEpochMs = 1_710_000_000_000L),
        mod("NoTimeMod", displayName = "Beta 皮肤", author = "charlie", description = "卡面皮肤", enabled = false, modifiedEpochMs = 0L),
    )

    @Test
    fun sortsByNameAscendingAndDescending() {
        val asc = ModListFilter.apply(sample, "", ModSort.NAME, ascending = true)
        assertEquals(listOf("AlphaMod", "NoTimeMod", "ZetaMod", "SpeedHackMod"), asc.map { it.name })

        val desc = ModListFilter.apply(sample, "", ModSort.NAME, ascending = false)
        assertEquals(listOf("SpeedHackMod", "ZetaMod", "NoTimeMod", "AlphaMod"), desc.map { it.name })
    }

    @Test
    fun sortsByTimeNewestAndOldestWithUnknownLast() {
        val newest = ModListFilter.apply(sample, "", ModSort.TIME, ascending = false)
        assertEquals(listOf("AlphaMod", "ZetaMod", "SpeedHackMod", "NoTimeMod"), newest.map { it.name })

        val oldest = ModListFilter.apply(sample, "", ModSort.TIME, ascending = true)
        assertEquals(listOf("SpeedHackMod", "ZetaMod", "AlphaMod", "NoTimeMod"), oldest.map { it.name })
    }

    @Test
    fun sortsByEnabledStatusWithAlphabeticalTieBreak() {
        val enabledFirst = ModListFilter.apply(sample, "", ModSort.STATUS, ascending = false)
        assertEquals(listOf("ZetaMod", "SpeedHackMod", "AlphaMod", "NoTimeMod"), enabledFirst.map { it.name })

        val disabledFirst = ModListFilter.apply(sample, "", ModSort.STATUS, ascending = true)
        assertEquals(listOf("AlphaMod", "NoTimeMod", "ZetaMod", "SpeedHackMod"), disabledFirst.map { it.name })
    }

    @Test
    fun searchesAcrossDisplayNameIdAuthorAndDescriptionWithMultiTerms() {
        assertEquals(
            listOf("AlphaMod"),
            ModListFilter.apply(sample, "alice pve", ModSort.NAME).map { it.name },
        )
        assertEquals(
            listOf("SpeedHackMod"),
            ModListFilter.apply(sample, "speedhack", ModSort.NAME).map { it.name },
        )
        assertEquals(
            listOf("NoTimeMod"),
            ModListFilter.apply(sample, "卡面", ModSort.NAME).map { it.name },
        )
        assertEquals(
            emptyList<String>(),
            ModListFilter.apply(sample, "不存在的关键词", ModSort.NAME).map { it.name },
        )
    }

    @Test
    fun scanRemotePopulatesModifiedEpochMsFromFileStats() {
        val base = InMemoryLoaderFs()
        val layout = ModLayout(File("/loader"))
        val modsRoot = layout.modsRoot.absolutePath
        base.writeText("$modsRoot/ModA/ModA.dll", "1234")
        base.writeText("$modsRoot/ModA/ModA.json", """{"id":"ModA","name":"模组 A"}""")
        val fs = object : com.hiynet.aspatoys.data.loader.LoaderFs by base {
            override fun fileStats(path: String): Pair<Long, Long> =
                base.fileSize(path) to 1_765_000_000_000L
        }

        val entry = InstalledMods.scanRemote(layout, fs).single()
        assertEquals(4L, entry.sizeBytes)
        assertEquals(1_765_000_000_000L, entry.modifiedEpochMs)
    }
}
