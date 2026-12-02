package com.hiynet.aspatoys.data.characters

import com.hiynet.aspatoys.data.custom.child
import com.hiynet.aspatoys.data.custom.flag
import com.hiynet.aspatoys.data.custom.integer
import com.hiynet.aspatoys.data.custom.list
import com.hiynet.aspatoys.data.custom.text
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * 角色与皮肤目录（打包在 `assets/characters/catalog.json`）。
 *
 * 由 Win 版同一份游戏配表（Character / Skin / Item 及其文本表）离线生成：
 * 每张皮肤带 ItemID、所属角色，以及每个图片槽位对应的游戏资源名与原版像素尺寸，
 * 角色皮肤编辑按这个尺寸裁图，战损立绘用它给皮肤文件夹起名、分组。
 */
class CharacterCatalog(val heroes: List<Hero>, val skins: List<Skin>) {
    data class Hero(val id: Int, val name: String)
    data class SlotSize(val asset: String, val width: Int, val height: Int) { val verified get() = width > 0 && height > 0 }
    data class Skin(val heroId: Int, val itemId: Int, val name: String, val isDefault: Boolean, val slots: Map<String, SlotSize>)

    private val heroById = heroes.associateBy { it.id }
    private val skinById = skins.associateBy { it.itemId }

    fun hero(id: Int): Hero? = heroById[id]
    fun heroName(id: Int): String = heroById[id]?.name?.ifBlank { null } ?: "角色 $id"
    fun skin(itemId: Int): Skin? = skinById[itemId]
    fun skinsOf(heroId: Int): List<Skin> = skins.filter { it.heroId == heroId }

    /** 某个角色皮肤槽位的原版尺寸；目标是「全部皮肤」（0）时取该角色第一张皮肤。 */
    fun slotSize(heroId: Int, skinItemId: Int, slot: String): SlotSize? {
        val skin = if (skinItemId != 0) skinById[skinItemId] else skins.firstOrNull { it.heroId == heroId }
        return skin?.takeIf { it.heroId == heroId }?.slots?.get(slot)
    }

    fun skinLabel(itemId: Int): String = when (itemId) {
        0 -> "全部皮肤"
        else -> skinById[itemId]?.name ?: "皮肤 $itemId"
    }

    companion object {
        val Empty = CharacterCatalog(emptyList(), emptyList())

        fun parse(text: String): CharacterCatalog {
            val root = Json.parseToJsonElement(text) as? JsonObject ?: return Empty
            val heroes = root.list("heroes").mapNotNull { it as? JsonObject }.map { Hero(it.integer("id").toInt(), it.text("name")) }
            val skins = root.list("skins").mapNotNull { it as? JsonObject }.map { skin ->
                val slots = skin.child("slots")?.mapNotNull { (slot, value) ->
                    (value as? JsonObject)?.let { slot to SlotSize(it.text("asset"), it.integer("w").toInt(), it.integer("h").toInt()) }
                }?.toMap().orEmpty()
                Skin(skin.integer("heroId").toInt(), skin.integer("itemId").toInt(), skin.text("name"), skin.flag("isDefault", false), slots)
            }
            return CharacterCatalog(heroes, skins)
        }
    }
}
