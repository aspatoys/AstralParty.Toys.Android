package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.ModLocation

/**
 * 旧版独立皮肤模组到 ContentPatcherMod 的自动迁移助手（与桌面版一致）：
 *
 * 当加载器已部署 ContentPatcherMod 且检测到旧版 `CardSkinMod` / `AudioSkinMod` / `CharacterSkinMod`
 * 仍处于启用目录（`mods/`）时，将它们整体搬移至 `disabled_mods/`，保留其配置与旧皮肤资源目录，
 * 避免与 ContentPatcherMod 争抢同一个贴图/音频/视频钩子；同时确保 ContentPatcherMod 处于启用状态。
 */
object LegacyModMigration {
    const val ContentPatcherModId = "ContentPatcherMod"

    val LegacySkinModIds = listOf(
        "CardSkinMod",
        "AudioSkinMod",
        "CharacterSkinMod",
    )

    data class Result(
        val disabledLegacyMods: List<String> = emptyList(),
        val enabledContentPatcher: Boolean = false,
        val skippedConflicts: List<String> = emptyList(),
    )

    /**
     * 停用处于 `mods/` 中的旧版皮肤模组，并按需启用 `ContentPatcherMod`。
     *
     * @param enableContentPatcher 若为 true 且 ContentPatcherMod 当前在 `disabled_mods/`，会将其移回 `mods/` 并把配置 `Enabled` 设为 true。
     */
    fun transitionToContentPatcher(
        fs: LoaderFs,
        root: String,
        enableContentPatcher: Boolean = true,
        log: (String) -> Unit = {},
    ): Result {
        if (!fs.isAvailable()) return Result()

        val cp = ModLocation.find(fs, root, ContentPatcherModId)
        if (!cp.installed) return Result()

        val disabled = mutableListOf<String>()
        val conflicts = mutableListOf<String>()
        val store = ModStateStore(fs)

        for (modId in LegacySkinModIds) {
            val activeDir = "$root/mods/$modId"
            val disabledDir = "$root/disabled_mods/$modId"
            val activeFlat = "$root/mods/$modId.dll"
            val hasActive = fs.exists(activeDir) || fs.exists(activeFlat)
            if (!hasActive) continue

            val hasDisabled = fs.exists(disabledDir) || fs.exists("$root/disabled_mods/$modId.dll")
            if (hasDisabled) {
                conflicts += modId
                log("检测到 $modId 同时存在于 mods 与 disabled_mods，已跳过自动停用")
                continue
            }

            if (fs.exists(activeDir)) {
                fs.makeDirectories("$root/disabled_mods")
                fs.move(activeDir, disabledDir)
            } else if (fs.exists(activeFlat)) {
                val moved = store.place(
                    root = root,
                    modId = modId,
                    folderName = modId,
                    preferDisabledOnConflict = true,
                    migrateFlatToNested = true,
                    log = log,
                )
                if (!moved.disabled && fs.exists(moved.modDir)) {
                    fs.makeDirectories("$root/disabled_mods")
                    fs.move(moved.modDir, disabledDir)
                }
            }
            disabled += modId
            log("已停用旧版皮肤模组 $modId（移至 disabled_mods，配置与旧皮肤已保留）")
        }

        var enabledCp = false
        if (enableContentPatcher) {
            val currentCp = ModLocation.find(fs, root, ContentPatcherModId)
            val activeCp = "$root/mods/$ContentPatcherModId"
            val disabledCp = "$root/disabled_mods/$ContentPatcherModId"
            if (!currentCp.enabled && fs.exists(disabledCp) && !fs.exists(activeCp)) {
                fs.makeDirectories("$root/mods")
                fs.move(disabledCp, activeCp)
                enabledCp = true
                log("已启用 ContentPatcherMod")
            }
            val cpConfigPath = "$activeCp/config.json"
            if (fs.exists(activeCp)) {
                val raw = fs.readText(cpConfigPath)
                if (raw.isNullOrBlank() || CustomJson.parse(raw)?.get("Enabled")?.toString()?.equals("false", true) == true) {
                    val patched = CustomJson.patchConfig(raw, mapOf("Enabled" to "true"), "ContentPatcherMod")
                    fs.writeText(cpConfigPath, patched)
                    enabledCp = true
                }
            }
        }

        return Result(
            disabledLegacyMods = disabled,
            enabledContentPatcher = enabledCp,
            skippedConflicts = conflicts,
        )
    }

    /** 列出当前仍在 `mods/` 处于启用状态的旧版皮肤模组。 */
    fun activeLegacyMods(fs: LoaderFs, root: String): List<String> {
        if (!fs.isAvailable()) return emptyList()
        return LegacySkinModIds.filter { id ->
            fs.exists("$root/mods/$id/$id.dll") || fs.exists("$root/mods/$id.dll")
        }
    }
}
