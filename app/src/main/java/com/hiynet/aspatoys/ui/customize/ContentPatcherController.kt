package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.audio.AudioCatalog
import com.hiynet.aspatoys.data.audio.AudioCatalogItem
import com.hiynet.aspatoys.data.audio.WavTranscoder
import com.hiynet.aspatoys.data.cards.CardPackageStore
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManager
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManifest
import com.hiynet.aspatoys.data.contentpatcher.ContentPackSummary
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchDocument
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchEntry
import com.hiynet.aspatoys.data.contentpatcher.ContentPatcherSettings
import com.hiynet.aspatoys.data.contentpatcher.LegacyMigrationCandidate
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.loader.LegacyModMigration
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.ui.components.Operations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.UUID

/** Content Patcher 页面控制器：管理内容包、全局开关、卡面/音效可视编辑、原始规则与旧皮肤迁移。 */
class ContentPatcherController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    context: Context,
    private val localCardStore: CardPackageStore,
) {
    enum class EditorTab(val label: String) {
        CARDS("卡面皮肤"),
        AUDIO("音效皮肤"),
        RULES("全部规则"),
    }

    data class CatalogCard(val key: String, val name: String, val category: String)

    data class CardWorkspaceItem(
        val assetKey: String,
        val cardName: String,
        val category: String,
        val cardId: Int,
        val isSfw: Boolean,
        val isCustomized: Boolean,
        val isVideo: Boolean,
        val fullCard: Boolean,
        val customFromFile: String,
        val previewCacheKey: String?,
    )

    data class AudioWorkspaceItem(
        val item: AudioCatalogItem,
        val action: String, // "default" | "replace" | "mute"
        val channel: String,
        val volume: Float,
        val loop: Boolean,
        val customFromFile: String,
    ) {
        val key: String get() = "${item.id}:${item.name}"
        val isCustomized: Boolean get() = action != "default"
    }

    private val app = context.applicationContext
    private val fs = ShizukuLoaderFs()
    private val tempDir = File(app.cacheDir, "contentpatcher")
    private val previewDir = File(app.cacheDir, "contentpatcher/previews")
    private val previewCache = RemoteImageCache(previewDir)
    private val previewSession = UUID.randomUUID().toString().take(8)
    @Volatile private var previewDirCleared = false
    private var previewGeneration = 0
    val manager = ContentPackManager(fs, tempDir)

    var settings by mutableStateOf(ContentPatcherSettings(ModLocation(ContentPackManager.ModId, false, false, "", "")))
        private set
    var packs by mutableStateOf<List<ContentPackSummary>>(emptyList())
        private set
    var legacyCandidates by mutableStateOf<List<LegacyMigrationCandidate>>(emptyList())
        private set
    var activeLegacyMods by mutableStateOf<List<String>>(emptyList())
        private set
    /** 当前游戏热更缓存包是否已织入 `__CesiumAssetHooks`（null = 未检测/无缓存）。 */
    var assetHooksInstalled by mutableStateOf<Boolean?>(null)
        private set
    var connectionProblem by mutableStateOf<String?>(null)
        private set
    /** 读过一次没有；没读过时界面说「正在读取」，不能说「还没有内容包」。 */
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf("")
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    // 包内编辑器状态
    var editingFolder by mutableStateOf<String?>(null)
        private set
    var editingManifest by mutableStateOf<ContentPackManifest?>(null)
        private set
    var editingDocument by mutableStateOf<ContentPatchDocument?>(null)
        private set
    var editorTab by mutableStateOf(EditorTab.CARDS)
        private set
    var cardItems by mutableStateOf<List<CardWorkspaceItem>>(emptyList())
        private set
    var audioItems by mutableStateOf<List<AudioWorkspaceItem>>(emptyList())
        private set
    var playingAudioKey by mutableStateOf<String?>(null)
        private set

    val voiceCharacters: List<String>
        get() = audioCatalog.filter { it.category == "Voice" && it.characterName.isNotBlank() }
            .map { it.characterName }
            .distinct()

    private var cardCatalog: List<CatalogCard> = emptyList()
    private var audioCatalog: List<AudioCatalogItem> = emptyList()
    private val previewRevisions = hashMapOf<String, Int>()
    private var player: MediaPlayer? = null
    private var lastRoot = ""
    private var lastLoaderVersion = -1
    private var autoTransitionCheckedRoot = ""
    @Volatile private var panel: Operations.Operation? = null
    private var peekJob: Job? = null

    /**
     * 「自定义」首页每次打开时调用：安静地重读一遍，市场里刚装的内容包也会出现。
     * 只读不写，不做旧版迁移，也不出提示；读不到就保持原样。
     */
    fun peek() {
        if (busy || peekJob?.isActive == true) return
        peekJob = scope.launch {
            try {
                refreshNow()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                loaded = true
            }
        }
    }

    fun enter() {
        val root = container.workspace.loaderRootPath
        if (lastRoot.isNotEmpty() && lastRoot != root) {
            closeEditor()
            previewGeneration++
        }
        if (lastRoot != root || lastLoaderVersion != container.loader.version || packs.isEmpty() || autoTransitionCheckedRoot != root) {
            refresh(autoTransitionLegacy = true)
        }
    }

    fun refresh(autoTransitionLegacy: Boolean = false) = operation("正在读取内容包") {
        if (!autoTransitionLegacy) previewGeneration++
        refreshNow(autoTransitionLegacy)
        val folder = editingFolder
        if (folder != null && packs.any { it.folderName == folder }) {
            reloadEditorNow(folder)
        } else if (folder != null) {
            closeEditor()
        }
    }

    fun clearNotice() { notice = null; failed = false }

    fun selectEditorTab(tab: EditorTab) {
        if (editorTab != tab) {
            if (editorTab == EditorTab.AUDIO) stopPreview()
            editorTab = tab
        }
    }

    fun closeEditor() {
        stopPreview()
        editingFolder = null
        editingManifest = null
        editingDocument = null
        cardItems = emptyList()
        audioItems = emptyList()
    }

    private suspend fun ensureCatalogsLoaded() = withContext(Dispatchers.IO) {
        if (cardCatalog.isEmpty()) {
            cardCatalog = runCatching {
                val raw = app.assets.open("cards/catalog.json").bufferedReader().use { it.readText() }
                val array = Json.parseToJsonElement(raw) as JsonArray
                array.mapNotNull { it as? JsonObject }.map {
                    CatalogCard(it.string("key"), it.string("name"), it.string("category"))
                }
            }.getOrDefault(emptyList())
        }
        if (audioCatalog.isEmpty()) {
            audioCatalog = runCatching {
                val raw = app.assets.open("audio/catalog.json").bufferedReader().use { it.readText() }
                AudioCatalog.parse(raw)
            }.getOrDefault(emptyList())
        }
    }

    private suspend fun refreshNow(autoTransitionLegacy: Boolean = false) {
        val root = container.workspace.loaderRootPath
        val revision = container.loader.version
        val result: Snapshot = withContext(Dispatchers.IO) {
            val emptyMod = ModLocation(ContentPackManager.ModId, false, false, "", "")
            if (!fs.isAvailable()) return@withContext Snapshot(
                settings = ContentPatcherSettings(emptyMod),
                packs = emptyList(),
                candidates = emptyList(),
                activeLegacyMods = emptyList(),
                assetHooksInstalled = null,
                problem = "连接 Shizuku 或 Root 后可管理内容包。",
                notice = null,
            )
            val sdkOk = fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")
            if (!sdkOk) return@withContext Snapshot(
                settings = ContentPatcherSettings(emptyMod),
                packs = emptyList(),
                candidates = emptyList(),
                activeLegacyMods = emptyList(),
                assetHooksInstalled = null,
                problem = "当前目录还没装加载器。",
                notice = null,
            )
            // 首次进入页面时，与 Windows Toys 一致：若已装 ContentPatcherMod 且检测到旧皮肤模组仍启用，自动切到 Content Patcher。
            var migratedMsg: String? = null
            if (autoTransitionLegacy && autoTransitionCheckedRoot != root) {
                autoTransitionCheckedRoot = root
                val cp = ModLocation.find(fs, root, ContentPackManager.ModId)
                val legacy = LegacyModMigration.activeLegacyMods(fs, root)
                if (cp.installed && legacy.isNotEmpty()) {
                    val tr = LegacyModMigration.transitionToContentPatcher(fs, root, enableContentPatcher = true)
                    if (tr.disabledLegacyMods.isNotEmpty()) {
                        migratedMsg = "已自动停用旧版模组（${tr.disabledLegacyMods.joinToString("、")}）并启用 ContentPatcherMod，避免钩子冲突。"
                    }
                }
            }
            val cfg = manager.settings(root)
            val list = manager.listPacks(root)
            val candidates = runCatching { manager.discoverLegacyCandidates(root, localCardStore) }.getOrDefault(emptyList())
            val activeLegacy = LegacyModMigration.activeLegacyMods(fs, root)
            val hasHooks = runCatching { LoaderInstaller(app, container.workspace.gamePackage).hasAssetHooks() }.getOrNull()
            Snapshot(cfg, list, candidates, activeLegacy, hasHooks, null, migratedMsg)
        }

        settings = result.settings
        packs = result.packs
        legacyCandidates = result.candidates
        activeLegacyMods = result.activeLegacyMods
        assetHooksInstalled = result.assetHooksInstalled
        connectionProblem = result.problem
        if (result.notice != null && notice == null) notice = result.notice
        lastRoot = root
        lastLoaderVersion = revision
        loaded = true
    }

    private data class Snapshot(
        val settings: ContentPatcherSettings,
        val packs: List<ContentPackSummary>,
        val candidates: List<LegacyMigrationCandidate>,
        val activeLegacyMods: List<String>,
        val assetHooksInstalled: Boolean?,
        val problem: String?,
        val notice: String?,
    )

    fun disableLegacyModsNow() = operation("正在切换至 ContentPatcherMod") {
        val root = container.workspace.loaderRootPath
        val res = withContext(Dispatchers.IO) {
            LegacyModMigration.transitionToContentPatcher(fs, root, enableContentPatcher = true)
        }
        refreshNow()
        notice = if (res.disabledLegacyMods.isNotEmpty()) {
            "已停用 ${res.disabledLegacyMods.joinToString("、")} 并启用 ContentPatcherMod（重启游戏生效）。"
        } else {
            "已确认 ContentPatcherMod 处于启用状态。"
        }
    }

    fun updateGlobalSettings(
        enabled: Boolean = settings.enabled,
        enableUsmCardVideos: Boolean = settings.enableUsmCardVideos,
        fixCharacterFlicker: Boolean = settings.fixCharacterFlicker,
        debugLogging: Boolean = settings.debugLogging,
    ) = operation("正在保存设置") {
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) {
            manager.saveSettings(
                root,
                settings.copy(
                    enabled = enabled,
                    enableUsmCardVideos = enableUsmCardVideos,
                    fixCharacterFlicker = fixCharacterFlicker,
                    debugLogging = debugLogging,
                ),
            )
        }
        settings = updated
        notice = "设置已保存（游戏内约 1.5 秒自动热重载，部分资产需重启生效）。"
    }

    fun togglePack(pack: ContentPackSummary, enabled: Boolean) = operation("正在切换内容包状态") {
        val root = container.workspace.loaderRootPath
        withContext(Dispatchers.IO) { manager.setPackEnabled(root, pack.id, enabled) }
        refreshNow()
        notice = if (enabled) "已启用「${pack.name}」。" else "已停用「${pack.name}」。"
    }

    fun setPackOption(packId: String, key: String, value: String) = operation("正在更新内容包选项") {
        val root = container.workspace.loaderRootPath
        withContext(Dispatchers.IO) { manager.setPackOption(root, packId, key, value) }
        refreshNow()
    }

    // ============================== 内容包创建与编辑入口 ==============================

    fun createPack(
        id: String,
        name: String,
        author: String,
        version: String = "1.0.0",
        license: String = "",
        description: String = "",
        initialTab: EditorTab = EditorTab.CARDS,
    ) = operation("正在创建内容包") {
        val root = container.workspace.loaderRootPath
        ensureCatalogsLoaded()
        val created = withContext(Dispatchers.IO) {
            manager.createPack(
                root = root,
                id = id,
                name = name,
                author = author,
                description = description,
                version = version,
                license = license,
            )
        }
        refreshNow()
        reloadEditorNow(created.folderName)
        editorTab = initialTab
        notice = "已创建内容包「${created.name}」，可直接开始添加卡面或音效。"
    }

    fun openEditor(folderName: String, initialTab: EditorTab? = null) = operation("正在打开内容包") {
        stopPreview()
        ensureCatalogsLoaded()
        val summary = packs.firstOrNull { it.folderName == folderName }
        reloadEditorNow(folderName)
        editorTab = initialTab ?: when {
            summary != null && summary.audioRules > 0 && summary.cardRules == 0 -> EditorTab.AUDIO
            else -> EditorTab.CARDS
        }
    }

    fun updateManifest(
        name: String,
        author: String,
        version: String,
        description: String,
        license: String,
    ) = operation("正在保存内容包信息") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) {
            manager.updateManifest(root, folder, name, author, version, description, license)
        }
        editingManifest = updated
        refreshNow()
        notice = "内容包信息已更新。"
    }

    private suspend fun reloadEditorNow(folderName: String) {
        val root = container.workspace.loaderRootPath
        ensureCatalogsLoaded()
        val (manifest, doc) = withContext(Dispatchers.IO) { manager.loadPack(root, folderName) }
        editingFolder = folderName
        editingManifest = manifest
        applyDocument(folderName, doc)
    }

    private fun applyDocument(folderName: String, doc: ContentPatchDocument) {
        editingDocument = doc
        cardItems = buildCardWorkspace(folderName, doc)
        audioItems = buildAudioWorkspace(doc)
        val manifest = editingManifest
        if (manifest != null) {
            val summary = ContentPackManager.summarizePack(folderName, manifest, doc, settings)
            packs = if (packs.any { it.folderName == folderName }) {
                packs.map { if (it.folderName == folderName) summary else it }
            } else {
                (packs + summary).sortedBy { it.folderName.lowercase() }
            }
        }
    }

    private fun buildCardWorkspace(folderName: String, doc: ContentPatchDocument): List<CardWorkspaceItem> {
        val ruleByTarget = linkedMapOf<String, ContentPatchEntry>()
        for (entry in doc.changes) {
            if (entry.enabled && entry.target.isNotBlank()) {
                ruleByTarget[entry.target.trim().lowercase()] = entry
            }
        }

        val covered = hashSetOf<String>()
        val items = mutableListOf<CardWorkspaceItem>()
        for (card in cardCatalog) {
            val key = card.key
            val lowerKey = key.lowercase()
            covered += lowerKey
            val isSfw = key.endsWith("_sfw", ignoreCase = true)
            val cardId = ContentPackManager.extractHandCardId(key)

            val vidRule = if (cardId > 0) {
                ruleByTarget["cardvideofull:$cardId"] ?: ruleByTarget["cardvideo:$cardId"]
            } else null

            val texRule = ruleByTarget["texture:$lowerKey"]
                ?: (if (cardId > 0) ruleByTarget["card:$cardId"] else null)
                ?: (if (isSfw) {
                    val sfwId = ContentPackManager.extractSfwHandCardId(key)
                    if (sfwId > 0) ruleByTarget["cardsfw:$sfwId"] else null
                } else null)

            items += when {
                vidRule != null -> CardWorkspaceItem(
                    assetKey = key,
                    cardName = card.name.ifBlank { key },
                    category = card.category,
                    cardId = cardId,
                    isSfw = isSfw,
                    isCustomized = true,
                    isVideo = true,
                    fullCard = vidRule.target.startsWith("CardVideoFull:", true) || vidRule.fullCard,
                    customFromFile = vidRule.fromFile,
                    previewCacheKey = null,
                )
                texRule != null -> CardWorkspaceItem(
                    assetKey = key,
                    cardName = card.name.ifBlank { key },
                    category = card.category,
                    cardId = cardId,
                    isSfw = isSfw,
                    isCustomized = true,
                    isVideo = false,
                    fullCard = false,
                    customFromFile = texRule.fromFile,
                    previewCacheKey = previewKeyFor(folderName, texRule.fromFile),
                )
                else -> CardWorkspaceItem(
                    assetKey = key,
                    cardName = card.name.ifBlank { key },
                    category = card.category,
                    cardId = cardId,
                    isSfw = isSfw,
                    isCustomized = false,
                    isVideo = false,
                    fullCard = false,
                    customFromFile = "",
                    previewCacheKey = null,
                )
            }
        }

        // 补充内容包中存在、但不在内置目录里的卡面规则（Texture / Card / CardSfw / CardVideo / CardVideoFull）
        val extraCardIds = linkedSetOf<Int>()
        for ((_, entry) in ruleByTarget) {
            val t = entry.target.trim()
            when {
                t.startsWith("Texture:", ignoreCase = true) -> {
                    val assetKey = t.substring("Texture:".length).trim()
                    if (assetKey.isEmpty() || !covered.add(assetKey.lowercase())) continue
                    if (!isCardTextureKey(assetKey)) continue
                    val isSfw = assetKey.endsWith("_sfw", ignoreCase = true)
                    val cardId = ContentPackManager.extractHandCardId(assetKey)
                    val vidRule = if (cardId > 0) {
                        ruleByTarget["cardvideofull:$cardId"] ?: ruleByTarget["cardvideo:$cardId"]
                    } else null
                    if (cardId > 0) extraCardIds += cardId
                    items += if (vidRule != null) {
                        CardWorkspaceItem(
                            assetKey = assetKey,
                            cardName = fallbackCardLabel(assetKey),
                            category = "其它卡面",
                            cardId = cardId,
                            isSfw = isSfw,
                            isCustomized = true,
                            isVideo = true,
                            fullCard = vidRule.target.startsWith("CardVideoFull:", true) || vidRule.fullCard,
                            customFromFile = vidRule.fromFile,
                            previewCacheKey = null,
                        )
                    } else {
                        CardWorkspaceItem(
                            assetKey = assetKey,
                            cardName = fallbackCardLabel(assetKey),
                            category = "其它卡面",
                            cardId = cardId,
                            isSfw = isSfw,
                            isCustomized = true,
                            isVideo = false,
                            fullCard = false,
                            customFromFile = entry.fromFile,
                            previewCacheKey = previewKeyFor(folderName, entry.fromFile),
                        )
                    }
                }
                t.startsWith("Card:", ignoreCase = true) -> {
                    val raw = t.substring("Card:".length).trim()
                    val assetKey = ContentPackManager.normalizeCardTextureKey(raw)
                    if (assetKey.isEmpty() || !covered.add(assetKey.lowercase())) continue
                    val cardId = ContentPackManager.extractHandCardId(assetKey)
                    val vidRule = if (cardId > 0) {
                        ruleByTarget["cardvideofull:$cardId"] ?: ruleByTarget["cardvideo:$cardId"]
                    } else null
                    if (cardId > 0) extraCardIds += cardId
                    items += if (vidRule != null) {
                        CardWorkspaceItem(
                            assetKey = assetKey,
                            cardName = fallbackCardLabel(assetKey),
                            category = "其它卡面",
                            cardId = cardId,
                            isSfw = false,
                            isCustomized = true,
                            isVideo = true,
                            fullCard = vidRule.target.startsWith("CardVideoFull:", true) || vidRule.fullCard,
                            customFromFile = vidRule.fromFile,
                            previewCacheKey = null,
                        )
                    } else {
                        CardWorkspaceItem(
                            assetKey = assetKey,
                            cardName = fallbackCardLabel(assetKey),
                            category = "其它卡面",
                            cardId = cardId,
                            isSfw = false,
                            isCustomized = true,
                            isVideo = false,
                            fullCard = false,
                            customFromFile = entry.fromFile,
                            previewCacheKey = previewKeyFor(folderName, entry.fromFile),
                        )
                    }
                }
                t.startsWith("CardSfw:", ignoreCase = true) -> {
                    val id = t.substring("CardSfw:".length).trim().toIntOrNull() ?: continue
                    if (id <= 0) continue
                    val assetKey = "UT_HandCard_${id}_sfw"
                    if (!covered.add(assetKey.lowercase())) continue
                    items += CardWorkspaceItem(
                        assetKey = assetKey,
                        cardName = "手牌 #$id（SFW）",
                        category = "其它卡面",
                        cardId = 0,
                        isSfw = true,
                        isCustomized = true,
                        isVideo = false,
                        fullCard = false,
                        customFromFile = entry.fromFile,
                        previewCacheKey = previewKeyFor(folderName, entry.fromFile),
                    )
                }
                t.startsWith("CardVideo:", ignoreCase = true) || t.startsWith("CardVideoFull:", ignoreCase = true) -> {
                    val raw = t.substring(t.indexOf(':') + 1).trim()
                    val cardId = ContentPackManager.extractHandCardId(raw)
                    if (cardId <= 0 || cardId in extraCardIds) continue
                    val assetKey = "UT_HandCard_$cardId"
                    if (!covered.add(assetKey.lowercase())) continue
                    extraCardIds += cardId
                    val vidRule = ruleByTarget["cardvideofull:$cardId"] ?: ruleByTarget["cardvideo:$cardId"] ?: entry
                    items += CardWorkspaceItem(
                        assetKey = assetKey,
                        cardName = fallbackCardLabel(assetKey),
                        category = "其它卡面",
                        cardId = cardId,
                        isSfw = false,
                        isCustomized = true,
                        isVideo = true,
                        fullCard = vidRule.target.startsWith("CardVideoFull:", true) || vidRule.fullCard,
                        customFromFile = vidRule.fromFile,
                        previewCacheKey = null,
                    )
                }
            }
        }

        return items.sortedWith(
            compareByDescending<CardWorkspaceItem> { it.isCustomized }
                .thenBy { it.category }
                .thenBy { if (it.cardId > 0) it.cardId else Int.MAX_VALUE }
                .thenBy { it.assetKey.lowercase() },
        )
    }

    private fun buildAudioWorkspace(doc: ContentPatchDocument): List<AudioWorkspaceItem> {
        val byId = linkedMapOf<Int, ContentPatchEntry>()
        val byName = linkedMapOf<String, ContentPatchEntry>()
        for (entry in doc.changes) {
            if (!entry.enabled || !entry.target.startsWith("Audio:", ignoreCase = true)) continue
            val key = entry.target.substring("Audio:".length).trim()
            if (key.isEmpty()) continue
            val id = key.toIntOrNull()
            if (id != null && id > 0) byId[id] = entry else byName[key.lowercase()] = entry
        }

        val usedTargets = hashSetOf<String>()
        val usedIds = hashSetOf<Int>()
        val usedNames = hashSetOf<String>()
        val rows = audioCatalog.map { item ->
            val matchedId = byId[item.id]
            val matchedName = item.name.takeIf { it.isNotBlank() }?.let { byName[it.lowercase()] }
            val matched = matchedId ?: matchedName
            usedIds += item.id
            if (item.name.isNotBlank()) usedNames += item.name.lowercase()
            if (matchedId != null) usedTargets += matchedId.target.lowercase()
            if (matchedName != null) usedTargets += matchedName.target.lowercase()
            val defaultChannel = defaultChannelForCategory(item.category)
            if (matched != null) {
                AudioWorkspaceItem(
                    item = item,
                    action = if (matched.fromFile.isBlank()) "mute" else "replace",
                    channel = matched.channel.ifBlank { defaultChannel },
                    volume = matched.volume ?: 1f,
                    loop = matched.loop ?: defaultChannel.equals("Bgm", true),
                    customFromFile = matched.fromFile,
                )
            } else {
                AudioWorkspaceItem(
                    item = item,
                    action = "default",
                    channel = defaultChannel,
                    volume = 1f,
                    loop = defaultChannel.equals("Bgm", true),
                    customFromFile = "",
                )
            }
        }

        // 补充目录外的自定义 Audio:* 规则（放在顶部便于刚添加时立即查看）
        val extras = mutableListOf<AudioWorkspaceItem>()
        for (entry in doc.changes) {
            if (!entry.enabled || !entry.target.startsWith("Audio:", ignoreCase = true)) continue
            if (!usedTargets.add(entry.target.lowercase())) continue
            val key = entry.target.substring("Audio:".length).trim()
            if (key.isEmpty()) continue
            val id = key.toIntOrNull()?.takeIf { it > 0 } ?: 0
            val eventName = if (id > 0) "" else key
            if (id > 0 && !usedIds.add(id)) continue
            if (id == 0 && !usedNames.add(eventName.lowercase())) continue
            val ch = entry.channel.ifBlank { if (eventName.startsWith("BGM_", true)) "Bgm" else "Sfx" }
            extras += AudioWorkspaceItem(
                item = AudioCatalogItem(
                    id = id,
                    name = eventName,
                    category = if (ch.equals("Bgm", true)) "BGM" else if (ch.equals("Voice", true)) "Voice" else "Misc",
                    label = "自定义规则 · ${eventName.ifBlank { "#$id" }}",
                ),
                action = if (entry.fromFile.isBlank()) "mute" else "replace",
                channel = ch,
                volume = entry.volume ?: 1f,
                loop = entry.loop ?: ch.equals("Bgm", true),
                customFromFile = entry.fromFile,
            )
        }

        return extras + rows
    }

    private fun previewKeyFor(folderName: String, fromFile: String): String? {
        if (fromFile.isBlank()) return null
        val base = "$folderName|$fromFile"
        val rev = previewRevisions[base] ?: 0
        return "$previewSession|$previewGeneration|$base#$rev"
    }

    private fun bumpPreviewRevision(folderName: String, fromFile: String) {
        if (fromFile.isBlank()) return
        val base = "$folderName|$fromFile"
        val prev = previewRevisions[base] ?: 0
        previewCache.invalidate("$previewSession|$previewGeneration|$base#$prev")
        previewRevisions[base] = prev + 1
    }

    /** 刚写入本地生成的 PNG 时直接填充预览缓存，避免多走一次提权读取。 */
    private fun seedPreviewCache(folderName: String, fromFile: String, localFile: File) {
        val cacheKey = previewKeyFor(folderName, fromFile) ?: return
        if (!localFile.isFile || localFile.length() <= 0L) return
        runCatching {
            if (!previewDirCleared) {
                previewDirCleared = true
                previewDir.deleteRecursively()
            }
            previewDir.mkdirs()
            val dst = previewCache.file(cacheKey)
            val tmp = File(previewDir, dst.name + ".seed")
            localFile.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(dst)) tmp.delete()
        }
    }

    fun loadCardPreview(folderName: String, relativePath: String, cacheKey: String): File? {
        if (!previewDirCleared) {
            previewDirCleared = true
            runCatching { previewDir.deleteRecursively() }
        }
        val root = container.workspace.loaderRootPath
        return previewCache.get(cacheKey) { manager.readPackAsset(root, folderName, relativePath) }
    }

    // ============================== 卡面编辑操作 ==============================

    fun replaceCardImage(assetKey: String, uri: Uri) = operation("正在处理并写入卡面图片") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val tmp = File(tempDir.apply { mkdirs() }, "card-${UUID.randomUUID()}.png")
        try {
            val updated = withContext(Dispatchers.IO) {
                CustomizeImages.toPng(app, uri, tmp, maxEdge = 2048)
                manager.setCardImage(root, folder, assetKey, tmp, "png")
            }
            val normalizedKey = ContentPackManager.normalizeCardTextureKey(assetKey)
            val newRel = updated.changes.lastOrNull { it.target.equals("Texture:$normalizedKey", true) }?.fromFile.orEmpty()
            bumpPreviewRevision(folder, newRel)
            withContext(Dispatchers.IO) { seedPreviewCache(folder, newRel, tmp) }
            applyDocument(folder, updated)
            notice = "已保存卡面「$normalizedKey」，重启游戏后生效。"
        } finally {
            tmp.delete()
        }
    }

    /**
     * 批量替换卡面：支持同时多选 PNG / JPG / WebP 静态图与 `.usm` 动态卡面。
     * 按文件名（不含后缀）依次匹配：完整素材名（如 `UT_HandCard_10001`）、纯数字 ID（如 `10001` / `10001_sfw` / `VCard_10001`）或目录卡牌中文名。
     */
    fun batchReplaceCards(uris: List<Uri>) = operation("正在匹配卡面文件", title = "批量替换卡面") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        ensureCatalogsLoaded()
        val byKey = cardCatalog.associateBy { it.key.lowercase() }
        val byName = cardCatalog.filter { it.name.isNotBlank() }.associateBy { it.name.trim().lowercase() }
        val byHandId = cardCatalog.mapNotNull { c ->
            val id = ContentPackManager.extractHandCardId(c.key)
            if (id > 0) id to c else null
        }.toMap()
        val bySfwHandId = cardCatalog.mapNotNull { c ->
            val id = ContentPackManager.extractSfwHandCardId(c.key)
            if (id > 0) id to c else null
        }.toMap()
        val existingVideoFull = cardItems.filter { it.isVideo && it.cardId > 0 }.associate { it.cardId to it.fullCard }

        var imageDone = 0
        var videoDone = 0
        val missed = mutableListOf<String>()
        var latestDoc = editingDocument

        uris.forEachIndexed { index, uri ->
            val name = CustomizeImages.displayName(app, uri, "card-$index")
            val ext = name.substringAfterLast('.', "").lowercase()
            val stem = name.substringBeforeLast('.').trim()
            if (stem.isEmpty()) {
                missed += name
                return@forEachIndexed
            }

            if (ext == "usm") {
                val cardId = ContentPackManager.extractCardVideoId(stem)?.toIntOrNull()
                    ?: byName[stem.lowercase()]?.let { ContentPackManager.extractHandCardId(it.key) }?.takeIf { it > 0 }
                if (cardId == null || cardId <= 0) {
                    missed += name
                    return@forEachIndexed
                }
                step("(${index + 1}/${uris.size}) 动态卡面 #$cardId")
                val tmp = File(tempDir.apply { mkdirs() }, "batch-card-${UUID.randomUUID()}.usm")
                try {
                    latestDoc = withContext(Dispatchers.IO) {
                        CustomizeImages.copyToFile(app, uri, tmp)
                        manager.setCardVideo(root, folder, cardId, tmp, existingVideoFull[cardId] ?: false)
                    }
                    videoDone++
                } catch (error: Exception) {
                    missed += "$name（${error.message}）"
                } finally {
                    tmp.delete()
                }
            } else {
                val matchedKey = byKey[stem.lowercase()]?.key
                    ?: byName[stem.lowercase()]?.key
                    ?: stem.toIntOrNull()?.takeIf { it > 0 }?.let { id -> byHandId[id]?.key ?: "UT_HandCard_$id" }
                    ?: ContentPackManager.extractSfwHandCardId(stem).takeIf { it > 0 }?.let { id ->
                        bySfwHandId[id]?.key ?: "UT_HandCard_${id}_sfw"
                    }
                    ?: ContentPackManager.normalizeCardTextureKey(stem).takeIf {
                        ContentPackManager.isValidAssetKey(it) && isCardTextureKey(it)
                    }
                if (matchedKey == null) {
                    missed += name
                    return@forEachIndexed
                }
                step("(${index + 1}/${uris.size}) ${byKey[matchedKey.lowercase()]?.name?.ifBlank { matchedKey } ?: matchedKey}")
                val tmp = File(tempDir.apply { mkdirs() }, "batch-card-${UUID.randomUUID()}.png")
                try {
                    val doc = withContext(Dispatchers.IO) {
                        CustomizeImages.toPng(app, uri, tmp, maxEdge = 2048)
                        manager.setCardImage(root, folder, matchedKey, tmp, "png")
                    }
                    latestDoc = doc
                    val newRel = doc.changes.lastOrNull { it.target.equals("Texture:$matchedKey", true) }?.fromFile.orEmpty()
                    bumpPreviewRevision(folder, newRel)
                    withContext(Dispatchers.IO) { seedPreviewCache(folder, newRel, tmp) }
                    imageDone++
                } catch (error: Exception) {
                    missed += "$name（${error.message}）"
                } finally {
                    tmp.delete()
                }
            }
        }

        latestDoc?.let { applyDocument(folder, it) }
        val total = imageDone + videoDone
        notice = buildString {
            append("已批量替换 $total 张卡面")
            if (imageDone > 0 && videoDone > 0) append("（静态 $imageDone、动态 $videoDone）")
            append("。")
            if (missed.isNotEmpty()) {
                append("未对上 ${missed.size} 个文件：")
                append(missed.take(8).joinToString("、"))
                if (missed.size > 8) append(" 等")
            }
            if (total > 0) append(" 重启游戏后生效。")
        }
    }

    fun replaceCardVideo(cardId: Int, uri: Uri, fullCard: Boolean = false) = operation(
        "正在写入动态卡面 .usm",
        title = "绑定动态卡面 #$cardId",
    ) {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val tmp = File(tempDir.apply { mkdirs() }, "card-video-${UUID.randomUUID()}.usm")
        try {
            val updated = withContext(Dispatchers.IO) {
                step("正在读取所选 .usm 文件")
                CustomizeImages.copyToFile(app, uri, tmp)
                step("正在校验并写入内容包")
                manager.setCardVideo(root, folder, cardId, tmp, fullCard)
            }
            applyDocument(folder, updated)
            notice = "已为卡牌 #$cardId 绑定${if (fullCard) "全图" else "普通"}动态卡面（.usm）。"
        } finally {
            tmp.delete()
        }
    }

    fun setCardVideoMode(cardId: Int, fullCard: Boolean) = operation("正在切换动态卡面模式") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) {
            manager.setCardVideoMode(root, folder, cardId, fullCard)
        }
        applyDocument(folder, updated)
        notice = "已切换为${if (fullCard) "全图" else "普通"}动态卡面模式。"
    }

    fun removeCardRule(assetKey: String, cardId: Int) = operation("正在恢复原卡面") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val oldRel = cardItems.firstOrNull { it.assetKey.equals(assetKey, true) }?.customFromFile.orEmpty()
        val updated = withContext(Dispatchers.IO) {
            manager.removeCardRule(root, folder, assetKey, cardId)
        }
        bumpPreviewRevision(folder, oldRel)
        applyDocument(folder, updated)
        notice = "已移除「$assetKey」的替换规则。"
    }

    // ============================== 音效编辑操作 ==============================

    fun replaceAudio(row: AudioWorkspaceItem, uri: Uri) = operation(
        "正在转换音频",
        title = "替换音效：${row.item.label}",
    ) {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val srcName = CustomizeImages.displayName(app, uri, row.item.name.ifBlank { "audio" })
        val wav = File(tempDir.apply { mkdirs() }, "audio-${UUID.randomUUID()}.wav")
        try {
            val updated = withContext(Dispatchers.IO) {
                WavTranscoder.transcode(app, uri, wav) { step(it) }
                step("正在写入内容包")
                manager.setAudioReplacement(
                    root = root,
                    folderName = folder,
                    configId = row.item.id,
                    eventName = row.item.name,
                    localWavFile = wav,
                    sourceName = srcName,
                    channel = row.channel,
                    volume = row.volume,
                    loop = row.loop,
                    muteOnly = false,
                )
            }
            applyDocument(folder, updated)
            notice = "已替换「${row.item.label}」，重启游戏后生效。"
        } finally {
            wav.delete()
        }
    }

    /** 添加目录外或手动指定的音效规则（填写数字 ConfigId 或 Wwise 事件名，支持替换音频或静音）。 */
    fun addCustomAudio(
        targetInput: String,
        uri: Uri?,
        channel: String,
        volume: Float = 1f,
        loop: Boolean = channel.equals("Bgm", true),
        muteOnly: Boolean = false,
    ) = operation(
        if (muteOnly) "正在添加自定义静音规则" else "正在转换并写入自定义音效",
        title = if (muteOnly) null else "添加自定义音效",
    ) {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        ensureCatalogsLoaded()
        val raw = targetInput.trim().removePrefix("Audio:").removePrefix("audio:").trim()
        require(raw.isNotEmpty() && ContentPackManager.isValidAssetKey(raw)) { "请填写有效的音效编号或 Wwise 事件名。" }
        val parsedId = raw.toIntOrNull()?.takeIf { it > 0 } ?: 0
        val matchedCatalog = if (parsedId > 0) {
            audioCatalog.firstOrNull { it.id == parsedId }
        } else {
            audioCatalog.firstOrNull { it.name.equals(raw, ignoreCase = true) }
        }
        val configId = matchedCatalog?.id ?: parsedId
        val eventName = matchedCatalog?.name?.ifBlank { "" } ?: if (parsedId > 0) "" else raw
        val displayLabel = matchedCatalog?.label ?: eventName.ifBlank { "#$configId" }

        if (muteOnly) {
            val updated = withContext(Dispatchers.IO) {
                manager.setAudioReplacement(
                    root = root,
                    folderName = folder,
                    configId = configId,
                    eventName = eventName,
                    localWavFile = null,
                    channel = channel,
                    volume = volume,
                    loop = loop,
                    muteOnly = true,
                )
            }
            applyDocument(folder, updated)
            notice = "已将「$displayLabel」设为静音。"
            return@operation
        }

        require(uri != null) { "请选择待导入的音频文件。" }
        val srcName = CustomizeImages.displayName(app, uri, eventName.ifBlank { "audio" })
        val wav = File(tempDir.apply { mkdirs() }, "custom-audio-${UUID.randomUUID()}.wav")
        try {
            val updated = withContext(Dispatchers.IO) {
                WavTranscoder.transcode(app, uri, wav) { step(it) }
                step("正在写入内容包")
                manager.setAudioReplacement(
                    root = root,
                    folderName = folder,
                    configId = configId,
                    eventName = eventName,
                    localWavFile = wav,
                    sourceName = srcName,
                    channel = channel,
                    volume = volume,
                    loop = loop,
                    muteOnly = false,
                )
            }
            applyDocument(folder, updated)
            notice = "已添加音效「$displayLabel」，重启游戏后生效。"
        } finally {
            wav.delete()
        }
    }

    /**
     * 批量替换音效：文件名以数字开头按 ConfigId 匹配（如 `10101_xxx.mp3`），
     * 否则按 Wwise 事件名匹配（如 `UI_Common_Click01.ogg`）。
     */
    fun batchReplaceAudio(uris: List<Uri>) = operation("正在匹配音效文件", title = "批量替换音效") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        ensureCatalogsLoaded()
        val byId = audioCatalog.associateBy { it.id }
        val byName = audioCatalog.associateBy { it.name.lowercase() }
        var done = 0
        val missed = mutableListOf<String>()
        var latestDoc = editingDocument

        uris.forEachIndexed { index, uri ->
            val name = CustomizeImages.displayName(app, uri, "audio-$index")
            val stem = name.substringBeforeLast('.')
            val item = Regex("^(\\d+)").find(stem)?.groupValues?.get(1)?.toIntOrNull()?.let(byId::get)
                ?: byName[stem.lowercase()]
            if (item == null) {
                missed += name
                return@forEachIndexed
            }
            step("(${index + 1}/${uris.size}) ${item.label}")
            val existing = audioItems.firstOrNull { it.item.id == item.id }
            val channel = existing?.channel ?: defaultChannelForCategory(item.category)
            val volume = existing?.volume ?: 1f
            val loop = existing?.loop ?: channel.equals("Bgm", true)
            val wav = File(tempDir.apply { mkdirs() }, "batch-${UUID.randomUUID()}.wav")
            try {
                latestDoc = withContext(Dispatchers.IO) {
                    WavTranscoder.transcode(app, uri, wav)
                    manager.setAudioReplacement(
                        root = root,
                        folderName = folder,
                        configId = item.id,
                        eventName = item.name,
                        localWavFile = wav,
                        sourceName = name,
                        channel = channel,
                        volume = volume,
                        loop = loop,
                        muteOnly = false,
                    )
                }
                done++
            } catch (error: Exception) {
                missed += "$name（${error.message}）"
            } finally {
                wav.delete()
            }
        }
        latestDoc?.let { applyDocument(folder, it) }
        notice = buildString {
            append("已替换 $done 条音效。")
            if (missed.isNotEmpty()) {
                append("未对上 ${missed.size} 个文件：")
                append(missed.take(8).joinToString("、"))
                if (missed.size > 8) append(" 等")
            }
            if (done > 0) append(" 重启游戏后生效。")
        }
    }

    fun setAudioMute(row: AudioWorkspaceItem, mute: Boolean) = operation(if (mute) "正在设置静音" else "正在取消静音") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) {
            if (mute) {
                manager.setAudioReplacement(
                    root = root,
                    folderName = folder,
                    configId = row.item.id,
                    eventName = row.item.name,
                    localWavFile = null,
                    channel = row.channel,
                    volume = row.volume,
                    loop = row.loop,
                    muteOnly = true,
                )
            } else {
                manager.removeAudioRule(root, folder, row.item.id, row.item.name)
            }
        }
        applyDocument(folder, updated)
        notice = if (mute) "「${row.item.label}」已设为静音。" else "已取消「${row.item.label}」静音。"
    }

    fun updateAudioMeta(row: AudioWorkspaceItem, channel: String, volume: Float, loop: Boolean) = operation("正在保存音效参数") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) {
            manager.updateAudioMeta(root, folder, row.item.id, row.item.name, channel, volume, loop)
        }
        applyDocument(folder, updated)
        notice = "已保存音效参数。"
    }

    fun removeAudioRule(row: AudioWorkspaceItem) = operation("正在恢复原版音效") {
        val folder = editingFolder ?: return@operation
        val root = container.workspace.loaderRootPath
        if (playingAudioKey == row.key) stopPreview()
        val updated = withContext(Dispatchers.IO) {
            manager.removeAudioRule(root, folder, row.item.id, row.item.name)
        }
        applyDocument(folder, updated)
        notice = "「${row.item.label}」已恢复原版。"
    }

    fun previewAudio(row: AudioWorkspaceItem) {
        val folder = editingFolder ?: return
        if (row.action != "replace" || row.customFromFile.isBlank()) return
        if (playingAudioKey == row.key) {
            stopPreview()
            return
        }
        stopPreview()
        operation("正在读取试听音频") {
            val root = container.workspace.loaderRootPath
            val local = File(tempDir.apply { mkdirs() }, "preview.wav")
            withContext(Dispatchers.IO) {
                val bytes = manager.readPackAsset(root, folder, row.customFromFile)
                    ?: error("无法读取内容包中的音频文件：${row.customFromFile}")
                local.writeBytes(bytes)
            }
            player = MediaPlayer().apply {
                setDataSource(local.path)
                setOnCompletionListener { stopPreview() }
                setOnErrorListener { _, _, _ -> stopPreview(); true }
                prepare()
                start()
            }
            playingAudioKey = row.key
        }
    }

    fun stopPreview() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playingAudioKey = null
    }

    // ============================== 原始规则操作 ==============================

    fun toggleRule(folderName: String, index: Int, enabled: Boolean) = operation("正在保存规则") {
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) { manager.setRuleEnabled(root, folderName, index, enabled) }
        if (editingFolder == folderName) applyDocument(folderName, updated) else refreshNow()
    }

    fun deleteRule(folderName: String, index: Int) = operation("正在删除规则") {
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) { manager.deleteRule(root, folderName, index) }
        if (editingFolder == folderName) applyDocument(folderName, updated) else refreshNow()
        notice = "规则已删除。"
    }

    fun deletePack(pack: ContentPackSummary) = operation("正在删除内容包", title = "删除内容包「${pack.name}」") {
        val root = container.workspace.loaderRootPath
        withContext(Dispatchers.IO) { manager.deletePack(root, pack.folderName) }
        if (editingFolder == pack.folderName) closeEditor()
        previewGeneration++
        refreshNow()
        notice = "已删除内容包「${pack.name}」。"
    }

    fun importZip(uri: Uri) = operation("正在导入内容包 ZIP", title = "导入内容包 / 旧皮肤 ZIP") {
        val root = container.workspace.loaderRootPath
        val display = withContext(Dispatchers.IO) { displayName(uri) }
        val tmp = File(tempDir.apply { mkdirs() }, "import-${UUID.randomUUID()}.zip")
        try {
            val summary = withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                } ?: error("无法读取所选 ZIP 文件。")
                manager.importZip(
                    root = root,
                    zip = tmp,
                    nameHint = display.substringBeforeLast('.'),
                    overwrite = true,
                    progress = ::step,
                )
            }
            previewGeneration++
            refreshNow()
            notice = "已导入「${summary.name}」（${summary.totalRules} 条规则）。"
        } finally {
            tmp.delete()
        }
    }

    fun exportZip(pack: ContentPackSummary, uri: Uri) = exportZipByFolder(pack.folderName, pack.name, uri)

    fun exportZipByFolder(folderName: String, displayName: String, uri: Uri) =
        operation("正在导出内容包 ZIP", title = "导出内容包「$displayName」") {
            val root = container.workspace.loaderRootPath
            val tmp = File(tempDir.apply { mkdirs() }, "export-${UUID.randomUUID()}.zip")
            try {
                withContext(Dispatchers.IO) {
                    manager.exportZip(root, folderName, tmp, ::step)
                    app.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                        tmp.inputStream().use { input -> input.copyTo(output) }
                    } ?: error("无法写入导出文件。")
                }
                notice = "已导出标准 Content Patcher ZIP，可直接分享或在桌面版导入。"
            } finally {
                tmp.delete()
            }
        }

    fun migrateCandidate(candidate: LegacyMigrationCandidate) = operation(
        "正在转换「${candidate.name}」",
        title = "转换${candidate.kind.label}「${candidate.name}」",
    ) {
        val root = container.workspace.loaderRootPath
        val summary = withContext(Dispatchers.IO) {
            when (candidate.kind) {
                LegacyMigrationCandidate.Kind.CARD -> manager.migrateLegacyCardPack(
                    root = root,
                    sourceId = candidate.id,
                    localCardStore = localCardStore,
                    overwrite = true,
                    progress = ::step,
                )
                LegacyMigrationCandidate.Kind.AUDIO -> manager.migrateLegacyAudioScheme(
                    root = root,
                    schemeId = candidate.id,
                    overwrite = true,
                    progress = ::step,
                )
                LegacyMigrationCandidate.Kind.CHARACTER -> manager.migrateLegacyCharacterPackage(
                    root = root,
                    packageId = candidate.id,
                    overwrite = true,
                    progress = ::step,
                )
            }
        }
        previewGeneration++
        refreshNow()
        notice = "已转换为内容包「${summary.name}」（${summary.totalRules} 条规则），原旧方案已保留。"
    }

    private fun step(text: String) {
        progress = text
        panel?.log(text)
    }

    private fun operation(message: String, title: String? = null, block: suspend () -> Unit) {
        if (busy) return
        val sheet = if (title != null) Operations.start(title) ?: return else null
        // 首页的后台读取可能还没完，别让它拿旧结果盖掉这次的。
        peekJob?.cancel()
        sheet?.status(message)
        panel = sheet
        busy = true; progress = message; notice = null; failed = false
        scope.launch {
            try {
                block()
                if (sheet != null) { sheet.succeed(notice ?: "已完成。"); notice = null }
            } catch (cancelled: CancellationException) {
                sheet?.fail("已中断。")
                throw cancelled
            } catch (error: Exception) {
                val text = error.message ?: "操作失败。"
                if (sheet != null) sheet.fail(text) else { failed = true; notice = text }
            } finally {
                busy = false; progress = ""; panel = null
            }
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: "content-pack.zip"

    private fun defaultChannelForCategory(category: String): String = when {
        category.equals("BGM", ignoreCase = true) -> "Bgm"
        category.equals("Voice", ignoreCase = true) -> "Voice"
        else -> "Sfx"
    }

    private fun isCardTextureKey(assetKey: String): Boolean =
        assetKey.startsWith("UT_HandCard_", true) ||
            assetKey.startsWith("UT_Destiny_", true) ||
            assetKey.startsWith("UT_Event_", true) ||
            assetKey.startsWith("UT_MapEvent_", true) ||
            assetKey.startsWith("UT_Item_AltArt_", true) ||
            assetKey.startsWith("UT_IAltArt_", true)

    private fun fallbackCardLabel(key: String): String = when {
        key.startsWith("UT_HandCard_", true) -> "手牌 #" + key.substring("UT_HandCard_".length)
        key.startsWith("UT_Destiny_", true) -> "命运 #" + key.substring("UT_Destiny_".length)
        key.startsWith("UT_Event_", true) -> "事件 #" + key.substring("UT_Event_".length)
        key.startsWith("UT_MapEvent_", true) -> "地图事件 #" + key.substring("UT_MapEvent_".length)
        else -> key
    }
}
