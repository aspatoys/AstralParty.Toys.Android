package com.hiynet.aspatoys.ui.customize

import android.content.Context
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/**
 * Writes the font choice into the market mod [ModId]. The toolbox never installs the mod itself:
 * without it the game keeps its default font, and the font page sends the player to the market.
 */
internal class GameFontPicker(private val app: Context) {
    private val fs = ShizukuLoaderFs()

    data class Selection(val label: String, val id: String, val titles: Boolean, val installed: Boolean, val enabled: Boolean)

    private data class Place(val dir: String, val installed: Boolean, val disabled: Boolean)

    private fun config(dir: String): JSONObject {
        val path = "$dir/config.json"
        if (!fs.exists(path)) return JSONObject()
        return JSONObject(fs.readText(path)?.takeIf { it.isNotBlank() } ?: error("读取字体配置失败"))
    }

    private fun place(root: String): Place {
        check(fs.isAvailable()) { "请连接 Shizuku 或 Root 后应用字体" }
        check(fs.exists("$root/sdk/CesiumLoader.SDK.dll") || fs.exists("$root/CesiumLoader.SDK.dll")) { "请先安装游戏加载器" }
        val active = "$root/mods/$ModId"
        val disabled = "$root/disabled_mods/$ModId"
        val inActive = fs.exists("$active/$ModId.dll")
        val inDisabled = fs.exists("$disabled/$ModId.dll")
        require(!(inActive && inDisabled)) { "启用和停用目录均有 $ModId，请先在模组页整理" }
        return when {
            inActive -> Place(active, installed = true, disabled = false)
            inDisabled -> Place(disabled, installed = true, disabled = true)
            else -> Place(active, installed = false, disabled = false)
        }
    }

    fun current(root: String): Selection {
        val place = place(root)
        if (!place.installed) return Selection("游戏默认（未安装字体模组）", "default", true, installed = false, enabled = false)
        val cfg = config(place.dir)
        val enabled = !place.disabled && cfg.optBoolean("enabled", true)
        val manual = cfg.optString("fontPath").ifBlank { cfg.optString("fontFamily") }
        val id = when {
            !enabled -> "default"
            manual.isNotBlank() -> cfg.optString("toysFontId", manual)
            cfg.optBoolean("followSystemFont", true) -> "theme"
            else -> "default"
        }
        val label = when (id) {
            "theme" -> "跟随手机主题"
            "default" -> if (place.disabled) "游戏默认（字体模组已停用）" else "游戏默认"
            else -> cfg.optString("toysFontLabel", manual)
        }
        return Selection(label, id, cfg.optBoolean("applyToAllFonts", true), installed = true, enabled = enabled)
    }

    suspend fun setTitles(root: String, titles: Boolean) = lock.withLock {
        val place = place(root)
        // Not installed yet: the choice is written together with the first applied font.
        if (!place.installed) return@withLock
        val cfg = config(place.dir).put("applyToAllFonts", titles)
        fs.writeText("${place.dir}/config.json", cfg.toString(2))
    }

    suspend fun apply(root: String, mode: String, face: PhoneFace?, titles: Boolean): String = lock.withLock {
        val place = place(root)
        if (!place.installed) {
            if (mode == "default") return@withLock "未安装字体模组，游戏使用默认字体"
            throw IllegalStateException(NotInstalled)
        }
        val dir = place.dir
        val cfg = config(dir)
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
        // The mod resolves a relative fontPath against its own folder, which survives the
        // disabled_mods -> mods move below and any difference in how the game sees the root.
        cfg.put("enabled", mode != "default").put("followSystemFont", mode == "theme")
            .put("fontFamily", "").put("fontPath", relative).put("fontFaceIndex", face?.font?.ttcIndex ?: 0)
            .put("titleFontPath", "").put("applyToAllFonts", titles).put("systemFallback", true)
            .put("toysFontId", face?.id ?: mode).put("toysFontLabel", face?.name ?: "")
        fs.writeText("$dir/config.json", cfg.toString(2))
        if (place.disabled && mode != "default") {
            fs.makeDirectories("$root/mods")
            fs.move(dir, "$root/mods/$ModId")
            return@withLock "已启用字体模组，请完全重启游戏"
        }
        if (mode == "default") "已恢复游戏默认字体" else "已保存，游戏运行中约 2 秒内生效；刚从市场安装的需先完全重启游戏"
    }

    private fun <T> temporary(block: (File) -> T): T {
        val file = File.createTempFile("font-", ".tmp", app.cacheDir)
        try { return block(file) } finally { file.delete() }
    }

    companion object {
        /** Market id of the standalone Android font mod (folder, DLL and sidecar share it). */
        const val ModId = "AndroidFontMod"
        const val NotInstalled = "请先在市场安装「手机字体（安卓）」模组"
        private val lock = Mutex()
    }
}
