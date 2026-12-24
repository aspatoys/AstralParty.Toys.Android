package com.hiynet.aspatoys.ui.market

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.core.HttpCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 服务端的一页。[last] 表示后面没有了。 */
internal class FeedPage<T>(val items: List<T>, val total: Int, val last: Boolean)

/**
 * 滚动到底自动加载的列表。[K] 是筛选条件，[T] 是条目。只在主线程上用。
 *
 * 换条件时取消旧请求并清空，旧结果不会混进新列表；条目按 [idOf] 去重，
 * 翻页期间服务端排序变了也不会出现两行一样的。
 *
 * @param onPage 第一页或下一页到了，参数是这次新增的条目。
 */
internal class PagedFeed<K : Any, T : Any>(
    private val scope: CoroutineScope,
    private val idOf: (T) -> String,
    private val describe: (Exception) -> String,
    private val fetch: suspend (key: K, page: Int, cancellation: HttpCancellation) -> FeedPage<T>,
    private val onPage: (first: Boolean, added: List<T>) -> Unit = { _, _ -> },
) {
    var key: K? = null
        private set

    var items by mutableStateOf<List<T>>(emptyList())
        private set

    var total by mutableStateOf(0)
        private set

    /** 已经加载到第几页，0 表示还没有。 */
    var page by mutableStateOf(0)
        private set

    var loading by mutableStateOf(false)
        private set

    var loadingMore by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    private var last by mutableStateOf(false)
    private var job: Job? = null
    private var request: HttpCancellation? = null

    /** 可以自动加载下一页。上次失败后要用户点重试，不自己反复请求。 */
    val canLoadMore: Boolean get() = page > 0 && !last && !loading && !loadingMore && error == null

    /** 全部加载完了。 */
    val finished: Boolean get() = page > 0 && last

    /** 按 [next] 从头加载；条件没变时保留现有内容，等新的一页到了再换。 */
    fun load(next: K) {
        if (next != key) clear()
        key = next
        run(1)
    }

    /** 条件变了、还没加载过或者上次没成功时才加载。 */
    fun ensure(next: K) {
        if (next != key || (page == 0 && !loading)) load(next)
    }

    fun loadMore() {
        if (canLoadMore) run(page + 1)
    }

    /** 失败的是哪一页就重试哪一页。 */
    fun retry() {
        if (error == null || key == null) return
        run(if (retryFirst) 1 else page + 1)
    }

    /** 失败的是第一页（含下拉刷新）。 */
    var retryFirst by mutableStateOf(false)
        private set

    fun clear() {
        stop()
        key = null
        items = emptyList()
        total = 0
        page = 0
        last = false
        error = null
    }

    private fun stop() {
        request?.cancel()
        job?.cancel()
        request = null
        job = null
        loading = false
        loadingMore = false
    }

    private fun run(number: Int) {
        val current = key ?: return
        stop()
        val first = number == 1
        if (first) loading = true else loadingMore = true
        error = null
        val token = HttpCancellation()
        request = token
        job = scope.launch {
            try {
                val result = fetch(current, number, token)
                if (request !== token) return@launch
                val known = if (first) mutableSetOf() else items.mapTo(mutableSetOf(), idOf)
                val added = result.items.filter { known.add(idOf(it)) }
                items = if (first) added else items + added
                total = result.total
                page = number
                // 服务端给空页也算到底，避免总数和实际条数对不上时一直请求。
                last = result.last || result.items.isEmpty()
                onPage(first, added)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (request !== token) return@launch
                retryFirst = first
                error = describe(failure)
            } finally {
                if (request === token) {
                    request = null
                    loading = false
                    loadingMore = false
                }
            }
        }
    }
}

/**
 * 市场列表的顺序：置顶的在前（保持 [pinned] 的顺序），其余按服务端的顺序，任何 ID 只出现一次。
 *
 * [pinned] 里还没翻到的条目从 [extra]（完整目录）里取；都没有就先不显示。
 */
internal fun <T> arrange(items: List<T>, pinned: List<String>, idOf: (T) -> String, extra: Map<String, T> = emptyMap()): List<T> {
    if (pinned.isEmpty() || items.isEmpty()) return items
    val loaded = items.associateBy(idOf)
    val top = pinned.distinct().mapNotNull { id -> loaded[id] ?: extra[id] }
    val topIds = top.mapTo(mutableSetOf(), idOf)
    return top + items.filter { idOf(it) !in topIds }
}
