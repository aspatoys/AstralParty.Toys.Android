package com.hiynet.aspatoys.data.custom

import com.hiynet.aspatoys.data.loader.LoaderFs

/** 某个模组在加载器目录里的位置：启用在 `mods/`，停用在 `disabled_mods/`（4.0.0 起的嵌套布局）。 */
data class ModLocation(val modId: String, val installed: Boolean, val enabled: Boolean, val dir: String, val version: String) {
    val configPath: String get() = "$dir/config.json"

    companion object {
        fun find(fs: LoaderFs, root: String, modId: String): ModLocation {
            val active = "$root/mods/$modId"
            val disabled = "$root/disabled_mods/$modId"
            for ((dir, enabled) in listOf(active to true, disabled to false)) {
                if (fs.exists("$dir/$modId.dll")) {
                    val version = CustomJson.parse(fs.readText("$dir/$modId.json"))?.text("version").orEmpty()
                    return ModLocation(modId, true, enabled, dir, version)
                }
            }
            return ModLocation(modId, false, false, active, "")
        }

        /** 加载器 SDK 是否在 [root]（新布局 `sdk/`，旧布局平铺）。 */
        fun loaderInstalled(fs: LoaderFs, root: String): Boolean =
            fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")
    }
}
