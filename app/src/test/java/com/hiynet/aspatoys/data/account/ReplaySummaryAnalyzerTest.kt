package com.hiynet.aspatoys.data.account

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

class ReplaySummaryAnalyzerTest {

    private fun frame(cmdId: Int, payload: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(6 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(cmdId.toShort())
        buf.putInt(payload.size)
        buf.put(payload)
        return buf.array()
    }

    private fun concat(vararg chunks: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (c in chunks) out.write(c)
        return out.toByteArray()
    }

    private fun buildHero(
        heroId: Int,
        gold: Int = 0,
        monsterType: Int = 0,
        totalDamage: Int = 0,
        earnedGold: Int = 0,
        buffs: Map<Long, Int> = emptyMap(),
        selectRelics: List<Int> = emptyList(),
    ): ByteArray = ProtoWriter().apply {
        writeFixed32Field(2, heroId)
        for ((uid, bid) in buffs) {
            val b = ProtoWriter().apply {
                writeFixed64Field(1, uid)
                writeFixed32Field(2, bid)
            }.toByteArray()
            val entry = ProtoWriter().apply {
                writeFixed64Field(1, uid)
                writeBytesField(2, b)
            }.toByteArray()
            writeBytesField(4, entry)
        }
        if (gold != 0) writeFixed32Field(7, gold)
        if (totalDamage != 0 || earnedGold != 0) {
            val cond = ProtoWriter().apply {
                if (totalDamage != 0) writeFixed32Field(2, totalDamage)
                if (earnedGold != 0) writeFixed32Field(13, earnedGold)
            }.toByteArray()
            writeBytesField(47, cond)
        }
        if (monsterType != 0) writeVarintField(49, monsterType.toLong())
        for (rid in selectRelics) {
            val entry = ProtoWriter().apply {
                writeFixed32Field(1, rid)
                writeBoolField(2, true)
            }.toByteArray()
            writeBytesField(52, entry)
        }
    }.toByteArray()

    private fun buildEntity(id: Long, nick: String, hero: ByteArray): ByteArray = ProtoWriter().apply {
        writeFixed64Field(1, id)
        if (nick.isNotEmpty()) writeBytesField(2, nick.toByteArray())
        writeBytesField(10, hero)
    }.toByteArray()

    @Test
    fun replayWebUrlsHandleCnAbroadAndInvalidIds() {
        assertEquals(
            "https://replay.astralparty.org/replay/123456789",
            ReplaySummaryAnalyzer.replayWebUrl("123456789", "china"),
        )
        assertEquals(
            "https://replay.astralparty.org/replay/123456789?cdn=JpProd",
            ReplaySummaryAnalyzer.replayWebUrl(" 123456789 ", "abroad"),
        )
        assertNull(ReplaySummaryAnalyzer.replayWebUrl("", "china"))
        assertNull(ReplaySummaryAnalyzer.replayWebUrl("abc-123", "china"))
    }

    @Test
    fun analyzesPveReplayWithEffectiveDamageSharedHpExclusionRelicsAndBoss() {
        val sharedBuffUid = 8888L
        val bossMonster = buildEntity(
            id = 9001L,
            nick = "",
            hero = buildHero(
                heroId = 1001,
                monsterType = 10, // PVE_BOSS
                buffs = mapOf(sharedBuffUid to 10131102), // 共享血量镜像 Buff
            ),
        )
        val initRoom = ProtoWriter().apply {
            writeFixed32Field(5, 81007) // MapId
            writeFixed32Field(36, 4) // PVE 合作
            writeFixed32Field(48, 4) // 极限
            writeFixed32Field(14, 1) // Round 1
            writeFixed64Field(30, 1700000000L) // StartTime
            writeBytesField(9, buildEntity(10001L, "<color=#fff>小芬</color>", buildHero(102)))
            writeBytesField(9, buildEntity(10002L, "星野", buildHero(104)))
            writeBytesField(10, bossMonster)
        }.toByteArray()
        val running1003 = ProtoWriter().apply { writeBytesField(1, initRoom) }.toByteArray()

        // 有效伤害 40（oriHp=40, realChangeHp=-60 -> 有效 40）
        val normalDmg = ProtoWriter().apply {
            writeFixed64Field(1, 10001L)
            val hp = ProtoWriter().apply {
                writeFixed64Field(1, 9001L)
                writeFixed32Field(3, 40)
                writeFixed32Field(5, -60)
                writeFixed64Field(9, 10001L)
            }.toByteArray()
            val eff = ProtoWriter().apply {
                writeFixed64Field(1, 9001L)
                writeBytesField(3, hp)
            }.toByteArray()
            writeBytesField(4, eff)
        }.toByteArray()

        // 共享血量镜像伤害 40（Cause=HeroBuff(7) + sharedBuffUid -> 必须排除）
        val mirrorDmg = ProtoWriter().apply {
            val cause = ProtoWriter().apply {
                writeVarintField(1, 7L)
                writeFixed64Field(3, sharedBuffUid)
            }.toByteArray()
            writeBytesField(2, cause)
            val hp = ProtoWriter().apply {
                writeFixed64Field(1, 9002L)
                writeFixed32Field(3, 100)
                writeFixed32Field(5, -40)
                writeFixed64Field(9, 10001L)
            }.toByteArray()
            val eff = ProtoWriter().apply {
                writeFixed64Field(1, 9002L)
                writeBytesField(3, hp)
            }.toByteArray()
            writeBytesField(4, eff)
        }.toByteArray()

        // 筹码选择 5212（带 Sn 去重，故意写两条相同 Sn）
        val pickPayload = ProtoWriter().apply {
            writeFixed64Field(1, 10001L)
            writeFixed32Field(2, 50001)
        }.toByteArray()
        val actionEntry = ProtoWriter().apply {
            writeFixed32Field(1, 5212)
            writeFixed64Field(2, 10001L)
            writeBytesField(3, pickPayload)
            writeFixed64Field(4, 777L)
        }.toByteArray()
        val predict1002 = ProtoWriter().apply {
            writeBytesField(2, actionEntry)
            writeBytesField(2, actionEntry) // 重复 Sn
        }.toByteArray()

        // 快照 1113：第 12 回合，玩家 10001 总伤害 120、共赚星币 450、剩余星币 120
        val finalRoom = ProtoWriter().apply {
            writeFixed32Field(5, 81007)
            writeFixed32Field(14, 12)
            writeBytesField(
                9,
                buildEntity(
                    10001L,
                    "小芬",
                    buildHero(102, gold = 120, totalDamage = 120, earnedGold = 450),
                ),
            )
            writeBytesField(
                9,
                buildEntity(
                    10002L,
                    "星野",
                    buildHero(104, gold = 80, totalDamage = 90, earnedGold = 300, selectRelics = listOf(50010)),
                ),
            )
            writeBytesField(10, bossMonster)
        }.toByteArray()
        val snapshot1113 = ProtoWriter().apply {
            writeFixed64Field(1, 10001L)
            writeBytesField(2, finalRoom)
        }.toByteArray()

        // 结算 1016：PVE 胜利、耗时 15 分 30 秒、版本 3.3.0-2.0.0
        val finish1016 = ProtoWriter().apply {
            writeFixed64Field(2, 1L) // PVE winner > 0 => 胜利
            writeFixed64Field(3, 1700000930L) // +930s = 15:30
            writeBytesField(11, "99887766".toByteArray())
            writeBytesField(12, "3.3.0-2.0.0".toByteArray())
            writeFixed32Field(13, 4)
        }.toByteArray()

        val bytes = concat(
            frame(1003, running1003),
            frame(1040, normalDmg),
            frame(1040, mirrorDmg),
            frame(1002, predict1002),
            frame(1113, snapshot1113),
            frame(1016, finish1016),
        )

        val summary = ReplaySummaryAnalyzer.analyze(bytes)
        assertEquals("99887766", summary.replayId)
        assertEquals(81007, summary.mapId)
        assertTrue(summary.isPve)
        assertEquals(4, summary.difficulty)
        assertEquals("极限", ReplaySummaryAnalyzer.formatDifficulty(summary.difficulty, summary.isPve))
        assertEquals(12, summary.roundCount)
        assertEquals(930L, summary.durationSec)
        assertEquals("15:30", ReplaySummaryAnalyzer.formatDuration(summary.durationSec))
        assertEquals(1001, summary.bossMonsterId)
        assertEquals("3.3.0-2.0.0", summary.version)
        assertEquals(ReplayMatchOutcome.WIN, summary.resolveOutcome(10001L))

        val p1 = summary.targetPlayer(10001L)!!
        assertEquals("小芬", p1.nickname)
        assertEquals(102, p1.heroId)
        assertEquals(120, p1.damage)
        assertEquals(40, p1.effectiveDamage) // 共享血量镜像伤害已排除
        assertEquals(450, p1.earnedGold)
        assertEquals(120, p1.finalGold)
        assertEquals(listOf(50001), p1.relicIds) // 重复 Sn 已去重

        val others = summary.otherPlayers(10001L)
        assertEquals(1, others.size)
        assertEquals(10002L, others[0].playerId)
        assertEquals(listOf(50010), others[0].relicIds)

        // JSON 缓存编解码往返校验
        val encoded = ReplaySummaryStore.encodeJson(summary)
        val decoded = ReplaySummaryStore.decodeJson(encoded)
        assertEquals(summary, decoded)
    }

    @Test
    fun matchesWindowsGoldenReportOnRealReplayWhenAvailable() {
        val replayFile = File(
            System.getProperty("user.home"),
            "AppData/LocalLow/feimo/AstralParty_CN/Temp/Replay/1794194752305153/1794194752305153",
        )
        Assume.assumeTrue("Local real replay fixture not present", replayFile.isFile)

        val gdDir = File("src/main/assets/account/gamedata")
        val monsterStr = AccountGameCatalog.parseStringTable(File(gdDir, "STRMonster.bin").readBytes())
        val monsters = AccountGameCatalog.parseMonsterTable(File(gdDir, "Monster.bin").readBytes(), monsterStr)

        val summary = ReplaySummaryAnalyzer.analyze(
            bytes = replayFile.readBytes(),
            isBossMonster = { id -> monsters[id]?.isBoss == true },
            fallbackReplayId = "1794194752305153",
        )

        assertEquals("1794194752305153", summary.replayId)
        assertEquals(82017, summary.mapId)
        assertEquals(4, summary.mapType)
        assertTrue(summary.isPve)
        assertEquals(3, summary.difficulty)
        assertEquals("疯狂", ReplaySummaryAnalyzer.formatDifficulty(summary.difficulty, summary.isPve))
        assertEquals(11, summary.roundCount)
        assertEquals(29 * 60L + 41L, summary.durationSec)
        assertEquals("29:41", ReplaySummaryAnalyzer.formatDuration(summary.durationSec))
        assertEquals("孩子王嘎呜", monsters[summary.bossMonsterId]?.name?.pick("zh-Hans"))
        assertEquals("3.3.0-1.0.0", summary.version)
        assertEquals(ReplayMatchOutcome.WIN, summary.resolveOutcome(1744079L))

        val p1 = summary.targetPlayer(1744079L)!!
        assertEquals("企鹅鹅大魔王", p1.nickname)
        assertEquals(102, p1.heroId)
        assertEquals(25, p1.damage)
        assertEquals(25, p1.effectiveDamage)
        assertEquals(113, p1.earnedGold)
        assertEquals(52, p1.finalGold)
        assertEquals(listOf(50016, 50036, 50025, 50015, 50078, 50083), p1.relicIds)

        val p2 = summary.targetPlayer(2201125L)!!
        assertEquals(38, p2.damage)
        assertEquals(36, p2.effectiveDamage)
        assertEquals(91, p2.earnedGold)
        assertEquals(22, p2.finalGold)
        assertEquals(listOf(50027, 50040, 50041, 50010, 50017, 50078, 50079), p2.relicIds)

        val p3 = summary.targetPlayer(3027986L)!!
        assertEquals(144, p3.damage)
        assertEquals(97, p3.effectiveDamage)
        assertEquals(133, p3.earnedGold)
        assertEquals(5, p3.finalGold)
        assertEquals(listOf(50027, 50040, 50013, 50041, 50017, 50009, 50007, 50008, 50022, 50010), p3.relicIds)

        val p4 = summary.targetPlayer(1612890L)!!
        assertEquals(551, p4.damage)
        assertEquals(304, p4.effectiveDamage)
        assertEquals(171, p4.earnedGold)
        assertEquals(76, p4.finalGold)
        assertEquals(listOf(50040, 50027, 50011, 50010, 50025, 50091, 50022, 50085, 50008), p4.relicIds)
    }
}
