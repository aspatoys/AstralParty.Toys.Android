package com.hiynet.aspatoys.data.account

import com.hiynet.aspatoys.core.boolean
import com.hiynet.aspatoys.core.int
import com.hiynet.aspatoys.core.long
import com.hiynet.aspatoys.core.obj
import com.hiynet.aspatoys.core.objectArray
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class ReplayAnalysisStage {
    QUEUED,
    DOWNLOADING,
    ANALYZING,
}

sealed interface ReplayAnalysisState {
    data object Unavailable : ReplayAnalysisState
    data class Running(val stage: ReplayAnalysisStage) : ReplayAnalysisState
    data class Done(val summary: ReplayMatchSummary) : ReplayAnalysisState
    data class Error(val message: String) : ReplayAnalysisState
}

/**
 * 回放摘要下载、解析与本地 JSON 缓存仓库。
 *
 * - 只缓存体积约 1–3 KB 的结构化摘要 JSON，不长期留存原始 `.replay` 文件；
 * - 主用当前账号区服 CDN，404 自动回退另一区服 CDN；
 * - 磁盘目录最多保留 [MAX_CACHED_FILES] 份摘要，按修改时间清理最旧项。
 */
class ReplaySummaryStore(
    private val cacheDir: File,
    private val isBossMonster: (Int) -> Boolean,
) {
    private val memory = ConcurrentHashMap<String, ReplayMatchSummary>()

    fun getCached(replayId: String): ReplayMatchSummary? {
        val clean = replayId.trim()
        if (!ReplaySummaryAnalyzer.isValidReplayId(clean)) return null
        memory[clean]?.let { return it }
        val file = cacheFile(clean)
        if (!file.isFile) return null
        val loaded = runCatching { decodeJson(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        memory[clean] = loaded
        file.setLastModified(System.currentTimeMillis())
        return loaded
    }

    fun invalidate(replayId: String) {
        val clean = replayId.trim()
        if (!ReplaySummaryAnalyzer.isValidReplayId(clean)) return
        memory.remove(clean)
        runCatching { cacheFile(clean).delete() }
    }

    fun fetchAndAnalyze(
        replayId: String,
        primaryRegion: String,
        forceRefresh: Boolean = false,
        onStage: (ReplayAnalysisStage) -> Unit = {},
    ): ReplayMatchSummary {
        val clean = replayId.trim()
        require(ReplaySummaryAnalyzer.isValidReplayId(clean)) { "无效的回放编号。" }
        if (!forceRefresh) {
            getCached(clean)?.let { return it }
        }
        onStage(ReplayAnalysisStage.DOWNLOADING)
        val rawBytes = downloadFromCdn(clean, primaryRegion)
        onStage(ReplayAnalysisStage.ANALYZING)
        val summary = ReplaySummaryAnalyzer.analyze(
            bytes = rawBytes,
            isBossMonster = isBossMonster,
            fallbackReplayId = clean,
        )
        memory[clean] = summary
        saveToDisk(clean, summary)
        return summary
    }

    private fun downloadFromCdn(replayId: String, primaryRegion: String): ByteArray {
        val endpoints = if (primaryRegion.equals("abroad", ignoreCase = true)) {
            listOf(REPLAY_CDN_JP, REPLAY_CDN_CN)
        } else {
            listOf(REPLAY_CDN_CN, REPLAY_CDN_JP)
        }
        var lastError: Exception? = null
        for (base in endpoints) {
            val conn = (URL(base + replayId).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
            }
            try {
                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    lastError = IOException("回放已过期或 CDN 暂未收录（HTTP 404）")
                    continue
                }
                if (code !in 200..299) {
                    lastError = IOException("回放下载失败（HTTP $code）")
                    continue
                }
                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_REPLAY_BYTES) {
                    throw IOException("回放文件过大（超过 64 MB 限制）")
                }
                val out = ByteArrayOutputStream(if (contentLength in 1..4_194_304) contentLength.toInt() else 65_536)
                val buf = ByteArray(16_384)
                var total = 0L
                conn.inputStream.use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_REPLAY_BYTES) {
                            throw IOException("回放文件过大（超过 64 MB 限制）")
                        }
                        out.write(buf, 0, n)
                    }
                }
                val result = out.toByteArray()
                if (result.size < 6) {
                    lastError = IOException("回放文件内容为空或已损坏")
                    continue
                }
                return result
            } catch (e: IOException) {
                lastError = e
            } finally {
                conn.disconnect()
            }
        }
        throw lastError ?: IOException("回放下载失败，请稍后重试")
    }

    private fun cacheFile(replayId: String): File = File(cacheDir, "$replayId.json")

    private fun saveToDisk(replayId: String, summary: ReplayMatchSummary) {
        runCatching {
            if (!cacheDir.isDirectory) cacheDir.mkdirs()
            val target = cacheFile(replayId)
            val tmp = File(cacheDir, "$replayId.tmp")
            tmp.writeText(encodeJson(summary), Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(encodeJson(summary), Charsets.UTF_8)
                tmp.delete()
            }
            pruneOldFiles()
        }
    }

    private fun pruneOldFiles() {
        val files = cacheDir.listFiles { f -> f.isFile && f.name.endsWith(".json") } ?: return
        if (files.size <= MAX_CACHED_FILES) return
        files.sortBy { it.lastModified() }
        val toRemove = files.size - MAX_CACHED_FILES
        for (i in 0 until toRemove) {
            files[i].delete()
        }
    }

    companion object {
        private const val SCHEMA_VERSION = 1
        private const val MAX_REPLAY_BYTES = 64L * 1024L * 1024L
        private const val MAX_CACHED_FILES = 200
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 25_000
        private const val REPLAY_CDN_CN = "https://sereplaycn.feimogames.com/prod/"
        private const val REPLAY_CDN_JP = "https://sereplayjp.feimogames.com/prod/"

        internal fun encodeJson(summary: ReplayMatchSummary): String = buildJsonObject {
            put("v", SCHEMA_VERSION)
            put("replayId", summary.replayId)
            put("mapId", summary.mapId)
            put("mapType", summary.mapType)
            put("isPve", summary.isPve)
            put("difficulty", summary.difficulty)
            put("hasFinish", summary.hasFinish)
            put("winnerId", summary.winnerId)
            put("roundCount", summary.roundCount)
            put("durationSec", summary.durationSec)
            put("bossMonsterId", summary.bossMonsterId)
            put("version", summary.version)
            put("ranks", buildJsonObject {
                for ((pid, rank) in summary.ranks) {
                    put(pid.toString(), rank)
                }
            })
            put("players", buildJsonArray {
                for (p in summary.players) {
                    add(buildJsonObject {
                        put("playerId", p.playerId)
                        put("nickname", p.nickname)
                        put("heroId", p.heroId)
                        put("teamId", p.teamId)
                        put("damage", p.damage)
                        put("effectiveDamage", p.effectiveDamage)
                        put("earnedGold", p.earnedGold)
                        put("finalGold", p.finalGold)
                        put("kills", p.kills)
                        put("deaths", p.deaths)
                        put("finalBossKill", p.finalBossKill)
                        put("relicIds", buildJsonArray {
                            for (rid in p.relicIds) add(JsonPrimitive(rid))
                        })
                    })
                }
            })
        }.toString()

        internal fun decodeJson(text: String): ReplayMatchSummary? {
            val root = parseJsonObjectOrNull(text) ?: return null
            if (root.int("v") != SCHEMA_VERSION) return null
            val replayId = root.string("replayId")
            val ranksObj = root.obj("ranks")
            val ranks = buildMap {
                ranksObj?.forEach { (k, v) ->
                    val pid = k.toLongOrNull()
                    val rank = (v as? JsonPrimitive)?.content?.toIntOrNull()
                    if (pid != null && rank != null) put(pid, rank)
                }
            }
            val players = root.objectArray("players").map { po ->
                val relicArr = po["relicIds"] as? JsonArray ?: JsonArray(emptyList())
                val relicIds = relicArr.mapNotNull { (it as? JsonPrimitive)?.content?.toIntOrNull() }
                ReplayMatchPlayerSummary(
                    playerId = po.long("playerId"),
                    nickname = po.string("nickname"),
                    heroId = po.int("heroId"),
                    teamId = po.int("teamId"),
                    damage = po.int("damage"),
                    effectiveDamage = po.int("effectiveDamage"),
                    earnedGold = po.int("earnedGold"),
                    finalGold = po.int("finalGold"),
                    kills = po.int("kills"),
                    deaths = po.int("deaths"),
                    finalBossKill = po.boolean("finalBossKill"),
                    relicIds = relicIds,
                )
            }
            return ReplayMatchSummary(
                replayId = replayId,
                mapId = root.int("mapId"),
                mapType = root.int("mapType"),
                isPve = root.boolean("isPve"),
                difficulty = root.int("difficulty"),
                hasFinish = root.boolean("hasFinish"),
                winnerId = root.long("winnerId"),
                ranks = ranks,
                roundCount = root.int("roundCount"),
                durationSec = root.long("durationSec"),
                bossMonsterId = root.int("bossMonsterId"),
                version = root.string("version"),
                players = players,
            )
        }
    }
}
