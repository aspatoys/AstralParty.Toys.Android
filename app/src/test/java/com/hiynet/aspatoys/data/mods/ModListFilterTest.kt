package com.hiynet.aspatoys.data.mods

import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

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
    fun sortsByNameAscendingAndDescendingWithChinesePinyin() {
        val asc = ModListFilter.apply(sample, "", ModSort.NAME, ascending = true)
        // 变速（B）按中文拼音排在 Alpha（A）之后、Zeta（Z）之前
        assertEquals(listOf("AlphaMod", "NoTimeMod", "SpeedHackMod", "ZetaMod"), asc.map { it.name })

        val desc = ModListFilter.apply(sample, "", ModSort.NAME, ascending = false)
        assertEquals(listOf("ZetaMod", "SpeedHackMod", "NoTimeMod", "AlphaMod"), desc.map { it.name })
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
        // 已启用组内按拼音：变速（B）在 Zeta（Z）前
        assertEquals(listOf("SpeedHackMod", "ZetaMod", "AlphaMod", "NoTimeMod"), enabledFirst.map { it.name })

        val disabledFirst = ModListFilter.apply(sample, "", ModSort.STATUS, ascending = true)
        assertEquals(listOf("AlphaMod", "NoTimeMod", "SpeedHackMod", "ZetaMod"), disabledFirst.map { it.name })
    }

    @Test
    fun indexLabelMatchesEachSortMode() {
        val zone = ZoneId.of("UTC")
        val nowMs = LocalDate.of(2026, 12, 13).atStartOfDay(zone).toInstant().toEpochMilli() + 3_600_000L

        assertEquals("A", ModListFilter.indexLabel(mod("AlphaMod", displayName = "Alpha 助手"), ModSort.NAME, nowMs, zone))
        assertEquals("B", ModListFilter.indexLabel(mod("SpeedHackMod", displayName = "变速"), ModSort.NAME, nowMs, zone))
        assertEquals("Z", ModListFilter.indexLabel(mod("CombatMod", displayName = "战斗概率"), ModSort.NAME, nowMs, zone))
        assertEquals("#", ModListFilter.indexLabel(mod("123Mod", displayName = "123 模组"), ModSort.NAME, nowMs, zone))

        assertEquals("已启用", ModListFilter.indexLabel(mod("A", enabled = true), ModSort.STATUS, nowMs, zone))
        assertEquals("已停用", ModListFilter.indexLabel(mod("B", enabled = false), ModSort.STATUS, nowMs, zone))

        val todayMs = LocalDate.of(2026, 12, 13).atStartOfDay(zone).toInstant().toEpochMilli()
        val weekMs = LocalDate.of(2026, 12, 9).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthMs = LocalDate.of(2026, 12, 1).atStartOfDay(zone).toInstant().toEpochMilli()
        val olderMs = LocalDate.of(2026, 10, 15).atStartOfDay(zone).toInstant().toEpochMilli()
        assertEquals("今天", ModListFilter.indexLabel(mod("T1", modifiedEpochMs = todayMs), ModSort.TIME, nowMs, zone))
        assertEquals("7 天内", ModListFilter.indexLabel(mod("T2", modifiedEpochMs = weekMs), ModSort.TIME, nowMs, zone))
        assertEquals("本月", ModListFilter.indexLabel(mod("T3", modifiedEpochMs = monthMs), ModSort.TIME, nowMs, zone))
        assertEquals("2026-10", ModListFilter.indexLabel(mod("T4", modifiedEpochMs = olderMs), ModSort.TIME, nowMs, zone))
        assertEquals("未知", ModListFilter.indexLabel(mod("T5", modifiedEpochMs = 0L), ModSort.TIME, nowMs, zone))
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
