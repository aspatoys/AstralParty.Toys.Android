package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.data.market.MarketException
import com.hiynet.aspatoys.data.market.StickerCount
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerState
import com.hiynet.aspatoys.data.market.StickerTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用一个会真的反转状态的假服务端，验证先显示、再确认、失败回滚。 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StickerReactionsTest {
    private val mod = StickerTarget(StickerKind.MOD, "FontMod")
    private var server = StickerState("FontMod", listOf(StickerCount("A", "a", 3, false)))
    private val toggles = mutableListOf<String>()
    private val messages = mutableListOf<String>()
    private var loads = 0
    private var failNext = 0

    /** 失败的请求其实已经生效（例如答复超时）。 */
    private var failAfterApplying = false

    private fun TestScope.reactions() = StickerReactions(
        scope = this,
        load = { _, ids ->
            loads++
            delay(10)
            ids.map { if (it.equals("FontMod", true)) server else StickerState(it) }
        },
        toggle = { _, id ->
            toggles += id
            val fails = failNext-- > 0
            if (!fails || failAfterApplying) server = server.with(id, id.lowercase(), !server.mine(id))
            val reply = server
            delay(100)
            if (fails) throw MarketException("没连上。")
            reply
        },
        onFailure = { messages += it },
    )

    private fun StickerReactions.count(id: String) = this[mod]?.stickers?.firstOrNull { it.stickerId == id }?.count

    @Test
    fun `a tap shows at once and then follows the server`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        server = StickerState("FontMod", listOf(StickerCount("A", "a", 9, false)))
        reactions.press(mod, "A", "a")
        assertEquals(4, reactions.count("A"))
        assertTrue(reactions[mod]!!.mine("A"))
        testScheduler.advanceUntilIdle()
        assertEquals(10, reactions.count("A"))
        assertTrue(messages.isEmpty())
    }

    @Test
    fun `a failure rolls back and says so`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        failNext = 1
        reactions.press(mod, "A", "a")
        reactions.press(mod, "B", "b")
        assertEquals(listOf("B", "A"), reactions[mod]!!.stickers.map { it.stickerId })
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(StickerCount("A", "a", 3, false)), reactions[mod]!!.stickers)
        assertEquals(listOf("没连上。"), messages)
        assertEquals(listOf("A"), toggles)
    }

    @Test
    fun `a reply that got lost is corrected by reading again`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        failNext = 1
        failAfterApplying = true
        reactions.press(mod, "A", "a")
        testScheduler.advanceUntilIdle()
        assertTrue(reactions[mod]!!.mine("A"))
        assertEquals(4, reactions.count("A"))
    }

    @Test
    fun `rapid taps run in order and end where the user stopped`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        reactions.press(mod, "A", "a")
        runCurrent()
        reactions.press(mod, "A", "a")
        reactions.press(mod, "B", "b")
        reactions.press(mod, "A", "a")
        // 任何一次答复到达时，都不能把后面的点击盖掉。
        repeat(40) {
            testScheduler.advanceTimeBy(10)
            runCurrent()
            assertTrue(reactions[mod]!!.mine("A"))
            assertTrue(reactions[mod]!!.mine("B"))
        }
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("A", "A", "B", "A"), toggles)
        assertEquals(server.stickers.toSet(), reactions[mod]!!.stickers.toSet())
    }

    @Test
    fun `counts read before a tap cannot overwrite it`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        val old = server
        reactions.refresh(listOf(mod), force = true)
        reactions.press(mod, "A", "a")
        testScheduler.advanceUntilIdle()
        assertEquals(old.with("A", "a", true), reactions[mod])
    }

    @Test
    fun `the last reaction disappears when taken back`() = runTest {
        server = StickerState("FontMod", listOf(StickerCount("A", "a", 1, true)))
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        reactions.press(mod, "A", "a")
        assertTrue(reactions[mod]!!.stickers.isEmpty())
        testScheduler.advanceUntilIdle()
        assertTrue(reactions[mod]!!.stickers.isEmpty())
    }

    @Test
    fun `tapping before counts arrive does not undo an old reaction`() = runTest {
        server = StickerState("FontMod", listOf(StickerCount("A", "a", 5, true)))
        val reactions = reactions()
        reactions.press(mod, "A", "a")
        testScheduler.advanceUntilIdle()
        assertTrue(toggles.isEmpty())
        assertEquals(StickerCount("A", "a", 5, true), reactions[mod]!!.stickers.single())
    }

    @Test
    fun `known counts are not read again unless forced`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod, mod))
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        reactions.refresh(listOf(mod))
        testScheduler.advanceUntilIdle()
        assertEquals(1, loads)
        reactions.refresh(List(150) { StickerTarget(StickerKind.MOD, "M$it") })
        testScheduler.advanceUntilIdle()
        assertEquals(3, loads)
    }

    @Test
    fun `clearing drops late answers`() = runTest {
        val reactions = reactions()
        reactions.refresh(listOf(mod))
        reactions.press(mod, "A", "a")
        runCurrent()
        reactions.clear()
        testScheduler.advanceUntilIdle()
        assertNull(reactions[mod])
        assertTrue(messages.isEmpty())
        assertFalse(toggles.size > 1)
    }
}
