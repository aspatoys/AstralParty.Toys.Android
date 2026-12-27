package com.hiynet.aspatoys.data.characters

import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.custom.SafePaths
import com.hiynet.aspatoys.data.custom.integer
import com.hiynet.aspatoys.data.custom.list
import com.hiynet.aspatoys.data.custom.text
import com.hiynet.aspatoys.data.loader.LoaderFs
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 「自定义 → 角色」：CharacterSkinMod 的方案与皮肤包，直接读写游戏目录（与 Win 版同一套布局）。
 *
 * ```
 * <加载器>/character-skin-schemes/<方案>/character-scheme.json   规则：角色 + 目标皮肤 → 官方皮肤 / 自定义包
 * <加载器>/character-skins/<皮肤包>/character-skin.json          图片、动画、文案清单
 * <加载器>/mods/CharacterSkinMod/config.json                     Enabled / ActiveSchemeId
 * ```
 * 模组只在初始化时读取一次方案，所有改动都要完全重启游戏才生效。
 */
class CharacterSkins(private val fs: LoaderFs, private val tempDir: File) {

    data class SchemeProfile(val id: String, val scheme: CharacterScheme?, val error: String?)
    data class PackageProfile(val id: String, val manifest: CharacterManifest?, val error: String?)
    data class Settings(val mod: ModLocation, val enabled: Boolean, val activeSchemeId: String, val activePackages: List<String>, val status: RuntimeStatus?)
    data class RuntimeStatus(val version: String, val state: String, val error: String, val activeSchemeId: String, val rules: Int, val warnings: List<String>)

    fun schemesRoot(root: String) = "$root/character-skin-schemes"
    fun packagesRoot(root: String) = "$root/character-skins"
    fun schemeDir(root: String, id: String): String { SafePaths.requireId(id, "方案标识"); return "${schemesRoot(root)}/$id" }
    fun packageDir(root: String, id: String): String { SafePaths.requireId(id, "皮肤包标识"); return "${packagesRoot(root)}/$id" }

    // ------------------------------------------------------------------ 读取

    fun settings(root: String): Settings {
        val mod = ModLocation.find(fs, root, ModId)
        val (enabled, active, packages) = CharacterSkinFormat.parseSettings(fs.readText(mod.configPath))
        val status = CustomJson.parse(fs.readText("${mod.dir}/status.json"))?.let {
            RuntimeStatus(it.text("version"), it.text("state"), it.text("error"), it.text("activeSchemeId"), it.integer("rules").toInt(),
                it.list("warningMessages").mapNotNull { w -> (w as? kotlinx.serialization.json.JsonPrimitive)?.content })
        }
        return Settings(mod, enabled, active, packages, status)
    }

    fun schemes(root: String): List<SchemeProfile> =
        fs.scanSubdirectories(schemesRoot(root), SchemeManifest).filter { SafePaths.validId(it.name) }.map { scan ->
            if (scan.content == null) SchemeProfile(scan.name, null, "缺少 character-scheme.json")
            else runCatching { CharacterSkinFormat.parseScheme(scan.content) }.fold(
                { s -> SchemeProfile(scan.name, s, if (s.id != scan.name) "方案目录与标识不一致" else runCatching { CharacterSkinFormat.validate(s) }.exceptionOrNull()?.message) },
                { e -> SchemeProfile(scan.name, null, e.message ?: "方案清单无法解析") },
            )
        }.sortedBy { it.scheme?.name?.lowercase() ?: it.id }

    fun packages(root: String): List<PackageProfile> =
        fs.scanSubdirectories(packagesRoot(root), PackageManifest).filter { SafePaths.validId(it.name) }.map { scan ->
            if (scan.content == null) PackageProfile(scan.name, null, "缺少 character-skin.json")
            else runCatching { CharacterSkinFormat.parseManifest(scan.content) }.fold(
                { m -> PackageProfile(scan.name, m, if (m.id != scan.name) "包目录与标识不一致" else runCatching { CharacterSkinFormat.validate(m) }.exceptionOrNull()?.message) },
                { e -> PackageProfile(scan.name, null, e.message ?: "皮肤清单无法解析") },
            )
        }

    fun loadScheme(root: String, id: String): CharacterScheme {
        val scheme = CharacterSkinFormat.parseScheme(fs.readText("${schemeDir(root, id)}/$SchemeManifest") ?: error("方案不存在：$id"))
        check(scheme.id == id) { "方案目录与标识不一致" }
        return scheme
    }

    fun loadPackage(root: String, id: String): CharacterManifest {
        val manifest = CharacterSkinFormat.parseManifest(fs.readText("${packageDir(root, id)}/$PackageManifest") ?: error("找不到皮肤包：$id"))
        check(manifest.id == id) { "包目录与标识不一致" }
        return manifest
    }

    fun readPackageFile(root: String, packageId: String, relative: String): ByteArray? =
        fs.readBytes("${packageDir(root, packageId)}/${SafePaths.relative(relative)}")

    // ------------------------------------------------------------------ 方案

    fun createScheme(root: String, name: String): CharacterScheme {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 100) { "方案名称需为 1～100 个字符" }
        var id = "scheme-" + stamp()
        var n = 1
        while (fs.exists(schemeDir(root, id))) id = "scheme-${stamp()}-${n++}"
        val scheme = CharacterScheme(id, clean)
        saveScheme(root, scheme)
        return scheme
    }

    fun updateSchemeMetadata(root: String, id: String, name: String, author: String, description: String) {
        require(name.trim().isNotEmpty() && name.trim().length <= 100) { "方案名称需为 1～100 个字符" }
        require(author.trim().length <= 100) { "作者最长 100 个字符" }
        require(description.trim().length <= 2000) { "方案简介最长 2000 个字符" }
        saveScheme(root, loadScheme(root, id).copy(name = name.trim(), author = author.trim(), description = description.trim()))
    }

    fun saveScheme(root: String, scheme: CharacterScheme) {
        val packages = scheme.rules.mapNotNull { it.customPackageId.takeIf(String::isNotEmpty) }.distinct().associateWith { loadPackage(root, it) }
        CharacterSkinFormat.validateShared(scheme, packages)
        val dir = schemeDir(root, scheme.id)
        fs.makeDirectories(dir)
        fs.writeText("$dir/$SchemeManifest", CharacterSkinFormat.serialize(scheme))
    }

    /** 删除方案（移到 `.deleted`，与 Win 版一致）；用到的皮肤包保留。正在启用就先停用。 */
    fun deleteScheme(root: String, id: String) {
        val dir = schemeDir(root, id)
        check(fs.exists(dir)) { "方案不存在：$id" }
        if (settings(root).activeSchemeId == id) setActive(root, "")
        val trash = "${schemesRoot(root)}/.deleted"
        fs.makeDirectories(trash)
        fs.move(dir, "$trash/$id-${UUID.randomUUID().toString().replace("-", "")}")
    }

    /** 启用方案（[id] 为空 = 不启用任何方案）。运行时由调用方先装好。 */
    fun setActive(root: String, id: String) {
        if (id.isNotEmpty()) loadScheme(root, id).also { saveScheme(root, it) }
        val mod = ModLocation.find(fs, root, ModId)
        val (enabled, _, _) = CharacterSkinFormat.parseSettings(fs.readText(mod.configPath))
        fs.makeDirectories(mod.dir)
        fs.writeText(mod.configPath, CharacterSkinFormat.serializeSettings(fs.readText(mod.configPath), if (id.isNotEmpty()) true else enabled, id, emptyList()))
    }

    fun upsertRule(root: String, schemeId: String, rule: CharacterBinding) {
        val scheme = loadScheme(root, schemeId)
        val index = scheme.rules.indexOfFirst { it.id.equals(rule.id, true) }
        val rules = if (index < 0) scheme.rules + rule else scheme.rules.toMutableList().also { it[index] = rule }
        saveScheme(root, scheme.copy(rules = rules))
    }

    fun removeRule(root: String, schemeId: String, ruleId: String) {
        val scheme = loadScheme(root, schemeId)
        saveScheme(root, scheme.copy(rules = scheme.rules.filterNot { it.id.equals(ruleId, true) }))
    }

    // ------------------------------------------------------------------ 皮肤包

    fun createPackage(root: String, heroId: Int, skinItemId: Int, name: String): CharacterManifest {
        require(heroId > 0) { "请选择人物" }
        var id = "pkg-$heroId-${stamp()}"
        var n = 1
        while (fs.exists(packageDir(root, id))) id = "pkg-$heroId-${stamp()}-${n++}"
        val manifest = CharacterManifest(id = id, name = name.trim().ifBlank { id }, heroId = heroId, skinItemId = skinItemId)
        savePackage(root, manifest)
        return manifest
    }

    fun savePackage(root: String, manifest: CharacterManifest) {
        CharacterSkinFormat.validate(manifest)
        val dir = packageDir(root, manifest.id)
        fs.makeDirectories(dir)
        fs.writeText("$dir/$PackageManifest", CharacterSkinFormat.serialize(manifest))
    }

    /** 把一张已裁好的图片放进皮肤包并指给 [slot]；原来那张不再被引用就删掉。 */
    fun setImage(root: String, packageId: String, slot: String, image: File, extension: String = "png") {
        require(slot in CharacterSkinFormat.ImageSlots || slot.startsWith("asset:")) { "图片槽位无效" }
        val manifest = loadPackage(root, packageId)
        val safeSlot = slot.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val relative = "images/$safeSlot-${UUID.randomUUID().toString().replace("-", "").take(12)}.$extension"
        val dir = packageDir(root, packageId)
        fs.makeDirectories("$dir/images")
        fs.copyIn(image, "$dir/$relative")
        val updated = manifest.copy(images = manifest.images + (slot to relative))
        try { savePackage(root, updated) } catch (e: Throwable) { runCatching { fs.delete("$dir/$relative") }; throw e }
        cleanup(dir, manifest, updated)
    }

    fun clearImage(root: String, packageId: String, slot: String) {
        val manifest = loadPackage(root, packageId)
        val updated = manifest.copy(images = manifest.images - slot)
        savePackage(root, updated)
        cleanup(packageDir(root, packageId), manifest, updated)
    }

    fun setText(root: String, packageId: String, slot: String, value: String?) {
        require(slot in CharacterSkinFormat.TextSlots) { "文案槽位无效" }
        val manifest = loadPackage(root, packageId)
        savePackage(root, manifest.copy(texts = if (value.isNullOrEmpty()) manifest.texts - slot else manifest.texts + (slot to value)))
    }

    /** 用一组按顺序排好的帧替换某个动作（帧写进新目录，旧帧不再被引用就删掉）。 */
    fun setFrames(root: String, packageId: String, action: String, frames: List<File>, fps: Float, loop: Boolean, progress: (String) -> Unit = {}) {
        require(action.isNotBlank() && action.length <= 64 && action.none { it == '/' || it == '\\' }) { "动作名称无效" }
        require(frames.isNotEmpty() && frames.size <= 2000) { "帧数需为 1～2000" }
        require(fps in 1f..120f) { "帧率需为 1～120" }
        val manifest = loadPackage(root, packageId)
        val dir = packageDir(root, packageId)
        val folder = "animations/" + action.replace(Regex("[^A-Za-z0-9_-]"), "_") + "-" + UUID.randomUUID().toString().replace("-", "").take(8)
        fs.makeDirectories("$dir/$folder")
        val names = frames.mapIndexed { i, file ->
            progress("正在写入帧 ${i + 1} / ${frames.size}")
            val name = "$folder/%04d.png".format(i)
            fs.copyIn(file, "$dir/$name")
            name
        }
        val updated = manifest.copy(animations = manifest.animations + (action to CharacterAnimation(names, emptyList(), fps, loop)))
        try { savePackage(root, updated) } catch (e: Throwable) { runCatching { fs.delete("$dir/$folder") }; throw e }
        cleanup(dir, manifest, updated)
    }

    fun clearAction(root: String, packageId: String, action: String) {
        val manifest = loadPackage(root, packageId)
        val updated = manifest.copy(animations = manifest.animations - action)
        savePackage(root, updated)
        cleanup(packageDir(root, packageId), manifest, updated)
    }

    fun setLayout(root: String, packageId: String, useOriginal: Boolean, layout: CharacterLayout) {
        savePackage(root, loadPackage(root, packageId).copy(useOriginalSpriteLayout = useOriginal, layout = layout))
    }

    fun updatePackageMetadata(root: String, packageId: String, name: String, author: String, description: String) {
        savePackage(root, loadPackage(root, packageId).copy(name = name.trim().ifBlank { packageId }, author = author.trim(), description = description.trim()))
    }

    /** 删除皮肤包；还被方案引用时拒绝（与 Win 版一致）。 */
    fun deletePackage(root: String, packageId: String) {
        val dir = packageDir(root, packageId)
        schemes(root).firstOrNull { p -> p.scheme?.rules?.any { it.customPackageId.equals(packageId, true) } == true }?.let {
            error("皮肤包被方案「${it.scheme?.name ?: it.id}」引用，请先移除那条规则")
        }
        val trash = "${packagesRoot(root)}/.deleted"
        fs.makeDirectories(trash)
        fs.move(dir, "$trash/$packageId-${UUID.randomUUID().toString().replace("-", "")}")
    }

    // ------------------------------------------------------------------ 导入导出（与 Win 版 ZIP 互通）

    /** 方案 ZIP：根目录 `character-scheme.json` + `packages/<包>/…`，只含方案引用的包。 */
    fun exportScheme(root: String, id: String, output: File, progress: (String) -> Unit = {}) {
        val scheme = loadScheme(root, id)
        val referenced = scheme.rules.mapNotNull { it.customPackageId.takeIf(String::isNotEmpty) }.distinct()
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(SchemeManifest)); zip.write(CharacterSkinFormat.serialize(scheme).toByteArray()); zip.closeEntry()
            for (pkg in referenced) writePackageEntries(root, pkg, "packages/$pkg/", zip, progress)
        }
    }

    /** 单个皮肤包 ZIP（根目录 `character-skin.json`），与 Win 版「导出皮肤包 ZIP」一致。 */
    fun exportPackage(root: String, packageId: String, output: File, progress: (String) -> Unit = {}) {
        ZipOutputStream(output.outputStream().buffered()).use { zip -> writePackageEntries(root, packageId, "", zip, progress) }
    }

    fun importScheme(root: String, zip: File, progress: (String) -> Unit = {}): String {
        val stage = File(tempDir, "char-import-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            ZipFile(zip).use { archive ->
                val seen = HashSet<String>()
                for (entry in archive.entries()) {
                    if (entry.isDirectory) continue
                    val relative = SafePaths.relative(entry.name)
                    require(seen.add(relative.lowercase())) { "ZIP 存在重复路径" }
                    val target = File(stage, relative).apply { parentFile?.mkdirs() }
                    archive.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
            val schemeFile = File(stage, SchemeManifest)
            require(schemeFile.isFile) { "这不是角色方案 ZIP（缺少 character-scheme.json）。单个皮肤包请在方案里用「导入皮肤包 ZIP」。" }
            val scheme = CharacterSkinFormat.parseScheme(schemeFile.readText())
            CharacterSkinFormat.validate(scheme)
            check(!fs.exists(schemeDir(root, scheme.id))) { "同名方案已存在：${scheme.name.ifBlank { scheme.id }}" }
            val referenced = scheme.rules.mapNotNull { it.customPackageId.takeIf(String::isNotEmpty) }.distinct()
            stage.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(stage).invariantSeparatorsPath
                require(relative == SchemeManifest || referenced.any { relative.startsWith("packages/$it/") }) { "ZIP 包含未引用的文件：$relative" }
            }
            val manifests = referenced.associateWith { pkg ->
                val source = File(stage, "packages/$pkg")
                val manifest = CharacterSkinFormat.parseManifest(File(source, PackageManifest).takeIf { it.isFile }?.readText() ?: error("方案缺少皮肤包：$pkg"))
                require(manifest.id == pkg) { "包目录与标识不一致：$pkg" }
                CharacterSkinFormat.validate(manifest)
                manifest.referencedFiles().forEach { require(File(source, it).isFile) { "皮肤包 $pkg 缺少文件：$it" } }
                check(!fs.exists(packageDir(root, pkg))) { "同名自定义包已存在：$pkg" }
                manifest
            }
            CharacterSkinFormat.validateShared(scheme, manifests)
            val pushed = mutableListOf<String>()
            try {
                for ((pkg, manifest) in manifests) {
                    pushed += pushPackage(root, File(stage, "packages/$pkg"), manifest, progress)
                }
                val dir = schemeDir(root, scheme.id)
                fs.makeDirectories(dir)
                pushed += dir
                fs.writeText("$dir/$SchemeManifest", CharacterSkinFormat.serialize(scheme))
            } catch (e: Throwable) {
                pushed.forEach { runCatching { fs.delete(it) } }
                throw e
            }
            return scheme.id
        } finally {
            stage.deleteRecursively()
        }
    }

    /**
     * 把一个皮肤包 ZIP（只含一份 `character-skin.json`）导进来，并在 [schemeId] 里加一条规则：
     * 同一人物、同一目标皮肤已有规则时改为指向新包。返回皮肤包标识。
     */
    fun importPackage(root: String, schemeId: String, zip: File, progress: (String) -> Unit = {}): String {
        loadScheme(root, schemeId)
        val stage = File(tempDir, "pkg-import-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val manifest: CharacterManifest
            ZipFile(zip).use { archive ->
                val manifests = archive.entries().toList().filter { !it.isDirectory && it.name.substringAfterLast('/') == PackageManifest }
                require(manifests.size == 1) { "ZIP 必须包含且仅包含一份 character-skin.json" }
                val prefix = manifests[0].name.removeSuffix(PackageManifest)
                val seen = HashSet<String>()
                for (entry in archive.entries()) {
                    if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                    val relative = SafePaths.relative(entry.name.removePrefix(prefix))
                    require(seen.add(relative.lowercase())) { "ZIP 存在重复路径" }
                    val target = File(stage, relative).apply { parentFile?.mkdirs() }
                    archive.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
                manifest = CharacterSkinFormat.parseManifest(File(stage, PackageManifest).readText())
            }
            CharacterSkinFormat.validate(manifest)
            manifest.referencedFiles().forEach { require(File(stage, it).isFile) { "皮肤包缺少文件：$it" } }
            check(!fs.exists(packageDir(root, manifest.id))) { "同名皮肤包已存在：${manifest.id}，请先删除原来的包。" }
            val dir = pushPackage(root, stage, manifest, progress)
            try {
                val scheme = loadScheme(root, schemeId)
                val existing = scheme.rules.firstOrNull { it.heroId == manifest.heroId && it.targetSkinItemId == manifest.skinItemId }
                val rule = existing?.copy(customPackageId = manifest.id)
                    ?: CharacterBinding("rule-" + UUID.randomUUID().toString().replace("-", ""), manifest.heroId, manifest.skinItemId, 0, manifest.id)
                upsertRule(root, schemeId, rule)
            } catch (e: Throwable) {
                runCatching { fs.delete(dir) }
                throw e
            }
            return manifest.id
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun pushPackage(root: String, source: File, manifest: CharacterManifest, progress: (String) -> Unit): String {
        val target = packageDir(root, manifest.id)
        val staging = "${packagesRoot(root)}/.import-${UUID.randomUUID()}"
        val label = manifest.name.ifBlank { manifest.id }
        try {
            val filePairs = source.walkTopDown()
                .filter { it.isFile && it.name != PackageManifest }
                .sortedBy { it.relativeTo(source).invariantSeparatorsPath }
                .map { file -> SafePaths.relative(file.relativeTo(source).invariantSeparatorsPath) to file }
                .toList()
            if (filePairs.isNotEmpty()) {
                fs.copyFiles(staging, filePairs) { done, total ->
                    progress("正在写入 $label：$done / $total")
                }
            } else {
                fs.makeDirectories(staging)
            }
            // 统一成 PascalCase，模组的 JSON 读取器对字段大小写更稳。
            fs.writeText("$staging/$PackageManifest", CharacterSkinFormat.serialize(manifest))
            fs.makeDirectories(packagesRoot(root))
            fs.move(staging, target)
            return target
        } finally {
            if (fs.exists(staging)) runCatching { fs.delete(staging) }
        }
    }

    private fun writePackageEntries(root: String, packageId: String, prefix: String, zip: ZipOutputStream, progress: (String) -> Unit) {
        val manifest = loadPackage(root, packageId)
        val dir = packageDir(root, packageId)
        zip.putNextEntry(ZipEntry(prefix + PackageManifest)); zip.write(CharacterSkinFormat.serialize(manifest).toByteArray()); zip.closeEntry()
        val files = manifest.referencedFiles().map { SafePaths.relative(it) }.distinct().toList()
        if (files.isEmpty()) return
        val label = manifest.name.ifBlank { packageId }
        var done = 0
        var lastReported = 0
        fs.readFiles(dir, files) { relative, _, stream ->
            zip.putNextEntry(ZipEntry(prefix + relative))
            stream.copyTo(zip, 32 * 1024)
            zip.closeEntry()
            done++
            if (done == 1 || done == files.size || done - lastReported >= 16) {
                lastReported = done
                progress("正在打包 $label：$done / ${files.size}")
            }
        }
    }

    /** 删除改动后不再被清单引用的文件（只删 Toys 自己管理的 images/ 与 animations/ 下的）。 */
    private fun cleanup(dir: String, before: CharacterManifest, after: CharacterManifest) {
        val keep = after.referencedFiles().map { it.lowercase() }.toSet()
        val dropped = before.referencedFiles().filter { it.lowercase() !in keep && (it.startsWith("images/") || it.startsWith("animations/")) }
        for (file in dropped) runCatching { fs.delete("$dir/$file") }
        // 动画目录整组替换后，空的旧帧目录一起删掉。
        for (folder in dropped.filter { it.startsWith("animations/") }.map { it.substringBeforeLast('/') }.distinct()) {
            if (keep.none { it.startsWith(folder.lowercase() + "/") }) runCatching { fs.delete("$dir/$folder") }
        }
    }

    private fun stamp(): String = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).format(Date())

    companion object {
        const val ModId = "CharacterSkinMod"
        const val AssetDir = "cesium/optional/CharacterSkinMod"
        const val SchemeManifest = "character-scheme.json"
        const val PackageManifest = "character-skin.json"
    }
}
