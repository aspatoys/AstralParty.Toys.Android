package com.hiynet.aspatoys.data.loader

import android.content.Context
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.mods.ModSidecar
import com.hiynet.aspatoys.data.settings.ThemeMode
import com.hiynet.aspatoys.data.updates.GitHubUpdates

/** A normal in-game mod: no Android overlay service or additional permission. */
class BuiltinOverlay(
    private val fs: LoaderFs,
    private val listAssets: (String) -> List<String>,
    private val readAsset: (String) -> ByteArray,
) {
    constructor(context: Context, fs: LoaderFs = ShizukuLoaderFs()) : this(
        fs, { context.assets.list(it).orEmpty().toList() },
        { context.assets.open(it).use { input -> input.readBytes() } },
    )

    enum class State { ENABLED, DISABLED, MISSING }

    data class Outcome(
        val overlayDisabled: Boolean,
        val cleanedLegacyApi: Boolean,
    )

    /** Inspect whether [ID] is currently enabled, disabled, or absent on disk. */
    fun state(root: String): State {
        if (!fs.isAvailable()) return State.MISSING
        val enabled = fs.exists("$root/mods/$ID/$ID.dll") || fs.exists("$root/mods/$ID.dll")
        if (enabled) return State.ENABLED
        val disabled = fs.exists("$root/disabled_mods/$ID/$ID.dll") || fs.exists("$root/disabled_mods/$ID.dll")
        return if (disabled) State.DISABLED else State.MISSING
    }

    /** 随应用附带的悬浮窗版本。 */
    fun bundledVersion(): String =
        ModSidecar.parse(readAsset("cesium/mods/$ID/$ID.json").toString(Charsets.UTF_8))?.version.orEmpty()

    /** Explicitly enable [ID] when the user chooses to restore a disabled overlay. */
    fun enableOverlay(root: String, log: (String) -> Unit = {}) {
        check(fs.isAvailable()) { "请先在「概览」页连接 Shizuku 或 Root" }
        ModStateStore(fs).setEnabled(root, ID, ID, enabled = true, log = log)
    }

    /**
     * [tokens] supplies optional `name=#AARRGGBB` lines for the overlay's Material 3 roles, so the
     * in-game UI can follow the phone's dynamic colour instead of a hand-tuned baseline. Defaults to
     * empty, which keeps the file at the two lines older overlays understand.
     *
     * [beforeWrite] runs once every precondition has passed and nothing has been written yet.
     */
    fun install(
        root: String,
        mode: ThemeMode,
        systemDark: Boolean,
        log: (String) -> Unit = {},
        beforeWrite: () -> Unit = {},
        tokens: () -> String = { "" },
    ): Outcome {
        check(fs.isAvailable()) { "请先在「概览」页连接 Shizuku 或 Root" }
        check(fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")) {
            "当前目录没有加载器 SDK，请先安装加载器或在设置中选择正确目录"
        }
        for (id in listOf(ID, SPEED_ID, CAMERA_ID)) {
            require(listAssets("cesium/mods/$id").contains("$id.dll")) { "内置模组缺失：$id" }
        }
        beforeWrite()
        // 位置由共享的 ModStateStore 决定：停用的继续保持停用，双副本/空目录/旧平铺布局一并整理。
        val store = ModStateStore(fs)
        fun copyDirectory(asset: String, remote: String) {
            if (fs !is PayloadBatch) fs.makeDirectories(remote)
            for (name in listAssets(asset)) {
                val source = "$asset/$name"
                val target = "$remote/$name"
                if (listAssets(source).isNotEmpty()) copyDirectory(source, target)
                else {
                    if (name.lowercase() in setOf("config.json", "mod.cfg") && fs.exists(target)) continue
                    writeAsset(source, target)
                }
            }
        }
        writeAsset("cesium/CesiumLoader.Mobile.API.dll", "$root/CesiumLoader.Mobile.API.dll")
        var cleanedLegacyApi = false
        val legacyApi = "$root/$LEGACY_API_DLL"
        if (fs.exists(legacyApi)) {
            runCatching { fs.delete(legacyApi) }
                .onSuccess {
                    cleanedLegacyApi = true
                    log("已清理旧版接口残留 $LEGACY_API_DLL")
                }
                .onFailure { log("清理旧版接口 $LEGACY_API_DLL 失败（已忽略）：${it.message}") }
        }
        var overlayDisabled = false
        for (id in listOf(ID, SPEED_ID, CAMERA_ID)) {
            val placement = store.place(
                root = root,
                modId = id,
                folderName = id,
                // 悬浮窗是安卓端核心入口：仅当明确只存在于 disabled_mods 时保持停用；
                // 历史升级在 mods/ 与 disabled_mods/ 同时留下双副本时优先保留启用侧，避免更新后静默消失。
                preferDisabledOnConflict = (id != ID),
                migrateFlatToNested = true,
                log = log,
            )
            if (id == ID) overlayDisabled = placement.disabled
            val targetDll = "$root/${placement.rootName}/$id/$id.dll"
            // Preserve the previous speed implementation once; player configs remain untouched.
            if ((id == SPEED_ID || id == CAMERA_ID) && fs.exists(targetDll) && !fs.exists("$targetDll.pre-panel")) {
                val previous = fs.readBytes(targetDll) ?: error("无法备份旧变速模组")
                writeBytes(previous, "$targetDll.pre-panel")
            }
            copyDirectory("cesium/mods/$id", placement.modDir)
            // 旧平铺 DLL/sidecar 已由 ModStateStore 退役（改名或备份），这里不再自己搬。
            log("$id 已${if (placement.disabled) "更新（保持停用）" else "安装"}")
        }
        writeAppearance(root, mode, systemDark, tokens)
        log("启动默认 1 倍，仅悬浮窗控制变速；完全重启游戏后生效")
        return Outcome(overlayDisabled = overlayDisabled, cleanedLegacyApi = cleanedLegacyApi)
    }

    /**
     * 部分 1.3.0 和修复版的清单版本相同。只修复包含已知缺失类型的屏幕按键版，
     * 按原路径原子替换 DLL，不调用整套安装流程，也不改变启停状态。
     */
    @Synchronized
    fun repairScreenKeyRuntime(root: String): Boolean {
        if (!fs.isAvailable()) return false
        val paths = listOf("mods", "disabled_mods").flatMap { dir ->
            listOf("$root/$dir/$ID/$ID.dll", "$root/$dir/$ID.dll")
        }
        var repaired = false
        for (path in paths) {
            if (!fs.exists(path)) continue
            val installed = fs.readBytes(path)
            check(installed != null && installed.isNotEmpty()) { "无法读取已安装的悬浮窗" }
            if (!needsScreenKeyRepair(installed)) continue
            val replacement = readAsset("cesium/mods/$ID/$ID.dll")
            val binary = replacement.toString(Charsets.ISO_8859_1)
            check(isScreenKeyOverlay(binary) && !hasMissingTypes(binary)) { "内置悬浮窗不兼容" }
            // 读取期间可能发生手动更新、切换启停或卸载，不能在原位置重新创建旧副本。
            check(installed.contentEquals(fs.readBytes(path))) { "悬浮窗文件已变化" }
            writeBytes(replacement, path)
            repaired = true
        }
        return repaired
    }

    private fun needsScreenKeyRepair(bytes: ByteArray): Boolean {
        val binary = bytes.toString(Charsets.ISO_8859_1)
        return isScreenKeyOverlay(binary) && hasMissingTypes(binary) &&
            // CLI 用户字符串前有长度、末尾有标志位，避免把 1.3.0 的前缀当成完整版本。
            "\u000b" + String("1.3.0".toByteArray(Charsets.UTF_16LE), Charsets.ISO_8859_1) + "\u0000" in binary
    }

    private fun isScreenKeyOverlay(binary: String) =
        binary.startsWith("MZ") && "CesiumOverlayMod\u0000" in binary && "ScreenKeyOptions\u0000" in binary

    private fun hasMissingTypes(binary: String) =
        "InvalidDataException\u0000" in binary || "StringInfo\u0000" in binary

    fun syncAppearance(root: String, mode: ThemeMode, systemDark: Boolean, tokens: () -> String = { "" }) {
        if (!fs.isAvailable()) return
        if (listOf("mods/$ID/$ID.dll", "disabled_mods/$ID/$ID.dll", "mods/$ID.dll", "disabled_mods/$ID.dll")
                .none { fs.exists("$root/$it") }) return
        writeAppearance(root, mode, systemDark, tokens)
    }

    private fun writeAppearance(root: String, mode: ThemeMode, systemDark: Boolean, tokens: () -> String) {
        val path = "$root/data/toys-appearance.txt"
        val text = buildString {
            append(mode.preferenceValue).append('\n')
            append(if (mode.resolveDark(systemDark)) "dark" else "light").append('\n')
            append(tokens())
        }
        if (fs.readText(path) == text) return
        if (fs !is PayloadBatch) fs.makeDirectories("$root/data")
        fs.writeText(path, text)
    }

    private fun writeAsset(asset: String, path: String) {
        val bytes = readAsset(asset)
        require(bytes.isNotEmpty()) { "内置文件为空：$asset" }
        writeBytes(bytes, path)
    }

    private fun writeBytes(bytes: ByteArray, path: String) {
        if (fs is PayloadBatch) return fs.enqueue(path, bytes)
        // LoaderFs.copyIn writes bytes through stdin followed by an atomic rename.
        val local = java.io.File.createTempFile("builtin-overlay-", ".tmp")
        try {
            local.writeBytes(bytes)
            fs.copyIn(local, path)
        } finally {
            local.delete()
        }
    }

    companion object {
        const val ID = "CesiumOverlayMod"
        const val SPEED_ID = "SpeedHackMod"
        const val CAMERA_ID = "FreeCameraMod"
        const val LEGACY_API_DLL = "CesiumAndroidApi.dll"

        /**
         * 已装的悬浮窗比随应用附带的 [bundled] 旧时返回它，否则（没装、一样新、更新）返回 null。
         * 读不到版本号的是没有清单的早期版本，也算旧。
         */
        fun outdated(installed: List<ModEntry>, bundled: String): ModEntry? =
            installed.firstOrNull { it.name == ID }?.takeIf { bundled.isNotBlank() && GitHubUpdates.newer(bundled, it.version) }
    }
}
