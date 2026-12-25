package com.hiynet.aspatoys.data.account

import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class ReplayMatchOutcome {
    WIN,
    LOSS,
    UNKNOWN,
}

data class ReplayMatchPlayerSummary(
    val playerId: Long,
    val nickname: String,
    val heroId: Int,
    val teamId: Int,
    val damage: Int,
    val effectiveDamage: Int,
    val earnedGold: Int,
    val finalGold: Int,
    val kills: Int,
    val deaths: Int,
    val finalBossKill: Boolean,
    val relicIds: List<Int>,
)

data class ReplayMatchSummary(
    val replayId: String,
    val mapId: Int,
    val mapType: Int,
    val isPve: Boolean,
    val difficulty: Int,
    val hasFinish: Boolean,
    val winnerId: Long,
    val ranks: Map<Long, Int>,
    val roundCount: Int,
    val durationSec: Long,
    val bossMonsterId: Int,
    val version: String,
    val players: List<ReplayMatchPlayerSummary>,
) {
    fun targetPlayer(targetUid: Long): ReplayMatchPlayerSummary? =
        players.firstOrNull { it.playerId == targetUid }

    fun otherPlayers(targetUid: Long): List<ReplayMatchPlayerSummary> =
        players.filter { it.playerId != targetUid }

    fun resolveOutcome(targetUid: Long, fallbackRank: Int? = null): ReplayMatchOutcome {
        if (isPve) {
            if (!hasFinish) return ReplayMatchOutcome.UNKNOWN
            return if (winnerId > 0L) ReplayMatchOutcome.WIN else ReplayMatchOutcome.LOSS
        }
        val effectiveRank = fallbackRank?.takeIf { it > 0 } ?: ranks[targetUid]?.takeIf { it > 0 }
        if (effectiveRank != null) {
            return if (effectiveRank == 1) ReplayMatchOutcome.WIN else ReplayMatchOutcome.LOSS
        }
        if (!hasFinish || winnerId <= 0L) return ReplayMatchOutcome.UNKNOWN
        if (targetUid > 0L && winnerId == targetUid) return ReplayMatchOutcome.WIN
        val targetTeam = players.firstOrNull { it.playerId == targetUid }?.teamId ?: 0
        if (targetTeam > 0 && targetTeam.toLong() == winnerId) return ReplayMatchOutcome.WIN
        val anyMatchedWinner = players.any { it.playerId == winnerId || (it.teamId > 0 && it.teamId.toLong() == winnerId) }
        return if (anyMatchedWinner) ReplayMatchOutcome.LOSS else ReplayMatchOutcome.UNKNOWN
    }
}

/**
 * 纯 Kotlin 轻量全量回放摘要解析器（对齐 Windows Toys `ReplayAnalyzer` + `ReplayQuickAnalyzer` 核心口径）。
 *
 * 读取二进制帧序列 `[cmdId:int16 BE][len:int32 BE][payload]`：
 * - `1003 RunningGameS2C`：地图、模式、难度、开局时间、初始玩家与初始首领/Buff；
 * - `1113 ReplaySnapshotS2C`：最大回合、最终星币与累计赚取星币、首领与 Buff 跟踪；
 * - `1007 BattleS2C` / `1018 MonsterRefreshS2C` / `1040 UpdateHeroAttrS2C` / `1096 HeroSkillMoveEffectS2C`：
 *   精准统计有效伤害（含追击归属与排除共享血量 Boss `10131102`/`10141201` 镜像伤害）；
 * - `1002` / `5212`：记录选用筹码顺序；
 * - `1016 GameFinishS2C`：结算时间、胜负、名次、版本与逐玩家结算汇总兜底。
 */
object ReplaySummaryAnalyzer {

    private val ReplayIdRegex = Regex("^\\d{1,32}$")
    private val RichTextTagRegex = Regex("<[^>]+>")

    private const val CMD_PREDICT_ACTION = 1002
    private const val CMD_RUNNING_GAME = 1003
    private const val CMD_BATTLE = 1007
    private const val CMD_GAME_FINISH = 1016
    private const val CMD_MONSTER_REFRESH = 1018
    private const val CMD_UPDATE_HERO_ATTR = 1040
    private const val CMD_HERO_SKILL_MOVE_EFFECT = 1096
    private const val CMD_REPLAY_SNAPSHOT = 1113
    private const val CMD_SELECT_RELIC = 5212

    private const val CAUSE_SOURCE_HERO_BUFF = 7
    private const val CAUSE_SOURCE_BATTLE = 12

    private const val SHARED_HP_BUFF_LION = 10131102
    private const val SHARED_HP_BUFF_PLATFORM = 10141201

    private const val MONSTER_TYPE_BOSS = 2
    private const val MONSTER_TYPE_PVE_BOSS = 10

    private val PveMapTypes = setOf(4, 5, 6, 8, 12, 13, 14)

    fun isValidReplayId(replayId: String?): Boolean =
        !replayId.isNullOrBlank() && ReplayIdRegex.matches(replayId.trim())

    fun isPveMapType(mapType: Int): Boolean = mapType in PveMapTypes

    fun replayWebUrl(replayId: String?, region: String = "china"): String? {
        val clean = replayId?.trim().orEmpty()
        if (!ReplayIdRegex.matches(clean)) return null
        val suffix = if (region.equals("abroad", ignoreCase = true)) "?cdn=JpProd" else ""
        return "https://replay.astralparty.org/replay/$clean$suffix"
    }

    fun formatDifficulty(difficulty: Int, isPve: Boolean, language: String = "zh-Hans"): String {
        if (!isPve) return ""
        return when {
            language.startsWith("en", ignoreCase = true) -> when (difficulty) {
                0 -> "Normal"
                1 -> "Hard"
                2 -> "Nightmare"
                3 -> "Crazy"
                4 -> "Extreme"
                else -> if (difficulty >= 0) "Lv.$difficulty" else ""
            }
            language.startsWith("ja", ignoreCase = true) -> when (difficulty) {
                0 -> "普通"
                1 -> "困難"
                2 -> "悪夢"
                3 -> "狂気"
                4 -> "極限"
                else -> if (difficulty >= 0) "Lv.$difficulty" else ""
            }
            language.startsWith("zh-Hant", ignoreCase = true) -> when (difficulty) {
                0 -> "普通"
                1 -> "困難"
                2 -> "噩夢"
                3 -> "瘋狂"
                4 -> "極限"
                else -> if (difficulty >= 0) "Lv.$difficulty" else ""
            }
            else -> when (difficulty) {
                0 -> "普通"
                1 -> "困难"
                2 -> "噩梦"
                3 -> "疯狂"
                4 -> "极限"
                else -> if (difficulty >= 0) "Lv.$difficulty" else ""
            }
        }
    }

    fun formatDuration(durationSec: Long): String {
        if (durationSec <= 0L) return ""
        val hours = durationSec / 3600L
        val minutes = (durationSec % 3600L) / 60L
        val seconds = durationSec % 60L
        return if (hours > 0L) {
            "%02d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%02d:%02d".format(minutes, seconds)
        }
    }

    fun outcomeLabel(outcome: ReplayMatchOutcome, language: String = "zh-Hans"): String = when (outcome) {
        ReplayMatchOutcome.WIN -> when {
            language.startsWith("en", ignoreCase = true) -> "Victory"
            language.startsWith("ja", ignoreCase = true) || language.startsWith("zh-Hant", ignoreCase = true) -> "勝利"
            else -> "胜利"
        }
        ReplayMatchOutcome.LOSS -> when {
            language.startsWith("en", ignoreCase = true) -> "Defeat"
            language.startsWith("ja", ignoreCase = true) -> "敗北"
            language.startsWith("zh-Hant", ignoreCase = true) -> "失敗"
            else -> "失败"
        }
        ReplayMatchOutcome.UNKNOWN -> when {
            language.startsWith("en", ignoreCase = true) -> "Unknown"
            language.startsWith("ja", ignoreCase = true) -> "不明"
            else -> "未知"
        }
    }

    fun analyze(
        bytes: ByteArray,
        isBossMonster: (Int) -> Boolean = { false },
        fallbackReplayId: String = "",
    ): ReplayMatchSummary {
        var runningFrameIdx = -1
        var initialRoom: ParsedRoom? = null
        var finalRoom: ParsedRoom? = null
        val snapshotRooms = mutableListOf<ParsedRoom>()
        val refreshedMonsters = mutableListOf<ParsedRoomEntity>()
        var finish: ParsedFinish? = null

        val buffByUniqueId = HashMap<Long, Int>()
        val endedBattles = HashMap<Long, EndedBattle>()
        val effectiveDamageByPlayer = HashMap<Long, Int>()
        val selectedRelicsByPlayer = HashMap<Long, MutableList<Int>>()
        val seenActionSns = HashSet<Long>()
        val playerIds = HashSet<Long>()

        fun registerBuffs(buffs: Map<Long, Int>) {
            for ((uid, buffId) in buffs) {
                if (uid > 0L && buffId > 0) buffByUniqueId[uid] = buffId
            }
        }

        fun seedRoomBuffs(room: ParsedRoom) {
            for (p in room.players) registerBuffs(p.hero.buffs)
            for (m in room.monsters) registerBuffs(m.hero.buffs)
        }

        fun recordRelic(playerId: Long, relicId: Int) {
            if (playerId <= 0L || relicId <= 0) return
            selectedRelicsByPlayer.getOrPut(playerId) { mutableListOf() }.add(relicId)
        }

        fun processAttr(attr: ParsedUpdateHeroAttr) {
            for (eff in attr.effects) {
                registerBuffs(eff.buffs)
            }
            val isSharedHpMirror = attr.causeSource == CAUSE_SOURCE_HERO_BUFF &&
                attr.causeId > 0L &&
                buffByUniqueId[attr.causeId].let { it == SHARED_HP_BUFF_LION || it == SHARED_HP_BUFF_PLATFORM }

            for (eff in attr.effects) {
                val hp = eff.hp ?: continue
                if (hp.realChangeHp >= 0) continue
                val targetId = if (hp.playerId != 0L) hp.playerId else eff.playerId
                val rawDamage = -hp.realChangeHp
                val oriHp = hp.oriHp.coerceAtLeast(0)
                val effectiveDmg = minOf(rawDamage, oriHp)
                var killerId = hp.killer

                if (attr.causeSource == CAUSE_SOURCE_BATTLE) {
                    val battle = endedBattles[attr.causeId]
                    if (battle != null) {
                        if (targetId == battle.defenderId &&
                            battle.defenderChainAttacker > 0L &&
                            !battle.defenderChainConsumed &&
                            hp.realChangeHp == battle.defenderChainDamage
                        ) {
                            killerId = battle.defenderChainAttacker
                            battle.defenderChainConsumed = true
                        } else if (targetId == battle.attackerId &&
                            battle.attackerChainAttacker > 0L &&
                            !battle.attackerChainConsumed &&
                            hp.realChangeHp == battle.attackerChainDamage
                        ) {
                            killerId = battle.attackerChainAttacker
                            battle.attackerChainConsumed = true
                        }
                    }
                }

                if (!isSharedHpMirror && effectiveDmg > 0 && killerId in playerIds && targetId != killerId) {
                    effectiveDamageByPlayer[killerId] = (effectiveDamageByPlayer[killerId] ?: 0) + effectiveDmg
                }
            }
        }

        var offset = 0
        var frameIdx = 0
        while (offset + 6 <= bytes.size) {
            val cmd = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
            val len = ByteBuffer.wrap(bytes, offset + 2, 4).order(ByteOrder.BIG_ENDIAN).int
            offset += 6
            if (len < 0 || offset + len > bytes.size) break
            val payloadEnd = offset + len

            runCatching {
                when (cmd) {
                    CMD_RUNNING_GAME -> {
                        if (initialRoom == null) {
                            val room = parseRunningGameRoom(ProtoReader(bytes, offset, payloadEnd))
                            if (room != null) {
                                initialRoom = room
                                runningFrameIdx = frameIdx
                                for (p in room.players) {
                                    if (p.id > 0L) playerIds += p.id
                                }
                                seedRoomBuffs(room)
                            }
                        }
                    }

                    CMD_REPLAY_SNAPSHOT -> {
                        val room = parseSnapshotRoom(ProtoReader(bytes, offset, payloadEnd))
                        if (room != null) {
                            snapshotRooms += room
                            finalRoom = room
                            seedRoomBuffs(room)
                        }
                    }

                    CMD_GAME_FINISH -> {
                        finish = parseGameFinish(ProtoReader(bytes, offset, payloadEnd))
                    }

                    CMD_BATTLE -> {
                        if (runningFrameIdx >= 0 && frameIdx > runningFrameIdx) {
                            parseEndedBattle(ProtoReader(bytes, offset, payloadEnd))?.let { b ->
                                endedBattles[b.battleId] = b
                            }
                        }
                    }

                    CMD_MONSTER_REFRESH -> {
                        if (runningFrameIdx >= 0 && frameIdx > runningFrameIdx) {
                            parseMonsterRefresh(ProtoReader(bytes, offset, payloadEnd))?.let { m ->
                                refreshedMonsters += m
                                registerBuffs(m.hero.buffs)
                            }
                        }
                    }

                    CMD_UPDATE_HERO_ATTR -> {
                        if (runningFrameIdx >= 0 && frameIdx > runningFrameIdx) {
                            processAttr(parseUpdateHeroAttr(ProtoReader(bytes, offset, payloadEnd)))
                        }
                    }

                    CMD_HERO_SKILL_MOVE_EFFECT -> {
                        if (runningFrameIdx >= 0 && frameIdx > runningFrameIdx) {
                            for (attr in parseMoveEffectAttrs(ProtoReader(bytes, offset, payloadEnd))) {
                                processAttr(attr)
                            }
                        }
                    }

                    CMD_PREDICT_ACTION -> {
                        parsePredictActions(ProtoReader(bytes, offset, payloadEnd), seenActionSns, ::recordRelic)
                    }

                    CMD_SELECT_RELIC -> {
                        val (pid, rid) = parseSelectRelic(ProtoReader(bytes, offset, payloadEnd))
                        recordRelic(pid, rid)
                    }
                }
            }

            offset = payloadEnd
            frameIdx++
        }

        val init = initialRoom ?: throw IllegalArgumentException("找不到开局锚点 RunningGameS2C（cmd 1003）。")
        val lastRoom = finalRoom ?: init
        val fin = finish

        val mapType = if (init.mapType != 0) init.mapType else (fin?.mapType ?: 0)
        val isPve = isPveMapType(mapType)
        val roundCount = snapshotRooms.maxOfOrNull { it.round } ?: init.round
        val durationSec = if (init.startTime > 0L && fin != null && fin.finishTime >= init.startTime) {
            fin.finishTime - init.startTime
        } else {
            0L
        }

        val bossId = findBossMonsterId(lastRoom, snapshotRooms, refreshedMonsters, init, isBossMonster)
        val finalPlayersById = lastRoom.players.associateBy { it.id }
        val settlementById = fin?.newAchieve.orEmpty()

        val players = init.players.map { ip ->
            val fp = finalPlayersById[ip.id]
            val finalHero = fp?.hero ?: ip.hero
            val cond = finalHero.cond
            val settlement = settlementById[ip.id]

            val condKills = maxOf(
                cond.killCount,
                cond.killPveMonster + cond.killThief + cond.killPvpMonster,
            )
            val condDeaths = maxOf(cond.totalDie, cond.selfDie)
            val effectiveDamage = effectiveDamageByPlayer[ip.id] ?: 0
            val totalDamage = maxOf(cond.totalDamage, settlement?.totalDamage ?: 0)
            val displayDamage = if (totalDamage > 0) totalDamage else effectiveDamage
            val earnedGold = if (cond.gold > 0) cond.gold else finalHero.gold

            val relics = selectedRelicsByPlayer[ip.id]?.takeIf { it.isNotEmpty() }
                ?: settlement?.relics?.takeIf { it.isNotEmpty() }
                ?: finalHero.selectRelics.entries.filter { it.value && it.key > 0 }.map { it.key }

            val cleanNick = cleanNickname(ip.nick).ifBlank { ip.id.toString() }
            val teamId = finalHero.teamId.takeIf { it > 0 } ?: ip.hero.teamId

            ReplayMatchPlayerSummary(
                playerId = ip.id,
                nickname = cleanNick,
                heroId = ip.hero.heroId,
                teamId = teamId,
                damage = displayDamage,
                effectiveDamage = effectiveDamage,
                earnedGold = earnedGold,
                finalGold = finalHero.gold,
                kills = maxOf(condKills, settlement?.killCount ?: 0),
                deaths = maxOf(condDeaths, settlement?.totalDie ?: 0),
                finalBossKill = cond.finalKillBoss || (settlement?.finalKillBoss == true),
                relicIds = relics,
            )
        }

        val resolvedReplayId = fin?.replayId?.takeIf { it.isNotBlank() } ?: fallbackReplayId

        return ReplayMatchSummary(
            replayId = resolvedReplayId,
            mapId = init.mapId,
            mapType = mapType,
            isPve = isPve,
            difficulty = init.difficulty,
            hasFinish = fin != null,
            winnerId = fin?.winnerId ?: 0L,
            ranks = fin?.ranks.orEmpty(),
            roundCount = roundCount,
            durationSec = durationSec,
            bossMonsterId = bossId,
            version = fin?.version.orEmpty(),
            players = players,
        )
    }

    internal fun cleanNickname(raw: String): String {
        if (raw.isBlank()) return ""
        val stripped = RichTextTagRegex.replace(raw, "")
        val sb = StringBuilder(stripped.length)
        for (ch in stripped) {
            if (!ch.isISOControl()) sb.append(ch)
        }
        return sb.toString().trim()
    }

    private fun findBossMonsterId(
        finalRoom: ParsedRoom,
        snapshots: List<ParsedRoom>,
        refreshedMonsters: List<ParsedRoomEntity>,
        initialRoom: ParsedRoom,
        isBossMonster: (Int) -> Boolean,
    ): Int {
        fun match(entity: ParsedRoomEntity, useConfigFallback: Boolean): Boolean {
            val hid = entity.hero.heroId
            if (hid <= 0) return false
            if (!useConfigFallback) {
                return entity.hero.monsterType == MONSTER_TYPE_BOSS || entity.hero.monsterType == MONSTER_TYPE_PVE_BOSS
            }
            return isBossMonster(hid)
        }

        for (useFallback in listOf(false, true)) {
            finalRoom.monsters.firstOrNull { match(it, useFallback) }?.let { return it.hero.heroId }
            for (i in snapshots.indices.reversed()) {
                snapshots[i].monsters.firstOrNull { match(it, useFallback) }?.let { return it.hero.heroId }
            }
            for (i in refreshedMonsters.indices.reversed()) {
                if (match(refreshedMonsters[i], useFallback)) return refreshedMonsters[i].hero.heroId
            }
            initialRoom.monsters.firstOrNull { match(it, useFallback) }?.let { return it.hero.heroId }
        }
        return 0
    }

    // ============================== 协议帧解码 ==============================

    private data class ParsedCond(
        val killCount: Int = 0,
        val totalDamage: Int = 0,
        val totalDie: Int = 0,
        val killPvpMonster: Int = 0,
        val gold: Int = 0,
        val killThief: Int = 0,
        val killPveMonster: Int = 0,
        val finalKillBoss: Boolean = false,
        val selfDie: Int = 0,
    )

    private data class ParsedHero(
        val heroId: Int = 0,
        val gold: Int = 0,
        val teamId: Int = 0,
        val monsterType: Int = 0,
        val cond: ParsedCond = ParsedCond(),
        val buffs: Map<Long, Int> = emptyMap(),
        val selectRelics: Map<Int, Boolean> = emptyMap(),
    )

    private data class ParsedRoomEntity(
        val id: Long = 0L,
        val nick: String = "",
        val hero: ParsedHero = ParsedHero(),
    )

    private data class ParsedRoom(
        val mapId: Int = 0,
        val mapType: Int = 0,
        val difficulty: Int = 0,
        val round: Int = 0,
        val startTime: Long = 0L,
        val players: List<ParsedRoomEntity> = emptyList(),
        val monsters: List<ParsedRoomEntity> = emptyList(),
    )

    private data class ParsedSettlementPlayer(
        val totalDamage: Int = 0,
        val killCount: Int = 0,
        val totalDie: Int = 0,
        val finalKillBoss: Boolean = false,
        val relics: List<Int> = emptyList(),
    )

    private data class ParsedFinish(
        val winnerId: Long = 0L,
        val finishTime: Long = 0L,
        val replayId: String = "",
        val version: String = "",
        val mapType: Int = 0,
        val ranks: Map<Long, Int> = emptyMap(),
        val newAchieve: Map<Long, ParsedSettlementPlayer> = emptyMap(),
    )

    private class EndedBattle(
        val battleId: Long,
        val attackerId: Long,
        val defenderId: Long,
        val attackerChainAttacker: Long,
        val attackerChainDamage: Int,
        val defenderChainAttacker: Long,
        val defenderChainDamage: Int,
    ) {
        var attackerChainConsumed: Boolean = false
        var defenderChainConsumed: Boolean = false
    }

    private data class ParsedHpChange(
        val playerId: Long = 0L,
        val oriHp: Int = 0,
        val realChangeHp: Int = 0,
        val killer: Long = 0L,
    )

    private data class ParsedAttrEffect(
        val playerId: Long = 0L,
        val hp: ParsedHpChange? = null,
        val buffs: Map<Long, Int> = emptyMap(),
    )

    private data class ParsedUpdateHeroAttr(
        val causeSource: Int = 0,
        val causeId: Long = 0L,
        val effects: List<ParsedAttrEffect> = emptyList(),
    )

    private fun parseRunningGameRoom(r: ProtoReader): ParsedRoom? {
        while (r.hasNext()) {
            val tag = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(tag)
            val w = ProtoReader.wireType(tag)
            if (f == 1 && w == ProtoReader.WIRE_LENGTH) return parseRoom(r.readSlice())
            r.skip(w)
        }
        return null
    }

    private fun parseSnapshotRoom(r: ProtoReader): ParsedRoom? {
        while (r.hasNext()) {
            val tag = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(tag)
            val w = ProtoReader.wireType(tag)
            if (f == 2 && w == ProtoReader.WIRE_LENGTH) return parseRoom(r.readSlice())
            r.skip(w)
        }
        return null
    }

    private fun parseRoom(r: ProtoReader): ParsedRoom {
        var mapId = 0
        var mapType = 0
        var difficulty = 0
        var round = 0
        var startTime = 0L
        val players = mutableListOf<ParsedRoomEntity>()
        val monsters = mutableListOf<ParsedRoomEntity>()
        while (r.hasNext()) {
            val tag = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(tag)
            val w = ProtoReader.wireType(tag)
            when {
                f == 5 && w == ProtoReader.WIRE_32BIT -> mapId = r.readFixed32()
                f == 9 && w == ProtoReader.WIRE_LENGTH -> players += parseRoomEntity(r.readSlice())
                f == 10 && w == ProtoReader.WIRE_LENGTH -> monsters += parseRoomEntity(r.readSlice())
                f == 14 && w == ProtoReader.WIRE_32BIT -> round = r.readFixed32()
                f == 30 && w == ProtoReader.WIRE_64BIT -> startTime = r.readFixed64()
                f == 36 && w == ProtoReader.WIRE_32BIT -> mapType = r.readFixed32()
                f == 48 && w == ProtoReader.WIRE_32BIT -> difficulty = r.readFixed32()
                else -> r.skip(w)
            }
        }
        return ParsedRoom(mapId, mapType, difficulty, round, startTime, players, monsters)
    }

    private fun parseRoomEntity(r: ProtoReader): ParsedRoomEntity {
        var id = 0L
        var nick = ""
        var hero = ParsedHero()
        while (r.hasNext()) {
            val tag = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(tag)
            val w = ProtoReader.wireType(tag)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> id = r.readFixed64()
                f == 2 && w == ProtoReader.WIRE_LENGTH -> nick = r.readString()
                f == 10 && w == ProtoReader.WIRE_LENGTH -> hero = parseHero(r.readSlice())
                else -> r.skip(w)
            }
        }
        return ParsedRoomEntity(id, nick, hero)
    }

    private fun parseHero(r: ProtoReader): ParsedHero {
        var heroId = 0
        var gold = 0
        var teamId = 0
        var monsterType = 0
        var cond = ParsedCond()
        val buffs = mutableMapOf<Long, Int>()
        val selectRelics = LinkedHashMap<Int, Boolean>()
        while (r.hasNext()) {
            val tag = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(tag)
            val w = ProtoReader.wireType(tag)
            when {
                f == 2 && w == ProtoReader.WIRE_32BIT -> heroId = r.readFixed32()
                f == 4 && w == ProtoReader.WIRE_LENGTH -> parseBuffMapEntry(r.readSlice(), buffs)
                f == 7 && w == ProtoReader.WIRE_32BIT -> gold = r.readFixed32()
                f == 47 && w == ProtoReader.WIRE_LENGTH -> cond = parseCond(r.readSlice())
                f == 49 && w == ProtoReader.WIRE_VARINT -> monsterType = r.readInt32()
                f == 52 && w == ProtoReader.WIRE_LENGTH -> {
                    val entry = r.readSlice()
                    var key = 0
                    var value = false
                    while (entry.hasNext()) {
                        val et = entry.nextTag() ?: break
                        val ef = ProtoReader.fieldNumber(et)
                        val ew = ProtoReader.wireType(et)
                        when {
                            ef == 1 && ew == ProtoReader.WIRE_32BIT -> key = entry.readFixed32()
                            ef == 2 && ew == ProtoReader.WIRE_VARINT -> value = entry.readBool()
                            else -> entry.skip(ew)
                        }
                    }
                    if (key > 0) selectRelics[key] = value
                }
                f == 61 && w == ProtoReader.WIRE_32BIT -> teamId = r.readFixed32()
                else -> r.skip(w)
            }
        }
        return ParsedHero(heroId, gold, teamId, monsterType, cond, buffs, selectRelics)
    }

    private fun parseCond(r: ProtoReader): ParsedCond {
        var killCount = 0
        var totalDamage = 0
        var totalDie = 0
        var killPvpMonster = 0
        var gold = 0
        var killThief = 0
        var killPveMonster = 0
        var finalKillBoss = false
        var selfDie = 0
        while (r.hasNext()) {
            val tag = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(tag)
            val w = ProtoReader.wireType(tag)
            when {
                f == 1 && w == ProtoReader.WIRE_32BIT -> killCount = r.readFixed32()
                f == 2 && w == ProtoReader.WIRE_32BIT -> totalDamage = r.readFixed32()
                f == 4 && w == ProtoReader.WIRE_32BIT -> totalDie = r.readFixed32()
                f == 12 && w == ProtoReader.WIRE_32BIT -> killPvpMonster = r.readFixed32()
                f == 13 && w == ProtoReader.WIRE_32BIT -> gold = r.readFixed32()
                f == 14 && w == ProtoReader.WIRE_32BIT -> killThief = r.readFixed32()
                f == 23 && w == ProtoReader.WIRE_32BIT -> killPveMonster = r.readFixed32()
                f == 27 && w == ProtoReader.WIRE_VARINT -> finalKillBoss = r.readBool()
                f == 28 && w == ProtoReader.WIRE_32BIT -> selfDie = r.readFixed32()
                else -> r.skip(w)
            }
        }
        return ParsedCond(killCount, totalDamage, totalDie, killPvpMonster, gold, killThief, killPveMonster, finalKillBoss, selfDie)
    }

    private fun parseBuffMapEntry(entry: ProtoReader, target: MutableMap<Long, Int>) {
        var key = 0L
        var buffUid = 0L
        var buffId = 0
        while (entry.hasNext()) {
            val t = entry.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> key = entry.readFixed64()
                f == 2 && w == ProtoReader.WIRE_LENGTH -> {
                    val (u, b) = parseBuff(entry.readSlice())
                    buffUid = u
                    buffId = b
                }
                else -> entry.skip(w)
            }
        }
        val uid = if (buffUid > 0L) buffUid else key
        if (uid > 0L && buffId > 0) target[uid] = buffId
    }

    private fun parseBuff(r: ProtoReader): Pair<Long, Int> {
        var uid = 0L
        var buffId = 0
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> uid = r.readFixed64()
                f == 2 && w == ProtoReader.WIRE_32BIT -> buffId = r.readFixed32()
                else -> r.skip(w)
            }
        }
        return uid to buffId
    }

    private fun parseMonsterRefresh(r: ProtoReader): ParsedRoomEntity? {
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            if (f == 1 && w == ProtoReader.WIRE_LENGTH) return parseRoomEntity(r.readSlice())
            r.skip(w)
        }
        return null
    }

    private fun parseEndedBattle(r: ProtoReader): EndedBattle? {
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            if (f == 1 && w == ProtoReader.WIRE_LENGTH) {
                val b = r.readSlice()
                var battleId = 0L
                var isEnd = false
                var atkId = 0L
                var atkChain = 0L
                var atkChainDmg = 0
                var defId = 0L
                var defChain = 0L
                var defChainDmg = 0
                while (b.hasNext()) {
                    val bt = b.nextTag() ?: break
                    val bf = ProtoReader.fieldNumber(bt)
                    val bw = ProtoReader.wireType(bt)
                    when {
                        bf == 1 && bw == ProtoReader.WIRE_64BIT -> battleId = b.readFixed64()
                        bf == 2 && bw == ProtoReader.WIRE_LENGTH -> {
                            val role = parseBattleRole(b.readSlice())
                            atkId = role.first
                            atkChain = role.second
                            atkChainDmg = role.third
                        }
                        bf == 3 && bw == ProtoReader.WIRE_LENGTH -> {
                            val role = parseBattleRole(b.readSlice())
                            defId = role.first
                            defChain = role.second
                            defChainDmg = role.third
                        }
                        bf == 5 && bw == ProtoReader.WIRE_VARINT -> isEnd = b.readBool()
                        else -> b.skip(bw)
                    }
                }
                if (isEnd && battleId != 0L) {
                    return EndedBattle(battleId, atkId, defId, atkChain, atkChainDmg, defChain, defChainDmg)
                }
                return null
            }
            r.skip(w)
        }
        return null
    }

    private fun parseBattleRole(r: ProtoReader): Triple<Long, Long, Int> {
        var pid = 0L
        var chainAttacker = 0L
        var chainDamage = 0
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> pid = r.readFixed64()
                f == 15 && w == ProtoReader.WIRE_64BIT -> chainAttacker = r.readFixed64()
                f == 16 && w == ProtoReader.WIRE_32BIT -> chainDamage = r.readFixed32()
                else -> r.skip(w)
            }
        }
        return Triple(pid, chainAttacker, chainDamage)
    }

    private fun parseUpdateHeroAttr(r: ProtoReader): ParsedUpdateHeroAttr {
        var causeSource = 0
        var causeId = 0L
        val effects = mutableListOf<ParsedAttrEffect>()
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 2 && w == ProtoReader.WIRE_LENGTH -> {
                    val c = r.readSlice()
                    while (c.hasNext()) {
                        val ct = c.nextTag() ?: break
                        val cf = ProtoReader.fieldNumber(ct)
                        val cw = ProtoReader.wireType(ct)
                        when {
                            cf == 1 && cw == ProtoReader.WIRE_VARINT -> causeSource = c.readInt32()
                            cf == 3 && cw == ProtoReader.WIRE_64BIT -> causeId = c.readFixed64()
                            else -> c.skip(cw)
                        }
                    }
                }
                f == 4 && w == ProtoReader.WIRE_LENGTH -> effects += parseAttrEffect(r.readSlice())
                else -> r.skip(w)
            }
        }
        return ParsedUpdateHeroAttr(causeSource, causeId, effects)
    }

    private fun parseAttrEffect(r: ProtoReader): ParsedAttrEffect {
        var playerId = 0L
        var hp: ParsedHpChange? = null
        val buffs = mutableMapOf<Long, Int>()
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> playerId = r.readFixed64()
                f == 3 && w == ProtoReader.WIRE_LENGTH -> hp = parseHpChange(r.readSlice())
                f == 6 && w == ProtoReader.WIRE_LENGTH -> parseBuffChange(r.readSlice(), buffs)
                else -> r.skip(w)
            }
        }
        return ParsedAttrEffect(playerId, hp, buffs)
    }

    private fun parseHpChange(r: ProtoReader): ParsedHpChange {
        var playerId = 0L
        var oriHp = 0
        var realChangeHp = 0
        var killer = 0L
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> playerId = r.readFixed64()
                f == 3 && w == ProtoReader.WIRE_32BIT -> oriHp = r.readFixed32()
                f == 5 && w == ProtoReader.WIRE_32BIT -> realChangeHp = r.readFixed32()
                f == 9 && w == ProtoReader.WIRE_64BIT -> killer = r.readFixed64()
                else -> r.skip(w)
            }
        }
        return ParsedHpChange(playerId, oriHp, realChangeHp, killer)
    }

    private fun parseBuffChange(r: ProtoReader, target: MutableMap<Long, Int>) {
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 2 && w == ProtoReader.WIRE_LENGTH -> {
                    val (u, b) = parseBuff(r.readSlice())
                    if (u > 0L && b > 0) target[u] = b
                }
                f == 4 && w == ProtoReader.WIRE_LENGTH -> parseBuffMapEntry(r.readSlice(), target)
                else -> r.skip(w)
            }
        }
    }

    private fun parseMoveEffectAttrs(r: ProtoReader): List<ParsedUpdateHeroAttr> {
        val out = mutableListOf<ParsedUpdateHeroAttr>()
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            if (f == 2 && w == ProtoReader.WIRE_LENGTH) {
                val entry = r.readSlice()
                while (entry.hasNext()) {
                    val et = entry.nextTag() ?: break
                    val ef = ProtoReader.fieldNumber(et)
                    val ew = ProtoReader.wireType(et)
                    if (ef == 2 && ew == ProtoReader.WIRE_LENGTH) {
                        val moveEffect = entry.readSlice()
                        while (moveEffect.hasNext()) {
                            val mt = moveEffect.nextTag() ?: break
                            val mf = ProtoReader.fieldNumber(mt)
                            val mw = ProtoReader.wireType(mt)
                            if (mf == 1 && mw == ProtoReader.WIRE_LENGTH) {
                                out += parseUpdateHeroAttr(moveEffect.readSlice())
                            } else {
                                moveEffect.skip(mw)
                            }
                        }
                    } else {
                        entry.skip(ew)
                    }
                }
            } else {
                r.skip(w)
            }
        }
        return out
    }

    private fun parsePredictActions(
        r: ProtoReader,
        seenSns: MutableSet<Long>,
        onRelic: (Long, Int) -> Unit,
    ) {
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            if (f == 2 && w == ProtoReader.WIRE_LENGTH) {
                val action = r.readSlice()
                var actionId = 0
                var playerId = 0L
                var dataBytes: ByteArray? = null
                var sn = 0L
                while (action.hasNext()) {
                    val at = action.nextTag() ?: break
                    val af = ProtoReader.fieldNumber(at)
                    val aw = ProtoReader.wireType(at)
                    when {
                        af == 1 && aw == ProtoReader.WIRE_32BIT -> actionId = action.readFixed32()
                        af == 2 && aw == ProtoReader.WIRE_64BIT -> playerId = action.readFixed64()
                        af == 3 && aw == ProtoReader.WIRE_LENGTH -> dataBytes = action.readBytes()
                        af == 4 && aw == ProtoReader.WIRE_64BIT -> sn = action.readFixed64()
                        else -> action.skip(aw)
                    }
                }
                if (sn != 0L && !seenSns.add(sn)) continue
                val payload = dataBytes ?: continue
                if (actionId == CMD_SELECT_RELIC) {
                    val (pid, rid) = parseSelectRelic(ProtoReader(payload))
                    onRelic(if (pid > 0L) pid else playerId, rid)
                }
            } else {
                r.skip(w)
            }
        }
    }

    private fun parseSelectRelic(r: ProtoReader): Pair<Long, Int> {
        var pid = 0L
        var relicId = 0
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_64BIT -> pid = r.readFixed64()
                f == 2 && w == ProtoReader.WIRE_32BIT -> relicId = r.readFixed32()
                else -> r.skip(w)
            }
        }
        return pid to relicId
    }

    private fun parseGameFinish(r: ProtoReader): ParsedFinish {
        var winnerId = 0L
        var finishTime = 0L
        var replayId = ""
        var version = ""
        var mapType = 0
        val ranks = mutableMapOf<Long, Int>()
        val newAchieve = mutableMapOf<Long, ParsedSettlementPlayer>()
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 2 && w == ProtoReader.WIRE_64BIT -> winnerId = r.readFixed64()
                f == 3 && w == ProtoReader.WIRE_64BIT -> finishTime = r.readFixed64()
                f == 7 && w == ProtoReader.WIRE_LENGTH -> {
                    val entry = r.readSlice()
                    var pid = 0L
                    var stats: ParsedSettlementPlayer? = null
                    while (entry.hasNext()) {
                        val et = entry.nextTag() ?: break
                        val ef = ProtoReader.fieldNumber(et)
                        val ew = ProtoReader.wireType(et)
                        when {
                            ef == 1 && ew == ProtoReader.WIRE_64BIT -> pid = entry.readFixed64()
                            ef == 2 && ew == ProtoReader.WIRE_LENGTH -> stats = parsePlayerFinishAchieve(entry.readSlice())
                            else -> entry.skip(ew)
                        }
                    }
                    if (pid > 0L && stats != null) newAchieve[pid] = stats
                }
                f == 11 && w == ProtoReader.WIRE_LENGTH -> replayId = r.readString()
                f == 12 && w == ProtoReader.WIRE_LENGTH -> version = r.readString()
                f == 13 && w == ProtoReader.WIRE_32BIT -> mapType = r.readFixed32()
                f == 14 && w == ProtoReader.WIRE_LENGTH -> {
                    val entry = r.readSlice()
                    var pid = 0L
                    var rank = 0
                    while (entry.hasNext()) {
                        val et = entry.nextTag() ?: break
                        val ef = ProtoReader.fieldNumber(et)
                        val ew = ProtoReader.wireType(et)
                        when {
                            ef == 1 && ew == ProtoReader.WIRE_64BIT -> pid = entry.readFixed64()
                            ef == 2 && ew == ProtoReader.WIRE_32BIT -> rank = entry.readFixed32()
                            else -> entry.skip(ew)
                        }
                    }
                    if (pid > 0L) ranks[pid] = rank
                }
                else -> r.skip(w)
            }
        }
        return ParsedFinish(winnerId, finishTime, replayId, version, mapType, ranks, newAchieve)
    }

    private fun parsePlayerFinishAchieve(r: ProtoReader): ParsedSettlementPlayer {
        val relics = mutableListOf<Int>()
        var killCount = 0
        var totalDamage = 0
        var totalDie = 0
        var finalKillBoss = false
        while (r.hasNext()) {
            val t = r.nextTag() ?: break
            val f = ProtoReader.fieldNumber(t)
            val w = ProtoReader.wireType(t)
            when {
                f == 1 && w == ProtoReader.WIRE_LENGTH -> r.readPackedFixed32(relics)
                f == 1 && w == ProtoReader.WIRE_32BIT -> relics += r.readFixed32()
                f == 2 && w == ProtoReader.WIRE_32BIT -> killCount = r.readFixed32()
                f == 3 && w == ProtoReader.WIRE_32BIT -> totalDamage = r.readFixed32()
                f == 5 && w == ProtoReader.WIRE_32BIT -> totalDie = r.readFixed32()
                f == 16 && w == ProtoReader.WIRE_VARINT -> finalKillBoss = r.readBool()
                else -> r.skip(w)
            }
        }
        return ParsedSettlementPlayer(totalDamage, killCount, totalDie, finalKillBoss, relics.filter { it > 0 })
    }
}
