package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.characters.CharacterCatalog
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.skinchance.SkinChanceRepository
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.util.UUID

/** 「自定义 → 战损立绘」：SkinChanceMod（市场模组）的皮肤档位编辑。 */
class SkinChanceController(private val container: AppContainer, scope: CoroutineScope, context: Context) : CustomizeTasks(scope) {
    private val app = context.applicationContext
    private val fs = ShizukuLoaderFs()
    private val work = File(app.cacheDir, "customize/skinchance")
    val previews = RemoteImageCache(File(app.cacheDir, "customize/skinchance-previews"))
    val catalog: CharacterCatalog by lazy {
        runCatching { CharacterCatalog.parse(app.assets.open("characters/catalog.json").bufferedReader().use { it.readText() }) }.getOrDefault(CharacterCatalog.Empty)
    }
    private val repo = SkinChanceRepository(fs) { catalog }

    var state by mutableStateOf<SkinChanceRepository.State?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    var editing by mutableStateOf<SkinChanceRepository.Skin?>(null); private set
    private var lastRoot = ""
    private var lastLoaderVersion = -1

    fun enter() {
        if (lastRoot != container.workspace.loaderRootPath || state == null || lastLoaderVersion != container.loader.version) refresh()
    }

    fun refresh() = operation("正在读取战损立绘") { reload() }

    private suspend fun reload() {
        val root = container.workspace.loaderRootPath
        lastRoot = root; lastLoaderVersion = container.loader.version
        if (!io { fs.isAvailable() }) { problem = "连接 Shizuku 或 Root 后可读取和修改战损立绘。"; state = null; return }
        problem = null
        state = io { repo.state(root) }
        editing?.let { current -> editing = if (state?.mod?.installed == true) io { repo.skin(root, current.folder) } else null }
    }

    fun setModEnabled(enabled: Boolean) = operation(if (enabled) "正在启用战损立绘" else "正在停用战损立绘") {
        io { LoaderMods.setEnabled(container, SkinChanceRepository.ModId, enabled) }
        reload()
        notice = if (enabled) "已启用，完全重启游戏后加载。" else "已停用（移到 disabled_mods），重启游戏后生效。"
    }

    fun saveRoot(options: SkinChanceRepository.RootOptions) = operation("正在保存模组设置") {
        io { repo.saveRoot(container.workspace.loaderRootPath, options) }
        reload()
        notice = "设置已保存，游戏里 2 秒内生效。"
    }

    fun open(folder: String) = operation("正在打开皮肤") {
        editing = io { repo.skin(container.workspace.loaderRootPath, folder) }
    }

    fun close() { editing = null }

    fun updateStage(index: Int, hp: Int?, scale: Double?, offsetX: Double?, offsetY: Double?) = edit("正在保存档位") {
        repo.updateStage(it, folderOrThrow(), index, hp, scale, offsetX, offsetY)
    }

    fun resetStage(index: Int) = edit("正在恢复原图") { repo.resetStage(it, folderOrThrow(), index) }
    fun addStage(hp: Int) = edit("正在添加档位") { repo.addStage(it, folderOrThrow(), hp) }
    fun removeStage(index: Int) = edit("正在删除档位") { repo.removeStage(it, folderOrThrow(), index) }
    fun saveRaw(json: String) = edit("正在保存配置") { repo.saveRaw(it, folderOrThrow(), json) }

    /** 任意常见图片 → 模组稳定读取的 PNG（EXIF 摆正、最长边 2048、非隔行），放进皮肤文件夹。 */
    fun setStageImage(index: Int, uri: Uri) = operation("正在转换图片", title = "导入战损立绘") {
        val png = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.png")
        try {
            val (w, h) = io { CustomizeImages.toPng(app, uri, png, 2048) }
            step("图片 ${w}×$h，正在写入游戏目录")
            io { repo.setStageImage(container.workspace.loaderRootPath, folderOrThrow(), index, png) }
            refreshEditing()
            notice = "贴图已导入，游戏里 2 秒内生效。"
        } finally { png.delete() }
    }

    fun previewFile(skin: SkinChanceRepository.Skin, image: String): File? {
        val key = "${container.workspace.loaderRootPath}|${skin.folder}|$image"
        return previews.get(key) { repo.readImage(container.workspace.loaderRootPath, skin.folder, image) }
    }

    private fun edit(message: String, block: (String) -> Unit) = operation(message) {
        io { block(container.workspace.loaderRootPath) }
        refreshEditing()
        notice = "已保存，游戏里 2 秒内生效。"
    }

    private suspend fun refreshEditing() {
        val root = container.workspace.loaderRootPath
        val folder = folderOrThrow()
        editing = io { repo.skin(root, folder) }
        state = io { repo.state(root) }
    }

    private fun folderOrThrow(): String = editing?.folder ?: error("请先选择皮肤。")
}
