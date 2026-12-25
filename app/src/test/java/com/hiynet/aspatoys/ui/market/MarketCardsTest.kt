package com.hiynet.aspatoys.ui.market

import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.FakeAppContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MarketCardsTest {
    @get:Rule val temporary = TemporaryFolder()

    /** 参数是屏幕宽度；两侧各留 20dp，内容最宽 980dp。 */
    private fun columns(screen: Int, fontScale: Float = 1f) = cardGrid(minOf(screen, 980).dp - 40.dp, fontScale).columns

    @Test
    fun columnsFollowTheWidth() {
        assertEquals(listOf(1, 2, 2, 2, 2, 3, 4, 4), listOf(320, 360, 411, 480, 600, 700, 891, 1280).map { columns(it) })
    }

    @Test
    fun largeTextFallsBackToOneColumn() {
        assertEquals(2, columns(360, 1.15f))
        assertEquals(1, columns(360, 1.3f))
        assertEquals(2, columns(411, 1.3f))
        assertEquals(1, columns(411, 1.5f))
        assertEquals(2, columns(891, 1.5f))
    }

    @Test
    fun narrowCardsStackTheirFacts() {
        assertTrue(cardGrid(320.dp, 1f).narrow)
        assertFalse(cardGrid(320.dp, 1.5f).narrow)
        assertFalse(cardGrid(700.dp, 1f).narrow)
        assertEquals(320.dp, cardGrid(320.dp, 1f).let { it.cardWidth * it.columns + 10.dp })
    }

    @Test
    fun stickerRowsAreCountedForTheWholeRow() {
        assertEquals(0, stickerLineCount(emptyList(), 6, 100, 2))
        assertEquals(1, stickerLineCount(listOf(40, 40), 6, 100, 2))
        assertEquals(2, stickerLineCount(listOf(40, 40, 40), 6, 100, 2))
        assertEquals(2, stickerLineCount(List(9) { 40 }, 6, 100, 2))
    }

    @Test
    fun theLayoutIsRememberedAndDefaultsToTheList() {
        val context = FakeAppContext(temporary.root)
        fun controller() = MarketController(
            AppContainer(context, AppSettings(context), AppSettings.Workspace(AppSettings.GamePackage, temporary.root.path)),
            TestScope(StandardTestDispatcher()),
        )
        val first = controller()
        assertEquals(MarketController.Layout.LIST, first.layout)
        first.switchLayout(MarketController.Layout.CARDS)
        assertEquals(MarketController.Layout.CARDS, controller().layout)
    }

    @Test
    fun sortDefaultsToRecommendedAndIsNotPersistedAcrossLaunches() {
        val context = FakeAppContext(temporary.root)
        val settings = AppSettings(context)
        fun controller() = MarketController(
            AppContainer(context, settings, AppSettings.Workspace(AppSettings.GamePackage, temporary.root.path)),
            TestScope(StandardTestDispatcher()),
        )
        val first = controller()
        assertEquals(MarketController.SortUpdated, first.sort)
        first.updateSort(MarketController.SortDownloads)
        assertEquals(MarketController.SortDownloads, first.sort)
        assertEquals(MarketController.SortUpdated, controller().sort)
    }
}
