package com.hiynet.aspatoys.data.skinchance

import com.hiynet.aspatoys.data.characters.CharacterCatalog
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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * 「自定义 → 战损立绘」：TenkinMori 的 SkinChanceMod（市场安装）在 Android 上的宿主侧。
 *
 * 数据形态与 Win 版一致：`mods/SkinChanceMod/skins/<ItemID>_<皮肤名>/config.json` + 贴图。
 * `stages[]` 每档 `hpPercent` 是该档血量上限，`image` 是文件名（`"0"` = 游戏原图），
 * 另有 `scale` / `offsetX` / `offsetY`。模组按文件时间戳热重载，写完 2 秒内生效。
 * 模组的 JSON 读取器不支持注释，所以这里写回的都是纯 JSON。
 */
class SkinChanceRepository(private val fs: LoaderFs, private val catalog: () -> CharacterCatalog) {

    data class Stage(
        val index: Int,
        val hpPercent: Int,
        val image: String,
        val scale: Double,
        val offsetX: Double,
        val offsetY: Double,
        val hasImage: Boolean,
    ) {
        val isOriginal: Boolean get() = image.trim() == "0"
    }

    data class Skin(
        val folder: String,
        val itemId: Long,
        val name: String,
        val heroId: Int,
        val heroName: String,
        val folderExists: Boolean,
        val configExists: Boolean,
        val error: String,
        val stages: List<Stage>,
        val files: List<String> = emptyList(),
        val rawJson: String = "",
    ) {
        /** 指向自定义图片且文件确实存在的档位数（与 Win 版「已配置」口径一致）。 */
        val configured: Int get() = stages.count { !it.isOriginal && it.hasImage }
        val missing: Int get() = stages.count { !it.isOriginal && !it.hasImage }
    }

    data class RootOptions(val enabled: Boolean = true, val hideFightVideo: Boolean = true, val reloadSeconds: Int = 2, val editKey: String = "F12")

    data class State(
        val loaderInstalled: Boolean = false,
        val mod: ModLocation? = null,
        val compatible: Boolean = true,
        val root: RootOptions = RootOptions(),
        val skins: List<Skin> = emptyList(),
    ) {
        val configuredCount: Int get() = skins.count { it.configured > 0 }
    }

    fun skinsDir(mod: ModLocation) = "${mod.dir}/$SkinsFolder"

    fun state(root: String): State {
        val loader = ModLocation.loaderInstalled(fs, root)
        val mod = ModLocation.find(fs, root, ModId)
        if (!mod.installed) return State(loaderInstalled = loader, mod = mod)
        val scans = fs.scanSubdirectories(skinsDir(mod), ConfigName)
        val parsed = scans.associate { it.name to parse(it.name, it.content, it.files) }
        val cat = catalog()
        val consumed = HashSet<String>()
        val result = mutableListOf<Skin>()
        for (entry in cat.skins) {
            val folder = parsed.values.firstOrNull { it.folder !in consumed && it.itemId == entry.itemId.toLong() }?.folder
                ?: parsed.keys.firstOrNull { it.equals(folderName(entry.itemId, entry.name), true) }
            if (folder != null) {
                consumed += folder
                result += parsed.getValue(folder).copy(heroId = entry.heroId, heroName = cat.heroName(entry.heroId), name = parsed.getValue(folder).name.ifBlank { entry.name })
            } else {
                result += defaultSkin(folderName(entry.itemId, entry.name), entry.itemId.toLong(), entry.name, entry.heroId, cat.heroName(entry.heroId))
            }
        }
        for ((folder, skin) in parsed) if (folder !in consumed) result += skin
        return State(
            loaderInstalled = loader,
            mod = mod,
            compatible = mod.version.isBlank() || compareVersion(mod.version, "1.2.0") >= 0,
            root = readRoot(mod),
            skins = result.sortedWith(compareBy<Skin>({ if (it.heroId == 0) Int.MAX_VALUE else it.heroId }, { it.itemId }, { it.name })),
        )
    }

    /** 单张皮肤的最新详情（带原始 JSON）。 */
    fun skin(root: String, folder: String): Skin {
        val mod = requireMod(root)
        val safe = validateFolder(folder)
        val dir = "${skinsDir(mod)}/$safe"
        val files = fs.listFiles(dir)
        val content = if (ConfigName in files) fs.readText("$dir/$ConfigName") else null
        val base = parse(safe, content, files, includeRaw = true)
        val entry = catalog().skins.firstOrNull { it.itemId.toLong() == base.itemId || folderName(it.itemId, it.name).equals(safe, true) }
        return if (entry != null) base.copy(heroId = entry.heroId, heroName = catalog().heroName(entry.heroId), name = base.name.ifBlank { entry.name }) else base
    }

    fun readImage(root: String, folder: String, image: String): ByteArray? {
        val mod = requireMod(root)
        val relative = resolveImage(image) ?: return null
        return fs.readBytes("${skinsDir(mod)}/${validateFolder(folder)}/$relative")
    }

    fun updateStage(root: String, folder: String, index: Int, hpPercent: Int?, scale: Double?, offsetX: Double?, offsetY: Double?) = edit(root, folder) { stages ->
        val stage = stages.getOrNull(index) as? JsonObject ?: error("血量档位不存在，请刷新后重试。")
        val updated = stage.toMutableMap()
        hpPercent?.let { require(it in 1..100) { "血量上限必须在 1 ~ 100 之间。" }; updated["hpPercent"] = JsonPrimitive(it) }
        scale?.let { require(it in 0.05..5.0) { "缩放必须在 0.05 ~ 5 之间。" }; updated["scale"] = JsonPrimitive(round(it, 3)) }
        offsetX?.let { require(it in -2000.0..2000.0) { "水平偏移超出范围。" }; updated["offsetX"] = JsonPrimitive(round(it, 1)) }
        offsetY?.let { require(it in -2000.0..2000.0) { "垂直偏移超出范围。" }; updated["offsetY"] = JsonPrimitive(round(it, 1)) }
        stages.toMutableList().also { it[index] = JsonObject(updated) }
    }

    /** 恢复某一档为游戏原图：image 改回 "0"，缩放/偏移归零；之前导入的贴图不删。 */
    fun resetStage(root: String, folder: String, index: Int) = edit(root, folder) { stages ->
        val stage = stages.getOrNull(index) as? JsonObject ?: error("血量档位不存在，请刷新后重试。")
        stages.toMutableList().also {
            it[index] = JsonObject(stage + mapOf("image" to JsonPrimitive("0"), "scale" to JsonPrimitive(1.0), "offsetX" to JsonPrimitive(0.0), "offsetY" to JsonPrimitive(0.0)))
        }
    }

    fun addStage(root: String, folder: String, hpPercent: Int) = edit(root, folder) { stages ->
        require(hpPercent in 1..100) { "血量上限必须在 1 ~ 100 之间。" }
        stages + buildJsonObject { put("hpPercent", hpPercent); put("image", "0"); put("scale", 1.0); put("offsetX", 0.0); put("offsetY", 0.0) }
    }

    fun removeStage(root: String, folder: String, index: Int) = edit(root, folder) { stages ->
        require(stages.size > 1) { "至少要保留一档。" }
        require(index in stages.indices) { "血量档位不存在，请刷新后重试。" }
        stages.toMutableList().also { it.removeAt(index) }
    }

    /** 把一张已转好的 PNG 放进皮肤文件夹，并让这一档指向它（文件名带时间戳，不覆盖旧图）。 */
    fun setStageImage(root: String, folder: String, index: Int, png: File) {
        require(png.isFile && png.length() > 0) { "图片转换失败。" }
        val mod = requireMod(root)
        val dir = "${skinsDir(mod)}/${validateFolder(folder)}"
        val fileName = "toys-${System.currentTimeMillis()}-$index.png"
        fs.makeDirectories(dir)
        fs.copyIn(png, "$dir/$fileName")
        try {
            edit(root, folder) { stages ->
                val stage = stages.getOrNull(index) as? JsonObject ?: error("血量档位不存在，请刷新后重试。")
                stages.toMutableList().also { it[index] = JsonObject(stage + ("image" to JsonPrimitive(fileName))) }
            }
        } catch (error: Throwable) {
            runCatching { fs.delete("$dir/$fileName") }
            throw error
        }
    }

    /** 高级编辑：用一份合法 JSON 整个替换（可以修好坏掉的配置）。 */
    fun saveRaw(root: String, folder: String, json: String) {
        val parsed = CustomJson.parse(json) ?: error("不是有效的 JSON 对象。")
        validateStages(parsed)
        write(root, folder, parsed)
    }

    fun readRoot(mod: ModLocation): RootOptions {
        val config = CustomJson.parse(fs.readText(mod.configPath)) ?: return RootOptions()
        return RootOptions(
            enabled = config.flag("enabled", true),
            hideFightVideo = config.flag("hideFightVideo", true),
            reloadSeconds = config.integer("reloadSeconds", 2).toInt().coerceIn(1, 60),
            editKey = config.text("editKey").ifBlank { "F12" },
        )
    }

    fun saveRoot(root: String, options: RootOptions) {
        require(options.reloadSeconds in 1..60) { "热重载间隔必须在 1 ~ 60 秒之间。" }
        val mod = requireMod(root)
        val raw = fs.readText(mod.configPath)
        val updates = linkedMapOf(
            "enabled" to options.enabled.toString(),
            "hideFightVideo" to options.hideFightVideo.toString(),
            "reloadSeconds" to options.reloadSeconds.toString(),
            "editKey" to ModConfigText.quote(options.editKey.trim().ifBlank { "None" }),
        )
        // 根配置坏了就按默认值重写成合法 JSON（与 Win 版一致：坏的根配置不影响皮肤数据）。
        val text = runCatching { CustomJson.patchConfig(raw, updates, "战损立绘") }.getOrElse { CustomJson.patchConfig(null, updates, "战损立绘") }
        fs.writeText(mod.configPath, text)
    }

    private fun edit(root: String, folder: String, change: (List<JsonElement>) -> List<JsonElement>) {
        val mod = requireMod(root)
        val safe = validateFolder(folder)
        val path = "${skinsDir(mod)}/$safe/$ConfigName"
        val current = if (fs.exists(path)) {
            CustomJson.parse(fs.readText(path)) ?: error("config.json 解析失败，请用「高级：编辑 JSON」修好后再改。")
        } else defaultConfig(safe)
        val stages = current["stages"] as? JsonArray ?: error("配置里必须有 stages 数组。")
        val updated = JsonObject(current + ("stages" to JsonArray(change(stages))))
        validateStages(updated)
        write(root, safe, updated)
    }

    private fun write(root: String, folder: String, config: JsonObject) {
        val mod = requireMod(root)
        val dir = "${skinsDir(mod)}/${validateFolder(folder)}"
        fs.makeDirectories(dir)
        fs.writeText("$dir/$ConfigName", CustomJson.write(config))
    }

    private fun defaultConfig(folder: String): JsonObject {
        val itemId = idFromFolder(folder)
        val entry = catalog().skins.firstOrNull { folderName(it.itemId, it.name).equals(folder, true) || it.itemId.toLong() == itemId }
        return buildJsonObject {
            put("itemId", entry?.itemId?.toLong() ?: itemId)
            put("name", entry?.name ?: folder)
            put("stages", buildJsonArray {
                for (percent in DefaultPercents) add(buildJsonObject { put("hpPercent", percent); put("image", "0"); put("scale", 1.0); put("offsetX", 0.0); put("offsetY", 0.0) })
            })
        }
    }

    private fun defaultSkin(folder: String, itemId: Long, name: String, heroId: Int, heroName: String) = Skin(
        folder, itemId, name, heroId, heroName, folderExists = false, configExists = false, error = "",
        stages = DefaultPercents.mapIndexed { i, p -> Stage(i, p, "0", 1.0, 0.0, 0.0, false) },
    )

    private fun parse(folder: String, content: String?, files: List<String>, includeRaw: Boolean = false): Skin {
        if (content == null) return defaultSkin(folder, idFromFolder(folder), "", 0, "").copy(folderExists = true, files = files)
        val root = CustomJson.parse(content)
            ?: return defaultSkin(folder, idFromFolder(folder), "", 0, "").copy(folderExists = true, configExists = true, error = "config.json 解析失败", stages = emptyList(), files = files, rawJson = content)
        val stagesArray = root["stages"] as? JsonArray
            ?: return defaultSkin(folder, idFromFolder(folder), "", 0, "").copy(folderExists = true, configExists = true, error = "缺少 stages 数组", stages = emptyList(), files = files, rawJson = content)
        val lower = files.map { it.lowercase() }.toSet()
        val stages = stagesArray.mapIndexedNotNull { i, element ->
            val stage = element as? JsonObject ?: return@mapIndexedNotNull null
            val image = stage.text("image").ifBlank { "0" }
            val resolved = resolveImage(image)
            Stage(
                index = i,
                hpPercent = stage.integer("hpPercent", DefaultPercents[minOf(i, DefaultPercents.lastIndex)].toLong()).toInt(),
                image = image,
                scale = stage.decimal("scale", 1.0),
                offsetX = stage.decimal("offsetX", 0.0),
                offsetY = stage.decimal("offsetY", 0.0),
                // 子目录里的图只核对路径安全，不再逐个查文件（列表页不值得为它多跑 shell）。
                hasImage = image.trim() != "0" && resolved != null && ('/' in resolved || resolved.lowercase() in lower),
            )
        }
        return Skin(
            folder = folder,
            itemId = root.integer("itemId", idFromFolder(folder)).takeIf { it > 0 } ?: idFromFolder(folder),
            name = root.text("name").takeIf { it.isNotBlank() && it != folder } ?: "",
            heroId = 0, heroName = "",
            folderExists = true, configExists = true, error = "",
            stages = stages, files = files, rawJson = if (includeRaw) content else "",
        )
    }

    private fun requireMod(root: String): ModLocation {
        check(fs.isAvailable()) { "请先在「概览」页连接 Shizuku 或 Root。" }
        val mod = ModLocation.find(fs, root, ModId)
        check(mod.installed) { "还没有安装战损立绘模组。" }
        return mod
    }

    companion object {
        const val ModId = "SkinChanceMod"
        const val SkinsFolder = "skins"
        const val ConfigName = "config.json"
        val DefaultPercents = listOf(100, 60, 25)

        /** 与 Win 版 BuildFolderName 一致：`<ItemID>_<皮肤名>`，非法字符换成下划线，名字最长 64。 */
        fun folderName(itemId: Int, name: String): String {
            val invalid = "\\/:*?\"<>|"
            val safe = name.map { if (it in invalid || it < ' ') '_' else it }.joinToString("").trim().trim('.').take(64).trim()
            return if (safe.isEmpty()) itemId.toString() else "${itemId}_$safe"
        }

        fun idFromFolder(folder: String): Long = folder.takeWhile { it in '0'..'9' }.toLongOrNull() ?: 0L

        fun validateFolder(folder: String): String {
            val value = folder.trim()
            require(value.isNotEmpty() && value != "." && value != ".." && value.none { it in "\\/:*?\"<>|" || it < ' ' }) { "皮肤文件夹名无效。" }
            return value
        }

        /** `"1"` 自动补成 `1.png`（与模组一致）；不安全的路径返回 null。 */
        fun resolveImage(image: String): String? {
            val value = image.trim()
            if (value == "0" || value.isEmpty()) return null
            val withExt = if ('.' in value.substringAfterLast('/')) value else "$value.png"
            return runCatching { SafePaths.relative(withExt) }.getOrNull()
        }

        fun validateStages(root: JsonObject) {
            val stages = root["stages"] as? JsonArray ?: error("配置里必须有 stages 数组。")
            require(stages.isNotEmpty()) { "至少要有一档。" }
            val seen = HashSet<Int>()
            stages.forEachIndexed { i, element ->
                val stage = element as? JsonObject ?: error("stages[$i] 必须是对象。")
                val hp = stage.integer("hpPercent", 0).toInt()
                require(hp in 1..100) { "stages[$i] 的 hpPercent 必须在 1 ~ 100 之间。" }
                require(seen.add(hp)) { "血量上限 $hp% 重复了，请改成不同的值。" }
                require(stage.text("image").isNotEmpty()) { "stages[$i] 的 image 不能为空（写 \"0\" 表示原图）。" }
            }
        }

        private fun round(value: Double, digits: Int): Double {
            val factor = Math.pow(10.0, digits.toDouble())
            return Math.round(value * factor) / factor
        }

        private fun compareVersion(left: String, right: String): Int {
            val a = left.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val b = right.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val diff = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
                if (diff != 0) return diff
            }
            return 0
        }
    }
}
