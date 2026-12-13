package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.characters.CharacterBinding
import com.hiynet.aspatoys.data.characters.CharacterCatalog
import com.hiynet.aspatoys.data.characters.CharacterLayout
import com.hiynet.aspatoys.data.characters.CharacterManifest
import com.hiynet.aspatoys.data.characters.CharacterSkins
import com.hiynet.aspatoys.data.custom.BundledModInstaller
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import kotlinx.coroutines.CoroutineScope
import java.io.File
import java.util.UUID

/** 「自定义 → 角色」：CharacterSkinMod 的方案、规则与皮肤包编辑。 */
class CharacterController(private val container: AppContainer, scope: CoroutineScope, context: Context) : CustomizeTasks(scope) {
    private val app = context.applicationContext
    private val fs = ShizukuLoaderFs()
    private val work = File(app.cacheDir, "customize/characters")
    private val repo = CharacterSkins(fs, work)
    private val installer = BundledModInstaller(fs, { app.assets.list(it).orEmpty().toList() }, { p -> app.assets.open(p).use { it.readBytes() } }, work)
    val previews = RemoteImageCache(File(app.cacheDir, "customize/character-previews"))
    val catalog: CharacterCatalog by lazy {
        runCatching { CharacterCatalog.parse(app.assets.open("characters/catalog.json").bufferedReader().use { it.readText() }) }.getOrDefault(CharacterCatalog.Empty)
    }

    /** 新增规则时选的资源来源。 */
    enum class Source(val label: String) { OFFICIAL("官方皮肤"), CUSTOM("自定义皮肤"), BOTH("自定义 + 官方基础") }

    var settings by mutableStateOf<CharacterSkins.Settings?>(null); private set
    var schemes by mutableStateOf<List<CharacterSkins.SchemeProfile>>(emptyList()); private set
    var packages by mutableStateOf<Map<String, CharacterSkins.PackageProfile>>(emptyMap()); private set
    var problem by mutableStateOf<String?>(null); private set
    var openScheme by mutableStateOf<String?>(null); private set
    var openPackage by mutableStateOf<String?>(null); private set
    val bundledVersion: String by lazy { installer.bundledVersion(CharacterSkins.AssetDir, CharacterSkins.ModId) }
    private var lastRoot = ""

    val runtimeBundled: Boolean get() = bundledVersion.isNotBlank()
    val updateRequired: Boolean get() {
        val mod = settings?.mod ?: return false
        return runtimeBundled && (!mod.installed || compare(mod.version, bundledVersion) < 0)
    }

    fun scheme(id: String?) = schemes.firstOrNull { it.id == id }?.scheme
    fun manifest(id: String?) = id?.takeIf { it.isNotEmpty() }?.let { packages[it]?.manifest }

    fun enter() { if (lastRoot != container.workspace.loaderRootPath || settings == null) refresh() }
    fun refresh() = operation("正在读取角色皮肤") { reload() }

    private suspend fun reload() {
        val root = container.workspace.loaderRootPath
        lastRoot = root
        if (!io { fs.isAvailable() }) { problem = "连接 Shizuku 或 Root 后可读取和修改角色皮肤。"; settings = null; schemes = emptyList(); packages = emptyMap(); return }
        if (!io { ModLocation.loaderInstalled(fs, root) }) { problem = "当前目录未安装加载器，请先到「模组」页安装 CesiumLoader。"; settings = null; schemes = emptyList(); packages = emptyMap(); return }
        problem = null
        settings = io { repo.settings(root) }
        schemes = io { repo.schemes(root) }
        packages = io { repo.packages(root).associateBy { it.id } }
        if (openScheme != null && schemes.none { it.id == openScheme }) openScheme = null
        if (openPackage != null && packages[openPackage]?.manifest == null) openPackage = null
    }

    fun showScheme(id: String?) { openScheme = id; openPackage = null }
    fun showPackage(id: String?) { openPackage = id }

    fun installRuntime() = operation("正在安装角色皮肤模组", title = "安装角色皮肤模组 CharacterSkinMod") {
        io { installer.install(container.workspace.loaderRootPath, CharacterSkins.AssetDir, CharacterSkins.ModId) { step(it) } }
        container.loader.invalidate()
        reload()
        notice = "角色皮肤模组 $bundledVersion 已安装。完全退出并重启游戏后生效。"
    }

    fun activate(id: String) = operation("正在启用方案", title = "启用角色方案「${schemeName(id)}」") {
        val root = container.workspace.loaderRootPath
        io {
            val mod = ModLocation.find(fs, root, CharacterSkins.ModId)
            if (updateRequired || !mod.installed) installer.install(root, CharacterSkins.AssetDir, CharacterSkins.ModId) { step(it) }
            else if (!mod.enabled) LoaderMods.setEnabled(container, CharacterSkins.ModId, true)
            step("正在写入模组配置")
            repo.setActive(root, id)
        }
        container.loader.invalidate()
        reload()
        notice = "已启用「${schemeName(id)}」。完全退出并重启游戏后生效。"
    }

    fun deactivate() = operation("正在停用角色方案") {
        io { repo.setActive(container.workspace.loaderRootPath, "") }
        reload()
        notice = "已停用角色皮肤方案，重启游戏后恢复官方形象。"
    }

    fun createScheme(name: String) = operation("正在创建方案") {
        val scheme = io { repo.createScheme(container.workspace.loaderRootPath, name) }
        reload()
        openScheme = scheme.id
        notice = "方案已创建，点「添加人物皮肤」开始搭配。"
    }

    fun updateSchemeMeta(id: String, name: String, author: String, description: String) = operation("正在保存方案信息") {
        io { repo.updateSchemeMetadata(container.workspace.loaderRootPath, id, name, author, description) }
        reload(); notice = "方案信息已保存。"
    }

    fun deleteScheme(id: String) = operation("正在删除方案", title = "删除角色方案「${schemeName(id)}」") {
        io { repo.deleteScheme(container.workspace.loaderRootPath, id) }
        if (openScheme == id) openScheme = null
        reload(); notice = "方案已删除（移到 .deleted），用到的皮肤包保留。"
    }

    fun importScheme(uri: Uri) = operation("正在读取 ZIP", title = "导入角色方案") {
        val zip = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.zip")
        try {
            val id = io { CustomizeImages.copyToFile(app, uri, zip); repo.importScheme(container.workspace.loaderRootPath, zip) { step(it) } }
            reload(); openScheme = id
            notice = "已导入方案「${schemeName(id)}」。点「启用」后完全重启游戏生效。"
        } finally { zip.delete() }
    }

    fun exportScheme(id: String, uri: Uri) = export("导出角色方案「${schemeName(id)}」", uri) { repo.exportScheme(container.workspace.loaderRootPath, id, it) { s -> step(s) } }

    fun importPackage(schemeId: String, uri: Uri) = operation("正在读取 ZIP", title = "导入人物皮肤包") {
        val zip = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.zip")
        try {
            val id = io { CustomizeImages.copyToFile(app, uri, zip); repo.importPackage(container.workspace.loaderRootPath, schemeId, zip) { step(it) } }
            reload()
            notice = "已导入皮肤包「${manifest(id)?.name ?: id}」并加入方案。" + if (settings?.activeSchemeId == schemeId) " 完全重启游戏后生效。" else ""
        } finally { zip.delete() }
    }

    fun exportPackage(id: String, uri: Uri) = export("导出皮肤包「${manifest(id)?.name ?: id}」", uri) { repo.exportPackage(container.workspace.loaderRootPath, id, it) { s -> step(s) } }

    /**
     * 新增或修改一条规则。[source] 需要自定义包时，[packageId] 为空就新建一个空皮肤包（之后在包编辑里放图）。
     * 返回后若新建了包，直接打开包编辑。
     */
    fun saveRule(schemeId: String, ruleId: String?, heroId: Int, target: Int, source: Source, official: Int, packageId: String?) = operation("正在保存人物皮肤") {
        val root = container.workspace.loaderRootPath
        var created: String? = null
        io {
            val pkg = when (source) {
                Source.OFFICIAL -> ""
                else -> packageId?.takeIf { it.isNotEmpty() } ?: repo.createPackage(root, heroId, target,
                    "${catalog.heroName(heroId)} · ${catalog.skinLabel(target)}").id.also { created = it }
            }
            val rule = CharacterBinding(ruleId ?: ("rule-" + UUID.randomUUID().toString().replace("-", "")), heroId, target,
                if (source == Source.CUSTOM) 0 else official, pkg)
            try { repo.upsertRule(root, schemeId, rule) } catch (e: Throwable) { created?.let { runCatching { repo.deletePackage(root, it) } }; throw e }
        }
        reload()
        created?.let { openPackage = it }
        notice = if (created != null) "已创建皮肤包，现在可以替换图片、动画与文案。" else "已保存，完全退出并重启游戏后生效。"
    }

    fun removeRule(schemeId: String, ruleId: String) = operation("正在移除") {
        io { repo.removeRule(container.workspace.loaderRootPath, schemeId, ruleId) }
        reload(); notice = "已从方案移除，皮肤包保留。"
    }

    fun deletePackage(id: String) = operation("正在删除皮肤包") {
        io { repo.deletePackage(container.workspace.loaderRootPath, id) }
        if (openPackage == id) openPackage = null
        reload(); notice = "皮肤包已删除（移到 .deleted）。"
    }

    // ---------------------------------------------------------------- 皮肤包编辑

    /** 替换图片：已知原版尺寸就铺满居中裁切到原版尺寸，否则等比缩到最长边 2048。 */
    fun setImage(packageId: String, slot: String, uri: Uri) = operation("正在处理图片", title = "替换${com.hiynet.aspatoys.data.characters.CharacterSkinFormat.slotLabel(slot)}") {
        val manifest = manifest(packageId) ?: error("找不到皮肤包。")
        val size = catalog.slotSize(manifest.heroId, manifest.skinItemId, slot)?.takeIf { it.verified }
        val png = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.png")
        try {
            io {
                if (size != null) { step("按原版尺寸 ${size.width}×${size.height} 裁切"); CustomizeImages.coverCrop(app, uri, png, size.width, size.height) }
                else CustomizeImages.toPng(app, uri, png, 2048)
                step("正在写入游戏目录")
                repo.setImage(container.workspace.loaderRootPath, packageId, slot, png)
            }
            reload(); notice = "图片已保存，完全退出并重启游戏后生效。"
        } finally { png.delete() }
    }

    fun clearImage(packageId: String, slot: String) = simple("正在恢复原版图片") { repo.clearImage(it, packageId, slot) }
    fun setText(packageId: String, slot: String, value: String?) = simple("正在保存文案") { repo.setText(it, packageId, slot, value) }
    fun clearAction(packageId: String, action: String) = simple("正在清除动画") { repo.clearAction(it, packageId, action) }
    fun setLayout(packageId: String, useOriginal: Boolean, layout: CharacterLayout) = simple("正在保存布局") { repo.setLayout(it, packageId, useOriginal, layout) }
    fun updatePackageMeta(packageId: String, name: String, author: String, description: String) = simple("正在保存皮肤包信息") { repo.updatePackageMetadata(it, packageId, name, author, description) }

    /** 导入动画帧：按文件名自然排序，统一转 PNG（最长边 2048）。 */
    fun setFrames(packageId: String, action: String, uris: List<Uri>, fps: Float, loop: Boolean) = operation("正在处理动画帧", title = "导入动画：${com.hiynet.aspatoys.data.characters.CharacterSkinFormat.actionLabel(action)}") {
        val dir = File(work, "frames-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val sorted = uris.map { it to CustomizeImages.displayName(app, it, it.lastPathSegment ?: "") }.sortedWith { a, b -> naturalCompare(a.second, b.second) }
            val files = io {
                sorted.mapIndexed { i, (uri, _) ->
                    step("正在转换帧 ${i + 1} / ${sorted.size}")
                    File(dir, "%04d.png".format(i)).also { CustomizeImages.toPng(app, uri, it, 2048) }
                }
            }
            io { repo.setFrames(container.workspace.loaderRootPath, packageId, action, files, fps, loop) { step(it) } }
            reload(); notice = "已导入 ${files.size} 帧，完全退出并重启游戏后生效。"
        } finally { dir.deleteRecursively() }
    }

    fun packageImage(packageId: String, relative: String): File? {
        val key = "${container.workspace.loaderRootPath}|$packageId|$relative"
        return previews.get(key) { repo.readPackageFile(container.workspace.loaderRootPath, packageId, relative) }
    }

    fun thumbnail(manifest: CharacterManifest): String? =
        listOf("ProfilePhoto", "RolePhoto", "Character", "CharacterReady", "LandIcon").firstNotNullOfOrNull { manifest.images[it] }
            ?: manifest.images.values.firstOrNull() ?: manifest.animations["Idle"]?.frames?.firstOrNull() ?: manifest.animations.values.firstOrNull()?.frames?.firstOrNull()

    fun schemeName(id: String) = scheme(id)?.name?.ifBlank { null } ?: id

    private fun simple(message: String, block: (String) -> Unit) = operation(message) {
        io { block(container.workspace.loaderRootPath) }
        reload(); notice = "已保存，完全退出并重启游戏后生效。"
    }

    private fun export(title: String, uri: Uri, write: (File) -> Unit) = operation("正在打包", title = title) {
        val zip = File(work.apply { mkdirs() }, "${UUID.randomUUID()}.zip")
        try {
            io {
                write(zip)
                app.contentResolver.openOutputStream(uri, "wt")?.use { out -> zip.inputStream().use { it.copyTo(out) } } ?: error("无法写入导出文件。")
            }
            notice = "已导出 ZIP，可在 Win 版或其他手机导入。"
        } finally { zip.delete() }
    }

    companion object {
        fun compare(left: String, right: String): Int {
            val a = left.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val b = right.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) { val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }; if (d != 0) return d }
            return 0
        }

        /** 自然排序：frame2 排在 frame10 前面。 */
        fun naturalCompare(a: String, b: String): Int {
            val re = Regex("(\\d+)|(\\D+)")
            val x = re.findAll(a.lowercase()).map { it.value }.toList()
            val y = re.findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(x.size, y.size)) {
                val p = x[i]; val q = y[i]
                val c = if (p[0].isDigit() && q[0].isDigit()) p.toBigInteger().compareTo(q.toBigInteger()) else p.compareTo(q)
                if (c != 0) return c
            }
            return x.size - y.size
        }
    }
}
