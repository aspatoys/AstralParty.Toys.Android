package com.hiynet.aspatoys.data.contentpatcher

import com.hiynet.aspatoys.data.custom.ModLocation
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/** Content Patcher 单个内容包的 `manifest.json` 元数据（与桌面版字段完全对齐）。 */
data class ContentPackManifest(
    val format: String = "1.0",
    val id: String = "",
    val name: String = "",
    val author: String = "",
    val version: String = "1.0.0",
    val description: String = "",
    val license: String = "",
    val minimumSdkVersion: String = "",
    val dependencies: List<String> = emptyList(),
    val configSchema: Map<String, ConfigSchemaEntry> = emptyMap(),
)

data class ConfigSchemaEntry(
    val allowValues: List<String> = emptyList(),
    val defaultValue: String = "",
    val description: String = "",
    val allowBlank: Boolean = false,
    val allowMultiple: Boolean = false,
)

/** Content Patcher `content.json` 的单条补丁规则。 */
data class ContentPatchEntry(
    val logName: String = "",
    val action: String = "Load",
    val target: String = "",
    val fromFile: String = "",
    val enabled: Boolean = true,
    val fullCard: Boolean = false,
    val channel: String = "",
    val volume: Float? = null,
    val loop: Boolean? = null,
    val atlasFile: String = "",
    val atlasData: String = "",
    val fps: Float? = null,
    val pixelsPerUnit: Float? = null,
    val scale: Float? = null,
    val whenConditions: Map<String, String> = emptyMap(),
    /** 保留桌面版其它高级字段（如 Frames/Cols/Rows/PivotX/FromArea/ToArea/PatchMode/Entries），编辑卡面或音效时不丢数据。 */
    val extraFields: Map<String, JsonElement> = emptyMap(),
)

data class ContentPatchDocument(
    val format: String = "1.0",
    val dynamicTokens: JsonArray = JsonArray(emptyList()),
    val changes: List<ContentPatchEntry> = emptyList(),
)

/** 内容包列表项摘要。 */
data class ContentPackSummary(
    val folderName: String,
    val id: String,
    val name: String,
    val author: String = "",
    val version: String = "1.0.0",
    val description: String = "",
    val license: String = "",
    val enabled: Boolean = true,
    val totalRules: Int = 0,
    val cardRules: Int = 0,
    val characterRules: Int = 0,
    val audioRules: Int = 0,
    val videoRules: Int = 0,
    val otherRules: Int = 0,
    val configSchema: Map<String, ConfigSchemaEntry> = emptyMap(),
    val packOptions: Map<String, String> = emptyMap(),
    val error: String? = null,
)

/** `mods/ContentPatcherMod/config.json` 与模组安装状态。 */
data class ContentPatcherSettings(
    val mod: ModLocation,
    val enabled: Boolean = true,
    val fixCharacterFlicker: Boolean = true,
    val enableUsmCardVideos: Boolean = true,
    val debugLogging: Boolean = false,
    val disabledPacks: List<String> = emptyList(),
    val packOptions: Map<String, Map<String, String>> = emptyMap(),
)

/** 可一键转换为 Content Patcher 内容包的旧版资产。 */
data class LegacyMigrationCandidate(
    val kind: Kind,
    val id: String,
    val name: String,
    val detail: String,
    val fromLocalCardStore: Boolean = false,
) {
    enum class Kind(val label: String) {
        CARD("旧卡面方案"),
        AUDIO("旧音效方案"),
        CHARACTER("旧角色皮肤包"),
    }
}
