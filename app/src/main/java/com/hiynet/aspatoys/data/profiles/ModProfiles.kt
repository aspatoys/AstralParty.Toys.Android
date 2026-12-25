package com.hiynet.aspatoys.data.profiles

import com.hiynet.aspatoys.core.booleanOrDefault
import com.hiynet.aspatoys.core.nullableString
import com.hiynet.aspatoys.core.obj
import com.hiynet.aspatoys.core.objectArray
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.mods.ModEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/** 方案里的一个模组。匹配键是模组的 DLL 名（去掉扩展名），不分大小写。 */
data class ModProfileMod(
    val name: String,
    val id: String = "",
    val version: String = "",
    val enabled: Boolean = true,
    /** `config.json` 原文，不含 BOM；null = 保存时没有配置文件。 */
    val config: String? = null,
    val configHasBom: Boolean = false,
) {
    /** 写回磁盘的完整内容。 */
    val configText: String? get() = config?.let { if (configHasBom) BOM + it else it }

    companion object {
        internal const val BOM = "\uFEFF"

        fun of(entry: ModEntry, rawConfig: String?) = ModProfileMod(
            name = entry.name,
            id = entry.id,
            version = entry.version,
            enabled = entry.enabled,
            config = rawConfig?.removePrefix(BOM),
            configHasBom = rawConfig?.startsWith(BOM) == true,
        )
    }
}

/**
 * 模组方案：保存那一刻哪些模组开着、每个模组的配置原文。以后一键切回来。
 *
 * 不含模组本体。字段和 Win 版 `mod-profiles.json` 一致，所以两边导出的方案包能互相导入。
 */
data class ModProfile(
    val name: String,
    val note: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val includesConfigs: Boolean = true,
    val mods: List<ModProfileMod> = emptyList(),
    /** Win 版方案带的加载器设置。手机上用不到，原样留着，再导回电脑时不会丢。 */
    val loader: JsonObject? = null,
) {
    val enabledCount: Int get() = mods.count { it.enabled }

    /** 启停状态和现在装着的一样（没装的不算，配置也不比，那要读一遍全部配置文件）。 */
    fun matches(installed: List<ModEntry>): Boolean {
        val current = installed.associateBy { it.name.lowercase() }
        return mods.all { mod -> current[mod.name.lowercase()]?.let { it.enabled == mod.enabled } ?: true }
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("name", name)
        put("note", note)
        put("createdAtUtc", createdAt)
        put("updatedAtUtc", updatedAt)
        put("includesConfigs", includesConfigs)
        put("includesLoader", loader != null)
        putJsonArray("mods") {
            mods.forEach { mod ->
                addJsonObject {
                    put("name", mod.name)
                    put("id", mod.id)
                    put("version", mod.version)
                    put("enabled", mod.enabled)
                    if (mod.config != null) put("config", mod.config)
                    put("configHasBom", mod.configHasBom)
                }
            }
        }
        loader?.let { put("loader", it) }
    }

    companion object {
        const val MaxNameLength = 32

        /** 中文、字母、数字、空格、下划线和连字符，1～32 个字符（和 Win 版同一条规则）。 */
        private val Name = Regex("^[\\p{L}\\p{N} _-]{1,$MaxNameLength}$")

        fun nameProblem(name: String): String? {
            val text = name.trim()
            return when {
                text.isEmpty() -> "给方案起个名字。"
                text.length > MaxNameLength -> "名字最多 $MaxNameLength 个字。"
                !Name.matches(text) -> "名字只能用文字、数字、空格、下划线和连字符。"
                else -> null
            }
        }

        /** 把别处来的名字改成合法的，尽量保留原样。 */
        fun cleanName(raw: String, fallback: String): String =
            raw.filter { it.isLetterOrDigit() || it == ' ' || it == '_' || it == '-' }
                .replace(Regex("\\s+"), " ").trim().take(MaxNameLength).trim().ifEmpty { fallback }

        fun parse(root: JsonObject): ModProfile? {
            val name = root.string("name").trim()
            if (name.isEmpty()) return null
            return ModProfile(
                name = name.take(MaxNameLength),
                note = root.string("note"),
                createdAt = root.string("createdAtUtc"),
                updatedAt = root.string("updatedAtUtc"),
                includesConfigs = root.booleanOrDefault("includesConfigs", true),
                mods = root.objectArray("mods").mapNotNull { mod ->
                    mod.string("name").trim().takeIf { it.isNotEmpty() }?.let {
                        ModProfileMod(
                            name = it,
                            id = mod.string("id"),
                            version = mod.string("version"),
                            enabled = mod.booleanOrDefault("enabled", false),
                            config = mod.nullableString("config"),
                            configHasBom = mod.booleanOrDefault("configHasBom", false),
                        )
                    }
                }.distinctBy { it.name.lowercase() },
                loader = root.obj("loader").takeIf { root.booleanOrDefault("includesLoader", false) },
            )
        }
    }
}

/** 套用一套方案会改什么。只列真正会变的。 */
data class ModProfilePlan(
    val profile: ModProfile,
    val enable: List<ModEntry>,
    val disable: List<ModEntry>,
    /** 配置和现在不一样、要改写的模组，和要写进去的全文。 */
    val configs: List<Pair<ModEntry, String>>,
    /** 方案里有、手机上没装的模组名。会跳过。 */
    val missing: List<String>,
) {
    val isEmpty: Boolean get() = enable.isEmpty() && disable.isEmpty() && configs.isEmpty()

    companion object {
        /** @param configs 现在每个模组的配置原文，键是小写的模组名。 */
        fun of(profile: ModProfile, installed: List<ModEntry>, configs: Map<String, String>): ModProfilePlan {
            val current = installed.associateBy { it.name.lowercase() }
            val pairs = profile.mods.mapNotNull { mod -> current[mod.name.lowercase()]?.let { it to mod } }
            return ModProfilePlan(
                profile = profile,
                enable = pairs.filter { (entry, mod) -> mod.enabled && !entry.enabled }.map { it.first },
                disable = pairs.filter { (entry, mod) -> !mod.enabled && entry.enabled }.map { it.first },
                configs = if (!profile.includesConfigs) emptyList() else pairs.mapNotNull { (entry, mod) ->
                    mod.configText?.takeIf { it != configs[entry.name.lowercase()] }?.let { entry to it }
                },
                missing = profile.mods.filter { it.name.lowercase() !in current }.map { it.name },
            )
        }
    }
}

/** 存下来的全部方案。 */
data class ModProfileLibrary(
    val profiles: List<ModProfile> = emptyList(),
    /** 上次套用（或刚保存）的方案名。 */
    val active: String = "",
    /** 上次套用之前的状态，用来退回去。 */
    val previous: ModProfile? = null,
) {
    fun find(name: String): ModProfile? = profiles.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    /** 换掉同名的，没有就加在最后。 */
    fun put(profile: ModProfile): ModProfileLibrary {
        val index = profiles.indexOfFirst { it.name.equals(profile.name, ignoreCase = true) }
        return copy(profiles = if (index < 0) profiles + profile else profiles.toMutableList().also { it[index] = profile })
    }

    fun remove(name: String): ModProfileLibrary = copy(
        profiles = profiles.filterNot { it.name.equals(name, ignoreCase = true) },
        active = if (active.equals(name, ignoreCase = true)) "" else active,
    )

    fun rename(name: String, next: String, now: String): ModProfileLibrary = copy(
        profiles = profiles.map { if (it.name.equals(name, ignoreCase = true)) it.copy(name = next, updatedAt = now) else it },
        active = if (active.equals(name, ignoreCase = true)) next else active,
    )

    /** 名字已经有了就在后面加数字。 */
    fun freeName(wanted: String): String {
        if (find(wanted) == null) return wanted
        return generateSequence(2) { it + 1 }
            .map { " $it" }
            .map { wanted.take(ModProfile.MaxNameLength - it.length).trimEnd() + it }
            .first { find(it) == null }
    }
}

/** 方案文件的读写。写入先落临时文件再替换，上一份留作 `.bak`。 */
class ModProfileStore(private val file: File) {
    private val backup = File(file.parentFile, file.name + ".bak")

    /** 主文件坏了用备份；两份都读不出时返回空的方案库。 */
    fun load(): ModProfileLibrary = read(file) ?: read(backup) ?: ModProfileLibrary()

    private fun read(source: File): ModProfileLibrary? {
        val root = runCatching { if (source.isFile) parseJsonObjectOrNull(source.readText()) else null }.getOrNull() ?: return null
        val profiles = root.objectArray("profiles").mapNotNull(ModProfile::parse).distinctBy { it.name.lowercase() }
        return ModProfileLibrary(
            profiles = profiles,
            active = root.string("active").takeIf { name -> profiles.any { it.name.equals(name, ignoreCase = true) } }.orEmpty(),
            previous = root.obj("previous")?.let(ModProfile::parse),
        )
    }

    fun save(library: ModProfileLibrary) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(
            CustomJson.write(
                buildJsonObject {
                    put("schemaVersion", 1)
                    put("active", library.active)
                    putJsonArray("profiles") { library.profiles.forEach { add(it.toJson()) } }
                    library.previous?.let { put("previous", it.toJson()) }
                },
            ),
        )
        // 主文件读得出来才拿去当备份，坏掉的不能盖掉好的那份。
        if (read(file) != null) file.copyTo(backup, overwrite = true)
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }
}

/**
 * 方案包（`.mp`，其实是 ZIP）：和 Win 版的「导出方案」同一种格式，两边可以互相导入。
 *
 * 手机导出时只写启停状态和配置，不带模组本体；导入电脑导出的包时也只取这两样，
 * 包里的模组文件不解压，没装的模组去市场装。
 */
object ModProfilePackage {
    const val Extension = "mp"
    private const val Format = "astralparty-toys-mod-profile"
    private const val ManifestEntry = "mp-manifest.json"
    private const val ProfileEntry = "profile.json"
    private const val MaxMetadataBytes = 32 * 1024 * 1024

    fun write(profile: ModProfile, installed: List<ModEntry>, builtIn: Set<String>, appVersion: String, sdkVersion: String?, output: OutputStream) {
        val entries = installed.associateBy { it.name.lowercase() }
        val manifest = buildJsonObject {
            put("schemaVersion", 1)
            put("format", Format)
            put("exportedAtUtc", Instant.now().toString())
            put("toysVersion", "Android $appVersion")
            put("sdkVersion", sdkVersion.orEmpty())
            put("profileName", profile.name)
            put("note", profile.note)
            put("includesConfigs", profile.includesConfigs)
            put("includesLoader", profile.loader != null)
            put("includesBootOverlay", false)
            putJsonArray("mods") { profile.mods.forEach { mod -> addJsonObject { describe(mod, entries[mod.name.lowercase()], mod.name.lowercase() in builtIn) } } }
        }
        ZipOutputStream(output).use { zip ->
            for ((name, json) in listOf(ManifestEntry to manifest, ProfileEntry to profile.toJson())) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(CustomJson.write(json).toByteArray())
                zip.closeEntry()
            }
        }
    }

    private fun JsonObjectBuilder.describe(mod: ModProfileMod, entry: ModEntry?, builtIn: Boolean) {
        put("modId", mod.name)
        put("id", entry?.id?.ifBlank { null } ?: mod.id)
        put("displayName", entry?.shownName ?: mod.name)
        put("version", entry?.version?.ifBlank { null } ?: mod.version)
        put("sdkVersion", entry?.sdkVersion.orEmpty())
        putJsonArray("platforms") { entry?.platforms.orEmpty().forEach { add(it) } }
        put("enabled", mod.enabled)
        put("hasConfig", mod.config != null)
        put("isBuiltIn", builtIn)
        put("missingBinary", true)
        put("fileCount", 0)
        put("totalBytes", 0)
        putJsonArray("files") {}
    }

    /** 读出包里的方案。不是方案包时抛出能直接给用户看的说明。 */
    fun read(input: InputStream): ModProfile {
        var profile: ModProfile? = null
        var dlls = false
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (name.equals(ProfileEntry, ignoreCase = true)) {
                    profile = parseJsonObjectOrNull(zip.readLimited())?.let(ModProfile::parse)
                        ?: throw IllegalArgumentException("方案包里的内容读不出来，文件可能不完整。")
                    break
                }
                if (name.endsWith(".dll", ignoreCase = true)) dlls = true
            }
        }
        return profile ?: throw IllegalArgumentException(
            if (dlls) "这是模组包，不是方案包。请在模组页点加号安装。" else "这不是方案包。请选电脑版或手机版导出的 .mp 文件。",
        )
    }

    private fun InputStream.readLimited(): String {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            require(buffer.size() <= MaxMetadataBytes) { "方案包里的内容太大，已停止读取。" }
        }
        return buffer.toString(Charsets.UTF_8.name())
    }
}
