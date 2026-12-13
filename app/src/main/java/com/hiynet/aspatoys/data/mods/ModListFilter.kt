package com.hiynet.aspatoys.data.mods

import java.text.Collator
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 已装模组列表的排序方式；再次点击当前选中项可翻转升降序。 */
enum class ModSort(val label: String, val defaultAscending: Boolean) {
    /** 按显示名称拼音排序（默认 A → Z）。 */
    NAME("名称", defaultAscending = true),

    /** 按模组 DLL 修改/安装时间排序（默认最新在前）。 */
    TIME("时间", defaultAscending = false),

    /** 按启用状态排序（默认已启用在前）。 */
    STATUS("启用状态", defaultAscending = false),
}

/** 模组列表的纯内存搜索、排序与快速索引分组逻辑（供界面和单元测试共用）。 */
object ModListFilter {
    private val yearMonthFmt = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)

    /**
     * 中文拼音排序器与首字母提取器：
     * - Android 设备上优先使用系统原生 `android.icu.text.AlphabeticIndex` + `android.icu.text.Collator`；
     * - 纯 JVM 单元测试环境自动回退到 JDK `java.text.Collator(SIMPLIFIED_CHINESE)` 与 23 个拼音首字边界表。
     */
    private object PinyinSupport {
        private val jdkCollator: Collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply {
            strength = Collator.PRIMARY
        }

        // GB2312 一级常用汉字拼音首字边界（不含 I / U / V，共 23 组）。
        private val anchors: List<Pair<Char, String>> = listOf(
            'A' to "啊", 'B' to "芭", 'C' to "擦", 'D' to "搭", 'E' to "蛾",
            'F' to "发", 'G' to "噶", 'H' to "哈", 'J' to "击", 'K' to "喀",
            'L' to "垃", 'M' to "妈", 'N' to "拿", 'O' to "哦", 'P' to "啪",
            'Q' to "期", 'R' to "然", 'S' to "撒", 'T' to "塌", 'W' to "挖",
            'X' to "昔", 'Y' to "压", 'Z' to "匝",
        )

        private val icuCollator: Any? by lazy {
            runCatching {
                val uLocaleCls = Class.forName("android.icu.util.ULocale")
                val zhLocale = uLocaleCls.getField("SIMPLIFIED_CHINESE").get(null)
                val colCls = Class.forName("android.icu.text.Collator")
                colCls.getMethod("getInstance", uLocaleCls).invoke(null, zhLocale)
            }.getOrNull()
        }

        private val icuCompareMethod by lazy {
            runCatching {
                icuCollator?.javaClass?.getMethod("compare", String::class.java, String::class.java)
            }.getOrNull()
        }

        private val icuImmutableIndex: Any? by lazy {
            runCatching {
                val idxCls = Class.forName("android.icu.text.AlphabeticIndex")
                val idx = idxCls.getConstructor(Locale::class.java).newInstance(Locale.SIMPLIFIED_CHINESE)
                idxCls.getMethod("buildImmutableIndex").invoke(idx)
            }.getOrNull()
        }

        private val icuGetBucketIndex by lazy {
            runCatching {
                icuImmutableIndex?.javaClass?.getMethod("getBucketIndex", CharSequence::class.java)
            }.getOrNull()
        }

        private val icuGetBucket by lazy {
            runCatching {
                icuImmutableIndex?.javaClass?.getMethod("getBucket", Int::class.javaPrimitiveType)
            }.getOrNull()
        }

        fun compareText(a: String, b: String): Int {
            val icu = icuCollator
            val cmp = icuCompareMethod
            if (icu != null && cmp != null) {
                runCatching { return (cmp.invoke(icu, a, b) as Int) }
            }
            return synchronized(jdkCollator) { jdkCollator.compare(a, b) }
        }

        fun initialBucket(text: String): String {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return "#"
            val first = trimmed[0]
            if (first in 'A'..'Z') return first.toString()
            if (first in 'a'..'z') return first.uppercaseChar().toString()
            if (first.code < 128) return "#"

            // Android 设备：优先用 ICU AlphabeticIndex（覆盖简繁体全部常用汉字）
            val imm = icuImmutableIndex
            val getIdx = icuGetBucketIndex
            val getBucket = icuGetBucket
            if (imm != null && getIdx != null && getBucket != null) {
                runCatching {
                    val idx = getIdx.invoke(imm, trimmed) as Int
                    val bucket = getBucket.invoke(imm, idx)
                    val label = bucket?.javaClass?.getMethod("getLabel")?.invoke(bucket) as? String
                    if (!label.isNullOrEmpty() && label.length == 1 && label[0] in 'A'..'Z') {
                        return label
                    }
                }
            }

            // JVM / 兜底：使用 JDK 简体中文 Collator 二分/线性匹配拼音首字锚点
            val head = trimmed.substring(0, 1)
            synchronized(jdkCollator) {
                if (jdkCollator.compare(head, anchors.first().second) < 0) return "#"
                for (i in anchors.indices.reversed()) {
                    if (jdkCollator.compare(head, anchors[i].second) >= 0) {
                        return anchors[i].first.toString()
                    }
                }
            }
            return "#"
        }
    }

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

    /** 计算模组在当前排序条件下的快速滑动索引标签（用于右侧快滑气泡展示）。 */
    fun indexLabel(
        entry: ModEntry,
        sort: ModSort,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String = when (sort) {
        ModSort.NAME -> nameBucket(entry)
        ModSort.STATUS -> if (entry.enabled) "已启用" else "已停用"
        ModSort.TIME -> timeBucket(entry.modifiedEpochMs, nowMs, zone)
    }

    internal fun nameBucket(entry: ModEntry): String {
        val bucket = PinyinSupport.initialBucket(entry.shownName)
        return if (bucket != "#") bucket else PinyinSupport.initialBucket(entry.name)
    }

    internal fun timeBucket(
        modifiedEpochMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (modifiedEpochMs <= 0L) return "未知"
        val nowDate = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val modDate = Instant.ofEpochMilli(modifiedEpochMs).atZone(zone).toLocalDate()
        return when {
            !modDate.isBefore(nowDate) -> "今天"
            !modDate.isBefore(nowDate.minusDays(6)) -> "7 天内"
            modDate.year == nowDate.year && modDate.month == nowDate.month -> "本月"
            else -> yearMonthFmt.format(modDate)
        }
    }

    private fun bucketOrder(bucket: String): Int =
        if (bucket.length == 1 && bucket[0] in 'A'..'Z') bucket[0] - 'A' else 26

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
        val bucketCmp = bucketOrder(nameBucket(a)).compareTo(bucketOrder(nameBucket(b)))
        val primary = if (bucketCmp != 0) bucketCmp else PinyinSupport.compareText(a.shownName.lowercase(), b.shownName.lowercase())
        val secondary = if (primary != 0) primary else a.shownName.lowercase().compareTo(b.shownName.lowercase())
        val ordered = if (secondary != 0) secondary else a.name.lowercase().compareTo(b.name.lowercase())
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
