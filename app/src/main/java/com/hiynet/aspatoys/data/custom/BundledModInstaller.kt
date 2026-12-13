package com.hiynet.aspatoys.data.custom

import com.hiynet.aspatoys.data.loader.LoaderFs
import java.io.File

/**
 * 把 APK 里打包的某个模组目录写进加载器（`mods/<ModId>/`），给「自定义」页按需安装运行时用。
 *
 * 与卡面运行时同样的规则：停用目录里已有一份就先移回 `mods/`（玩家显式要用它），
 * 两边同时存在时拒绝操作；已有的 `config.json` 不覆盖，其余同名文件换成包内版本。
 */
class BundledModInstaller(
    private val fs: LoaderFs,
    private val listAssets: (String) -> List<String>,
    private val readAsset: (String) -> ByteArray,
    private val tempDir: File,
) {
    fun available(assetDir: String, modId: String): Boolean = "$modId.dll" in listAssets(assetDir)

    /** 包内 sidecar 的版本号；没有打包时为空。 */
    fun bundledVersion(assetDir: String, modId: String): String =
        runCatching { CustomJson.parse(readAsset("$assetDir/$modId.json").toString(Charsets.UTF_8))?.text("version").orEmpty() }.getOrDefault("")

    fun install(root: String, assetDir: String, modId: String, progress: (String) -> Unit = {}): String {
        require(available(assetDir, modId)) { "安装包缺少 $modId，请更新应用。" }
        check(ModLocation.loaderInstalled(fs, root)) { "请先在「模组」页安装 CesiumLoader。" }
        val active = "$root/mods/$modId"
        val disabled = "$root/disabled_mods/$modId"
        require(!fs.exists(active) || !fs.exists(disabled)) { "启用和停用目录中同时存在 $modId，请先在模组页整理。" }
        if (!fs.exists(active) && fs.exists(disabled)) fs.move(disabled, active)
        fun copy(source: String, target: String) {
            fs.makeDirectories(target)
            for (name in listAssets(source)) {
                val path = "$source/$name"
                if (listAssets(path).isNotEmpty()) { copy(path, "$target/$name"); continue }
                if (name.equals("config.json", true) && fs.exists("$target/$name")) continue
                val bytes = readAsset(path)
                require(bytes.isNotEmpty()) { "$modId 的文件为空：$name" }
                progress("正在写入 $modId/$name")
                val temp = File.createTempFile("bundled-mod-", ".tmp", tempDir.apply { mkdirs() })
                try { temp.writeBytes(bytes); fs.copyIn(temp, "$target/$name") } finally { temp.delete() }
            }
        }
        copy(assetDir, active)
        return active
    }
}
