package com.hiynet.aspatoys.data.updates

import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.loader.PayloadBatch
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

/** Imports only the managed SDK/mod payload from the same official ZIP used on Windows. */
class ManagedLoaderUpdate(private val fs: LoaderFs) {
    companion object {
        /** `installed.json` 里记录的来源：在线更新。 */
        val GITHUB_SOURCE = "https://github.com/${GitHubUpdates.LOADER_REPO}"

        val protectedMods = setOf("CesiumOverlayMod", "SpeedHackMod", "FreeCameraMod", "FontMod")
        private val idPattern = Regex("[A-Za-z0-9_.-]{1,128}")

        /**
         * 安卓引导的落盘位置。发行 ZIP 里那份是**桌面**引导（`bootstrap/CesiumLoader.Bootstrap.dll`），
         * 安卓用的是 APK 自带的这一份，所以它永远由 App 提供、跟着 SDK 一起更新 —— 否则会留下
         * 「新 SDK + 旧引导」，旧引导启动时会把模组配置搬回 `configs/`。
         */
        const val BOOTSTRAP_RELATIVE = "bootstrap/CesiumLoader.Mobile.Bootstrap.dll"

        /** v1.5.0 之前使用的旧安卓引导文件名；用于清理或提醒老缓存包重新注入。 */
        const val LEGACY_BOOTSTRAP_RELATIVE = "bootstrap/CesiumLoader.Android.Bootstrap.dll"

        /** 安卓引导是单个小程序集，超过这个大小说明拿错了文件。 */
        private const val BOOTSTRAP_MAX_BYTES = 4L * 1024 * 1024
        fun safePath(path: String): String {
            val value = path.replace('\\', '/')
            require(value.isNotBlank() && !value.startsWith('/') && value.none { it == ':' || it.code < 32 } && value.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "加载器 ZIP 含不安全路径。" }
            return value
        }
    }
    data class Package(
        val version: String,
        val files: Map<String, File>,
        val mods: List<String>,
        val hashes: Map<File, String> = emptyMap(),
    )

    /** 在本地解压时同时校验摘要，后续用同一份清单复核远端暂存和发布结果。 */
    fun prepare(
        zipFile: File,
        expectedVersion: String? = null,
        staging: File,
        progress: (String) -> Unit = {},
    ): Package {
        staging.mkdirs()
        ZipFile(zipFile).use { zip ->
            val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
            require(entries.size <= 10_000) { "加载器 ZIP 文件数过多。" }
            val names = hashSetOf<String>()
            var total = 0L
            for (entry in entries) {
                safePath(entry.name)
                require(names.add(entry.name.lowercase())) { "加载器 ZIP 有重名路径。" }
                require(entry.size in 0..(128L * 1024 * 1024)) { "加载器 ZIP 文件大小无效。" }
                total += entry.size; require(total <= 1024L * 1024 * 1024) { "加载器 ZIP 展开体积过大。" }
            }
            val manifestEntry = zip.getEntry("cesium-loader.json") ?: error("加载器 ZIP 缺少发行清单。")
            require(manifestEntry.size <= 2 * 1024 * 1024) { "发行清单过大。" }
            val manifest = parseJsonObjectOrNull(zip.getInputStream(manifestEntry).use { it.readBytes().toString(Charsets.UTF_8) }) ?: error("发行清单无效。")
            val version = manifest.string("version").trim()
            require(version.isNotEmpty() && version.length <= 64) { "发行清单缺少版本号。" }
            if (expectedVersion != null) require(version == expectedVersion) { "加载器 ZIP 与检查到的版本不一致。" }
            val hashes = manifest["files"] as? JsonObject ?: error("发行清单缺少文件校验。")
            val files = linkedMapOf<String, File>()
            val mods = linkedSetOf<String>()
            val verified = mutableMapOf<File, String>()
            val buffer = ByteArray(64 * 1024)
            val digest = MessageDigest.getInstance("SHA-256")
            var examined = 0
            for (entry in entries) {
                examined++
                if (examined == 1 || examined % 8 == 0) progress("正在校验并解压发布包 $examined / ${entries.size}")
                if (!entry.name.startsWith("AstralParty_ModLoader/")) continue
                val relative = entry.name.removePrefix("AstralParty_ModLoader/")
                if (relative.endsWith(".pdb", true)) continue
                val pieces = relative.split('/')
                val isSdk = relative == "sdk/CesiumLoader.SDK.dll"
                val isLicense = relative in setOf("CesiumLoader-LICENSE.txt", "CesiumLoader-NOTICE.txt")
                val isMod = pieces.size >= 3 && pieces[0] == "mods" && idPattern.matches(pieces[1]) && protectedMods.none { it.equals(pieces[1], true) }
                if (!isSdk && !isLicense && !isMod) continue
                if (isMod && pieces.last().lowercase() in setOf("config.json", "mod.cfg")) continue
                val expected = (hashes[entry.name] as? JsonPrimitive)?.content?.lowercase() ?: error("清单未覆盖文件：${entry.name}")
                require(expected.matches(Regex("[0-9a-f]{64}"))) { "文件校验值无效。" }
                val target = File(staging, relative)
                target.parentFile!!.mkdirs()
                zip.getInputStream(entry).use { input -> target.outputStream().use { output ->
                    var written = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        written += n
                        require(written <= entry.size)
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                    }
                    require(written == entry.size) { "ZIP 文件不完整。" }
                } }
                require(digest.digest().joinToString("") { "%02x".format(it) } == expected) { "加载器文件校验失败：$relative" }
                verified[target] = expected
                files[relative] = target
                if (isMod) mods += pieces[1]
            }
            require(files.containsKey("sdk/CesiumLoader.SDK.dll") && mods.isNotEmpty()) { "加载器包缺少托管 SDK 或模组。" }
            for (id in mods) require(files.containsKey("mods/$id/$id.dll")) { "模组 $id 缺少主体 DLL。" }
            progress("发布包校验完成，正在准备安卓引导…")
            return Package(version, files, mods.toList(), verified)
        }
    }

    /** Mods left untouched because the same DLL exists in both mods/ and disabled_mods/. */
    data class InstallResult(val skippedLocalMods: List<String>)

    internal data class Plan(val files: LinkedHashMap<String, File>, val skipped: List<String>, val legacy: List<String>)

    /** One placement decision per mod, shared by every file in that mod. */
    internal fun plan(root: String, pkg: Package, probe: LoaderFs): Plan {
        fun present(side: String, id: String) =
            probe.exists("$root/$side/$id.dll") || probe.exists("$root/$side/$id/$id.dll")
        val disabled = pkg.mods.filterTo(mutableSetOf()) { present("disabled_mods", it) }
        val skipped = disabled.filter { present("mods", it) }
        val planned = linkedMapOf<String, File>()
        for ((relative, file) in pkg.files) {
            val id = relative.takeIf { it.startsWith("mods/") }?.split('/')?.get(1)
            if (id in skipped) continue
            val target = if (id in disabled) "disabled_mods/" + relative.removePrefix("mods/") else relative
            planned[target] = file
        }
        val legacy = pkg.mods.filterNot { it in skipped }.flatMap { id ->
            listOf("mods/$id.dll", "mods/$id.json", "disabled_mods/$id.dll", "disabled_mods/$id.json")
        }
        return Plan(planned, skipped, legacy)
    }

    /**
     * 装这套载荷。[bootstrap] 是 App 自带的安卓引导：给了就与 SDK 在同一个事务里发布，
     * 失败时连同 SDK 与模组一起回滚。不给则不动设备上的引导（只有测试与老调用方会这样）。
     */
    fun install(
        root: String,
        pkg: Package,
        source: String = GITHUB_SOURCE,
        bootstrap: File? = null,
        progress: (String) -> Unit = {},
    ): InstallResult {
        progress("正在检查加载器和模组状态…")
        check(fs.isAvailable()) { "请先连接 Shizuku / Root。" }
        val target = if (fs is ShizukuLoaderFs) PayloadBatch.normalizeRoot(root) else root
        val batch = if (fs is ShizukuLoaderFs && PayloadBatch.supports(target)) PayloadBatch.existing(fs, target, progress) else null
        return com.hiynet.aspatoys.data.loader.ModStatePreserver(fs).preserve(target, progress) {
            installPackage(target, pkg, source, bootstrap, progress, batch)
        }
    }

    private fun installPackage(
        root: String,
        pkg: Package,
        source: String,
        bootstrap: File?,
        progress: (String) -> Unit,
        batch: PayloadBatch?,
    ): InstallResult {
        require(pkg.files.keys.all { relative ->
            require(safePath(relative) == relative) { "部署路径必须使用标准分隔符。" }
            val parts = relative.split('/')
            relative == "sdk/CesiumLoader.SDK.dll" || relative in setOf("CesiumLoader-LICENSE.txt", "CesiumLoader-NOTICE.txt") ||
                (parts.size >= 3 && parts[0] == "mods" && idPattern.matches(parts[1]) && protectedMods.none { it.equals(parts[1], true) } &&
                    parts.last().lowercase() !in setOf("config.json", "mod.cfg"))
        }) { "加载器包包含不允许部署的文件。" }
        require(pkg.mods.all { id ->
            idPattern.matches(id) && id != "." && id != ".." && protectedMods.none { it.equals(id, true) }
        }) { "加载器包包含无效的模组 ID。" }
        if (batch == null) check(fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")) {
            "请先安装 Android 加载器。"
        }
        val (planned, skipped, legacy) = plan(root, pkg, batch ?: fs)
        val local = File.createTempFile("loader-index-", ".json")
        try {
            val oldIndex = if (fs.exists("$root/installed.json")) fs.readText("$root/installed.json")?.let(::parseJsonObjectOrNull) ?: error("安装记录无法解析，已保留原文件。") else JsonObject(emptyMap())
            val index = oldIndex.toMutableMap()
            index["sdkVersion"] = JsonPrimitive(pkg.version)
            index["loaderVersion"] = JsonPrimitive(pkg.version)
            index["source"] = JsonPrimitive(source)
            index["updatedAt"] = JsonPrimitive(java.time.Instant.now().toString())
            local.writeText(JsonObject(index).toString())
            // 安卓引导与 SDK 同源同事务：只换 SDK 会留下「新 SDK + 旧引导」，旧引导每次启动
            // 都会把 mods/<Id>/config.json 改名 .bak 并复制回 configs/，玩家配置等于被清空。
            if (bootstrap != null) {
                require(bootstrap.length() in 1..BOOTSTRAP_MAX_BYTES) { "安卓引导文件大小异常。" }
                planned[BOOTSTRAP_RELATIVE] = bootstrap
            }
            planned["installed.json"] = local // Publish version only after all SDK/mod files have committed.
            progress("正在暂存并校验加载器（${planned.size} 个文件）…")
            if (batch != null) {
                val targets = planned.mapKeys { (relative, _) -> "$root/$relative" }
                val hashes = targets.mapValues { (_, file) -> pkg.hashes[file] ?: GitHubUpdates.hash(file) }
                batch.update(targets, hashes, legacy.map { "$root/$it" })
            } else {
                publishIndividually(root, planned, legacy, progress)
            }
        } finally {
            local.delete()
        }
        progress("正在检查模组迁移和配置…")
        if (pkg.mods.any { it.equals(com.hiynet.aspatoys.data.loader.LegacyModMigration.ContentPatcherModId, ignoreCase = true) }) {
            runCatching {
                com.hiynet.aspatoys.data.loader.LegacyModMigration.transitionToContentPatcher(
                    fs = fs,
                    root = root,
                    enableContentPatcher = false,
                    log = progress,
                )
            }
        }
        return InstallResult(skipped)
    }

    /** Non-shell filesystems retain the original operation-by-operation undo log. */
    private fun publishIndividually(
        root: String, planned: Map<String, File>, legacy: List<String>, progress: (String) -> Unit,
    ) {
        val transaction = "$root/.toys-loader-update-${UUID.randomUUID()}"
        data class Step(val target: String, val backup: String, var backedUp: Boolean = false, var published: Boolean = false)
        val steps = mutableListOf<Step>()
        var rollbackOk = true
        try {
            planned.forEach { (relative, file) ->
                val stage = "$transaction/stage/$relative"
                fs.makeDirectories(stage.substringBeforeLast('/')); fs.copyIn(file, stage)
                check(fs.fileSize(stage) == file.length()) { "更新文件写入不完整。" }
            }
            for (relative in legacy) {
                val target = "$root/$relative"
                if (fs.exists(target)) {
                    val step = Step(target, "$transaction/backup/$relative"); steps += step
                    fs.makeDirectories(step.backup.substringBeforeLast('/')); fs.move(target, step.backup); step.backedUp = true
                }
            }
            planned.keys.forEachIndexed { i, relative ->
                progress("正在更新加载器 ${i + 1} / ${planned.size}")
                val target = "$root/$relative"
                val step = Step(target, "$transaction/backup/$relative"); steps += step
                fs.makeDirectories(target.substringBeforeLast('/'))
                val exists = fs.exists(target); check(fs.lastError == null) { fs.lastError.orEmpty() }
                if (exists) { fs.makeDirectories(step.backup.substringBeforeLast('/')); fs.move(target, step.backup); step.backedUp = true }
                fs.move("$transaction/stage/$relative", target); step.published = true
            }
        } catch (error: Throwable) {
            for (step in steps.asReversed()) {
                runCatching { if (step.published) fs.delete(step.target); if (step.backedUp) fs.move(step.backup, step.target) }
                    .onFailure { rollbackOk = false; error.addSuppressed(it) }
            }
            if (!rollbackOk) throw IllegalStateException("更新失败且部分回滚失败，请保留备份：$transaction", error)
            throw error
        } finally {
            if (rollbackOk) runCatching { fs.delete(transaction) }
        }
    }
}
