package com.hiynet.aspatoys.data.contentpatcher

import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.data.audio.AudioSchemes
import com.hiynet.aspatoys.data.cards.CardPackageStore
import com.hiynet.aspatoys.data.characters.CharacterSkinFormat
import com.hiynet.aspatoys.data.characters.CharacterSkins
import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.custom.SafePaths
import com.hiynet.aspatoys.data.custom.decimal
import com.hiynet.aspatoys.data.custom.flag
import com.hiynet.aspatoys.data.custom.list
import com.hiynet.aspatoys.data.custom.text
import com.hiynet.aspatoys.data.loader.LegacyModMigration
import com.hiynet.aspatoys.data.loader.LoaderFs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 安卓端 Content Patcher 内容包管理器：
 *
 * 盘上结构与 Windows 版 Toys / CesiumLoader 4.1.15+ 完全一致：
 * ```
 * <加载器>/content-packs/<内容包>/manifest.json
 * <加载器>/content-packs/<内容包>/content.json
 * <加载器>/content-packs/<内容包>/assets/...
 * <加载器>/mods/ContentPatcherMod/config.json
 * ```
 *
 * 支持标准内容包 ZIP 导入导出、旧版卡面/音效/角色皮肤 ZIP 自动转换，以及设备内旧版方案一键迁移。
 */
class ContentPackManager(
    private val fs: LoaderFs,
    private val tempDir: File,
) {
    fun packsRoot(root: String): String = "$root/$PacksFolderName"

    fun packDir(root: String, folderName: String): String {
        requireSafeFolder(folderName)
        return "${packsRoot(root)}/$folderName"
    }

    // ============================== 配置与设置 ==============================

    fun settings(root: String): ContentPatcherSettings {
        val mod = ModLocation.find(fs, root, ModId)
        val obj = CustomJson.parse(fs.readText(mod.configPath)) ?: return ContentPatcherSettings(mod)
        val disabled = obj.list("DisabledPacks")
            .mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
        val options = linkedMapOf<String, Map<String, String>>()
        val optsNode = obj["PackOptions"] as? JsonObject
        if (optsNode != null) {
            for ((packId, rawMap) in optsNode) {
                val inner = rawMap as? JsonObject ?: continue
                val map = linkedMapOf<String, String>()
                for ((k, v) in inner) {
                    if (v is JsonPrimitive) map[k] = v.content
                }
                if (map.isNotEmpty()) options[packId] = map
            }
        }
        return ContentPatcherSettings(
            mod = mod,
            enabled = obj.flag("Enabled", true),
            fixCharacterFlicker = obj.flag("FixCharacterFlicker", true),
            enableUsmCardVideos = obj.flag("EnableUsmCardVideos", true),
            debugLogging = obj.flag("DebugLogging", false),
            disabledPacks = disabled,
            packOptions = options,
        )
    }

    fun saveSettings(root: String, next: ContentPatcherSettings): ContentPatcherSettings {
        val mod = ModLocation.find(fs, root, ModId)
        val existing = CustomJson.parse(fs.readText(mod.configPath))
        val comments = existing?.get("_comments")

        val merged = buildJsonObject {
            if (existing != null) {
                for ((k, v) in existing) {
                    if (k.lowercase() in KnownConfigKeys) continue
                    put(k, v)
                }
            }
            put("Enabled", next.enabled)
            put("FixCharacterFlicker", next.fixCharacterFlicker)
            put("EnableUsmCardVideos", next.enableUsmCardVideos)
            put("DebugLogging", next.debugLogging)
            put("DisabledPacks", buildJsonArray {
                next.disabledPacks.map { it.trim() }.filter { it.isNotEmpty() }
                    .distinctBy { it.lowercase() }
                    .forEach { add(JsonPrimitive(it)) }
            })
            put("PackOptions", buildJsonObject {
                for ((packId, opts) in next.packOptions) {
                    put(packId, buildJsonObject {
                        for ((k, v) in opts) put(k, v)
                    })
                }
            })
            if (comments != null) put("_comments", comments)
        }
        val targetPath = if (mod.installed) mod.configPath else "$root/mods/$ModId/config.json"
        fs.makeDirectories(targetPath.substringBeforeLast('/'))
        fs.writeText(targetPath, CustomJson.write(merged))
        return settings(root)
    }

    // ============================== 内容包读写 ==============================

    fun listPacks(root: String): List<ContentPackSummary> {
        val dir = packsRoot(root)
        val cfg = settings(root)
        val disabledSet = cfg.disabledPacks.map { it.lowercase() }.toSet()
        val folders = fs.listDirectories(dir).filter { !it.startsWith(".") && isSafeFolder(it) }.sortedBy { it.lowercase() }
        return folders.mapNotNull { folder ->
            val base = "$dir/$folder"
            val manifestText = fs.readText("$base/manifest.json")
            val contentText = fs.readText("$base/content.json")
            if (manifestText.isNullOrBlank() && contentText.isNullOrBlank()) return@mapNotNull null
            if (manifestText.isNullOrBlank() || contentText.isNullOrBlank()) {
                return@mapNotNull ContentPackSummary(
                    folderName = folder,
                    id = folder,
                    name = folder,
                    enabled = folder.lowercase() !in disabledSet,
                    error = if (manifestText.isNullOrBlank()) "缺少 manifest.json" else "缺少 content.json",
                )
            }
            runCatching {
                val manifest = parseManifest(manifestText, folder)
                val doc = parseDocument(contentText)
                summarizePack(folder, manifest, doc, cfg)
            }.getOrElse { err ->
                ContentPackSummary(
                    folderName = folder,
                    id = folder,
                    name = folder,
                    enabled = folder.lowercase() !in disabledSet,
                    error = err.message ?: "内容包清单无法解析",
                )
            }
        }
    }

    fun loadPack(root: String, folderName: String): Pair<ContentPackManifest, ContentPatchDocument> {
        val dir = packDir(root, folderName)
        val manifestText = fs.readText("$dir/manifest.json")?.takeIf { it.isNotBlank() }
            ?: error("找不到内容包清单：$folderName/manifest.json")
        val contentText = fs.readText("$dir/content.json")?.takeIf { it.isNotBlank() }
            ?: error("找不到内容包规则：$folderName/content.json")
        return parseManifest(manifestText, folderName) to parseDocument(contentText)
    }

    fun saveDocument(root: String, folderName: String, doc: ContentPatchDocument) {
        val dir = packDir(root, folderName)
        check(fs.exists("$dir/manifest.json")) { "内容包不存在：$folderName" }
        fs.writeText("$dir/content.json", serializeDocument(doc))
    }

    fun setPackEnabled(root: String, packId: String, enabled: Boolean): ContentPatcherSettings {
        val cfg = settings(root)
        val nextDisabled = cfg.disabledPacks.filterNot { it.equals(packId, true) }.toMutableList()
        if (!enabled) nextDisabled += packId
        val saved = saveSettings(root, cfg.copy(disabledPacks = nextDisabled))
        if (enabled) {
            LegacyModMigration.transitionToContentPatcher(fs, root, enableContentPatcher = true)
        }
        return saved
    }

    fun setPackOption(root: String, packId: String, key: String, value: String): ContentPatcherSettings {
        val cfg = settings(root)
        val all = cfg.packOptions.mapValues { it.value.toMutableMap() }.toMutableMap()
        val existingKey = all.keys.firstOrNull { it.equals(packId, true) } ?: packId
        val inner = all.getOrPut(existingKey) { linkedMapOf() }
        inner[key] = value
        return saveSettings(root, cfg.copy(packOptions = all))
    }

    fun createPack(
        root: String,
        id: String,
        name: String,
        author: String = "",
        description: String = "",
        version: String = "1.0.0",
        license: String = "",
    ): ContentPackSummary {
        val safeId = makeSafePackId(id)
        val dir = packDir(root, safeId)
        check(!fs.exists(dir)) { "内容包「$safeId」已存在。" }
        val manifest = ContentPackManifest(
            id = safeId,
            name = name.trim().ifBlank { safeId },
            author = author.trim(),
            version = version.trim().ifBlank { "1.0.0" },
            description = description.trim(),
            license = license.trim(),
        )
        val doc = ContentPatchDocument()
        fs.makeDirectories("$dir/assets")
        fs.writeText("$dir/manifest.json", serializeManifest(manifest))
        fs.writeText("$dir/content.json", serializeDocument(doc))
        LegacyModMigration.transitionToContentPatcher(fs, root, enableContentPatcher = true)
        return listPacks(root).first { it.folderName == safeId }
    }

    fun updateManifest(
        root: String,
        folderName: String,
        name: String,
        author: String,
        version: String,
        description: String,
        license: String,
    ): ContentPackManifest {
        val dir = packDir(root, folderName)
        val (existing, _) = loadPack(root, folderName)
        val updated = existing.copy(
            name = name.trim().ifBlank { existing.id.ifBlank { folderName } },
            author = author.trim(),
            version = version.trim().ifBlank { "1.0.0" },
            description = description.trim(),
            license = license.trim(),
        )
        fs.writeText("$dir/manifest.json", serializeManifest(updated))
        return updated
    }

    fun readPackAsset(root: String, folderName: String, relativePath: String): ByteArray? {
        val rel = SafePaths.relative(relativePath)
        return fs.readBytes("${packDir(root, folderName)}/$rel")?.takeIf { it.isNotEmpty() }
    }

    fun assetStats(root: String, folderName: String, relativePath: String): Pair<Long, Long> {
        val rel = SafePaths.relative(relativePath)
        return fs.fileStats("${packDir(root, folderName)}/$rel")
    }

    // ============================== 卡面皮肤编辑 ==============================

    /** 替换或新增单张卡面静态图片规则（`Texture:<AssetKey>`）。 */
    fun setCardImage(
        root: String,
        folderName: String,
        assetKey: String,
        localImageFile: File,
        ext: String = "png",
    ): ContentPatchDocument {
        val cleanExt = ext.trim().trimStart('.').lowercase()
        require(cleanExt in setOf("png", "jpg", "jpeg")) { "仅支持 PNG 或 JPG 格式图片。" }
        require(localImageFile.isFile && localImageFile.length() > 0L) { "找不到待写入的图片文件。" }
        val key = normalizeCardTextureKey(assetKey)
        require(isValidAssetKey(key)) { "卡面标识格式无效：$assetKey" }

        val dir = packDir(root, folderName)
        val (_, doc) = loadPack(root, folderName)
        val safeStem = sanitizeAssetStem(key)
        val rel = "assets/cards/$safeStem.$cleanExt"
        writePackAsset(dir, rel, localImageFile)

        val target = "Texture:$key"
        val cardId = extractHandCardId(key)
        val sfwCardId = extractSfwHandCardId(key)
        val staleTargets = hashSetOf(target.lowercase())
        if (cardId > 0) {
            staleTargets += "card:$cardId"
            staleTargets += "cardvideo:$cardId"
            staleTargets += "cardvideofull:$cardId"
        }
        if (sfwCardId > 0) {
            staleTargets += "cardsfw:$sfwCardId"
        }
        val staleFiles = doc.changes
            .filter { it.target.lowercase() in staleTargets }
            .map { it.fromFile }
        val next = doc.changes.filterNot {
            val t = it.target.lowercase()
            t in staleTargets && !t.equals(target, ignoreCase = true)
        }

        val entry = ContentPatchEntry(
            logName = "Card $key",
            action = "Load",
            target = target,
            fromFile = rel,
            enabled = true,
        )
        val updatedDoc = doc.copy(changes = upsertRule(next, entry))
        saveDocument(root, folderName, updatedDoc)
        cleanupUnusedAssets(dir, staleFiles, updatedDoc)
        return updatedDoc
    }

    /** 绑定或更新手牌 `.usm` 动态卡面规则（`CardVideo:<id>` / `CardVideoFull:<id>`）。 */
    fun setCardVideo(
        root: String,
        folderName: String,
        cardId: Int,
        localUsmFile: File,
        fullCard: Boolean = false,
    ): ContentPatchDocument {
        require(cardId > 0) { "需要有效的手牌数字 ID。" }
        validateUsmFile(localUsmFile)?.let { error(it) }

        val dir = packDir(root, folderName)
        val (_, doc) = loadPack(root, folderName)
        val rel = "assets/videos/VCard_$cardId.usm"
        writePackAsset(dir, rel, localUsmFile)

        val normalTarget = "CardVideo:$cardId"
        val fullTarget = "CardVideoFull:$cardId"
        val staleFiles = doc.changes
            .filter { it.target.equals(normalTarget, true) || it.target.equals(fullTarget, true) }
            .map { it.fromFile }
        val next = doc.changes.filterNot {
            it.target.equals(normalTarget, true) || it.target.equals(fullTarget, true)
        }
        val entry = ContentPatchEntry(
            logName = "CardVideo $cardId",
            action = "Load",
            target = if (fullCard) fullTarget else normalTarget,
            fromFile = rel,
            enabled = true,
            fullCard = fullCard,
        )
        val updatedDoc = doc.copy(changes = next + entry)
        saveDocument(root, folderName, updatedDoc)
        cleanupUnusedAssets(dir, staleFiles, updatedDoc)
        return updatedDoc
    }

    /** 切换已绑定动态卡面的普通 / 全图显示模式。 */
    fun setCardVideoMode(
        root: String,
        folderName: String,
        cardId: Int,
        fullCard: Boolean,
    ): ContentPatchDocument {
        require(cardId > 0) { "需要有效的手牌数字 ID。" }
        val (_, doc) = loadPack(root, folderName)
        val normalTarget = "CardVideo:$cardId"
        val fullTarget = "CardVideoFull:$cardId"
        val existing = doc.changes.lastOrNull {
            it.target.equals(normalTarget, true) || it.target.equals(fullTarget, true)
        } ?: error("该卡牌尚未绑定动态卡面视频。")

        val next = doc.changes.filterNot {
            it.target.equals(normalTarget, true) || it.target.equals(fullTarget, true)
        } + existing.copy(
            logName = existing.logName.ifBlank { "CardVideo $cardId" },
            target = if (fullCard) fullTarget else normalTarget,
            fullCard = fullCard,
        )
        val updatedDoc = doc.copy(changes = next)
        saveDocument(root, folderName, updatedDoc)
        return updatedDoc
    }

    /** 移除单张卡面的图片/动态规则，并清理不再被引用的资产文件。 */
    fun removeCardRule(
        root: String,
        folderName: String,
        assetKey: String,
        cardId: Int = 0,
    ): ContentPatchDocument {
        val dir = packDir(root, folderName)
        val (_, doc) = loadPack(root, folderName)
        val trimmedKey = assetKey.trim()
        val isSfw = trimmedKey.endsWith("_sfw", ignoreCase = true)
        val effectiveCardId = if (cardId > 0) cardId else extractHandCardId(trimmedKey)
        val sfwCardId = extractSfwHandCardId(trimmedKey)
        val targets = hashSetOf<String>()
        if (trimmedKey.isNotEmpty()) targets += "Texture:$trimmedKey".lowercase()
        if (isSfw) {
            val id = if (sfwCardId > 0) sfwCardId else cardId
            if (id > 0) targets += "CardSfw:$id".lowercase()
        } else if (effectiveCardId > 0) {
            targets += "Card:$effectiveCardId".lowercase()
            targets += "CardVideo:$effectiveCardId".lowercase()
            targets += "CardVideoFull:$effectiveCardId".lowercase()
        }
        val staleFiles = doc.changes.filter { it.target.lowercase() in targets }.map { it.fromFile }
        val updatedDoc = doc.copy(changes = doc.changes.filterNot { it.target.lowercase() in targets })
        saveDocument(root, folderName, updatedDoc)
        cleanupUnusedAssets(dir, staleFiles, updatedDoc)
        return updatedDoc
    }

    // ============================== 音效皮肤编辑 ==============================

    /**
     * 设置单条音效的替换音频或静音规则：
     * 与桌面版 `ContentPackEditors.SetAudioReplacement` 保持一致，同时写入 `Audio:<configId>` 与 `Audio:<eventName>`，
     * 静音规则以 `FromFile = ""` 表示。
     */
    fun setAudioReplacement(
        root: String,
        folderName: String,
        configId: Int,
        eventName: String,
        localWavFile: File? = null,
        sourceName: String = "",
        channel: String = "Sfx",
        volume: Float = 1f,
        loop: Boolean = true,
        muteOnly: Boolean = false,
    ): ContentPatchDocument {
        val trimmedEvent = eventName.trim()
        require(configId > 0 || trimmedEvent.isNotEmpty()) { "需要有效的音效编号或事件名。" }

        val dir = packDir(root, folderName)
        val (_, doc) = loadPack(root, folderName)
        val fromFile = if (muteOnly) {
            ""
        } else {
            require(localWavFile != null && localWavFile.isFile && localWavFile.length() > 0L) { "找不到待写入的 WAV 音频文件。" }
            val rawStem = sourceName.substringBeforeLast('.').trim()
            val cleanStem = sanitizeAssetStemOrNull(rawStem)
            val safeBase = when {
                configId > 0 && cleanStem != null -> sanitizeAssetStem("${configId}_$cleanStem")
                configId > 0 -> sanitizeAssetStem("${configId}_${trimmedEvent.ifBlank { "audio" }}")
                trimmedEvent.isNotEmpty() && cleanStem != null -> sanitizeAssetStem("${trimmedEvent}_$cleanStem")
                trimmedEvent.isNotEmpty() -> sanitizeAssetStem(trimmedEvent)
                else -> sanitizeAssetStem(rawStem.ifBlank { "audio" })
            }
            val rel = "assets/audio/$safeBase.wav"
            writePackAsset(dir, rel, localWavFile)
            rel
        }

        val ch = normalizeAudioChannel(channel)
        val vol = volume.coerceIn(MinAudioVolume, MaxAudioVolume)
        val loopOpt: Boolean? = if (ch.equals("Bgm", true)) loop else null

        val matchTargets = buildSet {
            if (configId > 0) add("Audio:$configId".lowercase())
            if (trimmedEvent.isNotEmpty()) add("Audio:$trimmedEvent".lowercase())
        }
        val staleFiles = doc.changes.filter { it.target.lowercase() in matchTargets }.map { it.fromFile }

        var next = doc.changes
        if (configId > 0) {
            next = upsertRule(
                next,
                ContentPatchEntry(
                    logName = if (trimmedEvent.isNotEmpty()) "$trimmedEvent ($configId)" else "Audio $configId",
                    action = "Load",
                    target = "Audio:$configId",
                    fromFile = fromFile,
                    enabled = true,
                    channel = ch,
                    volume = vol,
                    loop = loopOpt,
                ),
            )
        }
        if (trimmedEvent.isNotEmpty()) {
            next = upsertRule(
                next,
                ContentPatchEntry(
                    logName = trimmedEvent,
                    action = "Load",
                    target = "Audio:$trimmedEvent",
                    fromFile = fromFile,
                    enabled = true,
                    channel = ch,
                    volume = vol,
                    loop = loopOpt,
                ),
            )
        }
        val updatedDoc = doc.copy(changes = next)
        saveDocument(root, folderName, updatedDoc)
        cleanupUnusedAssets(dir, staleFiles, updatedDoc)
        return updatedDoc
    }

    /** 更新已存在音效规则的通道、音量倍率与循环选项。 */
    fun updateAudioMeta(
        root: String,
        folderName: String,
        configId: Int,
        eventName: String,
        channel: String,
        volume: Float,
        loop: Boolean,
    ): ContentPatchDocument {
        val trimmedEvent = eventName.trim()
        val matchTargets = buildSet {
            if (configId > 0) add("Audio:$configId".lowercase())
            if (trimmedEvent.isNotEmpty()) add("Audio:$trimmedEvent".lowercase())
        }
        require(matchTargets.isNotEmpty()) { "需要有效的音效编号或事件名。" }

        val (_, doc) = loadPack(root, folderName)
        val ch = normalizeAudioChannel(channel)
        val vol = volume.coerceIn(MinAudioVolume, MaxAudioVolume)
        val loopOpt: Boolean? = if (ch.equals("Bgm", true)) loop else null

        var matched = false
        val next = doc.changes.map { entry ->
            if (entry.target.lowercase() in matchTargets) {
                matched = true
                entry.copy(channel = ch, volume = vol, loop = loopOpt)
            } else entry
        }
        check(matched) { "该音效尚未配置自定义规则。" }
        val updatedDoc = doc.copy(changes = next)
        saveDocument(root, folderName, updatedDoc)
        return updatedDoc
    }

    /** 移除单条音效规则，并清理不再被引用的音频文件。 */
    fun removeAudioRule(
        root: String,
        folderName: String,
        configId: Int,
        eventName: String,
    ): ContentPatchDocument {
        val dir = packDir(root, folderName)
        val (_, doc) = loadPack(root, folderName)
        val trimmedEvent = eventName.trim()
        val matchTargets = buildSet {
            if (configId > 0) add("Audio:$configId".lowercase())
            if (trimmedEvent.isNotEmpty()) add("Audio:$trimmedEvent".lowercase())
        }
        val staleFiles = doc.changes.filter { it.target.lowercase() in matchTargets }.map { it.fromFile }
        val updatedDoc = doc.copy(changes = doc.changes.filterNot { it.target.lowercase() in matchTargets })
        saveDocument(root, folderName, updatedDoc)
        cleanupUnusedAssets(dir, staleFiles, updatedDoc)
        return updatedDoc
    }

    private fun writePackAsset(packDir: String, relativePath: String, localFile: File) {
        val cleanRel = SafePaths.relative(relativePath)
        val remotePath = "$packDir/$cleanRel"
        fs.makeDirectories(remotePath.substringBeforeLast('/'))
        fs.copyIn(localFile, remotePath)
        check(fs.fileSize(remotePath) == localFile.length()) { "内容包资源写入不完整：$cleanRel" }
    }

    private fun cleanupUnusedAssets(packDir: String, candidates: Collection<String>, doc: ContentPatchDocument) {
        if (candidates.isEmpty()) return
        val inUse = hashSetOf<String>()
        for (c in doc.changes) {
            listOf(c.fromFile, c.atlasFile, c.atlasData)
                .filter { it.isNotBlank() }
                .forEach { rel -> runCatching { SafePaths.relative(rel).lowercase() }.getOrNull()?.let(inUse::add) }
            val framesEl = c.extraFields.entries.firstOrNull { it.key.equals("Frames", true) }?.value as? JsonArray
            framesEl?.forEach { el ->
                val rel = (el as? JsonPrimitive)?.content.orEmpty()
                if (rel.isNotBlank()) runCatching { SafePaths.relative(rel).lowercase() }.getOrNull()?.let(inUse::add)
            }
        }
        for (raw in candidates.distinct()) {
            if (raw.isBlank()) continue
            val clean = runCatching { SafePaths.relative(raw) }.getOrNull() ?: continue
            if (clean.lowercase() in inUse) continue
            runCatching {
                val remote = "$packDir/$clean"
                if (fs.exists(remote)) fs.delete(remote)
            }
        }
    }

    private fun upsertRule(list: List<ContentPatchEntry>, entry: ContentPatchEntry): List<ContentPatchEntry> {
        var replaced = false
        val out = ArrayList<ContentPatchEntry>(list.size + 1)
        for (cur in list) {
            val sameTarget = cur.target.equals(entry.target, ignoreCase = true)
            val sameAction = cur.action.equals(entry.action, ignoreCase = true)
            if (sameTarget && sameAction) {
                if (!replaced) {
                    out += entry
                    replaced = true
                }
            } else {
                out += cur
            }
        }
        if (!replaced) out += entry
        return out
    }

    fun deletePack(root: String, folderName: String) {
        val dir = packDir(root, folderName)
        val packId = runCatching {
            fs.readText("$dir/manifest.json")?.takeIf { it.isNotBlank() }?.let { parseManifest(it, folderName).id }
        }.getOrNull() ?: folderName
        fs.delete(dir)
        val cfg = settings(root)
        val nextDisabled = cfg.disabledPacks.filterNot { it.equals(packId, true) || it.equals(folderName, true) }
        val nextOpts = cfg.packOptions.filterKeys { !it.equals(packId, true) && !it.equals(folderName, true) }
        if (nextDisabled != cfg.disabledPacks || nextOpts != cfg.packOptions) {
            saveSettings(root, cfg.copy(disabledPacks = nextDisabled, packOptions = nextOpts))
        }
    }

    fun setRuleEnabled(root: String, folderName: String, index: Int, enabled: Boolean): ContentPatchDocument {
        val (_, doc) = loadPack(root, folderName)
        require(index in doc.changes.indices) { "规则索引越界。" }
        val updated = doc.copy(changes = doc.changes.mapIndexed { i, e -> if (i == index) e.copy(enabled = enabled) else e })
        saveDocument(root, folderName, updated)
        return updated
    }

    fun deleteRule(root: String, folderName: String, index: Int): ContentPatchDocument {
        val dir = packDir(root, folderName)
        val (_, doc) = loadPack(root, folderName)
        require(index in doc.changes.indices) { "规则索引越界。" }
        val removed = doc.changes[index]
        val updated = doc.copy(changes = doc.changes.filterIndexed { i, _ -> i != index })
        saveDocument(root, folderName, updated)
        cleanupUnusedAssets(dir, listOf(removed.fromFile, removed.atlasFile, removed.atlasData), updated)
        return updated
    }

    // ============================== ZIP 导入与自动转换 ==============================

    /**
     * 导入 ZIP：自动识别标准 Content Patcher 包，以及旧版卡面/音效/角色皮肤 ZIP，
     * 旧版包会自动转换为标准 Content Patcher 内容包，同时停用旧皮肤模组并启用 ContentPatcherMod。
     */
    fun importZip(
        root: String,
        zip: File,
        nameHint: String = zip.nameWithoutExtension,
        preferredId: String? = null,
        displayNameOverride: String? = null,
        authorOverride: String? = null,
        versionOverride: String? = null,
        descriptionOverride: String? = null,
        overwrite: Boolean = true,
        progress: (String) -> Unit = {},
    ): ContentPackSummary {
        val extractDir = File(tempDir.apply { mkdirs() }, "cp-zip-${UUID.randomUUID()}")
        extractDir.mkdirs()
        try {
            progress("正在解析压缩包…")
            extractZipSafely(zip, extractDir)

            // 1. 若含标准 Content Patcher（manifest.json + content.json），直接部署
            val cpRoot = findContentPackRoot(extractDir)
            if (cpRoot != null) {
                val manifestText = File(cpRoot, "manifest.json").readText(Charsets.UTF_8)
                val parsed = parseManifest(manifestText, preferredId ?: nameHint)
                val targetId = makeSafePackId(preferredId?.takeIf { it.isNotBlank() } ?: parsed.id.ifBlank { nameHint })
                val finalManifest = parsed.copy(
                    id = targetId,
                    name = displayNameOverride?.takeIf { it.isNotBlank() } ?: parsed.name.ifBlank { targetId },
                    author = authorOverride?.takeIf { it.isNotBlank() } ?: parsed.author,
                    version = versionOverride?.takeIf { it.isNotBlank() } ?: parsed.version.ifBlank { "1.0.0" },
                    description = descriptionOverride?.takeIf { it.isNotBlank() } ?: parsed.description,
                )
                if (finalManifest != parsed) {
                    File(cpRoot, "manifest.json").writeText(serializeManifest(finalManifest), Charsets.UTF_8)
                }
                return deployLocalPackDirectory(root, cpRoot, targetId, overwrite, progress)
            }

            // 2. 旧版音效方案 ZIP（audio-scheme.json / scheme.json）
            val audioRoot = findFileDir(extractDir, AudioSchemes.ManifestName)
                ?: findFileDir(extractDir, AudioSchemes.LegacyManifestName)
            if (audioRoot != null) {
                return convertLocalAudioSchemeDir(
                    root = root,
                    srcDir = audioRoot,
                    packId = makeSafePackId(preferredId ?: "Audio.$nameHint"),
                    displayName = displayNameOverride,
                    author = authorOverride,
                    version = versionOverride ?: "1.0.0",
                    description = descriptionOverride,
                    overwrite = overwrite,
                    progress = progress,
                )
            }

            // 3. 旧版角色皮肤包 ZIP（character-skin.json）
            val charRoot = findFileDir(extractDir, CharacterSkins.PackageManifest)
            if (charRoot != null) {
                return convertLocalCharacterPackageDir(
                    root = root,
                    srcDir = charRoot,
                    packId = makeSafePackId(preferredId ?: "Char.$nameHint"),
                    displayName = displayNameOverride,
                    author = authorOverride,
                    version = versionOverride ?: "1.0.0",
                    description = descriptionOverride,
                    overwrite = overwrite,
                    progress = progress,
                )
            }

            // 4. 旧版卡面皮肤包 ZIP（含 skin.json 或散落卡面 PNG/JPG/USM，如 cesium-default-skins.zip）
            val cardRoot = findLegacyCardRoot(extractDir)
                ?: error("无法识别压缩包格式：未找到 manifest.json/content.json，也未找到旧版卡面、音效或角色皮肤文件。")
            val skinJson = File(cardRoot, "skin.json").takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let(::parseJsonObjectOrNull)
            val skinName = displayNameOverride?.takeIf { it.isNotBlank() }
                ?: skinJson?.text("name")?.takeIf { it.isNotBlank() }
                ?: nameHint.ifBlank { cardRoot.name }
            val skinAuthor = authorOverride?.takeIf { it.isNotBlank() } ?: skinJson?.text("author").orEmpty()
            val skinDesc = descriptionOverride?.takeIf { it.isNotBlank() }
                ?: skinJson?.text("description")?.takeIf { it.isNotBlank() }
                ?: "从旧版卡面皮肤包自动转换。"
            val packId = makeSafePackId(preferredId?.takeIf { it.isNotBlank() } ?: "Cards.${cardRoot.name.ifBlank { nameHint }}")
            return convertLocalCardDir(
                root = root,
                srcDir = cardRoot,
                packId = packId,
                displayName = skinName,
                author = skinAuthor,
                version = versionOverride ?: "1.0.0",
                description = skinDesc,
                overwrite = overwrite,
                progress = progress,
            )
        } finally {
            extractDir.deleteRecursively()
        }
    }

    /** 导出内容包为标准 ZIP（桌面版 / 安卓版通用）。 */
    fun exportZip(root: String, folderName: String, output: File, progress: (String) -> Unit = {}) {
        val dir = packDir(root, folderName)
        check(fs.exists("$dir/manifest.json")) { "内容包不存在：$folderName" }
        val allFiles = collectRemoteFiles(dir)
        check(allFiles.isNotEmpty()) { "内容包目录为空。" }
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            allFiles.forEachIndexed { idx, rel ->
                progress("正在打包 ${idx + 1} / ${allFiles.size}")
                val bytes = fs.readBytes("$dir/$rel") ?: error("无法读取：$rel")
                zip.putNextEntry(ZipEntry("$folderName/$rel"))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    // ============================== 设备内旧版资产发现与一键迁移 ==============================

    fun discoverLegacyCandidates(root: String, localCardStore: CardPackageStore? = null): List<LegacyMigrationCandidate> {
        val result = mutableListOf<LegacyMigrationCandidate>()
        val seenCards = hashSetOf<String>()

        // 1) 游戏内旧卡面方案 skins/<id>
        for (id in fs.listDirectories("$root/skins").filter { CardPackageStore.validId(it) }.sorted()) {
            val files = fs.listFiles("$root/skins/$id")
            val mediaCount = files.count { it.substringAfterLast('.', "").lowercase() in CardMediaExtensions }
            if (mediaCount == 0) continue
            val info = fs.readText("$root/skins/$id/skin.json")?.let(::parseJsonObjectOrNull)
            val name = info?.text("name")?.ifBlank { id } ?: id
            seenCards += id.lowercase()
            result += LegacyMigrationCandidate(
                kind = LegacyMigrationCandidate.Kind.CARD,
                id = id,
                name = name,
                detail = "游戏目录 skins/$id · $mediaCount 个卡面素材",
                fromLocalCardStore = false,
            )
        }

        // 2) 应用本地旧卡面方案
        if (localCardStore != null) {
            for (profile in localCardStore.profiles()) {
                if (profile.id.lowercase() in seenCards) continue
                if (profile.cards <= 0) continue
                result += LegacyMigrationCandidate(
                    kind = LegacyMigrationCandidate.Kind.CARD,
                    id = profile.id,
                    name = profile.name.ifBlank { profile.id },
                    detail = "本地方案 · ${profile.cards} 个卡面素材",
                    fromLocalCardStore = true,
                )
            }
        }

        // 3) 旧音效方案 audio-schemes/<id>（跳过无规则的 default）
        val audioSchemes = AudioSchemes(fs, tempDir)
        for (profile in runCatching { audioSchemes.profiles(root) }.getOrDefault(emptyList())) {
            if (profile.isDefault && profile.rules == 0) continue
            if (profile.rules <= 0) continue
            result += LegacyMigrationCandidate(
                kind = LegacyMigrationCandidate.Kind.AUDIO,
                id = profile.id,
                name = profile.name.ifBlank { profile.id },
                detail = "音效方案 · ${profile.rules} 条规则",
            )
        }

        // 4) 旧角色皮肤包 character-skins/<id>
        val charSkins = CharacterSkins(fs, tempDir)
        for (pkg in runCatching { charSkins.packages(root) }.getOrDefault(emptyList())) {
            val m = pkg.manifest ?: continue
            result += LegacyMigrationCandidate(
                kind = LegacyMigrationCandidate.Kind.CHARACTER,
                id = pkg.id,
                name = m.name.ifBlank { pkg.id },
                detail = "角色 #${m.heroId} · ${m.images.size} 张贴图 · ${m.animations.size} 套动作",
            )
        }

        return result
    }

    fun migrateLegacyCardPack(
        root: String,
        sourceId: String,
        localCardStore: CardPackageStore? = null,
        targetPackId: String? = null,
        overwrite: Boolean = true,
        progress: (String) -> Unit = {},
    ): ContentPackSummary {
        val work = File(tempDir.apply { mkdirs() }, "cp-mig-card-${UUID.randomUUID()}")
        work.mkdirs()
        try {
            val remoteDir = "$root/skins/$sourceId"
            val localDir = localCardStore?.directory(sourceId)?.takeIf { it.isDirectory }
            val srcDir = when {
                fs.exists(remoteDir) && fs.listFiles(remoteDir).isNotEmpty() -> {
                    pullRemoteDirectory(remoteDir, work, progress)
                    work
                }
                localDir != null -> localDir
                else -> error("找不到旧卡面方案：$sourceId")
            }
            val skinJson = File(srcDir, "skin.json").takeIf { it.isFile }?.readText(Charsets.UTF_8)?.let(::parseJsonObjectOrNull)
            val displayName = skinJson?.text("name")?.takeIf { it.isNotBlank() } ?: sourceId
            val author = skinJson?.text("author").orEmpty()
            val desc = skinJson?.text("description")?.takeIf { it.isNotBlank() } ?: "从旧版卡面方案「$sourceId」迁移。"
            val packId = makeSafePackId(targetPackId ?: "Cards.$sourceId")
            return convertLocalCardDir(root, srcDir, packId, displayName, author, "1.0.0", desc, overwrite, progress)
        } finally {
            work.deleteRecursively()
        }
    }

    fun migrateLegacyAudioScheme(
        root: String,
        schemeId: String,
        targetPackId: String? = null,
        overwrite: Boolean = true,
        progress: (String) -> Unit = {},
    ): ContentPackSummary {
        val work = File(tempDir.apply { mkdirs() }, "cp-mig-audio-${UUID.randomUUID()}")
        work.mkdirs()
        try {
            val remoteDir = "$root/audio-schemes/$schemeId"
            check(fs.exists(remoteDir)) { "找不到旧音效方案：$schemeId" }
            pullRemoteDirectory(remoteDir, work, progress)
            val packId = makeSafePackId(targetPackId ?: "Audio.$schemeId")
            return convertLocalAudioSchemeDir(root, work, packId, null, null, "1.0.0", null, overwrite, progress)
        } finally {
            work.deleteRecursively()
        }
    }

    fun migrateLegacyCharacterPackage(
        root: String,
        packageId: String,
        targetPackId: String? = null,
        overwrite: Boolean = true,
        progress: (String) -> Unit = {},
    ): ContentPackSummary {
        val work = File(tempDir.apply { mkdirs() }, "cp-mig-char-${UUID.randomUUID()}")
        work.mkdirs()
        try {
            val remoteDir = "$root/character-skins/$packageId"
            check(fs.exists(remoteDir)) { "找不到旧角色皮肤包：$packageId" }
            pullRemoteDirectory(remoteDir, work, progress)
            val packId = makeSafePackId(targetPackId ?: "Char.$packageId")
            return convertLocalCharacterPackageDir(root, work, packId, null, null, "1.0.0", null, overwrite, progress)
        } finally {
            work.deleteRecursively()
        }
    }

    // ============================== 内部转换器 ==============================

    private fun convertLocalCardDir(
        root: String,
        srcDir: File,
        packId: String,
        displayName: String,
        author: String,
        version: String,
        description: String,
        overwrite: Boolean,
        progress: (String) -> Unit,
    ): ContentPackSummary {
        val mediaFiles = srcDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in CardMediaExtensions }
            ?.sortedBy { it.name.lowercase() }
            .orEmpty()
        check(mediaFiles.isNotEmpty()) { "旧卡面目录中没有找到任何图片或 .usm 视频文件。" }

        val stageDir = File(tempDir.apply { mkdirs() }, "cp-stage-card-${UUID.randomUUID()}")
        stageDir.mkdirs()
        try {
            val changes = mutableListOf<ContentPatchEntry>()
            mediaFiles.forEachIndexed { idx, file ->
                val ext = file.extension.lowercase()
                val stem = file.nameWithoutExtension
                if (ext == "usm") {
                    val rel = "assets/videos/${file.name}"
                    val dst = File(stageDir, rel).apply { parentFile!!.mkdirs() }
                    file.copyTo(dst, overwrite = true)
                    val cardId = extractCardVideoId(stem)
                    if (cardId != null) {
                        changes += ContentPatchEntry(
                            logName = "CardVideo $cardId",
                            action = "Load",
                            target = "CardVideo:$cardId",
                            fromFile = rel,
                            enabled = true,
                        )
                    } else {
                        changes += ContentPatchEntry(
                            logName = "Video $stem",
                            action = "Load",
                            target = "Video:$stem",
                            fromFile = rel,
                            enabled = true,
                        )
                    }
                } else {
                    val rel = "assets/cards/${file.name}"
                    val dst = File(stageDir, rel).apply { parentFile!!.mkdirs() }
                    file.copyTo(dst, overwrite = true)
                    val targetKey = normalizeCardTextureKey(stem)
                    changes += ContentPatchEntry(
                        logName = "Card $targetKey",
                        action = "Load",
                        target = "Texture:$targetKey",
                        fromFile = rel,
                        enabled = true,
                    )
                }
                progress("正在转换卡面 ${idx + 1} / ${mediaFiles.size}")
            }

            val manifest = ContentPackManifest(
                id = packId,
                name = displayName.ifBlank { packId },
                author = author,
                version = version.ifBlank { "1.0.0" },
                description = description,
            )
            File(stageDir, "manifest.json").writeText(serializeManifest(manifest), Charsets.UTF_8)
            File(stageDir, "content.json").writeText(serializeDocument(ContentPatchDocument(changes = changes)), Charsets.UTF_8)
            return deployLocalPackDirectory(root, stageDir, packId, overwrite, progress)
        } finally {
            stageDir.deleteRecursively()
        }
    }

    private fun convertLocalAudioSchemeDir(
        root: String,
        srcDir: File,
        packId: String,
        displayName: String?,
        author: String?,
        version: String,
        description: String?,
        overwrite: Boolean,
        progress: (String) -> Unit,
    ): ContentPackSummary {
        val manifestFile = File(srcDir, AudioSchemes.ManifestName).takeIf { it.isFile }
            ?: File(srcDir, AudioSchemes.LegacyManifestName).takeIf { it.isFile }
            ?: error("找不到 audio-scheme.json 或 scheme.json。")
        val scheme = AudioSchemes.parseScheme(packId, manifestFile.readText(Charsets.UTF_8))

        val stageDir = File(tempDir.apply { mkdirs() }, "cp-stage-audio-${UUID.randomUUID()}")
        stageDir.mkdirs()
        try {
            val changes = mutableListOf<ContentPatchEntry>()
            scheme.rules.forEachIndexed { idx, rule ->
                progress("正在转换音效 ${idx + 1} / ${scheme.rules.size}")
                val action = rule.action.lowercase()
                val isBgm = rule.eventName.startsWith("BGM_", ignoreCase = true)
                val channel = if (isBgm) "Bgm" else "Sfx"
                var relDst = ""
                if (action == "replace" && rule.file.isNotBlank()) {
                    val srcAudio = File(srcDir, rule.file)
                    if (!srcAudio.isFile) return@forEachIndexed
                    relDst = "assets/audio/${srcAudio.name}"
                    val dst = File(stageDir, relDst).apply { parentFile!!.mkdirs() }
                    srcAudio.copyTo(dst, overwrite = true)
                } else if (action != "mute") {
                    return@forEachIndexed
                }

                val vol = if (rule.volume > 0f) rule.volume else 1f
                if (rule.configId > 0) {
                    changes += ContentPatchEntry(
                        logName = "${rule.eventName.ifBlank { rule.configId.toString() }} (ConfigId ${rule.configId})",
                        action = "Load",
                        target = "Audio:${rule.configId}",
                        fromFile = relDst,
                        channel = channel,
                        volume = vol,
                        loop = if (isBgm) true else null,
                    )
                }
                if (rule.eventName.isNotBlank()) {
                    changes += ContentPatchEntry(
                        logName = rule.eventName,
                        action = "Load",
                        target = "Audio:${rule.eventName}",
                        fromFile = relDst,
                        channel = channel,
                        volume = vol,
                        loop = if (isBgm) true else null,
                    )
                }
            }
            val manifest = ContentPackManifest(
                id = packId,
                name = displayName?.takeIf { it.isNotBlank() } ?: scheme.name.ifBlank { packId },
                author = author?.takeIf { it.isNotBlank() } ?: scheme.author,
                version = version.ifBlank { "1.0.0" },
                description = description?.takeIf { it.isNotBlank() } ?: scheme.description.ifBlank { "从旧版音效方案转换。" },
            )
            File(stageDir, "manifest.json").writeText(serializeManifest(manifest), Charsets.UTF_8)
            File(stageDir, "content.json").writeText(serializeDocument(ContentPatchDocument(changes = changes)), Charsets.UTF_8)
            return deployLocalPackDirectory(root, stageDir, packId, overwrite, progress)
        } finally {
            stageDir.deleteRecursively()
        }
    }

    private fun convertLocalCharacterPackageDir(
        root: String,
        srcDir: File,
        packId: String,
        displayName: String?,
        author: String?,
        version: String,
        description: String?,
        overwrite: Boolean,
        progress: (String) -> Unit,
    ): ContentPackSummary {
        val mfFile = File(srcDir, CharacterSkins.PackageManifest)
        check(mfFile.isFile) { "找不到 character-skin.json。" }
        val cm = CharacterSkinFormat.parseManifest(mfFile.readText(Charsets.UTF_8))

        val slotTextures = linkedMapOf<String, String>()
        val legacySource = File(srcDir, "legacy-source.json")
        if (legacySource.isFile) {
            val obj = CustomJson.parse(legacySource.readText(Charsets.UTF_8))
            val texObj = obj?.get("Textures") as? JsonObject
            if (texObj != null) {
                for ((k, v) in texObj) {
                    if (v is JsonPrimitive && v.content.isNotBlank()) slotTextures[k] = v.content
                }
            }
        }
        if (slotTextures.isEmpty()) {
            for ((k, v) in cm.images) {
                val key = if (k.startsWith("asset:", true)) k.substring(6) else k
                slotTextures[key] = v
            }
        }

        val stageDir = File(tempDir.apply { mkdirs() }, "cp-stage-char-${UUID.randomUUID()}")
        stageDir.mkdirs()
        try {
            val changes = mutableListOf<ContentPatchEntry>()
            val validTextures = slotTextures.entries.mapNotNull { (key, relPath) ->
                val safeRel = runCatching { SafePaths.relative(relPath) }.getOrNull() ?: return@mapNotNull null
                val f = File(srcDir, safeRel)
                if (f.isFile) key to f else null
            }
            validTextures.forEachIndexed { idx, (texKey, srcImg) ->
                progress("正在转换角色贴图 ${idx + 1} / ${validTextures.size}")
                val relDst = "assets/images/${cm.heroId}_${srcImg.name}"
                val dst = File(stageDir, relDst).apply { parentFile!!.mkdirs() }
                srcImg.copyTo(dst, overwrite = true)
                changes += ContentPatchEntry(
                    logName = "Texture $texKey",
                    action = "Load",
                    target = "Texture:$texKey",
                    fromFile = relDst,
                )
            }
            val manifest = ContentPackManifest(
                id = packId,
                name = displayName?.takeIf { it.isNotBlank() } ?: cm.name.ifBlank { packId },
                author = author?.takeIf { it.isNotBlank() } ?: cm.author,
                version = version.ifBlank { "1.0.0" },
                description = description?.takeIf { it.isNotBlank() } ?: cm.description.ifBlank { "从旧版角色皮肤迁移。" },
            )
            File(stageDir, "manifest.json").writeText(serializeManifest(manifest), Charsets.UTF_8)
            File(stageDir, "content.json").writeText(serializeDocument(ContentPatchDocument(changes = changes)), Charsets.UTF_8)
            return deployLocalPackDirectory(root, stageDir, packId, overwrite, progress)
        } finally {
            stageDir.deleteRecursively()
        }
    }

    /** 将本地整理好的内容包目录原子写入 `<root>/content-packs/<packId>`，并停用旧版冲突皮肤模组。 */
    private fun deployLocalPackDirectory(
        root: String,
        localDir: File,
        packId: String,
        overwrite: Boolean,
        progress: (String) -> Unit,
    ): ContentPackSummary {
        check(fs.isAvailable()) { "请先在「概览」页连接 Shizuku 或 Root。" }
        val packsDir = packsRoot(root)
        var folder = makeSafePackId(packId)
        if (!overwrite && fs.exists("$packsDir/$folder")) {
            var n = 2
            while (fs.exists("$packsDir/${folder}_$n")) n++
            folder = "${folder}_$n"
        }
        val target = "$packsDir/$folder"
        val suffix = UUID.randomUUID().toString().take(8)
        val stage = "$packsDir/.stage-$suffix"
        val backup = "$packsDir/.backup-$suffix"
        var movedOld = false
        var committed = false

        val files = localDir.walkTopDown()
            .filter { it.isFile }
            .filter { f -> f.relativeTo(localDir).invariantSeparatorsPath.split('/').none { it.startsWith('.') } }
            .sortedBy { it.relativeTo(localDir).invariantSeparatorsPath }
            .toList()
        check(files.isNotEmpty()) { "内容包目录为空。" }

        try {
            fs.makeDirectories(stage)
            files.forEachIndexed { idx, file ->
                val rel = SafePaths.relative(file.relativeTo(localDir).invariantSeparatorsPath)
                val remote = "$stage/$rel"
                fs.makeDirectories(remote.substringBeforeLast('/'))
                fs.copyIn(file, remote)
                check(fs.fileSize(remote) == file.length()) { "内容包文件写入不完整：$rel" }
                progress("正在写入内容包 ${idx + 1} / ${files.size}")
            }
            fs.makeDirectories(packsDir)
            if (fs.exists(target)) {
                fs.move(target, backup)
                movedOld = true
            }
            fs.move(stage, target)
            committed = true
        } catch (error: Throwable) {
            if (movedOld && !committed) runCatching { fs.move(backup, target) }.onFailure { error.addSuppressed(it) }
            throw error
        } finally {
            runCatching { if (fs.exists(stage)) fs.delete(stage) }
            if (committed && movedOld) runCatching { fs.delete(backup) }
        }

        // 确保 ContentPatcherMod 处于启用态，并自动停用旧版冲突皮肤模组
        LegacyModMigration.transitionToContentPatcher(fs, root, enableContentPatcher = true)
        return listPacks(root).firstOrNull { it.folderName == folder }
            ?: ContentPackSummary(folderName = folder, id = packId, name = packId)
    }

    // ============================== 文件与目录辅助 ==============================

    private fun collectRemoteFiles(dir: String, prefix: String = ""): List<String> {
        val out = mutableListOf<String>()
        for (name in fs.listFiles(dir).sorted()) {
            if (name.startsWith('.')) continue
            out += if (prefix.isEmpty()) name else "$prefix/$name"
        }
        for (sub in fs.listDirectories(dir).sorted()) {
            if (sub.startsWith('.')) continue
            val nextPrefix = if (prefix.isEmpty()) sub else "$prefix/$sub"
            out += collectRemoteFiles("$dir/$sub", nextPrefix)
        }
        return out
    }

    private fun pullRemoteDirectory(remoteDir: String, localDir: File, progress: (String) -> Unit) {
        val files = collectRemoteFiles(remoteDir)
        files.forEachIndexed { idx, rel ->
            progress("正在读取旧资源 ${idx + 1} / ${files.size}")
            val bytes = fs.readBytes("$remoteDir/$rel") ?: error("无法读取：$rel")
            val dst = File(localDir, rel)
            dst.parentFile!!.mkdirs()
            dst.writeBytes(bytes)
        }
    }

    private fun extractZipSafely(zipFile: File, destDir: File) {
        val destCanonical = destDir.canonicalFile.path + File.separator
        ZipFile(zipFile).use { archive ->
            val entries = archive.entries().asSequence().toList()
            require(entries.size <= MaxZipEntries) { "压缩包文件数过多（超过 $MaxZipEntries 个）。" }
            var total = 0L
            for (entry in entries) {
                if (entry.isDirectory) continue
                val clean = SafePaths.relative(entry.name)
                val out = File(destDir, clean).canonicalFile
                require(out.path.startsWith(destCanonical)) { "压缩包包含越界路径：${entry.name}" }
                out.parentFile!!.mkdirs()
                archive.getInputStream(entry).use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            total += n
                            require(total <= MaxUnpackedBytes) { "压缩包解压体积超过限制。" }
                            output.write(buf, 0, n)
                        }
                    }
                }
            }
        }
    }

    private fun findContentPackRoot(dir: File): File? {
        if (File(dir, "manifest.json").isFile && File(dir, "content.json").isFile) return dir
        // 若存在 resource.json 的 contentRoot，优先定位
        val resJson = dir.walkTopDown().maxDepth(3).firstOrNull { it.isFile && it.name.equals("resource.json", true) }
        if (resJson != null) {
            val contentRoot = parseJsonObjectOrNull(resJson.readText(Charsets.UTF_8))?.text("contentRoot").orEmpty()
            if (contentRoot.isNotBlank()) {
                val candidate = File(resJson.parentFile, contentRoot.trim('/'))
                if (File(candidate, "manifest.json").isFile && File(candidate, "content.json").isFile) return candidate
            }
        }
        return dir.walkTopDown().maxDepth(4)
            .firstOrNull { it.isDirectory && File(it, "manifest.json").isFile && File(it, "content.json").isFile }
    }

    private fun findFileDir(dir: File, fileName: String): File? =
        dir.walkTopDown().maxDepth(4)
            .firstOrNull { it.isFile && it.name.equals(fileName, ignoreCase = true) }
            ?.parentFile

    private fun findLegacyCardRoot(dir: File): File? {
        val skinJsonDir = findFileDir(dir, "skin.json")
        if (skinJsonDir != null && skinJsonDir.listFiles().orEmpty().any { it.isFile && it.extension.lowercase() in CardMediaExtensions }) {
            return skinJsonDir
        }
        return dir.walkTopDown().maxDepth(4)
            .filter { it.isDirectory }
            .firstOrNull { sub ->
                sub.listFiles().orEmpty().any { it.isFile && it.extension.lowercase() in CardMediaExtensions }
            }
    }

    // ============================== JSON 解析与序列化 ==============================

    companion object {
        const val ModId = LegacyModMigration.ContentPatcherModId
        const val PacksFolderName = "content-packs"
        const val MinAudioVolume = 0.05f
        const val MaxAudioVolume = 2.0f
        private const val MaxZipEntries = 8192
        private const val MaxUnpackedBytes = 1024L * 1024 * 1024 // 1 GiB

        private val CardMediaExtensions = setOf("png", "jpg", "jpeg", "webp", "bmp", "usm")
        private val SafeIdPattern = Regex("^[A-Za-z0-9._-]{1,120}$")
        private val KnownConfigKeys = setOf(
            "enabled", "fixcharacterflicker", "enableusmcardvideos", "debuglogging", "disabledpacks", "packoptions", "_comments",
        )
        private val KnownEntryKeys = setOf(
            "logname", "action", "target", "fromfile", "enabled", "fullcard",
            "channel", "volume", "loop", "atlasfile", "atlasdata",
            "fps", "pixelsperunit", "scale", "when",
        )

        val LicensePresets: List<Pair<String, String>> = listOf(
            "CC-BY-NC-4.0" to "CC-BY-NC-4.0（署名-非商用）",
            "CC-BY-4.0" to "CC-BY-4.0（署名）",
            "CC0-1.0" to "CC0-1.0（公共领域）",
            "MIT" to "MIT",
            "All-Rights-Reserved" to "All-Rights-Reserved（保留所有权利）",
            "" to "暂不指定",
        )

        val AudioChannels: List<Pair<String, String>> = listOf(
            "Sfx" to "音效 (Sfx)",
            "Voice" to "语音 (Voice)",
            "Bgm" to "音乐 (Bgm)",
        )

        fun isSafeFolder(name: String): Boolean =
            name.isNotBlank() && name != "." && name != ".." && !name.contains('/') && !name.contains('\\') && !name.contains(':')

        fun requireSafeFolder(name: String) {
            require(isSafeFolder(name)) { "非法的内容包目录名：$name" }
        }

        fun isValidPackId(raw: String): Boolean {
            val trimmed = raw.trim()
            return SafeIdPattern.matches(trimmed) && isSafeFolder(trimmed)
        }

        fun isValidAssetKey(raw: String): Boolean {
            val trimmed = raw.trim()
            return trimmed.isNotEmpty() && trimmed.length <= 120 &&
                !trimmed.contains('/') && !trimmed.contains('\\') && !trimmed.contains(':') &&
                trimmed != "." && trimmed != ".."
        }

        fun makeSafePackId(raw: String): String {
            val cleaned = raw.trim().map { ch ->
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '_' || ch == '-') ch else '_'
            }.joinToString("").trim('.').take(100)
            return if (cleaned.isNotEmpty() && SafeIdPattern.matches(cleaned) && isSafeFolder(cleaned)) cleaned
            else "Pack.${UUID.randomUUID().toString().take(8)}"
        }

        fun sanitizeAssetStemOrNull(raw: String): String? {
            val cleaned = raw.trim().map { ch ->
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '_' || ch == '-') ch else '_'
            }.joinToString("").trim('.', '_').take(100)
            return cleaned.takeIf { it.isNotBlank() && it.any { c -> c.isLetterOrDigit() } }
        }

        fun sanitizeAssetStem(raw: String): String =
            sanitizeAssetStemOrNull(raw) ?: "asset_${UUID.randomUUID().toString().take(6)}"

        fun extractCardVideoId(stem: String): String? {
            val m = Regex("^(?:VCard_|VHandCard_|UT_HandCard_|Card_)?([0-9]+)$", RegexOption.IGNORE_CASE).matchEntire(stem.trim())
            return m?.groupValues?.get(1)
        }

        /** 提取非 SFW 手牌的数字 ID（动态卡面 `.usm` 绑定用）。 */
        fun extractHandCardId(assetKey: String): Int {
            val m = Regex("^(?:UT_HandCard_|Card_)?([0-9]+)$", RegexOption.IGNORE_CASE).matchEntire(assetKey.trim())
            return m?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }

        /** 提取 SFW 手牌的数字 ID（`UT_HandCard_<id>_sfw` / `CardSfw:<id>` 清理与匹配用）。 */
        fun extractSfwHandCardId(assetKey: String): Int {
            val m = Regex("^(?:UT_HandCard_|Card_)?([0-9]+)_sfw$", RegexOption.IGNORE_CASE).matchEntire(assetKey.trim())
            return m?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }

        fun normalizeCardTextureKey(stem: String): String {
            val trimmed = stem.trim()
            val sfwDigits = Regex("^([0-9]+)_sfw$", RegexOption.IGNORE_CASE).matchEntire(trimmed)?.groupValues?.get(1)
            return when {
                trimmed.all { it.isDigit() } && trimmed.isNotEmpty() -> "UT_HandCard_$trimmed"
                sfwDigits != null -> "UT_HandCard_${sfwDigits}_sfw"
                else -> trimmed
            }
        }

        fun summarizePack(
            folderName: String,
            manifest: ContentPackManifest,
            doc: ContentPatchDocument,
            cfg: ContentPatcherSettings,
        ): ContentPackSummary {
            val id = manifest.id.ifBlank { folderName }
            val disabledSet = cfg.disabledPacks.map { it.lowercase() }.toSet()
            val counts = countRuleCategories(doc.changes)
            val opts = cfg.packOptions.entries.firstOrNull { it.key.equals(id, true) }?.value ?: emptyMap()
            return ContentPackSummary(
                folderName = folderName,
                id = id,
                name = manifest.name.ifBlank { id },
                author = manifest.author,
                version = manifest.version.ifBlank { "1.0.0" },
                description = manifest.description,
                license = manifest.license,
                enabled = id.lowercase() !in disabledSet,
                totalRules = doc.changes.size,
                cardRules = counts.cards,
                characterRules = counts.characters,
                audioRules = counts.audio,
                videoRules = counts.videos,
                otherRules = counts.other,
                configSchema = manifest.configSchema,
                packOptions = opts,
            )
        }

        fun normalizeAudioChannel(raw: String): String = when (raw.trim().lowercase()) {
            "bgm" -> "Bgm"
            "voice" -> "Voice"
            else -> "Sfx"
        }

        /** 校验 CRI USM 文件头（与桌面版 `CriUsmMuxer.IsValidUsmFile` 一致）。返回 null 表示有效。 */
        fun validateUsmFile(file: File): String? {
            if (!file.isFile) return "找不到 .usm 文件。"
            if (file.length() < 64L) return "文件过小，不是有效的 CRI USM 视频。"
            val head = ByteArray(4)
            val read = runCatching { file.inputStream().use { it.read(head) } }.getOrElse { return "无法读取 .usm 文件：${it.message}" }
            if (read < 4 || String(head, Charsets.US_ASCII) != "CRID") {
                return "文件头不是 CRID，不是可识别的 CRI USM 视频。"
            }
            return null
        }

        private data class RuleCounts(val cards: Int, val characters: Int, val audio: Int, val videos: Int, val other: Int)

        private fun countRuleCategories(changes: List<ContentPatchEntry>): RuleCounts {
            var cards = 0; var chars = 0; var audio = 0; var videos = 0; var other = 0
            for (c in changes) {
                val t = c.target
                when {
                    t.startsWith("CardVideo:", true) || t.startsWith("CardVideoFull:", true) ||
                        t.startsWith("Card:", true) || t.startsWith("CardSfw:", true) ||
                        t.startsWith("Texture:UT_HandCard_", true) ||
                        t.startsWith("Texture:UT_Destiny_", true) ||
                        t.startsWith("Texture:UT_Event_", true) ||
                        t.startsWith("Texture:UT_MapEvent_", true) ||
                        t.startsWith("Texture:UT_Item_AltArt_", true) ||
                        t.startsWith("Texture:UT_IAltArt_", true) -> cards++
                    t.startsWith("CharacterAnim:", true) ||
                        t.startsWith("Texture:UT_Hero", true) ||
                        t.startsWith("Texture:Hero", true) -> chars++
                    t.startsWith("Audio:", true) -> audio++
                    t.startsWith("Video:", true) -> videos++
                    else -> other++
                }
            }
            return RuleCounts(cards, chars, audio, videos, other)
        }

        fun parseManifest(raw: String, fallbackId: String): ContentPackManifest {
            val obj = CustomJson.parse(raw) ?: error("manifest.json 不是有效 JSON。")
            val schemaMap = linkedMapOf<String, ConfigSchemaEntry>()
            val schemaObj = obj.entryIgnoreCase("ConfigSchema") as? JsonObject
            if (schemaObj != null) {
                for ((k, v) in schemaObj) {
                    val entry = v as? JsonObject ?: continue
                    val allowRaw = entry.text("AllowValues")
                    val allowList = if (allowRaw.isNotBlank()) {
                        allowRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    } else {
                        entry.list("AllowValues").mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
                    }
                    schemaMap[k] = ConfigSchemaEntry(
                        allowValues = allowList,
                        defaultValue = entry.text("Default"),
                        description = entry.text("Description"),
                        allowBlank = entry.flag("AllowBlank", false),
                        allowMultiple = entry.flag("AllowMultiple", false),
                    )
                }
            }
            val deps = obj.list("Dependencies").mapNotNull { el ->
                when (el) {
                    is JsonPrimitive -> el.content.takeIf { it.isNotBlank() }
                    is JsonObject -> el.text("Id").takeIf { it.isNotBlank() }
                    else -> null
                }
            }
            return ContentPackManifest(
                format = obj.text("Format").ifBlank { "1.0" },
                id = obj.text("Id").ifBlank { fallbackId },
                name = obj.text("Name").ifBlank { obj.text("Id").ifBlank { fallbackId } },
                author = obj.text("Author"),
                version = obj.text("Version").ifBlank { "1.0.0" },
                description = obj.text("Description"),
                license = obj.text("License"),
                minimumSdkVersion = obj.text("MinimumSdkVersion"),
                dependencies = deps,
                configSchema = schemaMap,
            )
        }

        fun serializeManifest(m: ContentPackManifest): String = CustomJson.write(buildJsonObject {
            put("Format", m.format.ifBlank { "1.0" })
            put("Id", m.id)
            put("Name", m.name.ifBlank { m.id })
            put("Author", m.author)
            put("Version", m.version.ifBlank { "1.0.0" })
            put("Description", m.description)
            put("License", m.license)
            put("MinimumSdkVersion", m.minimumSdkVersion)
            put("Dependencies", buildJsonArray { m.dependencies.forEach { add(JsonPrimitive(it)) } })
            put("ConfigSchema", buildJsonObject {
                for ((k, v) in m.configSchema) {
                    put(k, buildJsonObject {
                        if (v.allowValues.isNotEmpty()) put("AllowValues", v.allowValues.joinToString(", "))
                        put("Default", v.defaultValue)
                        if (v.description.isNotBlank()) put("Description", v.description)
                        if (v.allowBlank) put("AllowBlank", true)
                        if (v.allowMultiple) put("AllowMultiple", true)
                    })
                }
            })
        })

        fun parseDocument(raw: String): ContentPatchDocument {
            val obj = CustomJson.parse(raw) ?: error("content.json 不是有效 JSON。")
            val dynamicTokens = obj.entryIgnoreCase("DynamicTokens") as? JsonArray ?: JsonArray(emptyList())
            val changes = obj.list("Changes").mapNotNull { it as? JsonObject }.map { entry ->
                val whenObj = entry.entryIgnoreCase("When") as? JsonObject
                val whenMap = linkedMapOf<String, String>()
                if (whenObj != null) {
                    for ((k, v) in whenObj) if (v is JsonPrimitive) whenMap[k] = v.content
                }
                val extras = linkedMapOf<String, JsonElement>()
                for ((k, v) in entry) {
                    if (k.lowercase() !in KnownEntryKeys) extras[k] = v
                }
                ContentPatchEntry(
                    logName = entry.text("LogName"),
                    action = entry.text("Action").ifBlank { "Load" },
                    target = entry.text("Target"),
                    fromFile = entry.text("FromFile"),
                    enabled = entry.flag("Enabled", true),
                    fullCard = entry.flag("FullCard", false),
                    channel = entry.text("Channel"),
                    volume = if (entry.entryIgnoreCase("Volume") != null) entry.decimal("Volume", 1.0).toFloat() else null,
                    loop = if (entry.entryIgnoreCase("Loop") != null) entry.flag("Loop", false) else null,
                    atlasFile = entry.text("AtlasFile"),
                    atlasData = entry.text("AtlasData"),
                    fps = if (entry.entryIgnoreCase("Fps") != null) entry.decimal("Fps", 30.0).toFloat() else null,
                    pixelsPerUnit = if (entry.entryIgnoreCase("PixelsPerUnit") != null) entry.decimal("PixelsPerUnit", 100.0).toFloat() else null,
                    scale = if (entry.entryIgnoreCase("Scale") != null) entry.decimal("Scale", 1.0).toFloat() else null,
                    whenConditions = whenMap,
                    extraFields = extras,
                )
            }
            return ContentPatchDocument(
                format = obj.text("Format").ifBlank { "1.0" },
                dynamicTokens = dynamicTokens,
                changes = changes,
            )
        }

        fun serializeDocument(doc: ContentPatchDocument): String = CustomJson.write(buildJsonObject {
            put("Format", doc.format.ifBlank { "1.0" })
            put("DynamicTokens", doc.dynamicTokens)
            put("Changes", buildJsonArray {
                for (c in doc.changes) {
                    add(buildJsonObject {
                        if (c.logName.isNotBlank()) put("LogName", c.logName)
                        put("Action", c.action.ifBlank { "Load" })
                        put("Target", c.target)
                        if (c.fromFile.isNotBlank()) put("FromFile", c.fromFile)
                        put("Enabled", c.enabled)
                        if (c.fullCard) put("FullCard", true)
                        if (c.channel.isNotBlank()) put("Channel", c.channel)
                        c.volume?.let { put("Volume", JsonPrimitive(Math.round(it * 1000.0) / 1000.0)) }
                        c.loop?.let { put("Loop", it) }
                        if (c.atlasFile.isNotBlank()) put("AtlasFile", c.atlasFile)
                        if (c.atlasData.isNotBlank()) put("AtlasData", c.atlasData)
                        c.fps?.let { put("Fps", JsonPrimitive(Math.round(it * 100.0) / 100.0)) }
                        c.pixelsPerUnit?.let { put("PixelsPerUnit", JsonPrimitive(Math.round(it * 100.0) / 100.0)) }
                        c.scale?.let { put("Scale", JsonPrimitive(Math.round(it * 1000.0) / 1000.0)) }
                        if (c.whenConditions.isNotEmpty()) {
                            put("When", buildJsonObject {
                                for ((k, v) in c.whenConditions) put(k, v)
                            })
                        }
                        for ((k, v) in c.extraFields) {
                            if (k.lowercase() !in KnownEntryKeys) put(k, v)
                        }
                    })
                }
            })
        })

        private fun JsonObject.entryIgnoreCase(name: String): JsonElement? =
            this[name] ?: entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }
}
