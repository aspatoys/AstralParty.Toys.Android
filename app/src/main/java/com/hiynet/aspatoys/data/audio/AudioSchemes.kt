package com.hiynet.aspatoys.data.audio

import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.custom.SafePaths
import com.hiynet.aspatoys.data.custom.decimal
import com.hiynet.aspatoys.data.custom.flag
import com.hiynet.aspatoys.data.custom.integer
import com.hiynet.aspatoys.data.custom.list
import com.hiynet.aspatoys.data.custom.text
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.mods.ModConfigText
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * 音效方案（AudioSkinMod）：与 Win 版同一套盘上格式。
 *
 * ```
 * <加载器>/audio-schemes/<方案>/audio-scheme.json   规则清单（旧名 scheme.json 也认）
 * <加载器>/audio-schemes/<方案>/<音频>.wav             替换用音频（模组只解码 RIFF/WAVE PCM）
 * <加载器>/mods/AudioSkinMod/config.json             activeScheme / enabled / 三个通道倍率
 * ```
 *
 * 所有读写都经 [LoaderFs] 直接落在游戏目录里；模组每 2 秒检查一次 activeScheme，
 * 规则文件只在切换方案或重启游戏时重新读取。
 */
class AudioSchemes(private val fs: LoaderFs, private val tempDir: File) {

    data class Rule(
        val configId: Int,
        val eventName: String,
        val action: String,
        val file: String = "",
        val volume: Float = 1f,
        val redirectId: Int = 0,
    ) {
        fun matches(id: Int, event: String) = (id > 0 && configId == id) || (event.isNotBlank() && eventName.equals(event, ignoreCase = true))
    }

    data class Scheme(val id: String, val name: String, val author: String, val description: String, val rules: List<Rule>)

    data class Profile(val id: String, val name: String, val author: String, val description: String, val rules: Int, val active: Boolean) {
        val isDefault: Boolean get() = id == DefaultId
    }

    data class Settings(
        val mod: ModLocation,
        val enabled: Boolean = true,
        val activeScheme: String = DefaultId,
        val sfxVolume: Double = 1.0,
        val bgmVolume: Double = 1.0,
        val voiceVolume: Double = 1.0,
        val bgmLoop: Boolean = true,
    )

    fun schemesRoot(root: String) = "$root/audio-schemes"
    fun schemeDir(root: String, id: String): String { requireId(id); return "${schemesRoot(root)}/$id" }

    fun settings(root: String): Settings {
        val mod = ModLocation.find(fs, root, ModId)
        val config = CustomJson.parse(fs.readText(mod.configPath)) ?: return Settings(mod)
        return Settings(
            mod = mod,
            enabled = config.flag("enabled", true),
            activeScheme = config.text("activeScheme").ifBlank { DefaultId },
            sfxVolume = config.decimal("sfxVolume", 1.0),
            bgmVolume = config.decimal("bgmVolume", 1.0),
            voiceVolume = config.decimal("voiceVolume", 1.0),
            bgmLoop = config.flag("bgmLoop", true),
        )
    }

    fun profiles(root: String): List<Profile> {
        ensureDefault(root)
        val active = settings(root).activeScheme
        return fs.scanSubdirectories(schemesRoot(root), ManifestName).mapNotNull { scan ->
            if (!validId(scan.name)) return@mapNotNull null
            val content = scan.content ?: if (LegacyManifestName in scan.files) fs.readText("${schemesRoot(root)}/${scan.name}/$LegacyManifestName") else null
            val scheme = parseScheme(scan.name, content)
            Profile(scan.name, scheme.name, scheme.author, scheme.description, scheme.rules.size, scan.name == active)
        }.sortedWith(compareBy({ !it.isDefault }, { it.name.lowercase() }))
    }

    fun load(root: String, id: String): Scheme {
        val dir = schemeDir(root, id)
        val text = fs.readText("$dir/$ManifestName")?.takeIf { it.isNotBlank() } ?: fs.readText("$dir/$LegacyManifestName")
        return parseScheme(id, text)
    }

    fun save(root: String, scheme: Scheme) {
        val dir = schemeDir(root, scheme.id)
        fs.makeDirectories(dir)
        fs.writeText("$dir/$ManifestName", serialize(scheme))
        // 旧名清单留着会让模组读到过期规则（它先找 audio-scheme.json，但手动整理时容易混淆）。
        if (fs.exists("$dir/$LegacyManifestName")) fs.delete("$dir/$LegacyManifestName")
    }

    fun create(root: String, id: String, name: String, author: String, description: String): Scheme {
        requireId(id)
        check(!fs.exists(schemeDir(root, id))) { "方案「$id」已存在。" }
        val scheme = Scheme(id, name.ifBlank { id }, author, description, emptyList())
        save(root, scheme)
        return scheme
    }

    fun updateMetadata(root: String, id: String, name: String, author: String, description: String) {
        val scheme = load(root, id)
        save(root, scheme.copy(name = name.ifBlank { id }, author = author, description = description))
    }

    fun duplicate(root: String, sourceId: String, newId: String, name: String, progress: (String) -> Unit = {}) {
        requireId(newId)
        val source = schemeDir(root, sourceId)
        val target = schemeDir(root, newId)
        check(!fs.exists(target)) { "方案「$newId」已存在。" }
        val stage = "${schemesRoot(root)}/.copy-${UUID.randomUUID()}"
        val localTemp = File(tempDir.apply { mkdirs() }, "audio-dup-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val files = fs.listFiles(source).filterNot { it.equals(ManifestName, true) || it.equals(LegacyManifestName, true) }
            if (files.isNotEmpty()) {
                val pulled = mutableListOf<Pair<String, File>>()
                fs.readFiles(source, files) { rel, _, stream ->
                    val dst = File(localTemp, rel)
                    dst.parentFile?.mkdirs()
                    dst.outputStream().buffered().use { stream.copyTo(it, 32 * 1024) }
                    pulled += rel to dst
                }
                fs.copyFiles(stage, pulled) { done, total ->
                    progress("正在复制音频 $done / $total")
                }
            } else {
                fs.makeDirectories(stage)
            }
            val scheme = load(root, sourceId)
            fs.writeText("$stage/$ManifestName", serialize(scheme.copy(id = newId, name = name.ifBlank { newId })))
            fs.move(stage, target)
        } finally {
            localTemp.deleteRecursively()
            if (fs.exists(stage)) fs.delete(stage)
        }
    }

    fun delete(root: String, id: String) {
        require(id != DefaultId) { "官方原版方案不能删除。" }
        if (settings(root).activeScheme == id) setActive(root, DefaultId)
        fs.delete(schemeDir(root, id))
    }

    fun setActive(root: String, id: String) {
        requireId(id)
        if (id == DefaultId) ensureDefault(root)
        check(fs.exists(schemeDir(root, id))) { "方案不存在，请刷新后重试。" }
        writeConfig(root, linkedMapOf("activeScheme" to ModConfigText.quote(id), "enabled" to "true"))
    }

    fun setEnabled(root: String, enabled: Boolean) = writeConfig(root, mapOf("enabled" to enabled.toString()))

    fun setChannels(root: String, sfx: Double, bgm: Double, voice: Double, bgmLoop: Boolean) {
        for (value in listOf(sfx, bgm, voice)) require(value in 0.0..2.0) { "通道倍率必须在 0 ~ 2 之间。" }
        writeConfig(root, linkedMapOf(
            "sfxVolume" to CustomJson.number(round2(sfx)),
            "bgmVolume" to CustomJson.number(round2(bgm)),
            "voiceVolume" to CustomJson.number(round2(voice)),
            "bgmLoop" to bgmLoop.toString(),
        ))
    }

    /** 用一份已转好的 WAV 替换某条音效；同一条音效之前的替换文件会删掉。 */
    fun replace(root: String, id: String, configId: Int, eventName: String, wav: File, sourceName: String, volume: Float) {
        require(id != DefaultId) { "官方原版方案只能试听，请先新建或复制一个方案。" }
        require(wav.isFile && wav.length() > 44) { "音频转换失败：文件为空。" }
        val dir = schemeDir(root, id)
        val scheme = load(root, id)
        val stem = sourceName.substringBeforeLast('.').replace(Regex("[^\\p{L}\\p{N}_.-]+"), "_").trim('_', '.').take(48).ifBlank { "audio" }
        val fileName = "${configId}_$stem.wav"
        fs.makeDirectories(dir)
        fs.copyIn(wav, "$dir/$fileName")
        val removed = scheme.rules.filter { it.matches(configId, eventName) }
        val rules = scheme.rules - removed.toSet() + Rule(configId, eventName, "replace", fileName, if (volume > 0f) volume else 1f)
        save(root, scheme.copy(rules = rules))
        deleteUnused(dir, removed, rules, keep = fileName)
    }

    fun revert(root: String, id: String, configId: Int, eventName: String) {
        val dir = schemeDir(root, id)
        val scheme = load(root, id)
        val removed = scheme.rules.filter { it.matches(configId, eventName) }
        if (removed.isEmpty()) return
        val rules = scheme.rules - removed.toSet()
        save(root, scheme.copy(rules = rules))
        deleteUnused(dir, removed, rules)
    }

    fun setMute(root: String, id: String, configId: Int, eventName: String, mute: Boolean) {
        require(id != DefaultId) { "官方原版方案只能试听，请先新建或复制一个方案。" }
        val dir = schemeDir(root, id)
        val scheme = load(root, id)
        val removed = scheme.rules.filter { it.matches(configId, eventName) }
        val rules = (scheme.rules - removed.toSet()) + if (mute) listOf(Rule(configId, eventName, "mute")) else emptyList()
        save(root, scheme.copy(rules = rules))
        deleteUnused(dir, removed, rules)
    }

    fun setVolume(root: String, id: String, configId: Int, eventName: String, volume: Float) {
        require(volume in 0.05f..4f) { "音量倍率必须在 0.05 ~ 4 之间。" }
        val scheme = load(root, id)
        val rule = scheme.rules.firstOrNull { it.matches(configId, eventName) && it.action == "replace" } ?: error("这一条还没有替换音频。")
        save(root, scheme.copy(rules = scheme.rules.map { if (it === rule) it.copy(volume = volume) else it }))
    }

    /** 读出方案里的一个音频文件（试听用）。 */
    fun readAudio(root: String, id: String, file: String): ByteArray? =
        fs.readBytes("${schemeDir(root, id)}/${SafePaths.relative(file)}")

    /** 导出整个方案目录为 ZIP（根目录即方案内容，与 Win 版 ExportZip 一致）。 */
    fun exportZip(root: String, id: String, output: File, progress: (String) -> Unit = {}) {
        val dir = schemeDir(root, id)
        val files = fs.listFiles(dir)
        check(files.isNotEmpty()) { "方案目录是空的。" }
        var done = 0
        var lastReported = 0
        ZipOutputStream(output.outputStream().buffered()).use { zip ->
            fs.readFiles(dir, files) { name, _, stream ->
                zip.putNextEntry(ZipEntry(name))
                stream.copyTo(zip, 32 * 1024)
                zip.closeEntry()
                done++
                if (done == 1 || done == files.size || done - lastReported >= 16) {
                    lastReported = done
                    progress("正在打包 $done / ${files.size}")
                }
            }
        }
    }

    /**
     * 导入别人分享的方案 ZIP：文件名作方案标识（重名自动加 `_1`、`_2`）。
     * ZIP 里如果包了一层同名文件夹，按那层文件夹解开；只导入方案根目录下的文件。
     */
    fun importZip(root: String, zip: File, nameHint: String, progress: (String) -> Unit = {}): String {
        val base = sanitizeId(nameHint.substringBeforeLast('.'))
        var id = base
        var index = 1
        while (fs.exists(schemeDir(root, id))) id = "${base}_${index++}"
        val stage = "${schemesRoot(root)}/.import-${UUID.randomUUID()}"
        val localTemp = File(tempDir.apply { mkdirs() }, "audio-import-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            ZipFile(zip).use { archive ->
                val entries = archive.entries().toList().filter { !it.isDirectory }
                val manifest = entries.firstOrNull { it.name.substringAfterLast('/').equals(ManifestName, true) }
                    ?: entries.firstOrNull { it.name.substringAfterLast('/').equals(LegacyManifestName, true) }
                val prefix = manifest?.name?.substringBeforeLast('/', "")?.let { if (it.isEmpty()) "" else "$it/" } ?: ""
                val picked = entries.filter { it.name.startsWith(prefix) && '/' !in it.name.removePrefix(prefix) }
                check(picked.isNotEmpty()) { "ZIP 里没有可导入的文件。" }
                val extracted = linkedMapOf<String, File>()
                for (entry in picked) {
                    val name = SafePaths.relative(entry.name.removePrefix(prefix))
                    val target = if (name.equals(LegacyManifestName, true)) ManifestName else name
                    val localFile = File(localTemp, target)
                    archive.getInputStream(entry).use { input -> localFile.outputStream().buffered().use { input.copyTo(it) } }
                    extracted[target] = localFile
                }
                val manifestRaw = extracted[ManifestName]?.readText(Charsets.UTF_8)
                val scheme = parseScheme(id, manifestRaw)
                val imported = if (manifest == null) scheme.copy(name = nameHint.substringBeforeLast('.'), description = "从 ZIP 导入的音效方案") else scheme
                val finalManifest = File(localTemp, ManifestName).apply { writeText(serialize(imported.copy(id = id)), Charsets.UTF_8) }
                extracted[ManifestName] = finalManifest
                fs.copyFiles(stage, extracted.entries.map { it.key to it.value }) { done, total ->
                    progress("正在导入 $done / $total")
                }
            }
            fs.move(stage, schemeDir(root, id))
            return id
        } finally {
            localTemp.deleteRecursively()
            if (fs.exists(stage)) fs.delete(stage)
        }
    }

    private fun ensureDefault(root: String) {
        val dir = "${schemesRoot(root)}/$DefaultId"
        if (fs.exists("$dir/$ManifestName") || fs.exists("$dir/$LegacyManifestName")) return
        fs.makeDirectories(dir)
        fs.writeText("$dir/$ManifestName", serialize(Scheme(DefaultId, "默认官方原版", "AstralParty", "未作任何替换的官方默认音效方案", emptyList())))
    }

    private fun writeConfig(root: String, updates: Map<String, String>) {
        val mod = ModLocation.find(fs, root, ModId)
        check(mod.installed) { "还没有安装音效模组 AudioSkinMod。" }
        fs.writeText(mod.configPath, CustomJson.patchConfig(fs.readText(mod.configPath), updates, "音效模组"))
    }

    private fun deleteUnused(dir: String, removed: List<Rule>, remaining: List<Rule>, keep: String = "") {
        val inUse = remaining.mapNotNull { it.file.takeIf(String::isNotBlank)?.lowercase() }.toSet() + keep.lowercase()
        for (rule in removed) {
            val file = rule.file.takeIf { it.isNotBlank() && SafePaths.isSafe(it) } ?: continue
            if (file.lowercase() !in inUse) runCatching { fs.delete("$dir/$file") }
        }
    }

    companion object {
        const val ModId = "AudioSkinMod"
        const val DefaultId = "default"
        const val ManifestName = "audio-scheme.json"
        const val LegacyManifestName = "scheme.json"
        private val IdPattern = Regex("^[\\p{L}\\p{N}_-]{1,64}$")

        fun validId(id: String) = IdPattern.matches(id)
        fun requireId(id: String) = require(validId(id)) { "方案标识只能用 1～64 个文字、数字、下划线或短横线。" }
        fun sanitizeId(value: String): String =
            value.replace(Regex("[^\\p{L}\\p{N}_-]+"), "_").trim('_').take(64).ifBlank { "imported" }

        private fun round2(value: Double) = Math.round(value * 100) / 100.0

        fun parseScheme(id: String, text: String?): Scheme {
            val root = CustomJson.parse(text) ?: return Scheme(id, id, "", "", emptyList())
            val rules = root.list("rules").mapNotNull { it as? JsonObject }.map { rule ->
                Rule(
                    configId = rule.integer("configId").toInt(),
                    eventName = rule.text("eventName"),
                    action = rule.text("action").ifBlank { "replace" }.lowercase(),
                    file = rule.text("file"),
                    volume = rule.decimal("volume", 1.0).toFloat().takeIf { it > 0f } ?: 1f,
                    redirectId = rule.integer("redirectId").toInt(),
                )
            }
            return Scheme(id, root.text("name").ifBlank { id }, root.text("author"), root.text("description"), rules)
        }

        /** Win 版 System.Text.Json 的默认写法：PascalCase 字段名。 */
        fun serialize(scheme: Scheme): String = CustomJson.write(buildJsonObject {
            put("Id", scheme.id)
            put("Name", scheme.name)
            put("Author", scheme.author)
            put("Description", scheme.description)
            put("Rules", buildJsonArray {
                for (rule in scheme.rules) add(buildJsonObject {
                    put("ConfigId", rule.configId)
                    put("EventName", rule.eventName)
                    put("Action", rule.action)
                    put("File", rule.file)
                    put("Volume", JsonPrimitive(Math.round(rule.volume * 1000) / 1000.0))
                    put("RedirectId", rule.redirectId)
                })
            })
        })

    }
}
