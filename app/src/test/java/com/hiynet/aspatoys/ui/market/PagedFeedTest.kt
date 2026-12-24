package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.core.HttpCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PagedFeedTest {
    private val requested = mutableListOf<String>()
    private val tokens = mutableListOf<HttpCancellation>()
    private val added = mutableListOf<List<String>>()
    private val slow = mutableMapOf<String, Long>()
    private var failing: String? = null
    private val pages = mutableMapOf(
        "a1" to listOf("甲", "乙"), "a2" to listOf("乙", "丙"), "a3" to listOf("丁"),
        "b1" to listOf("子"),
    )

    private fun TestScope.feed(lastPage: Int = 3) = PagedFeed<String, String>(
        scope = this,
        idOf = { it },
        describe = { "失败：${it.message}" },
        fetch = { key, page, token ->
            val name = "$key$page"
            requested += name
            tokens += token
            delay(slow[name] ?: 10)
            if (failing == name) error(name)
            FeedPage(pages[name].orEmpty(), 5, page >= lastPage)
        },
        onPage = { _, items -> added += items },
    )

    @Test
    fun `pages accumulate without duplicates until the end`() = runTest {
        val feed = feed()
        feed.load("a")
        assertFalse(feed.canLoadMore)
        advanceUntilIdle()
        feed.loadMore()
        feed.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("甲", "乙", "丙"), feed.items)
        feed.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("甲", "乙", "丙", "丁"), feed.items)
        assertTrue(feed.finished)
        feed.loadMore()
        advanceUntilIdle()
        assertEquals(listOf("a1", "a2", "a3"), requested)
        assertEquals(listOf(listOf("甲", "乙"), listOf("丙"), listOf("丁")), added)
    }

    @Test
    fun `switching filters cancels and ignores the old request`() = runTest {
        slow["a2"] = 500
        val feed = feed()
        feed.load("a")
        advanceUntilIdle()
        feed.loadMore()
        advanceTimeBy(50)
        feed.load("b")
        assertTrue(feed.items.isEmpty())
        assertTrue(tokens[1].isCancelled)
        advanceUntilIdle()
        assertEquals(listOf("子"), feed.items)
        assertEquals(1, feed.page)
        assertFalse(feed.loadingMore)
    }

    @Test
    fun `refreshing keeps the old rows until the new ones arrive`() = runTest {
        val feed = feed()
        feed.load("a")
        advanceUntilIdle()
        feed.loadMore()
        advanceUntilIdle()
        pages["a1"] = listOf("新")
        feed.load("a")
        assertEquals(3, feed.items.size)
        advanceUntilIdle()
        assertEquals(listOf("新"), feed.items)
    }

    @Test
    fun `a failed page waits for retry and then continues`() = runTest {
        failing = "a2"
        val feed = feed()
        feed.load("a")
        advanceUntilIdle()
        feed.loadMore()
        advanceUntilIdle()
        assertEquals("失败：a2", feed.error)
        assertFalse(feed.retryFirst)
        assertFalse(feed.canLoadMore)
        feed.loadMore()
        advanceUntilIdle()
        assertEquals(2, requested.size)
        failing = null
        feed.retry()
        advanceUntilIdle()
        assertNull(feed.error)
        assertEquals(listOf("甲", "乙", "丙"), feed.items)
    }

    @Test
    fun `an empty page ends the list even if the total disagrees`() = runTest {
        pages["a2"] = emptyList()
        val feed = feed(lastPage = 9)
        feed.load("a")
        advanceUntilIdle()
        feed.loadMore()
        advanceUntilIdle()
        assertTrue(feed.finished)
    }

    @Test
    fun `ensure only loads when something changed`() = runTest {
        val feed = feed()
        feed.ensure("a")
        feed.ensure("a")
        advanceUntilIdle()
        feed.ensure("a")
        advanceUntilIdle()
        assertEquals(listOf("a1"), requested)
        feed.ensure("b")
        advanceUntilIdle()
        assertEquals(listOf("a1", "b1"), requested)
    }

    @Test
    fun `pinned rows come first and nothing appears twice`() {
        val id = { value: String -> value.lowercase() }
        val extra = mapOf("z" to "Z", "b" to "旧的 B")
        assertEquals(listOf("Z", "B", "A", "C"), arrange(listOf("A", "B", "C"), listOf("z", "b", "z", "缺"), id, extra))
        // 翻到第二页时，已经置顶的 Z 不会在下面再出现一次，其余行也不挪动。
        assertEquals(listOf("Z", "B", "A", "C", "D"), arrange(listOf("A", "B", "C", "Z", "D"), listOf("z", "b"), id, extra))
        assertEquals(emptyList<String>(), arrange(emptyList(), listOf("z"), id, extra))
    }

    @Test
    fun `a row shows as many stickers as fit`() {
        val overflow = { hidden: Int -> if (hidden > 9) 30 else 20 }
        assertEquals(3, stickersThatFit(listOf(50, 50, 50), 10, 220, 40, overflow))
        assertEquals(2, stickersThatFit(listOf(50, 50, 50), 10, 219, 40, overflow))
        assertEquals(0, stickersThatFit(listOf(500, 50), 10, 200, 40, overflow))
        assertEquals(0, stickersThatFit(emptyList(), 10, 200, 40, overflow))
        assertEquals(4, stickersInLines(List(9) { 40 }, 10, 100, 2))
        assertEquals(3, stickersInLines(List(3) { 40 }, 10, 100, 2))
        assertEquals(2, stickersInLines(List(5) { 400 }, 10, 100, 2))
    }
}
