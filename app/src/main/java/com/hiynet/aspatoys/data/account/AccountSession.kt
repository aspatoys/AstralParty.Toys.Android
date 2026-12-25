package com.hiynet.aspatoys.data.account

import android.os.SystemClock
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 与游戏服务器的会话实现：登录、5 秒心跳保活、主页统计、好友列表、单局明细、按 UID 查询与回放 MapId 补全。
 */
class AccountSession(
    val credential: AccountCredential,
    private val catalog: AccountGameCatalog,
) : Closeable {

    private val transport = AccountTransport(
        host = credential.host,
        port = credential.port,
        expectedProtocolV1 = credential.protocolVersion1,
        expectedProtocolV2 = credential.protocolVersion2,
    )

    @Volatile
    private var heartbeatThread: Thread? = null

    @Volatile
    private var lastConnectOverview: AccountOverview? = null

    val isConnected: Boolean
        get() = !transport.closed && transport.sessionId != 0L

    /** 建立连接并执行 `5001 ConnectC2S -> 5002 ConnectS2C` + `5153 GetShowPlayerC2S -> 5154`。 */
    fun connectAndFetchOverview(): AccountOverview {
        val nowSec = System.currentTimeMillis() / 1000L
        if (credential.jwtExpiresAtEpochSec != null && credential.jwtExpiresAtEpochSec <= nowSec) {
            throw AccountQueryException(
                "credential_expired",
                "当前国际服凭据 JWT 已过期，请重新进入游戏主界面以自动刷新凭据。",
            )
        }

        transport.open()
        val loginFrame = transport.request(CMD_CONNECT_C2S, credential.connectRequestBytes)
        val login = parseConnectS2C(loginFrame.payload)
        if (login.sessionId == 0L) {
            transport.close()
            throw AccountQueryException("login_failed", "服务器未返回有效会话 ID，请重新进游戏导出凭据。")
        }
        transport.sessionId = login.sessionId
        startHeartbeat()

        val uid = if (login.player.id > 0L) login.player.id else credential.uid
        val show = runCatching { fetchShowPlayer(uid) }.getOrNull()
        val overview = buildOverview(uid, login.player, show)
        lastConnectOverview = overview
        return overview
    }

    fun fetchFriends(): List<AccountFriendEntry> {
        val result = mutableListOf<AccountFriendEntry>()
        val seen = HashSet<Long>()
        for (page in 0..99) {
            val req = ProtoWriter().apply {
                writeVarintField(1, page.toLong())
            }.toByteArray()
            val frame = transport.request(CMD_FRIEND_LIST_C2S, req)
            val parsed = parseFriendListS2C(frame.payload)
            if (parsed.friends.isEmpty() && !parsed.isEnd) {
                break
            }
            for (f in parsed.friends) {
                if (f.uid > 0L && seen.add(f.uid)) {
                    result += f
                }
            }
            if (parsed.isEnd) break
        }
        return result.sortedWith(
            compareBy<AccountFriendEntry> { presenceOrder(it.presence) }
                .thenByDescending { it.level }
                .thenBy { it.name.lowercase() },
        )
    }

    fun fetchFightRecord(playerId: Long, index: Int, isReplay: Boolean = false): List<AccountMatchPlayer> {
        val req = ProtoWriter().apply {
            writeFixed64Field(1, playerId)
            writeFixed32Field(2, index)
            if (isReplay) writeBoolField(3, true)
        }.toByteArray()
        val frame = transport.request(CMD_FIGHT_RECORD_C2S, req)
        return parseFightRecordS2C(frame.payload)
    }

    fun lookupPlayer(targetUid: Long): PlayerLookupResult {
        if (targetUid <= 0L) throw AccountQueryException("invalid_uid", "请输入有效的数字 UID。")
        val simple = fetchPlayerSimpleWithRetry(targetUid)
        val fallback = if (simple == null) runCatching { fetchSearchPlayer(targetUid) }.getOrNull() else null
        if (simple == null && fallback == null) {
            throw AccountQueryException("player_not_found", "未找到 UID 为 $targetUid 的玩家。")
        }

        val uid = simple?.uid?.takeIf { it > 0L } ?: fallback?.uid ?: targetUid
        val name = simple?.name?.ifBlank { null } ?: fallback?.name.orEmpty()
        val level = simple?.level ?: fallback?.level ?: 0
        val headIcon = simple?.headIcon ?: fallback?.headIcon ?: 0
        val presence = simple?.presence ?: fallback?.presence ?: FriendPresence.OFFLINE
        val roomId = simple?.roomId ?: 0L
        val playerCount = simple?.playerCount ?: 0
        val offlineTimeSec = simple?.offlineTimeSec ?: fallback?.offlineTimeSec ?: 0L
        val guildId = simple?.guildId ?: fallback?.guildId ?: 0L

        val guild = if (guildId > 0L) runCatching { fetchGuild(guildId) }.getOrNull() else null
        val show = runCatching { fetchShowPlayer(uid) }.getOrNull()

        return PlayerLookupResult(
            uid = uid,
            name = name.ifBlank { "玩家 #$uid" },
            level = level,
            headIcon = headIcon,
            presence = presence,
            roomId = roomId,
            playerCount = playerCount,
            offlineTimeSec = offlineTimeSec,
            guild = guild,
            showDataPublic = show?.isShowData ?: false,
            showFightPublic = show?.isShowFight ?: false,
            fightCount = show?.fightCount ?: 0,
            winCount = show?.winFightCount ?: 0,
            praiseNum = show?.praiseNum ?: 0,
            roleCardCount = show?.roleCardCount ?: 0,
            skinCount = show?.skinCount ?: 0,
            adornCount = show?.adornCount ?: 0,
            useHeroId = show?.useHero ?: 0,
            achieveIds = show?.achieveIds.orEmpty(),
            recentMatches = show?.matches.orEmpty(),
        )
    }

    private fun fetchShowPlayer(playerId: Long): ParsedShowPlayer {
        val req = ProtoWriter().apply { writeFixed64Field(1, playerId) }.toByteArray()
        val frame = transport.request(CMD_SHOW_PLAYER_C2S, req)
        return parseGetShowPlayerS2C(frame.payload)
    }

    private fun fetchPlayerSimpleWithRetry(targetUid: Long): AccountFriendEntry? {
        val req = ProtoWriter().apply { writeFixed64Field(1, targetUid) }.toByteArray()
        var lastError: AccountQueryException? = null
        repeat(4) { attempt ->
            try {
                val frame = transport.request(CMD_PLAYER_SIMPLE_C2S, req)
                val parsed = parseGetPlayerSimpleS2C(frame.payload)
                if (parsed != null && parsed.uid > 0L) return parsed
                return null
            } catch (e: AccountQueryException) {
                if (e.reason == "server_rejected" && e.serverError == 12013 && attempt < 3) {
                    lastError = e
                    Thread.sleep(150L)
                } else if (e.reason == "server_rejected") {
                    return null
                } else {
                    throw e
                }
            }
        }
        if (lastError != null) return null
        return null
    }

    private fun fetchSearchPlayer(targetUid: Long): AccountFriendEntry? {
        val req = ProtoWriter().apply { writeFixed64Field(1, targetUid) }.toByteArray()
        val frame = transport.request(CMD_SEARCH_PLAYER_C2S, req)
        return parseSearchPlayerS2C(frame.payload)
    }

    private fun fetchGuild(guildId: Long): AccountGuildSummary? {
        val req = ProtoWriter().apply { writePackedFixed64Field(1, listOf(guildId)) }.toByteArray()
        val frame = transport.request(CMD_GET_GUILDS_C2S, req)
        return parseGetGuildsInfoS2C(frame.payload)[guildId]
    }

    private fun startHeartbeat() {
        val t = Thread({
            while (!transport.closed) {
                try {
                    Thread.sleep(HEARTBEAT_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
                if (transport.closed) break
                val req = ProtoWriter().apply {
                    writeFixed64Field(1, SystemClock.elapsedRealtime())
                }.toByteArray()
                try {
                    transport.request(CMD_HEARTBEAT_C2S, req)
                } catch (_: Exception) {
                    break
                }
            }
        }, "account-heartbeat").apply { isDaemon = true }
        heartbeatThread = t
        t.start()
    }

    private fun buildOverview(uid: Long, p: ParsedPlayer, show: ParsedShowPlayer?): AccountOverview {
        val expNeed = catalog.expNeedForLevel(p.level)
        val sortedRoles = p.roles.sortedWith(
            compareByDescending<AccountRoleEntry> { it.effectiveFightCount }
                .thenByDescending { it.fightCount }
                .thenByDescending { it.level }
                .thenBy { it.heroId },
        )
        val sortedWinMaps = p.winMaps.entries
            .filter { it.key > 0 && it.value > 0 }
            .map { AccountWinMap(it.key, it.value) }
            .sortedByDescending { it.winCount }

        val fightCount = show?.fightCount ?: p.roles.sumOf { it.fightCount }
        val winCount = show?.winFightCount?.takeIf { it > 0 } ?: p.winCount
        val achieveIds = (show?.achieveIds?.takeIf { it.isNotEmpty() } ?: p.achieveIds).take(6)

        return AccountOverview(
            uid = uid,
            nick = p.nick.ifBlank { "玩家 #$uid" },
            level = p.level,
            exp = p.exp,
            expNeed = expNeed,
            region = credential.region,
            createdAtSec = p.createTimeSec,
            lastLoginAtSec = p.loginTimeSec,
            creditScore = (100 - p.deductScore).coerceIn(0, 100),
            showDataPublic = show?.isShowData ?: p.isShowData,
            showFightPublic = show?.isShowFight ?: p.isShowFight,
            fightCount = fightCount,
            winCount = winCount,
            praiseNum = show?.praiseNum ?: p.praiseNum,
            roleCardCount = show?.roleCardCount?.takeIf { it > 0 } ?: sortedRoles.size,
            skinCount = show?.skinCount ?: 0,
            adornCount = show?.adornCount ?: 0,
            useHeroId = show?.useHero ?: sortedRoles.firstOrNull()?.heroId ?: 0,
            achieveIds = achieveIds,
            winMaps = sortedWinMaps,
            roles = sortedRoles,
            recentMatches = show?.matches.orEmpty(),
        )
    }

    override fun close() {
        heartbeatThread?.interrupt()
        heartbeatThread = null
        transport.close()
    }

    // ============================== 协议解包 ==============================

    internal data class ParsedConnectS2C(
        val sessionId: Long,
        val player: ParsedPlayer,
    )

    internal data class ParsedPlayer(
        val id: Long = 0L,
        val nick: String = "",
        val level: Int = 0,
        val exp: Int = 0,
        val createTimeSec: Long = 0L,
        val loginTimeSec: Long = 0L,
        val winCount: Int = 0,
        val deductScore: Int = 0,
        val isShowData: Boolean = false,
        val isShowFight: Boolean = false,
        val praiseNum: Int = 0,
        val achieveIds: List<Int> = emptyList(),
        val winMaps: Map<Int, Int> = emptyMap(),
        val roles: List<AccountRoleEntry> = emptyList(),
    )

    internal data class ParsedShowPlayer(
        val isShowData: Boolean = false,
        val isShowFight: Boolean = false,
        val praiseNum: Int = 0,
        val achieveIds: List<Int> = emptyList(),
        val fightCount: Int = 0,
        val winFightCount: Int = 0,
        val roleCardCount: Int = 0,
        val useHero: Int = 0,
        val adornCount: Int = 0,
        val skinCount: Int = 0,
        val matches: List<AccountMatchSummary> = emptyList(),
    )

    internal data class ParsedFriendList(
        val friends: List<AccountFriendEntry>,
        val isEnd: Boolean,
    )

    companion object {
        const val CMD_CONNECT_C2S = 5001
        const val CMD_HEARTBEAT_C2S = 5003
        const val CMD_SHOW_PLAYER_C2S = 5153
        const val CMD_FIGHT_RECORD_C2S = 5155
        const val CMD_FRIEND_LIST_C2S = 5163
        const val CMD_SEARCH_PLAYER_C2S = 5185
        const val CMD_PLAYER_SIMPLE_C2S = 5263
        const val CMD_GET_GUILDS_C2S = 9041

        private const val HEARTBEAT_INTERVAL_MS = 5_000L
        private const val CONDITION_TOTAL_CHARACTER_DONE = 17
        private const val CONDITION_TOTAL_CHARACTER_WIN = 18
        private const val REPLAY_CDN_CN = "https://sereplaycn.feimogames.com/prod/"
        private const val REPLAY_CDN_JP = "https://sereplayjp.feimogames.com/prod/"

        private fun presenceOrder(presence: FriendPresence): Int = when (presence) {
            FriendPresence.PLAYING -> 0
            FriendPresence.ROOM -> 1
            FriendPresence.ONLINE -> 2
            FriendPresence.BUSY -> 3
            FriendPresence.UNKNOWN -> 4
            FriendPresence.OFFLINE -> 5
        }

        private fun mapFriendPresence(isOnline: Boolean, isBusy: Boolean, roomId: Long, roomState: Int): FriendPresence {
            if (!isOnline) return FriendPresence.OFFLINE
            if (roomId > 0L) {
                return when (roomState) {
                    25 -> FriendPresence.PLAYING
                    1, 10, 15, 20, 30 -> FriendPresence.ROOM
                    else -> FriendPresence.UNKNOWN
                }
            }
            return if (isBusy) FriendPresence.BUSY else FriendPresence.ONLINE
        }

        internal fun parseConnectS2C(bytes: ByteArray): ParsedConnectS2C {
            val r = ProtoReader(bytes)
            var sessionId = 0L
            var player = ParsedPlayer()
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 2 && w == ProtoReader.WIRE_64BIT -> sessionId = r.readFixed64()
                    f == 4 && w == ProtoReader.WIRE_LENGTH -> player = parsePlayer(r.readSlice())
                    else -> r.skip(w)
                }
            }
            return ParsedConnectS2C(sessionId, player)
        }

        internal fun parsePlayer(r: ProtoReader): ParsedPlayer {
            var id = 0L
            var nick = ""
            var level = 0
            var exp = 0
            var createTime = 0L
            var loginTime = 0L
            var winCount = 0
            var deductScore = 0
            var isShowData = false
            var isShowFight = false
            var praiseNum = 0
            val achieveIds = mutableListOf<Int>()
            val winMaps = mutableMapOf<Int, Int>()
            val roles = mutableListOf<AccountRoleEntry>()
            val doneByHero = mutableMapOf<Int, Int>()
            val winByHero = mutableMapOf<Int, Int>()

            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 1 && w == ProtoReader.WIRE_64BIT -> id = r.readFixed64()
                    f == 2 && w == ProtoReader.WIRE_LENGTH -> nick = r.readString()
                    f == 19 && w == ProtoReader.WIRE_LENGTH -> {
                        val entry = r.readSlice()
                        var mapKey = 0
                        var card: AccountRoleEntry? = null
                        while (entry.hasNext()) {
                            val et = entry.nextTag() ?: break
                            val ef = ProtoReader.fieldNumber(et)
                            val ew = ProtoReader.wireType(et)
                            when {
                                ef == 1 && ew == ProtoReader.WIRE_32BIT -> mapKey = entry.readFixed32()
                                ef == 2 && ew == ProtoReader.WIRE_LENGTH -> card = parseRoleCard(entry.readSlice(), mapKey)
                                else -> entry.skip(ew)
                            }
                        }
                        if (card != null) {
                            val fixed = if (card.heroId == 0 && mapKey > 0) card.copy(heroId = mapKey) else card
                            if (fixed.heroId > 0) roles += fixed
                        }
                    }
                    f == 21 && w == ProtoReader.WIRE_LENGTH -> parsePlayerTaskConditions(r.readSlice(), doneByHero, winByHero)
                    f == 25 && w == ProtoReader.WIRE_32BIT -> level = r.readFixed32()
                    f == 26 && w == ProtoReader.WIRE_32BIT -> exp = r.readFixed32()
                    f == 28 && w == ProtoReader.WIRE_VARINT -> createTime = r.readSInt64()
                    f == 37 && w == ProtoReader.WIRE_LENGTH -> {
                        val sp = r.readSlice()
                        while (sp.hasNext()) {
                            val st = sp.nextTag() ?: break
                            val sf = ProtoReader.fieldNumber(st)
                            val sw = ProtoReader.wireType(st)
                            when {
                                sf == 2 && sw == ProtoReader.WIRE_LENGTH -> sp.readPackedFixed32(achieveIds)
                                sf == 2 && sw == ProtoReader.WIRE_32BIT -> achieveIds += sp.readFixed32()
                                sf == 3 && sw == ProtoReader.WIRE_VARINT -> isShowData = sp.readBool()
                                sf == 4 && sw == ProtoReader.WIRE_VARINT -> isShowFight = sp.readBool()
                                sf == 6 && sw == ProtoReader.WIRE_32BIT -> praiseNum = sp.readFixed32()
                                else -> sp.skip(sw)
                            }
                        }
                    }
                    f == 47 && w == ProtoReader.WIRE_64BIT -> loginTime = r.readFixed64()
                    f == 66 && w == ProtoReader.WIRE_32BIT -> winCount = r.readFixed32()
                    f == 80 && w == ProtoReader.WIRE_LENGTH -> {
                        val entry = r.readSlice()
                        var mapId = 0
                        var count = 0
                        while (entry.hasNext()) {
                            val et = entry.nextTag() ?: break
                            val ef = ProtoReader.fieldNumber(et)
                            val ew = ProtoReader.wireType(et)
                            when {
                                ef == 1 && ew == ProtoReader.WIRE_32BIT -> mapId = entry.readFixed32()
                                ef == 2 && ew == ProtoReader.WIRE_32BIT -> count = entry.readFixed32()
                                else -> entry.skip(ew)
                            }
                        }
                        if (mapId > 0) winMaps[mapId] = count
                    }
                    f == 99 && w == ProtoReader.WIRE_LENGTH -> {
                        val credit = r.readSlice()
                        while (credit.hasNext()) {
                            val ct = credit.nextTag() ?: break
                            val cf = ProtoReader.fieldNumber(ct)
                            val cw = ProtoReader.wireType(ct)
                            if (cf == 1 && cw == ProtoReader.WIRE_32BIT) deductScore = credit.readFixed32()
                            else credit.skip(cw)
                        }
                    }
                    else -> r.skip(w)
                }
            }
            val hasCharacterTaskStats = doneByHero.isNotEmpty() || winByHero.isNotEmpty()
            val enrichedRoles = roles.map { role ->
                val done = doneByHero[role.heroId]
                val wins = winByHero[role.heroId]
                    ?: if (hasCharacterTaskStats && ((done ?: 0) > 0 || role.fightCount > 0)) 0 else null
                role.copy(winCount = wins, doneCount = done)
            }
            return ParsedPlayer(
                id = id,
                nick = nick,
                level = level,
                exp = exp,
                createTimeSec = createTime,
                loginTimeSec = loginTime,
                winCount = winCount,
                deductScore = deductScore,
                isShowData = isShowData,
                isShowFight = isShowFight,
                praiseNum = praiseNum,
                achieveIds = achieveIds,
                winMaps = winMaps,
                roles = enrichedRoles,
            )
        }

        private fun parsePlayerTaskConditions(
            r: ProtoReader,
            doneByHero: MutableMap<Int, Int>,
            winByHero: MutableMap<Int, Int>,
        ) {
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                if (f == 11 && w == ProtoReader.WIRE_LENGTH) {
                    val entry = r.readSlice()
                    var mapKey = 0
                    var condDataBytes: ProtoReader? = null
                    while (entry.hasNext()) {
                        val et = entry.nextTag() ?: break
                        val ef = ProtoReader.fieldNumber(et)
                        val ew = ProtoReader.wireType(et)
                        when {
                            ef == 1 && ew == ProtoReader.WIRE_32BIT -> mapKey = entry.readFixed32()
                            ef == 2 && ew == ProtoReader.WIRE_LENGTH -> condDataBytes = entry.readSlice()
                            else -> entry.skip(ew)
                        }
                    }
                    condDataBytes?.let { data ->
                        var condType = mapKey
                        val pairs = mutableListOf<Pair<Int, Int>>()
                        while (data.hasNext()) {
                            val dt = data.nextTag() ?: break
                            val df = ProtoReader.fieldNumber(dt)
                            val dw = ProtoReader.wireType(dt)
                            when {
                                df == 1 && dw == ProtoReader.WIRE_32BIT -> {
                                    val v = data.readFixed32()
                                    if (condType == 0) condType = v
                                }
                                df == 2 && dw == ProtoReader.WIRE_LENGTH -> {
                                    val p = data.readSlice()
                                    var count = 0
                                    var heroId = 0
                                    while (p.hasNext()) {
                                        val pt = p.nextTag() ?: break
                                        val pf = ProtoReader.fieldNumber(pt)
                                        val pw = ProtoReader.wireType(pt)
                                        when {
                                            pf == 1 && pw == ProtoReader.WIRE_32BIT -> count = p.readFixed32()
                                            pf == 2 && pw == ProtoReader.WIRE_32BIT -> heroId = p.readFixed32()
                                            else -> p.skip(pw)
                                        }
                                    }
                                    if (heroId > 0 && count >= 0) pairs += heroId to count
                                }
                                else -> data.skip(dw)
                            }
                        }
                        val target = when (condType) {
                            CONDITION_TOTAL_CHARACTER_DONE -> doneByHero
                            CONDITION_TOTAL_CHARACTER_WIN -> winByHero
                            else -> null
                        }
                        if (target != null) {
                            for ((heroId, count) in pairs) {
                                target[heroId] = count
                            }
                        }
                    }
                } else {
                    r.skip(w)
                }
            }
        }

        private fun parseRoleCard(r: ProtoReader, fallbackHeroId: Int): AccountRoleEntry {
            var defId = fallbackHeroId
            var exp = 0
            var lv = 0
            var breakthrough = false
            var fightCount = 0
            var collected = false
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 1 && w == ProtoReader.WIRE_32BIT -> defId = r.readFixed32()
                    f == 2 && w == ProtoReader.WIRE_32BIT -> exp = r.readFixed32()
                    f == 3 && w == ProtoReader.WIRE_32BIT -> lv = r.readFixed32()
                    f == 5 && w == ProtoReader.WIRE_VARINT -> breakthrough = r.readBool()
                    f == 6 && w == ProtoReader.WIRE_32BIT -> fightCount = r.readFixed32()
                    f == 8 && w == ProtoReader.WIRE_VARINT -> collected = r.readBool()
                    else -> r.skip(w)
                }
            }
            return AccountRoleEntry(defId, lv, exp, fightCount, breakthrough, collected)
        }

        internal fun parseFriendListS2C(bytes: ByteArray): ParsedFriendList {
            val r = ProtoReader(bytes)
            val list = mutableListOf<AccountFriendEntry>()
            var isEnd = false
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 1 && w == ProtoReader.WIRE_LENGTH -> list += parseFriendInfo(r.readSlice())
                    f == 2 && w == ProtoReader.WIRE_VARINT -> isEnd = r.readBool()
                    else -> r.skip(w)
                }
            }
            return ParsedFriendList(list, isEnd)
        }

        private fun parseFriendInfo(r: ProtoReader): AccountFriendEntry {
            var playerId = 0L
            var name = ""
            var roomId = 0L
            var playerCount = 0
            var roomState = 0
            var offlineTime = 0L
            var headIcon = 0
            var lv = 0
            var isOnline = false
            var isBusy = false
            var note = ""
            var guildId = 0L
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 1 && w == ProtoReader.WIRE_64BIT -> playerId = r.readFixed64()
                    f == 2 && w == ProtoReader.WIRE_LENGTH -> name = r.readString()
                    f == 3 && w == ProtoReader.WIRE_64BIT -> roomId = r.readFixed64()
                    f == 4 && w == ProtoReader.WIRE_32BIT -> playerCount = r.readFixed32()
                    f == 5 && w == ProtoReader.WIRE_VARINT -> roomState = r.readInt32()
                    f == 6 && w == ProtoReader.WIRE_64BIT -> offlineTime = r.readFixed64()
                    f == 8 && w == ProtoReader.WIRE_32BIT -> headIcon = r.readFixed32()
                    f == 9 && w == ProtoReader.WIRE_32BIT -> lv = r.readFixed32()
                    f == 12 && w == ProtoReader.WIRE_VARINT -> isOnline = r.readBool()
                    f == 14 && w == ProtoReader.WIRE_VARINT -> isBusy = r.readBool()
                    f == 16 && w == ProtoReader.WIRE_LENGTH -> note = r.readString()
                    f == 17 && w == ProtoReader.WIRE_64BIT -> guildId = r.readFixed64()
                    else -> r.skip(w)
                }
            }
            return AccountFriendEntry(
                uid = playerId,
                name = name.ifBlank { "玩家 #$playerId" },
                note = note,
                level = lv,
                headIcon = headIcon,
                presence = mapFriendPresence(isOnline, isBusy, roomId, roomState),
                roomId = roomId,
                playerCount = playerCount,
                offlineTimeSec = offlineTime,
                guildId = guildId,
            )
        }

        internal fun parseGetShowPlayerS2C(bytes: ByteArray): ParsedShowPlayer {
            val r = ProtoReader(bytes)
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                if (f == 1 && w == ProtoReader.WIRE_LENGTH) {
                    return parseShowPlayer(r.readSlice())
                } else {
                    r.skip(w)
                }
            }
            return ParsedShowPlayer()
        }

        private fun parseShowPlayer(r: ProtoReader): ParsedShowPlayer {
            var isShowData = false
            var isShowFight = false
            var praiseNum = 0
            val achieveIds = mutableListOf<Int>()
            var fightCount = 0
            var winFightCount = 0
            var roleCardCount = 0
            var useHero = 0
            var adornCount = 0
            var skinCount = 0
            val matches = mutableListOf<AccountMatchSummary>()

            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 6 && w == ProtoReader.WIRE_LENGTH -> r.readPackedFixed32(achieveIds)
                    f == 6 && w == ProtoReader.WIRE_32BIT -> achieveIds += r.readFixed32()
                    f == 7 && w == ProtoReader.WIRE_VARINT -> isShowData = r.readBool()
                    f == 8 && w == ProtoReader.WIRE_VARINT -> isShowFight = r.readBool()
                    f == 9 && w == ProtoReader.WIRE_LENGTH -> matches += parseShortFight(r.readSlice(), isReplay = false)
                    f == 10 && w == ProtoReader.WIRE_LENGTH -> {
                        val st = r.readSlice()
                        while (st.hasNext()) {
                            val t = st.nextTag() ?: break
                            val sf = ProtoReader.fieldNumber(t)
                            val sw = ProtoReader.wireType(t)
                            when {
                                sf == 1 && sw == ProtoReader.WIRE_32BIT -> fightCount = st.readFixed32()
                                sf == 2 && sw == ProtoReader.WIRE_32BIT -> winFightCount = st.readFixed32()
                                sf == 3 && sw == ProtoReader.WIRE_32BIT -> roleCardCount = st.readFixed32()
                                sf == 4 && sw == ProtoReader.WIRE_32BIT -> useHero = st.readFixed32()
                                sf == 5 && sw == ProtoReader.WIRE_32BIT -> adornCount = st.readFixed32()
                                sf == 6 && sw == ProtoReader.WIRE_32BIT -> skinCount = st.readFixed32()
                                else -> st.skip(sw)
                            }
                        }
                    }
                    f == 11 && w == ProtoReader.WIRE_32BIT -> praiseNum = r.readFixed32()
                    f == 12 && w == ProtoReader.WIRE_LENGTH -> matches += parseShortFight(r.readSlice(), isReplay = true)
                    else -> r.skip(w)
                }
            }

            // Record 与 ReplayRecord 按 ReplayId 或 Time:Index 去重，按时间降序排列。
            val dedup = LinkedHashMap<String, AccountMatchSummary>()
            for (m in matches) {
                val key = if (m.replayId.isNotBlank()) "id:${m.replayId}" else "ti:${m.timeSec}:${m.index}"
                val prev = dedup[key]
                if (prev == null || (prev.replayId.isBlank() && m.replayId.isNotBlank())) {
                    dedup[key] = m
                }
            }
            val ordered = dedup.values.sortedByDescending { it.timeSec }

            return ParsedShowPlayer(
                isShowData = isShowData,
                isShowFight = isShowFight,
                praiseNum = praiseNum,
                achieveIds = achieveIds.take(6),
                fightCount = fightCount,
                winFightCount = winFightCount,
                roleCardCount = roleCardCount,
                useHero = useHero,
                adornCount = adornCount,
                skinCount = skinCount,
                matches = ordered,
            )
        }

        private fun parseShortFight(r: ProtoReader, isReplay: Boolean): AccountMatchSummary {
            var time = 0L
            var rank = 0
            var heroId = 0
            var index = 0
            var mapType = 0
            var replayId = ""
            var version = ""
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 1 && w == ProtoReader.WIRE_64BIT -> time = r.readFixed64()
                    f == 2 && w == ProtoReader.WIRE_32BIT -> rank = r.readFixed32()
                    f == 3 && w == ProtoReader.WIRE_32BIT -> heroId = r.readFixed32()
                    f == 4 && w == ProtoReader.WIRE_32BIT -> index = r.readFixed32()
                    f == 5 && w == ProtoReader.WIRE_32BIT -> mapType = r.readFixed32()
                    f == 6 && w == ProtoReader.WIRE_LENGTH -> replayId = r.readString()
                    f == 7 && w == ProtoReader.WIRE_LENGTH -> version = r.readString()
                    else -> r.skip(w)
                }
            }
            return AccountMatchSummary(time, rank, heroId, index, mapType, replayId, version, isReplay = isReplay)
        }

        internal fun parseFightRecordS2C(bytes: ByteArray): List<AccountMatchPlayer> {
            val r = ProtoReader(bytes)
            val list = mutableListOf<AccountMatchPlayer>()
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                if (f == 1 && w == ProtoReader.WIRE_LENGTH && list.size < 16) {
                    val p = r.readSlice()
                    var uid = 0L
                    var name = ""
                    var inMatchLv = 0
                    var gold = 0
                    var heroId = 0
                    var slot = 0
                    var rank = 0
                    var gaveUp = false
                    var headIcon = 0
                    var playerLv = 0
                    while (p.hasNext()) {
                        val pt = p.nextTag() ?: break
                        val pf = ProtoReader.fieldNumber(pt)
                        val pw = ProtoReader.wireType(pt)
                        when {
                            pf == 1 && pw == ProtoReader.WIRE_64BIT -> uid = p.readFixed64()
                            pf == 2 && pw == ProtoReader.WIRE_LENGTH -> name = p.readString()
                            pf == 3 && pw == ProtoReader.WIRE_32BIT -> inMatchLv = p.readFixed32()
                            pf == 4 && pw == ProtoReader.WIRE_32BIT -> gold = p.readFixed32()
                            pf == 5 && pw == ProtoReader.WIRE_32BIT -> heroId = p.readFixed32()
                            pf == 6 && pw == ProtoReader.WIRE_32BIT -> slot = p.readFixed32()
                            pf == 7 && pw == ProtoReader.WIRE_32BIT -> rank = p.readFixed32()
                            pf == 9 && pw == ProtoReader.WIRE_VARINT -> gaveUp = p.readBool()
                            pf == 10 && pw == ProtoReader.WIRE_32BIT -> headIcon = p.readFixed32()
                            pf == 12 && pw == ProtoReader.WIRE_32BIT -> playerLv = p.readFixed32()
                            else -> p.skip(pw)
                        }
                    }
                    list += AccountMatchPlayer(
                        uid = uid,
                        name = name.ifBlank { "玩家 #$uid" },
                        playerLevel = playerLv,
                        heroId = heroId,
                        inMatchLevel = inMatchLv,
                        gold = gold,
                        rank = rank,
                        slot = slot,
                        gaveUp = gaveUp,
                        headIcon = headIcon,
                    )
                } else {
                    r.skip(w)
                }
            }
            return list.sortedWith(compareBy<AccountMatchPlayer> { if (it.rank > 0) it.rank else 99 }.thenBy { it.slot })
        }

        private fun parseGetPlayerSimpleS2C(bytes: ByteArray): AccountFriendEntry? {
            val r = ProtoReader(bytes)
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                if (f == 1 && w == ProtoReader.WIRE_LENGTH) return parseFriendInfo(r.readSlice())
                else r.skip(w)
            }
            return null
        }

        private fun parseSearchPlayerS2C(bytes: ByteArray): AccountFriendEntry? {
            val r = ProtoReader(bytes)
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                if (f == 1 && w == ProtoReader.WIRE_LENGTH) {
                    val info = r.readSlice()
                    var uid = 0L
                    var name = ""
                    var headIcon = 0
                    var lv = 0
                    var offlineTime = 0L
                    var isOnline = false
                    var isBusy = false
                    var guildId = 0L
                    while (info.hasNext()) {
                        val t = info.nextTag() ?: break
                        val inf = ProtoReader.fieldNumber(t)
                        val inw = ProtoReader.wireType(t)
                        when {
                            inf == 1 && inw == ProtoReader.WIRE_64BIT -> uid = info.readFixed64()
                            inf == 2 && inw == ProtoReader.WIRE_LENGTH -> name = info.readString()
                            inf == 3 && inw == ProtoReader.WIRE_32BIT -> headIcon = info.readFixed32()
                            inf == 4 && inw == ProtoReader.WIRE_32BIT -> lv = info.readFixed32()
                            inf == 7 && inw == ProtoReader.WIRE_64BIT -> offlineTime = info.readFixed64()
                            inf == 8 && inw == ProtoReader.WIRE_VARINT -> isOnline = info.readBool()
                            inf == 9 && inw == ProtoReader.WIRE_VARINT -> isBusy = info.readBool()
                            inf == 10 && inw == ProtoReader.WIRE_64BIT -> guildId = info.readFixed64()
                            else -> info.skip(inw)
                        }
                    }
                    if (uid <= 0L) return null
                    return AccountFriendEntry(
                        uid = uid,
                        name = name.ifBlank { "玩家 #$uid" },
                        note = "",
                        level = lv,
                        headIcon = headIcon,
                        presence = mapFriendPresence(isOnline, isBusy, 0L, 0),
                        roomId = 0L,
                        playerCount = 0,
                        offlineTimeSec = offlineTime,
                        guildId = guildId,
                    )
                } else {
                    r.skip(w)
                }
            }
            return null
        }

        private fun parseGetGuildsInfoS2C(bytes: ByteArray): Map<Long, AccountGuildSummary> {
            val result = mutableMapOf<Long, AccountGuildSummary>()
            val r = ProtoReader(bytes)
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                if (f == 2 && w == ProtoReader.WIRE_LENGTH) {
                    val entry = r.readSlice()
                    var key = 0L
                    var guild: AccountGuildSummary? = null
                    while (entry.hasNext()) {
                        val et = entry.nextTag() ?: break
                        val ef = ProtoReader.fieldNumber(et)
                        val ew = ProtoReader.wireType(et)
                        when {
                            ef == 1 && ew == ProtoReader.WIRE_64BIT -> key = entry.readFixed64()
                            ef == 2 && ew == ProtoReader.WIRE_LENGTH -> guild = parseGuild(entry.readSlice())
                            else -> entry.skip(ew)
                        }
                    }
                    if (guild != null) {
                        val id = if (guild.id > 0L) guild.id else key
                        if (id > 0L) result[id] = guild.copy(id = id)
                    }
                } else {
                    r.skip(w)
                }
            }
            return result
        }

        private fun parseGuild(r: ProtoReader): AccountGuildSummary {
            var id = 0L
            var name = ""
            var memberCount = 0
            var createTime = 0L
            var lastWeekActive = 0
            var announcement = ""
            while (r.hasNext()) {
                val tag = r.nextTag() ?: break
                val f = ProtoReader.fieldNumber(tag)
                val w = ProtoReader.wireType(tag)
                when {
                    f == 1 && w == ProtoReader.WIRE_64BIT -> id = r.readFixed64()
                    f == 2 && w == ProtoReader.WIRE_LENGTH -> name = r.readString()
                    f == 5 && w == ProtoReader.WIRE_32BIT -> memberCount = r.readFixed32()
                    f == 6 && w == ProtoReader.WIRE_64BIT -> createTime = r.readFixed64()
                    f == 8 && w == ProtoReader.WIRE_32BIT -> lastWeekActive = r.readFixed32()
                    f == 102 && w == ProtoReader.WIRE_LENGTH -> announcement = r.readString()
                    else -> r.skip(w)
                }
            }
            return AccountGuildSummary(id, name, memberCount, createTime, lastWeekActive, announcement)
        }

        /**
         * 从官方回放 CDN 拉取前 1 MB，解析 `1003 RunningGameS2C` -> `Room` (field 1) -> `MapId` (field 5)。
         */
        fun fetchReplayMapId(region: String, replayId: String): Int? {
            if (replayId.isBlank() || !Regex("^[A-Za-z0-9_-]{4,128}$").matches(replayId)) return null
            val base = if (region.equals("abroad", ignoreCase = true)) REPLAY_CDN_JP else REPLAY_CDN_CN
            val conn = (URL(base + replayId).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Range", "bytes=0-1048575")
            }
            return try {
                val code = conn.responseCode
                if (code !in 200..299) return null
                val bytes = conn.inputStream.use { it.readBytes() }
                extractMapIdFromReplayPrefix(bytes)
            } catch (_: Exception) {
                null
            } finally {
                conn.disconnect()
            }
        }

        internal fun extractMapIdFromReplayPrefix(bytes: ByteArray): Int? {
            var offset = 0
            while (offset + 6 <= bytes.size) {
                val cmd = ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
                val len = ByteBuffer.wrap(bytes, offset + 2, 4).order(ByteOrder.BIG_ENDIAN).int
                offset += 6
                if (len < 0 || offset + len > bytes.size) break
                if (cmd == 1003) {
                    val r = ProtoReader(bytes, offset, offset + len)
                    while (r.hasNext()) {
                        val tag = r.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(tag)
                        val w = ProtoReader.wireType(tag)
                        if (f == 1 && w == ProtoReader.WIRE_LENGTH) {
                            val room = r.readSlice()
                            while (room.hasNext()) {
                                val rt = room.nextTag() ?: break
                                val rf = ProtoReader.fieldNumber(rt)
                                val rw = ProtoReader.wireType(rt)
                                if (rf == 5 && rw == ProtoReader.WIRE_32BIT) {
                                    val mapId = room.readFixed32()
                                    return mapId.takeIf { it > 0 }
                                } else {
                                    room.skip(rw)
                                }
                            }
                        } else {
                            r.skip(w)
                        }
                    }
                    return null
                }
                offset += len
            }
            return null
        }
    }
}
