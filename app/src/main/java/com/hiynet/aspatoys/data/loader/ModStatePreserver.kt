package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.data.mods.ModLayout

/**
 * 更新加载器 / 重新安装内置版本时，继承每个模组的启用状态与玩家配置。
 *
 * 安装和更新流程各自都尽量不碰配置、停用的模组也尽量放回 `disabled_mods/`，但这些规则分散在
 * 内置投放、悬浮窗投放、发布包更新、旧平铺布局迁移几处。这里在整个操作前后做一次快照对比，
 * 作为兜底：操作前在哪一侧（`mods/` 或 `disabled_mods/`）、配置文件是什么内容，操作后就还原成什么样。
 *
 * - 只管操作前就存在的嵌套布局模组（`<侧>/<目录>/<Id>.dll`）；新增的内置模组保持安装器给的默认状态。
 * - 同一目录在两侧都有副本时不做判断（交给 [ModStateStore] 与模组页处理）。
 * - 操作后模组被移除的不恢复；配置文件只写回内容确实不同或丢失的。
 */
class ModStatePreserver(private val fs: LoaderFs) {

    data class Entry(val folder: String, val modId: String, val enabled: Boolean, val configs: Map<String, String>)

    class Snapshot internal constructor(val entries: List<Entry>)

    fun capture(root: String): Snapshot {
        val sides = mapOf(
            true to scan(root, ModLayout.MODS_FOLDER),
            false to scan(root, ModLayout.DISABLED_MODS_FOLDER),
        )
        val both = sides.getValue(true).keys.map { it.lowercase() }.toSet() intersect sides.getValue(false).keys.map { it.lowercase() }.toSet()
        val entries = sides.flatMap { (enabled, mods) ->
            mods.values.filter { it.folder.lowercase() !in both }.map { it.copy(enabled = enabled) }
        }
        return Snapshot(entries)
    }

    /** 返回被还原的条目数（启用状态 + 配置文件）。 */
    fun restore(root: String, snapshot: Snapshot, log: (String) -> Unit = {}): Int {
        if (snapshot.entries.isEmpty()) return 0
        val store = ModStateStore(fs)
        var fixed = 0
        val enabledNow = scan(root, ModLayout.MODS_FOLDER)
        val disabledNow = scan(root, ModLayout.DISABLED_MODS_FOLDER)
        for (entry in snapshot.entries) {
            val inMods = enabledNow.keys.any { it.equals(entry.folder, true) }
            val inDisabled = disabledNow.keys.any { it.equals(entry.folder, true) }
            if (!inMods && !inDisabled) continue
            val currentEnabled = inMods && !inDisabled
            val changedSide = (inMods && inDisabled) || currentEnabled != entry.enabled
            if (changedSide) {
                store.setEnabled(root, entry.modId, entry.folder, entry.enabled, log)
                log("${entry.modId}：保持${if (entry.enabled) "启用" else "停用"}")
                fixed++
            }
            val dir = "$root/${if (entry.enabled) ModLayout.MODS_FOLDER else ModLayout.DISABLED_MODS_FOLDER}/${entry.folder}"
            val scanned = if (changedSide) null else (if (entry.enabled) enabledNow else disabledNow)[entry.folder]
            for ((name, text) in entry.configs) {
                val current = scanned?.configs?.get(name) ?: fs.readText("$dir/$name")
                if (current != text) {
                    fs.writeText("$dir/$name", text)
                    log("${entry.modId}：已保留原有 $name")
                    fixed++
                }
            }
        }
        return fixed
    }

    private fun scan(root: String, side: String): Map<String, Entry> =
        fs.scanSubdirectories("$root/$side", ModLayout.MOD_CONFIG_FILE_NAME).mapNotNull { scan ->
            val dll = scan.files.firstOrNull { it.equals("${scan.name}.dll", true) }
                ?: scan.files.firstOrNull { it.endsWith(".dll", true) } ?: return@mapNotNull null
            val configs = buildMap {
                scan.content?.let { put(ModLayout.MOD_CONFIG_FILE_NAME, it) }
                scan.files.firstOrNull { it.equals(LegacyConfig, true) }?.let { name -> fs.readText("$root/$side/${scan.name}/$name")?.let { put(name, it) } }
            }
            scan.name to Entry(scan.name, dll.substringBeforeLast('.'), side == ModLayout.MODS_FOLDER, configs)
        }.toMap()

    /**
     * 在 [operation] 前后套上快照：操作失败时同样尝试还原（多数失败已自带回滚，这里只补漏），
     * 还原失败不吞掉，作为本次操作的错误抛出。
     */
    fun <T> preserve(root: String, log: (String) -> Unit, operation: () -> T): T {
        val snapshot = runCatching { capture(root) }.onFailure { log("读取模组状态失败，跳过状态继承：${it.message}") }.getOrNull()
        val result = try {
            operation()
        } catch (error: Throwable) {
            snapshot?.let { s -> runCatching { restore(root, s, log) }.onFailure { error.addSuppressed(it) } }
            throw error
        }
        if (snapshot != null) {
            val fixed = restore(root, snapshot, log)
            log(if (fixed > 0) "已继承原有模组配置与启用状态（修正 $fixed 项）" else "模组配置与启用状态均已保留")
        }
        return result
    }

    private companion object { const val LegacyConfig = "mod.cfg" }
}
