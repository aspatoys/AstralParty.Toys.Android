package com.hiynet.aspatoys.data.market

import android.content.Context
import android.net.Uri
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.data.background.HomeBackgroundRepository
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManager
import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.mods.ModConfigText
import com.hiynet.aspatoys.data.resources.GameResourceMods
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.zip.ZipFile

/**
 * 资源市场本地安装器（与桌面版 `WorkshopResourceInstaller` 对齐）：
 *
 * - `content_pack` / `card_skin` / `character_skin` / `audio_skin` → 自动安装或转换为 Content Patcher 内容包，
 *   并停用旧版冲突皮肤模组；
 * - `home_background` → 解压背景图/视频写入 HomeBackground；
 * - `rml_bundle` → 导入至游戏资源 MOD（支持 Win→Android 转换）；
 * - 维护 `<loaderRoot>/data/workshop-resources.json` 已装映射表，支持版本对比与原地更新。
 */
class ResourcePackageInstaller(
    private val context: Context,
    private val fs: LoaderFs,
    private val tempDir: File,
) {
    private val contentPacks = ContentPackManager(fs, File(tempDir, "cp"))

    data class InstallOutcome(
        val resourceId: String,
        val type: String,
        val version: String,
        val targetId: String,
        val name: String,
        val message: String,
        val requiresRestart: Boolean,
    )

    fun registryPath(root: String): String = "$root/data/workshop-resources.json"

    fun loadInstalled(root: String): Map<String, InstalledResourceRecord> {
        if (!fs.isAvailable()) return emptyMap()
        val raw = fs.readText(registryPath(root)) ?: return emptyMap()
        val obj = parseJsonObjectOrNull(raw) ?: return emptyMap()
        val out = linkedMapOf<String, InstalledResourceRecord>()
        for ((_, element) in obj) {
            val item = element as? JsonObject ?: continue
            val id = item.string("id").trim()
            if (id.isEmpty()) continue
            val rec = InstalledResourceRecord(
                id = id,
                type = item.string("type"),
                version = item.string("version"),
                targetId = item.string("targetId"),
                name = item.string("name"),
                sha256 = item.string("sha256"),
                installedAt = item.string("installedAt"),
            )
            if (isTargetPresent(root, rec)) {
                out[id.lowercase()] = rec
            }
        }
        return out
    }

    fun install(
        root: String,
        gamePackage: String,
        detail: ResourceDetail,
        version: ResourceVersion,
        zipFile: File,
        progress: (String) -> Unit = {},
    ): InstallOutcome {
        check(fs.isAvailable()) { "请先在「概览」页连接 Shizuku 或 Root。" }
        check(zipFile.isFile) { "找不到下载的资源压缩包。" }

        val type = detail.type.trim().lowercase()
        val outcome = when (type) {
            "content_pack", "card_skin", "character_skin", "audio_skin" -> {
                val summary = contentPacks.importZip(
                    root = root,
                    zip = zipFile,
                    nameHint = detail.id,
                    preferredId = if (type == "content_pack") null else ContentPackManager.makeSafePackId(detail.id),
                    displayNameOverride = detail.name.takeIf { it.isNotBlank() },
                    authorOverride = detail.author.takeIf { it.isNotBlank() },
                    versionOverride = version.version.takeIf { it.isNotBlank() },
                    descriptionOverride = detail.summary.takeIf { it.isNotBlank() },
                    overwrite = true,
                    progress = progress,
                )
                val displayName = detail.name.ifBlank { summary.name }
                val note = if (type == "content_pack") {
                    "$displayName v${version.version} 已安装到 Content Patcher（${summary.totalRules} 条规则）。"
                } else {
                    "$displayName v${version.version} 已自动转换为 Content Patcher 内容包（${summary.totalRules} 条规则），并停用旧版冲突皮肤模组。"
                }
                InstallOutcome(
                    resourceId = detail.id,
                    type = detail.type,
                    version = version.version,
                    targetId = summary.folderName,
                    name = displayName,
                    message = note,
                    requiresRestart = true,
                )
            }

            "home_background" -> installHomeBackground(root, detail, version, zipFile, progress)

            "rml_bundle" -> installRmlBundle(gamePackage, detail, version, zipFile, progress)

            else -> error("当前版本暂不支持自动安装资源类型（${detail.type}）。")
        }

        val current = loadInstalledRaw(root).toMutableMap()
        current[detail.id] = InstalledResourceRecord(
            id = detail.id,
            type = detail.type,
            version = version.version,
            targetId = outcome.targetId,
            name = outcome.name,
            sha256 = version.sha256,
            installedAt = Instant.now().toString(),
        )
        saveInstalled(root, current)
        return outcome
    }

    private fun installHomeBackground(
        root: String,
        detail: ResourceDetail,
        version: ResourceVersion,
        zipFile: File,
        progress: (String) -> Unit,
    ): InstallOutcome {
        val stage = File(tempDir.apply { mkdirs() }, "bg-${UUID.randomUUID()}")
        stage.mkdirs()
        try {
            progress("正在提取主页背景素材…")
            var picked: File? = null
            ZipFile(zipFile).use { archive ->
                for (entry in archive.entries().asSequence()) {
                    if (entry.isDirectory) continue
                    val ext = entry.name.substringAfterLast('.', "").lowercase()
                    if (ext in setOf("png", "jpg", "jpeg", "webp", "bmp", "mp4", "webm")) {
                        val out = File(stage, entry.name.substringAfterLast('/'))
                        archive.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
                        picked = out
                        break
                    }
                }
            }
            val file = picked ?: error("主页背景包里没有找到可用的图片或视频文件。")
            progress("正在写入主页背景…")
            val mod = ModLocation.find(fs, root, HomeBackgroundRepository.ModId)
            check(mod.installed) { "还没有安装自定义主页背景模组（HomeBackgroundMod），请先在模组市场安装。" }
            if (!mod.enabled && fs.exists("$root/disabled_mods/${HomeBackgroundRepository.ModId}")) {
                fs.move("$root/disabled_mods/${HomeBackgroundRepository.ModId}", "$root/mods/${HomeBackgroundRepository.ModId}")
            }
            val modDir = "$root/mods/${HomeBackgroundRepository.ModId}"
            val isVideo = file.extension.lowercase() in setOf("mp4", "webm")
            val remoteName = if (isVideo) "bg_video.${file.extension.lowercase()}" else "bg_image.${file.extension.lowercase()}"
            fs.copyIn(file, "$modDir/$remoteName")
            val cfgPath = "$modDir/config.json"
            val updates = linkedMapOf(
                "enable" to "true",
                "hideThemeVideo" to "true",
                (if (isVideo) "video" else "image") to ModConfigText.quote(remoteName),
                (if (isVideo) "image" else "video") to ModConfigText.quote(""),
            )
            fs.writeText(cfgPath, CustomJson.patchConfig(fs.readText(cfgPath), updates, "主页背景模组"))
            val displayName = detail.name.ifBlank { detail.id }
            return InstallOutcome(
                resourceId = detail.id,
                type = detail.type,
                version = version.version,
                targetId = remoteName,
                name = displayName,
                message = "$displayName v${version.version} 已应用到主页背景。",
                requiresRestart = false,
            )
        } finally {
            stage.deleteRecursively()
        }
    }

    private fun installRmlBundle(
        gamePackage: String,
        detail: ResourceDetail,
        version: ResourceVersion,
        zipFile: File,
        progress: (String) -> Unit,
    ): InstallOutcome {
        progress("正在导入资源 MOD…")
        val mods = GameResourceMods(context, gamePackage)
        val beforeIds = mods.packs().map { it.id }.toSet()
        mods.importPack(Uri.fromFile(zipFile))
        val imported = mods.packs().firstOrNull { it.id !in beforeIds }
        val displayName = detail.name.ifBlank { imported?.name ?: detail.id }
        return InstallOutcome(
            resourceId = detail.id,
            type = detail.type,
            version = version.version,
            targetId = imported?.id ?: detail.id,
            name = displayName,
            message = "$displayName v${version.version} 已导入到「自定义 → 资源 MOD」，启用后重启游戏生效。",
            requiresRestart = true,
        )
    }

    private fun isTargetPresent(root: String, rec: InstalledResourceRecord): Boolean = when (rec.type.lowercase()) {
        "content_pack", "card_skin", "character_skin", "audio_skin" ->
            rec.targetId.isNotBlank() && fs.exists("$root/${ContentPackManager.PacksFolderName}/${rec.targetId}/manifest.json")
        else -> true
    }

    private fun loadInstalledRaw(root: String): Map<String, InstalledResourceRecord> {
        val raw = fs.readText(registryPath(root)) ?: return emptyMap()
        val obj = parseJsonObjectOrNull(raw) ?: return emptyMap()
        val out = linkedMapOf<String, InstalledResourceRecord>()
        for ((key, element) in obj) {
            val item = element as? JsonObject ?: continue
            val id = item.string("id").ifBlank { key }
            out[id] = InstalledResourceRecord(
                id = id,
                type = item.string("type"),
                version = item.string("version"),
                targetId = item.string("targetId"),
                name = item.string("name"),
                sha256 = item.string("sha256"),
                installedAt = item.string("installedAt"),
            )
        }
        return out
    }

    private fun saveInstalled(root: String, map: Map<String, InstalledResourceRecord>) {
        val obj = buildJsonObject {
            for ((key, rec) in map) {
                put(key, buildJsonObject {
                    put("id", rec.id)
                    put("type", rec.type)
                    put("version", rec.version)
                    put("targetId", rec.targetId)
                    put("name", rec.name)
                    put("sha256", rec.sha256)
                    put("installedAt", rec.installedAt)
                })
            }
        }
        fs.makeDirectories("$root/data")
        fs.writeText(registryPath(root), CustomJson.write(obj))
    }
}
