package com.hiynet.aspatoys.ui.customize

import android.content.Context
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal class GameFontPicker(private val app: Context) {
    private val fs = ShizukuLoaderFs()

    data class Selection(val label: String, val id: String, val titles: Boolean)

    private fun config(dir: String): JSONObject {
        val path = "$dir/config.json"
        if (!fs.exists(path)) return JSONObject()
        return JSONObject(fs.readText(path)?.takeIf { it.isNotBlank() } ?: error("读取字体配置失败"))
    }

    private fun directory(root: String): String {
        check(fs.isAvailable()) { "请连接 Shizuku 或 Root 后应用字体" }
        check(fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")) { "请先安装游戏加载器" }
        val active = "$root/mods/FontMod"
        val disabled = "$root/disabled_mods/FontMod"
        if (!fs.exists(disabled)) return active
        require(!fs.exists(active)) { "启用和停用目录均有 FontMod，请先在模组页整理" }
        return disabled
    }

    private fun installed(dir: String) = fs.exists("$dir/FontMod.dll")

    fun current(root: String): Selection {
        val dir = directory(root)
        if (!installed(dir)) return Selection("游戏默认（点选字体后自动安装字体模组）", "default", true)
        val cfg = config(dir)
        val manual = cfg.optString("fontPath").ifBlank { cfg.optString("fontFamily") }
        val id = when {
            dir.contains("/disabled_mods/") || !cfg.optBoolean("enabled", true) -> "default"
            manual.isNotBlank() -> cfg.optString("toysFontId", manual)
            cfg.optBoolean("followSystemFont", true) -> "theme"
            else -> "default"
        }
        val label = when (id) {
            "theme" -> "跟随手机主题"
            "default" -> "游戏默认"
            else -> cfg.optString("toysFontLabel", manual)
        }
        return Selection(label, id, cfg.optBoolean("applyToAllFonts", true))
    }

    suspend fun setTitles(root: String, titles: Boolean) = lock.withLock {
        val dir = directory(root)
        // Not installed yet: the choice is written together with the first applied font.
        if (!installed(dir)) return@withLock
        val cfg = config(dir).put("applyToAllFonts", titles)
        fs.makeDirectories(dir)
        fs.writeText("$dir/config.json", cfg.toString(2))
    }

    suspend fun apply(root: String, mode: String, face: PhoneFace?, titles: Boolean): String = lock.withLock {
        val dir = directory(root)
        if (mode == "default" && !installed(dir)) return@withLock "未安装字体模组，游戏使用默认字体"
        val cfg = config(dir)
        val assets = "cesium/mods/FontMod"
        val bundled = app.assets.open("$assets/FontMod.dll").use { it.readBytes() }
        val previous = if (fs.exists("$dir/FontMod.dll"))
            fs.readBytes("$dir/FontMod.dll") ?: error("无法读取已安装的 FontMod")
        else null
        val replace = !bundled.contentEquals(previous)
        val restart = dir.contains("/disabled_mods/") || replace
        fs.makeDirectories(dir)
        if (replace && mode != "default") {
            if (previous != null) {
                val digest = PhoneFonts.hex(MessageDigest.getInstance("SHA-256").digest(previous))
                val backup = "$root/data/fontmod/backups/$digest"
                if (!fs.exists("$backup/FontMod.dll")) {
                    fs.makeDirectories(backup)
                    fs.readText("$dir/FontMod.json")?.let { fs.writeText("$backup/FontMod.json", it) }
                    temporary { file -> file.writeBytes(previous); fs.copyIn(file, "$backup/FontMod.dll") }
                }
            }
            fun deploy(folder: String, target: String) {
                fs.makeDirectories(target)
                for (name in app.assets.list(folder).orEmpty()) {
                    if (name == "config.json" || name == "FontMod.dll") continue
                    val source = "$folder/$name"
                    if (!app.assets.list(source).isNullOrEmpty()) deploy(source, "$target/$name")
                    else temporary { file ->
                        app.assets.open(source).use { input -> file.outputStream().use { input.copyTo(it) } }
                        fs.copyIn(file, "$target/$name")
                    }
                }
            }
            deploy(assets, dir)
            temporary { file -> file.writeBytes(bundled); fs.copyIn(file, "$dir/FontMod.dll") }
        }
        val relative = if (face == null) "" else temporary { file ->
            val buffer = face.font.buffer.duplicate().apply { clear() }
            val digest = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { out ->
                val chunk = ByteArray(65536)
                while (buffer.hasRemaining()) {
                    val n = minOf(chunk.size, buffer.remaining())
                    buffer.get(chunk, 0, n)
                    digest.update(chunk, 0, n)
                    out.write(chunk, 0, n)
                }
            }
            val path = "fonts/" + PhoneFonts.hex(digest.digest()) + "." + PhoneFonts.extension(face.font.buffer)
            // Files are named by content hash, so an existing copy is already identical.
            if (!fs.exists("$dir/$path")) {
                fs.makeDirectories("$dir/fonts")
                fs.copyIn(file, "$dir/$path")
            }
            path
        }
        // FontMod resolves a relative fontPath against its own folder, which survives the
        // disabled_mods -> mods move below and any difference in how the game sees the root.
        cfg.put("enabled", mode != "default").put("followSystemFont", mode == "theme")
            .put("fontFamily", "").put("fontPath", relative).put("fontFaceIndex", face?.font?.ttcIndex ?: 0)
            .put("titleFontPath", "").put("applyToAllFonts", titles).put("systemFallback", true)
            .put("toysFontId", face?.id ?: mode).put("toysFontLabel", face?.name ?: "")
        fs.writeText("$dir/config.json", cfg.toString(2))
        if (dir.contains("/disabled_mods/") && mode != "default") {
            fs.makeDirectories("$root/mods")
            fs.move(dir, "$root/mods/FontMod")
        }
        if (restart && mode != "default") "字体模组已安装，请完全重启游戏" else "已保存，游戏运行时会读取字体配置"
    }

    private fun <T> temporary(block: (File) -> T): T {
        val file = File.createTempFile("font-", ".tmp", app.cacheDir)
        try { return block(file) } finally { file.delete() }
    }
    companion object { private val lock = Mutex() }
}
