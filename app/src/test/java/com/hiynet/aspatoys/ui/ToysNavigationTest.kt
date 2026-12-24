package com.hiynet.aspatoys.ui

import androidx.compose.runtime.saveable.SaverScope
import com.hiynet.aspatoys.ui.Destination.ACCOUNT
import com.hiynet.aspatoys.ui.Destination.CUSTOMIZE
import com.hiynet.aspatoys.ui.Destination.LOADER
import com.hiynet.aspatoys.ui.Destination.MARKET
import com.hiynet.aspatoys.ui.Destination.MODS
import com.hiynet.aspatoys.ui.Destination.OVERVIEW
import com.hiynet.aspatoys.ui.Destination.SETTINGS
import com.hiynet.aspatoys.ui.Destination.SOURCES
import com.hiynet.aspatoys.ui.market.MarketNavigation.BROWSED
import com.hiynet.aspatoys.ui.market.MarketNavigation.DETAIL_CLOSED
import org.junit.Assert.assertEquals
import org.junit.Test

class ToysNavigationTest {
    private fun at(page: Destination) = ToysNavigation(page)

    @Test
    fun accountReturnsToThePageItWasOpenedFrom() {
        for (origin in listOf(SETTINGS, MODS)) {
            assertEquals(at(origin), at(origin).openAccount().back())
        }
        assertEquals("直接点进账号页时回概览", at(OVERVIEW), at(OVERVIEW).select(ACCOUNT).back())
    }

    @Test
    fun reopeningAccountKeepsItsOrigin() {
        assertEquals(SETTINGS, at(SETTINGS).openAccount().openAccount().accountOrigin)
    }

    @Test
    fun closingADetailReturnsToTheOriginPage() {
        for (origin in listOf(MODS, CUSTOMIZE, ACCOUNT)) {
            val opened = at(origin).openMarketDetail("FontMod")
            assertEquals(MARKET, opened.destination)
            assertEquals(at(origin), opened.onMarket(DETAIL_CLOSED))
            assertEquals(at(origin), opened.back())
        }
    }

    @Test
    fun detailOpenedFromAccountStillLeadsBackToSettings() {
        val account = at(SETTINGS).openAccount()
        val closed = account.openMarketDetail("AccountCredentialMod").onMarket(DETAIL_CLOSED)
        assertEquals(account, closed)
        assertEquals(at(SETTINGS), closed.back())
    }

    @Test
    fun browsingTheMarketDropsTheOrigin() {
        val browsed = at(MODS).openMarketDetail("FontMod").onMarket(BROWSED)
        assertEquals(at(MARKET), browsed)
        assertEquals(at(MARKET), browsed.onMarket(DETAIL_CLOSED))
        assertEquals(at(OVERVIEW), browsed.back())
    }

    @Test
    fun switchingTabsClearsEveryOrigin() {
        val nested = at(SETTINGS).openAccount().openMarketDetail("FontMod")
        assertEquals(at(CUSTOMIZE), nested.select(CUSTOMIZE))
        assertEquals(at(OVERVIEW), nested.select(ACCOUNT).back())
    }

    @Test
    fun externalLinkDetailStaysInTheMarket() {
        // 外部链接的顺序：切到市场，再打开详情（触发 BROWSED）。
        val linked = at(MODS).openMarketDetail("FontMod").select(MARKET).onMarket(BROWSED)
        assertEquals(at(MARKET), linked.onMarket(DETAIL_CLOSED))
    }

    @Test
    fun marketEventsAreIgnoredOnOtherPages() {
        val account = at(SETTINGS).openAccount()
        assertEquals(account, account.onMarket(BROWSED))
        assertEquals(account, account.onMarket(DETAIL_CLOSED))
    }

    @Test
    fun loaderReturnsToThePageThatOpenedIt() {
        for (origin in listOf(OVERVIEW, MODS, CUSTOMIZE)) {
            assertEquals(at(origin), at(origin).openLoader().back())
        }
        assertEquals("重复打开不丢来处", CUSTOMIZE, at(CUSTOMIZE).openLoader().openLoader().loaderOrigin)
    }

    @Test
    fun loaderOpenedFromAccountKeepsTheWayBackToSettings() {
        val account = at(SETTINGS).openAccount()
        val loader = account.openLoader()
        assertEquals(account, loader.back())
        assertEquals(at(SETTINGS), loader.back().back())
        assertEquals("来处的来处也要留着状态", setOf(ACCOUNT, SETTINGS), loader.origins)
    }

    @Test
    fun downloadSourcesReturnToTheLoaderAndThenToItsOrigin() {
        val loader = at(SETTINGS).openAccount().openLoader()
        val sources = loader.openSources()
        assertEquals(SOURCES, sources.destination)
        assertEquals("加载器页的滚动位置要留着", setOf(ACCOUNT, SETTINGS, LOADER), sources.origins)
        assertEquals(SETTINGS, sources.tab)
        assertEquals(loader, sources.back())
        assertEquals(at(OVERVIEW), at(OVERVIEW).openLoader().openSources().back().back())
    }

    @Test
    fun dockHighlightsTheTabASubPageBelongsTo() {
        assertEquals(OVERVIEW, at(OVERVIEW).openLoader().tab)
        assertEquals(CUSTOMIZE, at(CUSTOMIZE).openLoader().tab)
        assertEquals(SETTINGS, at(SETTINGS).openAccount().openLoader().tab)
        assertEquals(OVERVIEW, at(ACCOUNT).tab)
        assertEquals(MARKET, at(MARKET).tab)
    }

    @Test
    fun originsSurviveSavingAndRestoring() {
        val scope = SaverScope { true }
        for (state in listOf(ToysNavigation(), at(SETTINGS).openAccount().openMarketDetail("FontMod"), at(SETTINGS).openAccount().openLoader(), at(MODS).openLoader().openSources())) {
            val saved = with(ToysNavigation.Saver) { scope.save(state) }!!
            assertEquals(state, ToysNavigation.Saver.restore(saved))
        }
    }
}
