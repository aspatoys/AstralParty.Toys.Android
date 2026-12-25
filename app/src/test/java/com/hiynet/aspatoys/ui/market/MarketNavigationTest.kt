package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.FakeAppContext
import com.hiynet.aspatoys.ui.market.MarketNavigation.BROWSED
import com.hiynet.aspatoys.ui.market.MarketNavigation.DETAIL_CLOSED
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 控制器什么时候告诉外壳「详情关了」「用户自己逛起来了」。协程不推进，所以不会真的联网。 */
class MarketNavigationTest {
    @get:Rule val temporary = TemporaryFolder()

    private val events = mutableListOf<MarketNavigation>()

    private fun controller(consent: Boolean): MarketController {
        val context = FakeAppContext(temporary.root)
        val settings = AppSettings(context)
        if (consent) settings.marketConsentVersion = AppSettings.CurrentConsentVersion
        val workspace = AppSettings.Workspace(AppSettings.GamePackage, temporary.root.path)
        return MarketController(AppContainer(context, settings, workspace), TestScope(StandardTestDispatcher()))
            .also { it.onNavigation = events::add }
    }

    @Test
    fun closingAnOpenDetailIsReportedOnce() {
        val market = controller(consent = true)
        market.openDetail("FontMod")
        assertTrue(market.showingDetail)
        market.closeDetail()
        market.closeDetail()
        market.dismissDetails()
        assertFalse(market.showingDetail)
        assertEquals(listOf(BROWSED, DETAIL_CLOSED), events)
    }

    @Test
    fun replacingADetailIsBrowsingNotClosing() {
        val market = controller(consent = true)
        market.openDetail("FontMod")
        market.openResourceDetail("some-resource")
        assertEquals(listOf(BROWSED, BROWSED), events)
    }

    @Test
    fun switchingCategoryCountsAsBrowsingOnlyWhenItChanges() {
        val market = controller(consent = true)
        market.switchMode(market.mode)
        assertTrue(events.isEmpty())
        market.switchMode(MarketController.Mode.entries.first { it != market.mode })
        assertEquals(listOf(BROWSED), events)
    }

    @Test
    fun decliningTheDisclaimerCountsAsClosingThePendingDetail() {
        val market = controller(consent = false)
        market.openDetail("FontMod")
        assertFalse(market.showingDetail)
        market.dismissConsent()
        market.dismissConsent()
        assertEquals(listOf(BROWSED, DETAIL_CLOSED), events)
    }

    @Test
    fun acceptingTheDisclaimerOpensThePendingDetailWithoutDroppingTheOrigin() {
        val market = controller(consent = false)
        market.openDetail("FontMod")
        events.clear()
        market.acceptConsent()
        assertTrue(market.showingDetail)
        assertTrue(events.isEmpty())
    }

    @Test
    fun decliningThenAcceptingDisclaimerLeavesNoStaleNoticeBanner() {
        val market = controller(consent = false)
        market.dismissConsent()
        assertEquals(null, market.message)
        market.acceptConsent()
        assertEquals(null, market.message)
    }
}
