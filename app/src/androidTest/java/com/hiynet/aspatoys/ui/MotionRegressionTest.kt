package com.hiynet.aspatoys.ui

import androidx.compose.ui.test.assertIsNotEnabled
import com.hiynet.aspatoys.ui.loader.LoaderPage
import org.junit.Assert.assertEquals
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import com.hiynet.aspatoys.ui.components.OperationHost
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.aspatoys.installer.LoaderInstaller
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.LocalSystemReducedMotion
import com.hiynet.aspatoys.ui.customize.AudioController
import com.hiynet.aspatoys.ui.customize.CardCustomizationController
import com.hiynet.aspatoys.ui.customize.CharacterController
import com.hiynet.aspatoys.ui.customize.ContentPatcherController
import com.hiynet.aspatoys.ui.customize.CustomizeScreen
import com.hiynet.aspatoys.ui.customize.CustomizeTab
import com.hiynet.aspatoys.ui.customize.HomeBackgroundController
import com.hiynet.aspatoys.ui.customize.SkinChanceController
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import org.junit.Rule
import org.junit.Test

class MotionRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun reversingReelAndReducingMotionRemoveOldLabels() {
        val state = mutableStateOf("模组")
        val reduced = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalSystemReducedMotion provides reduced.value) {
                RollingReel(state.value) { Text(it) }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { state.value = "资源" }
        compose.mainClock.advanceTimeBy(64)
        compose.onNodeWithText("模组").assertExists()
        compose.onNodeWithText("资源").assertExists()
        compose.runOnUiThread { state.value = "模组" }
        compose.mainClock.advanceTimeBy(64)
        compose.runOnUiThread { reduced.value = true }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithText("模组").assertIsDisplayed()
        compose.onNodeWithText("资源").assertDoesNotExist()
        compose.mainClock.autoAdvance = true
    }

    @Test
    fun loaderPageAsksBeforeUninstallingAndKeepsTheTarget() {
        lateinit var mods: ModsController
        compose.setContent {
            val app = LocalContext.current.applicationContext
            val scope = rememberCoroutineScope()
            val container = remember {
                AppContainer(app, workspace = AppSettings.Workspace("com.example.motiontest", app.cacheDir.absolutePath))
            }
            mods = remember { ModsController(container, scope, app) }
            AstralPartyToysTheme(dynamicColor = false) {
                LoaderPage(mods, container.settings, onBack = {}, onAuthorize = {}, onOpenSettings = {}, onChangeSource = {})
            }
        }
        compose.onNodeWithText("技术详情").performScrollTo().performClick()
        compose.onNodeWithText("加载器目录").performScrollTo().assertIsDisplayed()
        // 没有授权时，修复和卸载都不能点。
        compose.onNodeWithText("强制卸载加载器").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { assertEquals("com.example.motiontest", mods.gamePackage) }
    }

    @Test
    fun collapsingPanelAndDisposingLoaderCardDoesNotCancelOperation() {
        val mounted = mutableStateOf(true)
        val gate = CountDownLatch(1)
        lateinit var mods: ModsController
        compose.setContent {
            val app = LocalContext.current.applicationContext
            val scope = rememberCoroutineScope()
            mods = remember {
                val workspace = AppSettings.Workspace("com.example.motiontest", app.cacheDir.absolutePath)
                ModsController(AppContainer(app, workspace = workspace), scope, app)
            }
            AstralPartyToysTheme(darkTheme = true, dynamicColor = false) {
                Box(Modifier.fillMaxSize()) {
                    if (mounted.value) LoaderPage(mods, remember { AppSettings(app) }, onBack = {}, onAuthorize = {}, onOpenSettings = {}, onChangeSource = {})
                    OperationHost(pillBottomPadding = 16.dp)
                }
            }
        }
        try {
            compose.runOnIdle {
                mods.runLoader("测试任务") {
                    check(gate.await(10, TimeUnit.SECONDS))
                    LoaderInstaller.Status()
                }
                Operations.collapse()
                mounted.value = false
            }
            compose.waitForIdle()
            gate.countDown()
            compose.waitUntil(10_000) { !Operations.busy }
            compose.runOnIdle {
                assertEquals(Operations.Outcome.Succeeded, Operations.current?.outcome)
                mounted.value = true
                Operations.expand()
            }
            compose.onNodeWithText("完成").performClick()
            compose.waitForIdle()
            compose.runOnIdle { assertEquals(null, Operations.current) }
            compose.onNodeWithText("启用加载器").assertIsDisplayed()
        } finally {
            gate.countDown()
            compose.runOnUiThread { Operations.dismiss() }
        }
    }

    @Test
    fun allEightCategoriesReturnToDirectoryWithToolbarOrSystemBack() {
        val reduced = mutableStateOf(false)
        compose.setContent {
            val app = LocalContext.current.applicationContext
            val scope = rememberCoroutineScope()
            val workspace = remember { AppSettings.Workspace("com.example.motiontest", app.cacheDir.resolve("motion-test").absolutePath) }
            val container = remember { AppContainer(app, workspace = workspace) }
            val cards = remember { CardCustomizationController(container, scope, app) }
            CompositionLocalProvider(LocalSystemReducedMotion provides reduced.value) {
                AstralPartyToysTheme(darkTheme = reduced.value, dynamicColor = false) {
                    CustomizeScreen(
                        contentPatcher = remember { ContentPatcherController(container, scope, app, cards.store) },
                        cards = cards,
                        loaderRoot = workspace.loaderRootPath,
                        homeBackground = remember { HomeBackgroundController(container, scope, app) },
                        audio = remember { AudioController(container, scope, app) },
                        skinChance = remember { SkinChanceController(container, scope, app) },
                        characters = remember { CharacterController(container, scope, app) },
                        gamePackage = workspace.gamePackage,
                        loaderVersion = container.loader.version,
                        onOpenMarketMod = {},
                        onOpenLoader = {},
                    )
                }
            }
        }
        // 旧版三项收在一行里，先展开；从二级页回来时应该还展开着。
        compose.onNodeWithText("旧版工具").performScrollTo().performClick()
        for (tab in CustomizeTab.entries) {
            compose.runOnIdle { reduced.value = tab.legacy }
            val card = compose.onNodeWithTag("customize.card.${tab.name.lowercase()}")
            card.performScrollTo().performClick()
            val back = compose.onNodeWithContentDescription("返回")
            back.assertIsDisplayed()
            if (tab.ordinal % 2 == 0) back.performClick()
            else compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            card.assertIsDisplayed()
        }
    }
}
