package com.hiynet.aspatoys.data.account

import com.hiynet.aspatoys.data.market.MarketClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class AccountProtocolTest {

    @Test
    fun marketWebUrlsAreNormalizedAndEncoded() {
        assertEquals(
            "https://forge.hiynet.com/mods/AccountCredentialMod",
            MarketClient.modWebUrl("https://forge.hiynet.com/", "AccountCredentialMod"),
        )
        assertEquals(
            "https://forge.hiynet.com/resources/pack%20one",
            MarketClient.resourceWebUrl("https://forge.hiynet.com", "pack one"),
        )
    }

    @Test
    fun frameHeaderRoundTrips35BytesBigEndian() {
        val payload = byteArrayOf(0x08, 0x2A, 0x10, 0x01)
        val encoded = AccountTransport.encodeFrame(
            sessionId = 0x0102030405060708L,
            command = 5001,
            upsn = 101L,
            payload = payload,
            version1 = 2,
            version2 = 3,
            error = 0,
        )
        assertEquals(35 + payload.size, encoded.size)
        val decoded = AccountTransport.readFrame(ByteArrayInputStream(encoded))
        assertEquals(0x0102030405060708L, decoded.sessionId)
        assertEquals(5001, decoded.command)
        assertEquals(2, decoded.version1)
        assertEquals(3, decoded.version2)
        assertEquals(101L, decoded.upsn)
        assertEquals(0, decoded.error)
        assertTrue(payload.contentEquals(decoded.payload))
    }

    @Test
    fun credentialParsesAbroadJwtExpiryAndRejectsDev() {
        val jwtPayload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"sub":"123","exp":1700000000}""".toByteArray())
        val jwt = "eyJhbGciOiJIUzI1NiJ9.$jwtPayload.sig"

        val abroadInfo = ProtoWriter().apply {
            writeVarintField(1, 1L)
            writeBytesField(2, jwt.toByteArray())
        }.toByteArray()
        val connectBytes = ProtoWriter().apply {
            writeVarintField(2, 3L) // AuthType.Abroad
            writeBytesField(7, abroadInfo)
        }.toByteArray()
        val b64 = Base64.getEncoder().encodeToString(connectBytes)
        val json = """
            {
              "region": "abroad",
              "host": "game-int-01.star-engine.com",
              "port": 8800,
              "clientVersion": "3.3.0",
              "connectRequestBase64": "$b64",
              "protocolVersion1": 2,
              "protocolVersion2": 0,
              "protocolVersion3": 0
            }
        """.trimIndent()

        val cred = AccountCredentials.parse(123456L, json)
        assertEquals("abroad", cred.region)
        assertEquals(1700000000L, cred.jwtExpiresAtEpochSec)
        assertTrue(cred.summary(nowEpochSec = 1700000100L).jwtExpired)
        assertFalse(cred.summary(nowEpochSec = 1699999900L).jwtExpired)

        // Dev 凭据必须被拒绝
        val devConnect = ProtoWriter().apply {
            writeVarintField(2, 0L)
            writeBytesField(4, byteArrayOf(0x0A, 0x01, 0x61))
        }.toByteArray()
        val devJson = json.replace(b64, Base64.getEncoder().encodeToString(devConnect))
        try {
            AccountCredentials.parse(123456L, devJson)
            fail("Expected unsupported_auth for Dev credential")
        } catch (e: AccountQueryException) {
            assertEquals("unsupported_auth", e.reason)
        }
    }

    @Test
    fun parseConnectS2CDecodesPlayerAndZigZagCreateTime() {
        val roleCard = ProtoWriter().apply {
            writeFixed32Field(1, 101)
            writeFixed32Field(3, 5)
            writeFixed32Field(6, 42)
            writeBoolField(5, true)
        }.toByteArray()
        val roleMapEntry = ProtoWriter().apply {
            writeFixed32Field(1, 101)
            writeBytesField(2, roleCard)
        }.toByteArray()
        val winMapEntry = ProtoWriter().apply {
            writeFixed32Field(1, 81003)
            writeFixed32Field(2, 12)
        }.toByteArray()
        val credit = ProtoWriter().apply {
            writeFixed32Field(1, 7) // deduct 7 -> credit 93
        }.toByteArray()

        val createEpoch = 1700000000L
        val zigZagCreate = (createEpoch shl 1) xor (createEpoch shr 63)

        val playerBytes = ProtoWriter().apply {
            writeFixed64Field(1, 987654321L)
            writeBytesField(2, "星际测试员".toByteArray())
            writeBytesField(19, roleMapEntry)
            writeFixed32Field(25, 48)
            writeFixed32Field(26, 1200)
            writeVarintField(28, zigZagCreate)
            writeFixed64Field(47, 1730000000L)
            writeFixed32Field(66, 99)
            writeBytesField(80, winMapEntry)
            writeBytesField(99, credit)
        }.toByteArray()

        val connectS2C = ProtoWriter().apply {
            writeFixed64Field(2, 555666777L)
            writeBytesField(4, playerBytes)
        }.toByteArray()

        val parsed = AccountSession.parseConnectS2C(connectS2C)
        assertEquals(555666777L, parsed.sessionId)
        assertEquals(987654321L, parsed.player.id)
        assertEquals("星际测试员", parsed.player.nick)
        assertEquals(48, parsed.player.level)
        assertEquals(createEpoch, parsed.player.createTimeSec)
        assertEquals(7, parsed.player.deductScore)
        assertEquals(12, parsed.player.winMaps[81003])
        assertEquals(1, parsed.player.roles.size)
        assertEquals(101, parsed.player.roles[0].heroId)
        assertEquals(42, parsed.player.roles[0].fightCount)
        assertTrue(parsed.player.roles[0].breakthrough)
    }

    /** 任务条件 17 是各角色打完的场次，18 是胜场；字段号取自游戏的 `party.model.TaskInfo`。 */
    @Test
    fun characterWinsComeFromTheTaskCounters() {
        fun card(hero: Int, fights: Int) = ProtoWriter().apply {
            writeFixed32Field(1, hero)
            writeBytesField(2, ProtoWriter().apply { writeFixed32Field(1, hero); writeFixed32Field(6, fights) }.toByteArray())
        }.toByteArray()
        fun condition(type: Int, vararg counts: Pair<Int, Int>, keyed: Boolean = true) = ProtoWriter().apply {
            if (keyed) writeFixed32Field(1, type)
            writeBytesField(2, ProtoWriter().apply {
                writeFixed32Field(1, type)
                counts.forEach { (hero, count) ->
                    writeBytesField(2, ProtoWriter().apply { writeFixed32Field(1, count); writeFixed32Field(2, hero) }.toByteArray())
                }
            }.toByteArray())
        }.toByteArray()
        fun roles(vararg conditions: ByteArray): Map<Int, AccountRoleEntry> {
            val player = ProtoWriter().apply {
                writeBytesField(19, card(101, 42)); writeBytesField(19, card(102, 10)); writeBytesField(19, card(103, 0))
                writeBytesField(21, ProtoWriter().apply { writeFixed32Field(3, 1); conditions.forEach { writeBytesField(11, it) } }.toByteArray())
            }.toByteArray()
            return AccountSession.parsePlayer(ProtoReader(player)).roles.associateBy { it.heroId }
        }
        val stats = roles(condition(17, 101 to 40, 102 to 8), condition(18, 101 to 10, keyed = false), condition(99, 101 to 7))
        assertEquals(25.0, stats.getValue(101).winRatePercent!!, 1e-9)
        // 打过但没有胜场记录就是 0 胜；没用过的角色不写胜率。
        assertEquals(0.0, stats.getValue(102).winRatePercent!!, 1e-9)
        assertEquals(null, stats.getValue(103).winRatePercent)
        // 服务器完全没给这份统计时不猜。
        assertEquals(null, roles().getValue(101).winRatePercent)
    }

    @Test
    fun extractMapIdFromReplay1003Frame() {
        val room = ProtoWriter().apply {
            writeFixed32Field(5, 81007)
        }.toByteArray()
        val runningGame = ProtoWriter().apply {
            writeBytesField(1, room)
        }.toByteArray()

        val buf = ByteBuffer.allocate(6 + runningGame.size).order(ByteOrder.BIG_ENDIAN)
        buf.putShort(1003.toShort())
        buf.putInt(runningGame.size)
        buf.put(runningGame)
        assertEquals(81007, AccountSession.extractMapIdFromReplayPrefix(buf.array()))
    }

    @Test
    fun bundledGameDataBinsParseRealCharactersMapsAchievesLevels() {
        val dir = File("src/main/assets/account/gamedata")
        assertTrue("Expected bundled gamedata at ${dir.absolutePath}", dir.isDirectory)

        val charStr = AccountGameCatalog.parseStringTable(File(dir, "STRCharacter.bin").readBytes())
        val chars = AccountGameCatalog.parseCharacterTable(File(dir, "Character.bin").readBytes(), charStr)
        assertTrue("Expected >= 30 characters, got ${chars.size}", chars.size >= 30)
        assertNotNull(chars[101]?.pick("zh-Hans")?.takeIf { it.isNotBlank() })

        val mapStr = AccountGameCatalog.parseStringTable(File(dir, "STRMap.bin").readBytes())
        val maps = AccountGameCatalog.parseMapTable(File(dir, "Map.bin").readBytes(), mapStr)
        assertTrue("Expected >= 10 maps, got ${maps.size}", maps.size >= 10)

        val achStr = AccountGameCatalog.parseStringTable(File(dir, "STRAchieve.bin").readBytes())
        val achieves = AccountGameCatalog.parseAchieveTable(File(dir, "Achieve.bin").readBytes(), achStr)
        assertTrue("Expected >= 20 achieves, got ${achieves.size}", achieves.size >= 20)

        val levels = AccountGameCatalog.parsePlayerLevelTable(File(dir, "Player.bin").readBytes())
        assertTrue("Expected >= 50 player levels, got ${levels.size}", levels.size >= 50)

        val relicStr = AccountGameCatalog.parseStringTable(File(dir, "STRRelic.bin").readBytes())
        val relics = AccountGameCatalog.parseRelicTable(File(dir, "Relic.bin").readBytes(), relicStr)
        assertTrue("Expected >= 80 relics, got ${relics.size}", relics.size >= 80)
        assertTrue(relics.values.any { it.quality == AccountGameCatalog.RelicQuality.ORANGE })

        val monsterStr = AccountGameCatalog.parseStringTable(File(dir, "STRMonster.bin").readBytes())
        val monsters = AccountGameCatalog.parseMonsterTable(File(dir, "Monster.bin").readBytes(), monsterStr)
        assertTrue("Expected >= 30 monsters, got ${monsters.size}", monsters.size >= 30)
        assertTrue("Expected at least one boss monster", monsters.values.any { it.isBoss })
    }

    @Test
    fun parseConnectS2CDecodesPerCharacterWinRateFromTaskCondition1() {
        fun roleEntry(heroId: Int, fightCount: Int): ByteArray {
            val card = ProtoWriter().apply {
                writeFixed32Field(1, heroId)
                writeFixed32Field(3, 5)
                writeFixed32Field(6, fightCount)
            }.toByteArray()
            return ProtoWriter().apply {
                writeFixed32Field(1, heroId)
                writeBytesField(2, card)
            }.toByteArray()
        }

        fun condEntry(condType: Int, vararg heroCounts: Pair<Int, Int>): ByteArray {
            val condData = ProtoWriter().apply {
                writeFixed32Field(1, condType)
                for ((heroId, count) in heroCounts) {
                    val param = ProtoWriter().apply {
                        writeFixed32Field(1, count)
                        writeFixed32Field(2, heroId)
                    }.toByteArray()
                    writeBytesField(2, param)
                }
            }.toByteArray()
            return ProtoWriter().apply {
                writeFixed32Field(1, condType)
                writeBytesField(2, condData)
            }.toByteArray()
        }

        val taskBytes = ProtoWriter().apply {
            writeBytesField(11, condEntry(17, 102 to 353, 104 to 5, 115 to 1))
            writeBytesField(11, condEntry(18, 102 to 339, 115 to 1))
        }.toByteArray()

        val playerBytes = ProtoWriter().apply {
            writeFixed64Field(1, 12345L)
            writeBytesField(19, roleEntry(102, 353))
            writeBytesField(19, roleEntry(104, 5))
            writeBytesField(19, roleEntry(115, 0)) // 试玩角色：fightCount=0 但 doneCount=1
            writeBytesField(19, roleEntry(105, 0)) // 未出战角色
            writeBytesField(21, taskBytes)
        }.toByteArray()

        val connectS2C = ProtoWriter().apply {
            writeFixed64Field(2, 1L)
            writeBytesField(4, playerBytes)
        }.toByteArray()

        val rolesById = AccountSession.parseConnectS2C(connectS2C).player.roles.associateBy { it.heroId }

        val fenni = rolesById.getValue(102)
        assertEquals(353, fenni.effectiveFightCount)
        assertEquals(339, fenni.winCount)
        assertEquals(339 * 100.0 / 353.0, fenni.winRatePercent!!, 1e-4)

        val hoshino = rolesById.getValue(104)
        assertEquals(5, hoshino.effectiveFightCount)
        assertEquals(0, hoshino.winCount)
        assertEquals(0.0, hoshino.winRatePercent!!, 1e-4)

        val misaki = rolesById.getValue(115)
        assertEquals(1, misaki.effectiveFightCount)
        assertEquals(1, misaki.winCount)
        assertEquals(100.0, misaki.winRatePercent!!, 1e-4)

        val unused = rolesById.getValue(105)
        assertEquals(0, unused.effectiveFightCount)
        assertNull(unused.winCount)
        assertNull(unused.winRatePercent)
    }
}
