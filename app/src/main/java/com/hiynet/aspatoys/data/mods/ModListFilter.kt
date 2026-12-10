package com.hiynet.aspatoys.data.mods

/** 已装模组列表的排序方式；再次点击当前选中项可翻转升降序。 */
enum class ModSort(val label: String, val defaultAscending: Boolean) {
    /** 按显示名称排序（默认 A → Z）。 */
    NAME("名称", defaultAscending = true),

    /** 按模组 DLL 修改/安装时间排序（默认最新在前）。 */
    TIME("时间", defaultAscending = false),

    /** 按启用状态排序（默认已启用在前）。 */
    STATUS("启用状态", defaultAscending = false),
}

/** 模组列表的纯内存搜索与排序逻辑（供界面和单元测试共用）。 */
object ModListFilter {
    fun apply(
        entries: List<ModEntry>,
        query: String,
        sort: ModSort,
        ascending: Boolean = sort.defaultAscending,
    ): List<ModEntry> {
        val terms = query.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .map { it.lowercase() }

        val filtered = if (terms.isEmpty()) {
            entries
        } else {
            entries.filter { entry -> matches(entry, terms) }
        }

        val comparator = when (sort) {
            ModSort.NAME -> nameComparator(ascending)
            ModSort.TIME -> timeComparator(ascending)
            ModSort.STATUS -> statusComparator(ascending)
        }
        return filtered.sortedWith(comparator)
    }

    private fun matches(entry: ModEntry, terms: List<String>): Boolean {
        val haystack = buildString {
            append(entry.shownName).append('\n')
            append(entry.name).append('\n')
            append(entry.id).append('\n')
            append(entry.author).append('\n')
            append(entry.description)
        }.lowercase()
        return terms.all { it in haystack }
    }

    private fun nameComparator(ascending: Boolean): Comparator<ModEntry> = Comparator { a, b ->
        val primary = a.shownName.lowercase().compareTo(b.shownName.lowercase())
        val ordered = if (primary != 0) primary else a.name.lowercase().compareTo(b.name.lowercase())
        if (ascending) ordered else -ordered
    }

    private fun timeComparator(ascending: Boolean): Comparator<ModEntry> = Comparator { a, b ->
        val aKnown = a.modifiedEpochMs > 0L
        val bKnown = b.modifiedEpochMs > 0L
        val timeCmp = when {
            aKnown && !bKnown -> -1
            !aKnown && bKnown -> 1
            !aKnown && !bKnown -> 0
            ascending -> a.modifiedEpochMs.compareTo(b.modifiedEpochMs)
            else -> b.modifiedEpochMs.compareTo(a.modifiedEpochMs)
        }
        if (timeCmp != 0) timeCmp else nameComparator(ascending = true).compare(a, b)
    }

    private fun statusComparator(ascending: Boolean): Comparator<ModEntry> = Comparator { a, b ->
        val aRank = if (a.enabled) 1 else 0
        val bRank = if (b.enabled) 1 else 0
        val statusCmp = if (ascending) aRank.compareTo(bRank) else bRank.compareTo(aRank)
        if (statusCmp != 0) statusCmp else nameComparator(ascending = true).compare(a, b)
    }
}
