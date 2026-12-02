package com.hiynet.aspatoys.data.audio

import com.hiynet.aspatoys.data.custom.integer
import com.hiynet.aspatoys.data.custom.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * 游戏音效目录（与 Win 版 `Resources/AudioCatalog.json` 同一份）：每条是一个音效事件，
 * `id` 是游戏配表里的 ConfigId，`name` 是 Wwise 事件名，语音条目带角色与皮肤。
 */
data class AudioCatalogItem(
    val id: Int,
    val name: String,
    val category: String,
    val label: String,
    val characterId: Int = 0,
    val characterName: String = "",
    val skinName: String = "",
    val slotName: String = "",
) {
    val categoryLabel: String get() = AudioCatalog.categoryLabel(category)
}

object AudioCatalog {
    /** 与 Win 版音效页一致的分类顺序与中文名。 */
    val Categories = listOf(
        "UI" to "界面交互",
        "Dice" to "掷骰与地图",
        "Combat" to "战斗对拍",
        "Card" to "卡牌与技能",
        "Voice" to "角色语音",
        "BGM" to "背景音乐",
        "Misc" to "其它特效",
    )

    fun categoryLabel(category: String): String = Categories.firstOrNull { it.first.equals(category, true) }?.second ?: category

    fun parse(text: String): List<AudioCatalogItem> {
        val array = Json.parseToJsonElement(text.trimStart('﻿')) as? JsonArray ?: return emptyList()
        return array.mapNotNull { it as? JsonObject }.mapNotNull { item ->
            val id = item.integer("id").toInt()
            if (id <= 0) return@mapNotNull null
            AudioCatalogItem(
                id = id,
                name = item.text("name"),
                category = item.text("category").ifBlank { "Misc" },
                label = item.text("label").ifBlank { item.text("name") },
                characterId = item.integer("characterId").toInt(),
                characterName = item.text("characterName"),
                skinName = item.text("skinName"),
                slotName = item.text("slotName"),
            )
        }
    }
}
