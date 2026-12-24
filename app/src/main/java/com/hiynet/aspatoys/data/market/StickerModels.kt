package com.hiynet.aspatoys.data.market

import com.hiynet.aspatoys.core.boolean
import com.hiynet.aspatoys.core.int
import com.hiynet.aspatoys.core.objectArray
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import kotlinx.serialization.json.JsonObject

/** 贴纸能贴在哪种条目上。两套接口只差路径和 ID 字段名。 */
enum class StickerKind(val path: String, val idsParameter: String, val idField: String) {
    MOD("mod-stickers", "modIds", "modId"),
    RESOURCE("resource-stickers", "resourceIds", "resourceId");

    companion object {
        /** 服务端一次最多查 100 个条目。 */
        const val MaxBatch = 100
    }
}

/** 一个可以贴贴纸的条目。服务端的 ID 不分大小写，这里统一用小写比较。 */
data class StickerTarget(val kind: StickerKind, val id: String) {
    private val key = id.trim().lowercase()
    override fun equals(other: Any?): Boolean = other is StickerTarget && other.kind == kind && other.key == key
    override fun hashCode(): Int = 31 * kind.hashCode() + key.hashCode()
}

/** 目录里的一张贴纸。 */
data class Sticker(
    val id: String,
    /** 相对路径，例如 `/stickers/101/VEmoji_101_11.webp`。 */
    val imageUrl: String,
    val groupId: String,
    val groupName: String,
    val animated: Boolean,
)

/** 选择器里的一个分类（一个角色），用组里第一张贴纸当缩略图。 */
data class StickerGroup(val id: String, val name: String, val thumbUrl: String)

/** 贴纸目录（`/api/stickers`）。 */
class StickerCatalog(val items: List<Sticker>) {
    val byId: Map<String, Sticker> = items.associateBy { it.id }
    val groups: List<StickerGroup> = items.distinctBy { it.groupId }.map { StickerGroup(it.groupId, it.groupName, it.imageUrl) }

    companion object {
        /** 解析失败，或者里面一张贴纸都没有时返回 null。 */
        fun parse(json: String?): StickerCatalog? {
            val root = parseJsonObjectOrNull(json) ?: return null
            return root.objectArray("items").mapNotNull { item ->
                val id = item.string("stickerId").trim()
                if (id.isEmpty()) return@mapNotNull null
                val group = item.string("groupId").ifBlank { "default" }
                item.int("sortIndex") to Sticker(
                    id = id,
                    imageUrl = item.string("imageUrl"),
                    groupId = group,
                    groupName = item.string("groupName").ifBlank { group },
                    animated = item.string("kind").equals("animated", ignoreCase = true),
                )
            }.sortedBy { it.first }.map { it.second }.distinctBy { it.id }.takeIf { it.isNotEmpty() }?.let(::StickerCatalog)
        }
    }
}

/** 一种贴纸在某个条目上的回应数。 */
data class StickerCount(val stickerId: String, val imageUrl: String, val count: Int, val mine: Boolean)

/** 一个条目当前的全部回应。 */
data class StickerState(val id: String, val stickers: List<StickerCount> = emptyList()) {
    val total: Int get() = stickers.sumOf { it.count }

    fun mine(stickerId: String): Boolean = stickers.any { it.stickerId == stickerId && it.mine }

    /**
     * 把「我是否回应过」改成 [mine]，用于服务端答复之前先显示结果。
     * 已经是这个状态就不变；数量减到 0 时去掉那一枚；新贴的放在最前面，一眼能看到。
     */
    fun with(stickerId: String, imageUrl: String, mine: Boolean): StickerState {
        val current = stickers.firstOrNull { it.stickerId == stickerId }
        if ((current?.mine == true) == mine) return this
        if (current == null) return copy(stickers = listOf(StickerCount(stickerId, imageUrl, 1, true)) + stickers)
        val next = current.copy(count = (current.count + if (mine) 1 else -1).coerceAtLeast(0), mine = mine)
        return copy(stickers = stickers.mapNotNull { if (it !== current) it else next.takeIf { n -> n.count > 0 } })
    }

    /** 数据用自己的，顺序沿用 [shown]，免得点一下整排贴纸重新排队。 */
    fun orderedLike(shown: StickerState?): StickerState {
        if (shown == null) return this
        val order = shown.stickers.withIndex().associate { (index, item) -> item.stickerId to index }
        return copy(stickers = stickers.sortedBy { order[it.stickerId] ?: Int.MAX_VALUE })
    }

    companion object {
        fun parse(root: JsonObject, kind: StickerKind): StickerState = StickerState(
            id = root.string(kind.idField),
            stickers = root.objectArray("stickers").map {
                StickerCount(it.string("stickerId"), it.string("imageUrl"), it.int("count"), it.boolean("reactedByMe"))
            }.filter { it.stickerId.isNotBlank() && it.count > 0 }.distinctBy { it.stickerId },
        )
    }
}

/** 选择器左右滑的分类。 */
sealed interface StickerCategory {
    data object Recent : StickerCategory
    data object Favorites : StickerCategory
    data object All : StickerCategory
    data class Group(val id: String) : StickerCategory
}

/**
 * 选择器里该显示哪些贴纸。
 *
 * 有搜索词时在全部贴纸里找，不受分类限制；多个词要同时满足，能匹配贴纸 ID、角色名、「动图」「静态」。
 */
fun StickerCatalog.filter(
    category: StickerCategory,
    search: String,
    recent: List<String>,
    favorites: List<String>,
): List<Sticker> {
    val words = search.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isNotEmpty()) {
        return items.filter { sticker ->
            val kind = if (sticker.animated) "动图 动画 animated" else "静态 static"
            val text = "${sticker.id} ${sticker.id.replace('_', ' ').replace('-', ' ')} ${sticker.groupId} ${sticker.groupName} $kind".lowercase()
            words.all { it in text }
        }
    }
    return when (category) {
        StickerCategory.All -> items
        StickerCategory.Recent -> recent.mapNotNull(byId::get)
        StickerCategory.Favorites -> favorites.mapNotNull(byId::get)
        is StickerCategory.Group -> items.filter { it.groupId == category.id }
    }
}
