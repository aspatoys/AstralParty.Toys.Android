package com.hiynet.aspatoys.data.custom

import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.data.mods.ModConfigText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * 自定义页（音效 / 战损立绘 / 角色）共用的 JSON 小工具。
 *
 * 这些文件由 Win 版 Toys、模组本身与玩家手改共同维护：Win 版写 PascalCase，模组和手改常是 camelCase，
 * 运行时（CesiumJson）按名称忽略大小写读取。所以这里读字段一律忽略大小写，写回时沿用 Win 版的写法。
 */
object CustomJson {
    /** 写给模组读的 JSON：缩进两格、不转义中文（与 Win 版 `UnsafeRelaxedJsonEscaping` 一致）。 */
    val Pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun parse(text: String?): JsonObject? = parseJsonObjectOrNull(text)

    fun write(value: JsonElement): String = Pretty.encodeToString(JsonElement.serializer(), value) + "\n"

    /**
     * 原地改玩家配置的若干顶层字段，保留注释、`_comments` 与其余字段；缺的字段插到对象开头。
     * [updates] 的值是 JSON 字面量（字符串要自己带引号，见 [ModConfigText.quote]）。
     * 原文损坏时抛异常，绝不覆盖坏文件。
     */
    fun patchConfig(raw: String?, updates: Map<String, String>, what: String): String {
        var result = if (raw.isNullOrBlank()) "{\n}\n" else raw
        val parsed = parse(result) ?: error("$what 配置不是有效 JSON，已保留原文件。")
        for ((key, value) in updates) {
            val existing = parsed.keys.firstOrNull { it.equals(key, ignoreCase = true) }
            result = if (existing != null) {
                ModConfigText.patchValue(result, existing, value)
                    ?: if (parse(result)?.get(existing)?.toString() == value) result else error("无法安全修改 $what 配置字段：$key")
            } else {
                val at = result.indexOf('{') + 1
                val empty = parse(result)!!.isEmpty()
                result.substring(0, at) + "\n  \"$key\": $value" + (if (empty) "\n" else ",") + result.substring(at)
            }
        }
        check(parse(result) != null) { "$what 配置修改后无法解析，已放弃写入。" }
        return result
    }

    fun number(value: Double): String =
        if (value == Math.floor(value) && !value.isInfinite() && kotlin.math.abs(value) < 1e15) "${value.toLong()}.0" else value.toString()
}

/** 忽略大小写取字段。 */
fun JsonObject.field(key: String): JsonElement? = this[key] ?: entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value

fun JsonObject.text(key: String, fallback: String = ""): String =
    (field(key) as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content ?: fallback

fun JsonObject.integer(key: String, fallback: Long = 0): Long {
    val primitive = field(key) as? JsonPrimitive ?: return fallback
    return primitive.longOrNull ?: primitive.doubleOrNull?.toLong() ?: primitive.content.trim().toLongOrNull() ?: fallback
}

fun JsonObject.decimal(key: String, fallback: Double = 0.0): Double {
    val primitive = field(key) as? JsonPrimitive ?: return fallback
    return primitive.doubleOrNull ?: primitive.content.trim().toDoubleOrNull() ?: fallback
}

fun JsonObject.flag(key: String, fallback: Boolean): Boolean {
    val primitive = field(key) as? JsonPrimitive ?: return fallback
    return primitive.booleanOrNull ?: when (primitive.content.trim().lowercase()) { "true", "1" -> true; "false", "0" -> false; else -> fallback }
}

fun JsonObject.list(key: String): List<JsonElement> = (field(key) as? JsonArray).orEmpty()

fun JsonObject.child(key: String): JsonObject? = field(key) as? JsonObject

/** 字符串字典（`Images` / `Texts` 之类）；非字符串值忽略。 */
fun JsonObject.stringMap(key: String): Map<String, String> =
    child(key)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content } }?.toMap().orEmpty()

/** 加载器目录里的相对路径：拒绝绝对路径、盘符、`.`/`..` 与空段（与 CharacterSkinRules.SafePath 一致）。 */
object SafePaths {
    fun relative(value: String): String {
        val normalized = value.trim().replace('\\', '/')
        require(normalized.isNotEmpty() && !normalized.startsWith('/') && ':' !in normalized) { "路径必须位于方案目录内：$value" }
        require(normalized.split('/').none { it.isEmpty() || it == "." || it == ".." }) { "路径包含无效目录：$value" }
        return normalized
    }

    fun isSafe(value: String): Boolean = runCatching { relative(value) }.isSuccess

    /** 1～80 个字母、数字、下划线或短横线（角色方案/皮肤包/规则标识）。 */
    private val Id = Regex("^[A-Za-z0-9_-]{1,80}$")
    fun validId(id: String): Boolean = Id.matches(id)
    fun requireId(id: String, what: String = "标识") = require(validId(id)) { "${what}必须是 1～80 个字母、数字、下划线或短横线" }
}
