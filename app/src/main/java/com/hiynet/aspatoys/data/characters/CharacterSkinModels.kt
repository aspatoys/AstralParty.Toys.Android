package com.hiynet.aspatoys.data.characters

import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.SafePaths
import com.hiynet.aspatoys.data.custom.child
import com.hiynet.aspatoys.data.custom.decimal
import com.hiynet.aspatoys.data.custom.flag
import com.hiynet.aspatoys.data.custom.integer
import com.hiynet.aspatoys.data.custom.list
import com.hiynet.aspatoys.data.custom.stringMap
import com.hiynet.aspatoys.data.custom.text
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * CharacterSkinMod 的盘上格式（与 CesiumLoader `shared/CharacterSkins` 同一份定义）。
 * 写回时用 PascalCase 字段名，与 Win 版和模组的默认序列化一致；读取忽略大小写。
 */
data class CharacterBinding(
    val id: String,
    val heroId: Int,
    val targetSkinItemId: Int,
    val officialSourceSkinItemId: Int = 0,
    val customPackageId: String = "",
)

data class CharacterScheme(
    val id: String,
    val name: String,
    val author: String = "",
    val description: String = "",
    val rules: List<CharacterBinding> = emptyList(),
    val schemaVersion: Int = 1,
)

data class CharacterAnimation(val frames: List<String>, val durationsMs: List<Int> = emptyList(), val fps: Float = 15f, val loop: Boolean = true)

data class CharacterLayout(
    val pivotX: Float = 0.5f,
    val pivotY: Float = 0.1f,
    val pixelsPerUnit: Float = 100f,
    val scale: Float = 1f,
    val hudScale: Float = 1f,
    val hudOffsetX: Float = 0f,
    val hudOffsetY: Float = 0f,
)

data class CharacterManifest(
    val id: String,
    val name: String,
    val heroId: Int,
    val skinItemId: Int,
    val author: String = "",
    val description: String = "",
    val images: Map<String, String> = emptyMap(),
    val texts: Map<String, String> = emptyMap(),
    val animations: Map<String, CharacterAnimation> = emptyMap(),
    val spriteMappings: Map<String, String> = emptyMap(),
    val useOriginalSpriteLayout: Boolean = false,
    val layout: CharacterLayout = CharacterLayout(),
    val media: Map<String, String> = emptyMap(),
    val schemaVersion: Int = 1,
) {
    /** 清单里引用的全部文件（相对皮肤包目录）。 */
    fun referencedFiles(): Set<String> =
        (images.values + animations.values.flatMap { it.frames } + spriteMappings.values + media.values).map { it.replace('\\', '/') }.toSet()
}

object CharacterSkinFormat {
    val ImageSlots = listOf(
        "Character", "SfwCharacter", "ProfilePhoto", "CharacterMap", "InGameCharacter", "InGameCharacterSFW", "RolePhoto", "SfwRolePhoto",
        "CharacterReady", "SfwCharacterReady", "CharacterThin", "SfwCharacterThin", "LandIcon", "Bust0", "Bust1", "SfwBust0", "SfwBust1",
    )
    val TextSlots = listOf("Name", "Nick", "Biography", "Lines", "SkinLong", "SkinShort")

    /** 与 Win 版人物页一致的槽位名称与说明。 */
    val SlotLabels = mapOf(
        "Character" to "完整立绘", "SfwCharacter" to "SFW 立绘", "ProfilePhoto" to "角色头像", "CharacterMap" to "倒计时 / 地图像素头像",
        "InGameCharacter" to "HUD 角色图", "InGameCharacterSFW" to "SFW HUD", "RolePhoto" to "角色缩略图", "SfwRolePhoto" to "SFW 缩略图",
        "CharacterReady" to "准备界面", "SfwCharacterReady" to "SFW 准备图", "CharacterThin" to "窄幅角色图", "SfwCharacterThin" to "SFW 窄幅图",
        "LandIcon" to "地块标志", "Bust0" to "战斗半身图 1", "Bust1" to "战斗半身图 2", "SfwBust0" to "SFW 半身图 1", "SfwBust1" to "SFW 半身图 2",
        "Name" to "角色名字", "Nick" to "称号", "Biography" to "角色简介", "Lines" to "台词", "SkinLong" to "皮肤故事", "SkinShort" to "皮肤短描述",
    )
    val SlotDescriptions = mapOf(
        "Character" to "图鉴、主界面与结算等场景展示的全身立绘。",
        "SfwCharacter" to "开启 SFW（和谐模式）时替代完整立绘使用。",
        "ProfilePhoto" to "选人与玩家信息栏使用的正方形头像。",
        "CharacterMap" to "地图行动条与倒计时提示使用的像素小头像。",
        "InGameCharacter" to "对局内左下角 / 阵营 HUD 展示的角色立绘。",
        "InGameCharacterSFW" to "开启 SFW 时替代 HUD 角色图使用。",
        "RolePhoto" to "选人列表与卡片槽位使用的竖向缩略图。",
        "SfwRolePhoto" to "开启 SFW 时替代角色缩略图使用。",
        "CharacterReady" to "准备大厅与匹配确认界面展示的竖幅角色图。",
        "SfwCharacterReady" to "开启 SFW 时替代准备界面图使用。",
        "CharacterThin" to "房间右侧或紧凑列表使用的窄幅竖条图。",
        "SfwCharacterThin" to "开启 SFW 时替代窄幅角色图使用。",
        "LandIcon" to "角色专属地块或地图标记使用的圆形/方形徽章。",
        "Bust0" to "战斗对拍与技能特写使用的半身图 1。",
        "Bust1" to "战斗受击或第二阶段特写使用的半身图 2。",
        "SfwBust0" to "开启 SFW 时替代战斗半身图 1 使用。",
        "SfwBust1" to "开启 SFW 时替代战斗半身图 2 使用。",
    )
    val Actions = listOf(
        "Idle" to "待机", "Walk" to "正面行走", "Walk-back" to "背面行走", "Show" to "登场展示", "Talent" to "技能释放",
        "Hit" to "受击", "Hit-01" to "受击 1", "Hit-02" to "受击 2", "Cheer" to "欢呼", "Cry" to "哭泣", "Die" to "倒下",
        "Eat" to "进食", "Hospitalized" to "住院", "Vomit" to "呕吐", "Lose" to "失败", "Electricshock" to "触电",
    )

    fun slotLabel(slot: String): String = SlotLabels[slot] ?: run {
        val asset = slot.removePrefix("asset:")
        when {
            asset.startsWith("UT_AccountBackground_") -> "账号背景"
            asset.startsWith("UT_Item_AccountBackground_") -> "背景物品图标"
            asset.startsWith("UT_Item_StandingPainting_") -> "立绘物品图标"
            asset.startsWith("UT_Hero_LevelUp_") -> "升级立绘"
            asset.startsWith("UT_Hero_Story_") -> "剧情立绘"
            else -> asset
        }
    }

    fun actionLabel(action: String): String = Actions.firstOrNull { it.first == action }?.second ?: action

    // ---------------------------------------------------------------- 解析

    fun parseScheme(text: String?): CharacterScheme {
        val root = CustomJson.parse(text) ?: error("方案清单不是有效 JSON")
        return CharacterScheme(
            id = root.text("id"),
            name = root.text("name"),
            author = root.text("author"),
            description = root.text("description"),
            rules = root.list("rules").map { element ->
                val rule = element as? JsonObject ?: error("规则为空")
                CharacterBinding(rule.text("id"), rule.integer("heroId").toInt(), rule.integer("targetSkinItemId").toInt(),
                    rule.integer("officialSourceSkinItemId").toInt(), rule.text("customPackageId"))
            },
            schemaVersion = root.integer("schemaVersion", 1).toInt(),
        )
    }

    fun parseManifest(text: String?): CharacterManifest {
        val root = CustomJson.parse(text) ?: error("皮肤清单不是有效 JSON")
        val animations = root.child("animations")?.mapNotNull { (key, value) ->
            val a = value as? JsonObject ?: return@mapNotNull null
            key to CharacterAnimation(
                frames = a.list("frames").mapNotNull { (it as? JsonPrimitive)?.content },
                durationsMs = a.list("durationsMs").mapNotNull { (it as? JsonPrimitive)?.content?.toDoubleOrNull()?.toInt() },
                fps = a.decimal("fps", 15.0).toFloat(),
                loop = a.flag("loop", true),
            )
        }?.toMap().orEmpty()
        val layout = root.child("layout")
        return CharacterManifest(
            id = root.text("id"),
            name = root.text("name"),
            heroId = root.integer("heroId").toInt(),
            skinItemId = root.integer("skinItemId").toInt(),
            author = root.text("author"),
            description = root.text("description"),
            images = root.stringMap("images"),
            texts = root.stringMap("texts"),
            animations = animations,
            spriteMappings = root.stringMap("spriteMappings"),
            useOriginalSpriteLayout = root.flag("useOriginalSpriteLayout", false),
            layout = if (layout == null) CharacterLayout() else CharacterLayout(
                layout.decimal("pivotX", 0.5).toFloat(), layout.decimal("pivotY", 0.1).toFloat(), layout.decimal("pixelsPerUnit", 100.0).toFloat(),
                layout.decimal("scale", 1.0).toFloat(), layout.decimal("hudScale", 1.0).toFloat(),
                layout.decimal("hudOffsetX", 0.0).toFloat(), layout.decimal("hudOffsetY", 0.0).toFloat(),
            ),
            media = root.stringMap("media"),
            schemaVersion = root.integer("schemaVersion", 1).toInt(),
        )
    }

    fun parseSettings(text: String?): Triple<Boolean, String, List<String>> {
        val root = CustomJson.parse(text) ?: return Triple(true, "", emptyList())
        return Triple(root.flag("enabled", true), root.text("activeSchemeId"), root.list("activePackages").mapNotNull { (it as? JsonPrimitive)?.content })
    }

    // ---------------------------------------------------------------- 写出

    fun serialize(scheme: CharacterScheme): String = CustomJson.write(buildJsonObject {
        put("SchemaVersion", scheme.schemaVersion)
        put("Id", scheme.id); put("Name", scheme.name); put("Author", scheme.author); put("Description", scheme.description)
        put("Rules", buildJsonArray {
            for (rule in scheme.rules) add(buildJsonObject {
                put("Id", rule.id); put("HeroId", rule.heroId); put("TargetSkinItemId", rule.targetSkinItemId)
                put("OfficialSourceSkinItemId", rule.officialSourceSkinItemId); put("CustomPackageId", rule.customPackageId)
            })
        })
    })

    fun serialize(m: CharacterManifest): String = CustomJson.write(buildJsonObject {
        put("SchemaVersion", m.schemaVersion)
        put("Id", m.id); put("Name", m.name); put("Author", m.author); put("Description", m.description)
        put("HeroId", m.heroId); put("SkinItemId", m.skinItemId)
        put("Images", stringObject(m.images)); put("Texts", stringObject(m.texts))
        put("Animations", buildJsonObject {
            for ((key, a) in m.animations) put(key, buildJsonObject {
                put("Frames", buildJsonArray { a.frames.forEach { add(JsonPrimitive(it)) } })
                put("DurationsMs", buildJsonArray { a.durationsMs.forEach { add(JsonPrimitive(it)) } })
                put("Fps", JsonPrimitive(a.fps.toDouble())); put("Loop", a.loop)
            })
        })
        put("SpriteMappings", stringObject(m.spriteMappings))
        put("UseOriginalSpriteLayout", m.useOriginalSpriteLayout)
        put("Layout", buildJsonObject {
            put("PivotX", m.layout.pivotX.toDouble()); put("PivotY", m.layout.pivotY.toDouble()); put("PixelsPerUnit", m.layout.pixelsPerUnit.toDouble())
            put("Scale", m.layout.scale.toDouble()); put("HudScale", m.layout.hudScale.toDouble())
            put("HudOffsetX", m.layout.hudOffsetX.toDouble()); put("HudOffsetY", m.layout.hudOffsetY.toDouble())
        })
        put("Media", stringObject(m.media))
    })

    /** CharacterSkinMod 的 `config.json`：只改启用字段，保留模组写进去的 `_comments`。 */
    fun serializeSettings(raw: String?, enabled: Boolean, activeSchemeId: String, activePackages: List<String>): String {
        val existing = CustomJson.parse(raw)
        return CustomJson.write(buildJsonObject {
            put("Enabled", enabled)
            put("ActiveSchemeId", activeSchemeId)
            put("ActivePackages", buildJsonArray { activePackages.forEach { add(JsonPrimitive(it)) } })
            existing?.forEach { (key, value) ->
                if (key.lowercase() !in setOf("enabled", "activeschemeid", "activepackages")) put(key, value)
            }
        })
    }

    private fun stringObject(map: Map<String, String>) = JsonObject(map.mapValues { JsonPrimitive(it.value) })

    // ---------------------------------------------------------------- 校验（与运行时一致，模组遇到不合规的方案会整套拒绝）

    fun validate(scheme: CharacterScheme) {
        require(scheme.schemaVersion == 1) { "不支持的皮肤方案版本" }
        SafePaths.requireId(scheme.id, "方案标识")
        val ids = HashSet<String>()
        val targets = HashSet<String>()
        for (rule in scheme.rules) {
            SafePaths.requireId(rule.id, "规则标识")
            require(ids.add(rule.id.lowercase())) { "规则标识重复: ${rule.id}" }
            require(rule.heroId > 0 && rule.targetSkinItemId >= 0 && rule.officialSourceSkinItemId >= 0) { "规则角色或皮肤 ID 无效" }
            if (rule.customPackageId.isNotEmpty()) SafePaths.requireId(rule.customPackageId, "皮肤包标识")
            require(rule.officialSourceSkinItemId != 0 || rule.customPackageId.isNotEmpty()) { "每条规则至少需要一种资源来源（官方皮肤或自定义皮肤包）" }
            require(targets.add("${rule.heroId}:${rule.targetSkinItemId}")) { "这个人物的同一款原皮肤已经配置过了，请编辑原来那一条。" }
        }
    }

    /** 角色名、地图头像与 `asset:` 资源在同一方案的多条规则之间不能不同。 */
    fun validateShared(scheme: CharacterScheme, packages: Map<String, CharacterManifest>) {
        validate(scheme)
        val values = HashMap<String, String>()
        for (rule in scheme.rules) {
            if (rule.customPackageId.isEmpty()) continue
            val pkg = packages.entries.firstOrNull { it.key.equals(rule.customPackageId, true) }?.value ?: error("方案缺少自定义包: ${rule.customPackageId}")
            require(pkg.heroId == rule.heroId) { "自定义包与规则角色不匹配: ${rule.customPackageId}" }
            for ((slot, path) in pkg.images) {
                val key = when {
                    slot == "CharacterMap" -> "hero:${rule.heroId}:CharacterMap"
                    slot.startsWith("asset:") -> slot
                    else -> null
                } ?: continue
                val value = rule.customPackageId.lowercase() + "/" + path.replace('\\', '/').lowercase()
                values[key]?.let { require(it == value) { "方案共享图片冲突: $key（同一角色的多条规则要指向同一份地图头像）" } }
                values[key] = value
            }
            for ((slot, text) in pkg.texts) {
                if (slot == "SkinLong" || slot == "SkinShort") continue
                val key = "hero:${rule.heroId}:$slot"
                values[key]?.let { require(it == text) { "方案共享文案冲突: ${slotLabel(slot)}（同一角色的多条规则文案必须一致）" } }
                values[key] = text
            }
        }
    }

    fun validate(m: CharacterManifest) {
        require(m.schemaVersion == 1) { "不支持的角色皮肤格式版本" }
        SafePaths.requireId(m.id, "皮肤包标识")
        require(m.heroId > 0 && m.skinItemId >= 0) { "角色或原皮肤 ID 无效" }
        val l = m.layout
        require(l.pivotX in 0f..1f && l.pivotY in 0f..1f && l.pixelsPerUnit in 1f..10000f && l.scale in 0.01f..20f && l.hudScale in 0.01f..20f &&
            l.hudOffsetX.isFinite() && l.hudOffsetY.isFinite()) { "锚点、缩放或 PPU 超出允许范围" }
        for ((slot, path) in m.images) {
            require(slot in ImageSlots || slot.startsWith("asset:")) { "未知图片槽位: $slot" }
            checkImage(path)
        }
        for ((slot, value) in m.texts) require(slot in TextSlots && value.length <= 32000) { "文案槽位或长度无效: $slot" }
        var total = 0
        for ((key, a) in m.animations) {
            require(key.isNotBlank() && a.frames.isNotEmpty() && a.frames.size <= 2000 && a.fps in 1f..120f) { "动作帧或帧率无效: $key" }
            require(a.durationsMs.isEmpty() || a.durationsMs.size == a.frames.size) { "每帧时长数量与帧数不一致" }
            require(a.durationsMs.all { it in 1..60000 }) { "帧时长无效" }
            a.frames.forEach(::checkImage)
            total += a.frames.size
        }
        require(total <= 10000) { "皮肤动画总帧数超过 10000" }
        m.spriteMappings.values.forEach(::checkImage)
        m.media.values.forEach { SafePaths.relative(it) }
    }

    private fun checkImage(path: String) {
        SafePaths.relative(path)
        val ext = path.substringAfterLast('.', "").lowercase()
        require(ext == "png" || ext == "jpg" || ext == "jpeg") { "图片必须是 PNG/JPG：$path" }
    }

}
