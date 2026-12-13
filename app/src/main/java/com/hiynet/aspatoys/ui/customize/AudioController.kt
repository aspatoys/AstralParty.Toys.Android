package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.audio.AudioCatalog
import com.hiynet.aspatoys.data.audio.AudioCatalogItem
import com.hiynet.aspatoys.data.audio.AudioSchemes
import com.hiynet.aspatoys.data.audio.WavTranscoder
import com.hiynet.aspatoys.data.custom.BundledModInstaller
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.util.UUID

/** 「自定义 → 音效」：AudioSkinMod 的方案管理与逐条替换。 */
class AudioController(private val container: AppContainer, scope: CoroutineScope, context: Context) : CustomizeTasks(scope) {
    private val app = context.applicationContext
    private val fs = ShizukuLoaderFs()
    private val work = File(app.cacheDir, "customize/audio")
    private val repo = AudioSchemes(fs, work)
    private val installer = BundledModInstaller(fs, { app.assets.list(it).orEmpty().toList() }, { p -> app.assets.open(p).use { it.readBytes() } }, work)

    /** 列表里的一条：目录条目（或方案里有、目录里没有的规则）加上当前方案对它的处理。 */
    data class Row(val item: AudioCatalogItem, val rule: AudioSchemes.Rule?) {
        val action: String get() = rule?.action ?: "none"
        val key: String get() = "${item.id}:${item.name}"
    }

    var settings by mutableStateOf<AudioSchemes.Settings?>(null); private set
    var profiles by mutableStateOf<List<AudioSchemes.Profile>>(emptyList()); private set
    var selectedId by mutableStateOf(AudioSchemes.DefaultId); private set
    var rows by mutableStateOf<List<Row>>(emptyList()); private set
    var problem by mutableStateOf<String?>(null); private set
    var playing by mutableStateOf<String?>(null); private set
    var catalog: List<AudioCatalogItem> = emptyList(); private set
    private var lastRoot = ""
    private var player: MediaPlayer? = null

    val selected: AudioSchemes.Profile? get() = profiles.firstOrNull { it.id == selectedId }
    val editable: Boolean get() = selectedId != AudioSchemes.DefaultId && settings?.mod?.installed == true
    val voiceCharacters: List<String> get() = catalog.filter { it.category == "Voice" && it.characterName.isNotBlank() }.map { it.characterName }.distinct()

    fun enter() { if (lastRoot != container.workspace.loaderRootPath || settings == null) refresh() }
    fun refresh() = operation("正在读取音效方案") { reload() }

    private suspend fun reload(select: String? = null) {
        val root = container.workspace.loaderRootPath
        lastRoot = root
        if (catalog.isEmpty()) catalog = io { AudioCatalog.parse(app.assets.open("audio/catalog.json").bufferedReader().use { it.readText() }) }
        if (!io { fs.isAvailable() }) { problem = "连接 Shizuku 或 Root 后可读取和修改游戏音效。"; settings = null; profiles = emptyList(); rows = emptyList(); return }
        if (!io { ModLocation.loaderInstalled(fs, root) }) { problem = "当前目录未安装加载器，请先到「模组」页安装 CesiumLoader。"; settings = null; profiles = emptyList(); rows = emptyList(); return }
        problem = null
        val current = io { repo.settings(root) }
        settings = current
        profiles = io { repo.profiles(root) }
        selectedId = (select ?: selectedId).takeIf { id -> profiles.any { it.id == id } } ?: current.activeScheme.takeIf { id -> profiles.any { it.id == id } } ?: AudioSchemes.DefaultId
        loadRows(root)
    }

    private suspend fun loadRows(root: String = container.workspace.loaderRootPath) {
        val scheme = io { repo.load(root, selectedId) }
        val known = catalog.map { item -> Row(item, scheme.rules.lastOrNull { it.matches(item.id, item.name) }) }
        val used = known.mapNotNull { it.rule }.toSet()
        val extra = scheme.rules.filter { it !in used }.map { rule ->
            Row(AudioCatalogItem(rule.configId, rule.eventName.ifBlank { "#${rule.configId}" }, "Misc", "目录外的规则 · ${rule.eventName.ifBlank { "#${rule.configId}" }}"), rule)
        }
        rows = known + extra
    }

    fun select(id: String) = operation("正在打开方案") { stopPreview(); selectedId = id; loadRows() }

    fun installMod() = operation("正在安装音效模组", title = "安装音效模组 AudioSkinMod") {
        io { installer.install(container.workspace.loaderRootPath, "cesium/mods/${AudioSchemes.ModId}", AudioSchemes.ModId) { step(it) } }
        container.loader.invalidate()
        reload()
        notice = "音效模组已安装。完全重启游戏后生效。"
    }

    fun enableMod() = operation("正在启用音效模组") {
        io { LoaderMods.setEnabled(container, AudioSchemes.ModId, true) }
        reload()
        notice = "音效模组已启用。完全重启游戏后生效。"
    }

    fun setActive(id: String) = operation("正在切换音效方案") {
        val root = container.workspace.loaderRootPath
        io { repo.setActive(root, id) }
        reload(id)
        notice = "已切换为「${profileName(id)}」。游戏运行中约 2 秒后生效；新替换的音频需要重启游戏。"
    }

    fun setEnabled(enabled: Boolean) = operation(if (enabled) "正在开启音效替换" else "正在关闭音效替换") {
        io { repo.setEnabled(container.workspace.loaderRootPath, enabled) }
        reload()
        notice = if (enabled) "音效替换已开启。" else "音效替换已关闭，游戏使用原版声音。"
    }

    fun saveChannels(sfx: Double, bgm: Double, voice: Double, loop: Boolean) = operation("正在保存通道音量") {
        io { repo.setChannels(container.workspace.loaderRootPath, sfx, bgm, voice, loop) }
        reload()
        notice = "通道音量已保存，重启游戏后生效。"
    }

    fun create(id: String, name: String, author: String, description: String) = operation("正在创建方案") {
        val root = container.workspace.loaderRootPath
        io { repo.create(root, id.trim(), name.trim(), author.trim(), description.trim()); repo.setActive(root, id.trim()) }
        reload(id.trim())
        notice = "已创建并启用「${name.ifBlank { id }}」。在下方给音效替换音频即可。"
    }

    fun duplicate(newId: String, name: String) = operation("正在复制方案", title = "复制音效方案「${profileName(selectedId)}」") {
        val root = container.workspace.loaderRootPath
        io { repo.duplicate(root, selectedId, newId.trim(), name.trim()) { step(it) }; repo.setActive(root, newId.trim()) }
        reload(newId.trim())
        notice = "已复制为「${name.ifBlank { newId }}」并启用。"
    }

    fun updateMeta(name: String, author: String, description: String) = operation("正在保存方案信息") {
        io { repo.updateMetadata(container.workspace.loaderRootPath, selectedId, name.trim(), author.trim(), description.trim()) }
        reload()
        notice = "方案信息已更新。"
    }

    fun delete(id: String) = operation("正在删除方案", title = "删除音效方案「${profileName(id)}」") {
        io { repo.delete(container.workspace.loaderRootPath, id) }
        reload(AudioSchemes.DefaultId)
        notice = "方案已删除。"
    }

    fun replace(row: Row, uri: Uri, volume: Float = row.rule?.volume ?: 1f) = operation("正在转换音频", title = "替换音效：${row.item.label}") {
        val root = container.workspace.loaderRootPath
        val name = CustomizeImages.displayName(app, uri, "audio")
        val wav = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.wav")
        try {
            io {
                WavTranscoder.transcode(app, uri, wav) { step(it) }
                step("正在写入游戏目录")
                repo.replace(root, selectedId, row.item.id, row.item.name, wav, name, volume)
            }
            loadRows(root); profiles = io { repo.profiles(root) }
            notice = "已替换「${row.item.label}」。重启游戏后生效。"
        } finally { wav.delete() }
    }

    /**
     * 批量替换：按文件名对应音效。文件名以数字开头按编号（如 `10101_xxx.mp3`），
     * 否则按事件名（如 `UI_Common_Click01.ogg`）。对不上的文件只报告，不写入。
     */
    fun batchReplace(uris: List<Uri>) = operation("正在匹配文件", title = "批量替换音效") {
        val root = container.workspace.loaderRootPath
        val byId = catalog.associateBy { it.id }
        val byName = catalog.associateBy { it.name.lowercase() }
        var done = 0
        val missed = mutableListOf<String>()
        uris.forEachIndexed { index, uri ->
            val name = CustomizeImages.displayName(app, uri, "audio-$index")
            val stem = name.substringBeforeLast('.')
            val item = Regex("^(\\d+)").find(stem)?.groupValues?.get(1)?.toIntOrNull()?.let(byId::get) ?: byName[stem.lowercase()]
            if (item == null) { missed += name; return@forEachIndexed }
            step("(${index + 1}/${uris.size}) ${item.label}")
            val wav = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.wav")
            try {
                io {
                    WavTranscoder.transcode(app, uri, wav)
                    repo.replace(root, selectedId, item.id, item.name, wav, name, rows.firstOrNull { it.item.id == item.id }?.rule?.volume ?: 1f)
                }
                done++
            } catch (error: Exception) {
                missed += "$name（${error.message}）"
            } finally { wav.delete() }
        }
        loadRows(root); profiles = io { repo.profiles(root) }
        notice = buildString {
            append("已替换 $done 条音效。")
            if (missed.isNotEmpty()) append("未对上 ${missed.size} 个文件：").append(missed.take(8).joinToString("、")).append(if (missed.size > 8) " 等" else "")
            if (done > 0) append(" 重启游戏后生效。")
        }
    }

    fun revert(row: Row) = operation("正在恢复原版") {
        val root = container.workspace.loaderRootPath
        io { repo.revert(root, selectedId, row.item.id, row.item.name) }
        loadRows(root); profiles = io { repo.profiles(root) }
        notice = "「${row.item.label}」已恢复原版。"
    }

    fun setMute(row: Row, mute: Boolean) = operation(if (mute) "正在静音" else "正在取消静音") {
        val root = container.workspace.loaderRootPath
        io { repo.setMute(root, selectedId, row.item.id, row.item.name, mute) }
        loadRows(root); profiles = io { repo.profiles(root) }
        notice = if (mute) "「${row.item.label}」已静音。重启游戏后生效。" else "已取消静音。"
    }

    fun setVolume(row: Row, volume: Float) = operation("正在保存音量") {
        val root = container.workspace.loaderRootPath
        io { repo.setVolume(root, selectedId, row.item.id, row.item.name, volume) }
        loadRows(root)
        notice = "音量倍率已保存。重启游戏后生效。"
    }

    fun importZip(uri: Uri) = operation("正在读取 ZIP", title = "导入音效方案") {
        val root = container.workspace.loaderRootPath
        val name = CustomizeImages.displayName(app, uri, "audio-scheme.zip")
        val zip = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.zip")
        try {
            val id = io { CustomizeImages.copyToFile(app, uri, zip); repo.importZip(root, zip, name) { step(it) } }
            reload(id)
            notice = "已导入方案「${profileName(id)}」。点「使用这个方案」后生效。"
        } finally { zip.delete() }
    }

    fun exportZip(uri: Uri) = operation("正在打包", title = "导出音效方案「${profileName(selectedId)}」") {
        val zip = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.zip")
        try {
            io {
                repo.exportZip(container.workspace.loaderRootPath, selectedId, zip) { step(it) }
                app.contentResolver.openOutputStream(uri, "wt")?.use { out -> zip.inputStream().use { it.copyTo(out) } } ?: error("无法写入导出文件。")
            }
            notice = "已导出 ZIP，可在 Win 版或其他手机导入。"
        } finally { zip.delete() }
    }

    /** 试听方案里的替换音频（原版音频在游戏资源包里，手机上无法直接读取）。 */
    fun preview(row: Row) {
        val file = row.rule?.file?.takeIf { row.action == "replace" && it.isNotBlank() } ?: return
        if (playing == row.key) { stopPreview(); return }
        operation("正在读取音频") {
            val local = File(work.apply { mkdirs() }, "preview.wav")
            io { local.writeBytes(repo.readAudio(container.workspace.loaderRootPath, selectedId, file) ?: error("无法读取音频文件。")) }
            stopPreview()
            player = MediaPlayer().apply {
                setDataSource(local.path)
                setOnCompletionListener { stopPreview() }
                prepare(); start()
            }
            playing = row.key
        }
    }

    fun stopPreview() {
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        playing = null
    }

    fun profileName(id: String) = profiles.firstOrNull { it.id == id }?.name?.ifBlank { null } ?: id
}
