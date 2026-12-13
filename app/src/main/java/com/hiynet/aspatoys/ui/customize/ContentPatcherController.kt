package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.cards.CardPackageStore
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManager
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManifest
import com.hiynet.aspatoys.data.contentpatcher.ContentPackSummary
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchDocument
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** Content Patcher 页面控制器：管理内容包、全局开关、规则编辑、导入导出与旧皮肤迁移。 */
class ContentPatcherController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    context: Context,
    private val localCardStore: CardPackageStore,
) {
    private val app = context.applicationContext
    private val fs = ShizukuLoaderFs()
    private val tempDir = File(app.cacheDir, "contentpatcher")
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
    var busy by mutableStateOf(false)
        private set
    var progress by mutableStateOf("")
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var failed by mutableStateOf(false)
        private set

    // 详情抽屉 / 规则列表
    var inspectingFolder by mutableStateOf<String?>(null)
        private set
    var inspectingManifest by mutableStateOf<ContentPackManifest?>(null)
        private set
    var inspectingDocument by mutableStateOf<ContentPatchDocument?>(null)
        private set

    private var lastRoot = ""
    private var lastLoaderVersion = -1
    private var autoTransitionCheckedRoot = ""
    @Volatile private var panel: Operations.Operation? = null

    fun enter() {
        val root = container.workspace.loaderRootPath
        if (lastRoot != root || lastLoaderVersion != container.loader.version || packs.isEmpty()) {
            refresh(autoTransitionLegacy = true)
        }
    }

    fun refresh(autoTransitionLegacy: Boolean = false) = operation("正在读取 Content Patcher 内容包") {
        refreshNow(autoTransitionLegacy)
    }

    fun clearNotice() { notice = null; failed = false }
    fun closeInspector() { inspectingFolder = null; inspectingManifest = null; inspectingDocument = null }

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
                problem = "连接 Shizuku 或 Root 后可管理 Content Patcher 内容包。",
                notice = null,
            )
            val sdkOk = fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")
            if (!sdkOk) return@withContext Snapshot(
                settings = ContentPatcherSettings(emptyMod),
                packs = emptyList(),
                candidates = emptyList(),
                activeLegacyMods = emptyList(),
                assetHooksInstalled = null,
                problem = "当前目录未安装加载器，请先在「模组」页安装 CesiumLoader。",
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
    ) = operation("正在保存 Content Patcher 设置") {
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

    fun openInspector(folderName: String) = operation("正在读取内容包规则") {
        val root = container.workspace.loaderRootPath
        val (manifest, doc) = withContext(Dispatchers.IO) { manager.loadPack(root, folderName) }
        inspectingFolder = folderName
        inspectingManifest = manifest
        inspectingDocument = doc
    }

    fun toggleRule(folderName: String, index: Int, enabled: Boolean) = operation("正在保存规则") {
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) { manager.setRuleEnabled(root, folderName, index, enabled) }
        inspectingDocument = updated
        refreshNow()
    }

    fun deleteRule(folderName: String, index: Int) = operation("正在删除规则") {
        val root = container.workspace.loaderRootPath
        val updated = withContext(Dispatchers.IO) { manager.deleteRule(root, folderName, index) }
        inspectingDocument = updated
        refreshNow()
        notice = "规则已删除。"
    }

    fun createPack(id: String, name: String, author: String, description: String) = operation("正在创建内容包") {
        val root = container.workspace.loaderRootPath
        val created = withContext(Dispatchers.IO) { manager.createPack(root, id, name, author, description) }
        refreshNow()
        notice = "已创建内容包「${created.name}」。"
    }

    fun deletePack(pack: ContentPackSummary) = operation("正在删除内容包", title = "删除内容包「${pack.name}」") {
        val root = container.workspace.loaderRootPath
        withContext(Dispatchers.IO) { manager.deletePack(root, pack.folderName) }
        if (inspectingFolder == pack.folderName) closeInspector()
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
            refreshNow()
            notice = "已导入「${summary.name}」（${summary.totalRules} 条规则）。"
        } finally {
            tmp.delete()
        }
    }

    fun exportZip(pack: ContentPackSummary, uri: Uri) = operation("正在导出内容包 ZIP", title = "导出内容包「${pack.name}」") {
        val root = container.workspace.loaderRootPath
        val tmp = File(tempDir.apply { mkdirs() }, "export-${UUID.randomUUID()}.zip")
        try {
            withContext(Dispatchers.IO) {
                manager.exportZip(root, pack.folderName, tmp, ::step)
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
}
