package com.hiynet.aspatoys.data.account

/**
 * 「我的账号」查询与连接错误；[reason] 对应与桌面版一致的固定错误码，
 * 绝不包含凭据原文或敏感 token。
 */
class AccountQueryException(
    val reason: String,
    override val message: String,
    val command: Int = 0,
    val serverError: Int = 0,
    cause: Throwable? = null,
) : Exception(message, cause)

data class AccountCredentialSummary(
    val uid: Long,
    val region: String,
    val host: String,
    val port: Int,
    val clientVersion: String,
    val capturedUtc: String,
    val protocolVersion: String,
    val jwtExpired: Boolean = false,
    val jwtExpiresAtEpochSec: Long? = null,
)

/** 完整凭据（仅驻留内存，绝不写日志或导出）。 */
data class AccountCredential(
    val uid: Long,
    val region: String,
    val host: String,
    val port: Int,
    val clientVersion: String,
    val capturedUtc: String,
    val connectRequestBytes: ByteArray,
    val protocolVersion1: Int,
    val protocolVersion2: Int,
    val protocolVersion3: Int,
    val jwtExpiresAtEpochSec: Long? = null,
) {
    fun summary(nowEpochSec: Long = System.currentTimeMillis() / 1000L): AccountCredentialSummary =
        AccountCredentialSummary(
            uid = uid,
            region = region,
            host = host,
            port = port,
            clientVersion = clientVersion,
            capturedUtc = capturedUtc,
            protocolVersion = "$protocolVersion1.$protocolVersion2.$protocolVersion3",
            jwtExpired = jwtExpiresAtEpochSec != null && jwtExpiresAtEpochSec <= nowEpochSec,
            jwtExpiresAtEpochSec = jwtExpiresAtEpochSec,
        )
}

data class AccountOverview(
    val uid: Long,
    val nick: String,
    val level: Int,
    val exp: Int,
    val expNeed: Int,
    val region: String,
    val createdAtSec: Long,
    val lastLoginAtSec: Long,
    val creditScore: Int,
    val showDataPublic: Boolean,
    val showFightPublic: Boolean,
    val fightCount: Int,
    val winCount: Int,
    val praiseNum: Int,
    val roleCardCount: Int,
    val skinCount: Int,
    val adornCount: Int,
    val useHeroId: Int,
    val achieveIds: List<Int>,
    val winMaps: List<AccountWinMap>,
    val roles: List<AccountRoleEntry>,
    val recentMatches: List<AccountMatchSummary>,
) {
    val winRatePercent: Double
        get() = if (fightCount > 0) winCount * 100.0 / fightCount else 0.0
}

data class AccountWinMap(
    val mapId: Int,
    val winCount: Int,
)

data class AccountRoleEntry(
    val heroId: Int,
    val level: Int,
    val exp: Int,
    val fightCount: Int,
    val breakthrough: Boolean,
    val collected: Boolean,
    val winCount: Int? = null,
    val doneCount: Int? = null,
) {
    /** 兼容仅通过任务统计记录的试玩/对局场次，与 Windows Toys 口径一致。 */
    val effectiveFightCount: Int
        get() = maxOf(fightCount, doneCount ?: 0)

    /** 胜率分母优先取完成对局数，其次回退角色卡场次。 */
    val winBase: Int
        get() = if (doneCount != null && doneCount > 0) doneCount else fightCount

    /** 角色胜率（0.0..100.0）；无胜场统计或未出战时为 null。 */
    val winRatePercent: Double?
        get() {
            val wins = winCount ?: return null
            val base = winBase
            if (base <= 0) return null
            return wins.coerceIn(0, base) * 100.0 / base
        }
}

enum class FriendPresence(val label: String) {
    ONLINE("在线"),
    BUSY("忙碌"),
    ROOM("房间中"),
    PLAYING("对局中"),
    OFFLINE("离线"),
    UNKNOWN("在线"),
}

data class AccountFriendEntry(
    val uid: Long,
    val name: String,
    val note: String,
    val level: Int,
    val headIcon: Int,
    val presence: FriendPresence,
    val roomId: Long,
    val playerCount: Int,
    val offlineTimeSec: Long,
    val guildId: Long,
)

data class AccountMatchSummary(
    val timeSec: Long,
    val rank: Int,
    val heroId: Int,
    val index: Int,
    val mapType: Int,
    val replayId: String,
    val version: String,
    val isReplay: Boolean = false,
    val mapId: Int? = null,
) {
    val stableKey: String
        get() = if (replayId.isNotBlank()) "r:$replayId" else "m:$timeSec:$index:$heroId"
}

data class AccountMatchPlayer(
    val uid: Long,
    val name: String,
    val playerLevel: Int,
    val heroId: Int,
    val inMatchLevel: Int,
    val gold: Int,
    val rank: Int,
    val slot: Int,
    val gaveUp: Boolean,
    val headIcon: Int,
)

data class AccountGuildSummary(
    val id: Long,
    val name: String,
    val memberCount: Int,
    val createTimeSec: Long,
    val lastWeekActiveCount: Int,
    val announcement: String,
)

data class PlayerLookupResult(
    val uid: Long,
    val name: String,
    val level: Int,
    val headIcon: Int,
    val presence: FriendPresence,
    val roomId: Long,
    val playerCount: Int,
    val offlineTimeSec: Long,
    val guild: AccountGuildSummary?,
    val showDataPublic: Boolean,
    val showFightPublic: Boolean,
    val fightCount: Int,
    val winCount: Int,
    val praiseNum: Int,
    val roleCardCount: Int,
    val skinCount: Int,
    val adornCount: Int,
    val useHeroId: Int,
    val achieveIds: List<Int>,
    val recentMatches: List<AccountMatchSummary>,
) {
    val winRatePercent: Double
        get() = if (fightCount > 0) winCount * 100.0 / fightCount else 0.0
}

object AccountModeNames {
    fun mapTypeName(mapType: Int): String = when (mapType) {
        1 -> "标准 PVP"
        2 -> "新手 PVP"
        3 -> "无限火力"
        4 -> "PVE 合作"
        5 -> "战役 PVP"
        6 -> "战役 PVE"
        7 -> "非对称对抗"
        8 -> "练习 PVP"
        9 -> "练习 PVE"
        10 -> "PVE 新手"
        11 -> "幸运星争夺战"
        12 -> "词条 PVE"
        else -> "模式 #$mapType"
    }

    fun regionLabel(region: String): String = when (region.lowercase()) {
        "china" -> "国服"
        "abroad" -> "国际服"
        else -> "未知区服"
    }
}
