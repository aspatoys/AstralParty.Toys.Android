package com.hiynet.aspatoys.data.resources

import android.content.Context
import com.hiynet.aspatoys.installer.OfflineAssemblyPatcher
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.cesiumloader.core.AndroidPaths
import com.hiynet.cesiumloader.core.AtomicFiles
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipFile

/** Resolve imported desktop files against the current game's original catalog. Publish the
 * converted set only after the final bundle succeeds. Imported files stay available for updates. */
internal class WindowsResourcePacks(private val context: Context, private val pkg: String) {
    fun prepare(pack: ResourcePack, originalIds: Set<String?>, catalog: ByteArray, revision: String,
                progress: (String) -> Unit): List<File> {
        val windows = pack.bundles.filter { it.nameWithoutExtension !in originalIds }
        if (windows.isEmpty()) return pack.bundles
        val root = File(context.cacheDir, "resource-conversions/$pkg/$revision")
        val ready = File(root, pack.id)
        if (!ready.isDirectory) {
            val staging = File(root, ".${pack.id}")
            staging.deleteRecursively()
            check(staging.mkdirs()) { "无法创建转换工作目录" }
            try {
                val editor = OfflineAssemblyPatcher(context, pkg)
                for ((index, file) in windows.withIndex()) {
                    progress("转换 Windows 资源包 ${index + 1}/${windows.size}：${file.name}")
                    require(file.length() in 1..128L * 1024 * 1024) { "Windows 输入包超过 128 MiB" }
                    val tmp = File(staging, "output.tmp")
                    val target = editor.convertResource(OfflineAssemblyPatcher.ResourceInput(file, catalog, tmp, ::original))
                    require(bundleStem.matches(target) && target in originalIds) { "转换目标不在当前安卓目录中" }
                    val dest = File(staging, "$target.bundle")
                    require(!dest.exists()) { "多个 Windows 包指向同一安卓包：$target" }
                    AtomicFiles.move(tmp, dest)
                }
                AtomicFiles.move(staging, ready)
            } finally { staging.deleteRecursively() }
        }
        val converted = ready.listFiles().orEmpty().filter { it.extension == "bundle" }
        check(converted.size == windows.size) { "转换缓存不完整" }
        val result = (pack.bundles - windows.toSet()) + converted
        require(result.distinctBy { it.name }.size == result.size) { "包内替换目标重复" }
        return result
    }

    private fun original(hash: String, logical: String, apk: Boolean): InputStream {
        require(bundleStem.matches(hash) && Regex("[A-Za-z0-9_-]{1,128}").matches(logical))
        if (!apk) {
            val path = File(AndroidPaths.bundleCacheDir(pkg), "$logical/$hash/__data").invariantSeparatorsPath
            return ShizukuShell.execBytes("cat " + ShizukuShell.quote(path)).inputStream()
        }
        val apks = ShizukuShell.exec("pm path " + ShizukuShell.quote(pkg)).lineSequence().filter { it.startsWith("package:") }
        for (line in apks) {
            val zip = ZipFile(line.removePrefix("package:").trim())
            val entry = zip.getEntry("assets/aa/Android/$hash.bundle")
            if (entry != null) return object : FilterInputStream(zip.getInputStream(entry)) {
                override fun close() { try { super.close() } finally { zip.close() } }
            }
            zip.close()
        }
        error("游戏 APK 中缺少 $hash.bundle")
    }
}
