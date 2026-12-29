package com.hiynet.aspatoys.ui.loader

import com.hiynet.aspatoys.installer.LoaderInstaller.Status
import com.hiynet.aspatoys.ui.loader.OverviewStep.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewStepTest {
    private val cache = Status(shizukuAlive = true, shizukuGranted = true, bundlePath = "/data/__data", bundleSha256 = "aa".repeat(32))
    private val installed = cache.copy(loaderPayload = true)

    private fun step(status: Status?, root: Boolean = false, mods: Int = 3) = overviewStep(status, root, mods)

    @Test
    fun walksANewUserThroughEveryStep() {
        assertEquals(Kind.CHECKING, step(null).kind)
        assertEquals(Kind.START_SHIZUKU, step(Status()).kind)
        assertEquals(Kind.AUTHORIZE, step(Status(shizukuAlive = true)).kind)
        assertEquals(Kind.OPEN_GAME_ONCE, step(Status(shizukuAlive = true, shizukuGranted = true, note = "找不到游戏缓存包")).kind)
        assertEquals(Kind.INSTALL, step(cache.copy(supportedVersion = true)).kind)
        assertEquals(Kind.READY, step(installed.copy(injected = true, supportedVersion = true)).kind)
    }

    @Test
    fun rootModeNeverSendsTheUserToShizuku() {
        val step = step(Status(), root = true)
        assertEquals(Kind.AUTHORIZE, step.kind)
        assertEquals("重新检测 Root", step.action)
    }

    @Test
    fun wirelessModeOffersPairingBeforeStartAndNeverSendsToExternalShizuku() {
        val unpaired = overviewStep(Status(), rootMode = false, enabledMods = 0, wirelessMode = true, wirelessPaired = false)
        assertEquals(Kind.START_WIRELESS, unpaired.kind)
        assertEquals("开始授权", unpaired.action)

        val paired = overviewStep(Status(), rootMode = false, enabledMods = 0, wirelessMode = true, wirelessPaired = true)
        assertEquals(Kind.START_WIRELESS, paired.kind)
        assertEquals("启动内置授权", paired.action)
    }

    @Test
    fun wirelessFailureReplacesTheHintButKeepsTheWayForward() {
        val step = overviewStep(Status(), rootMode = false, enabledMods = 0, wirelessMode = true, wirelessPaired = true, wirelessError = "内置授权断开了。")
        assertEquals("内置授权断开了。", step.detail)
        assertEquals(Kind.START_WIRELESS, step.kind)
    }

    @Test
    fun externalShizukuStepsAreUntouchedByWirelessState() {
        val step = overviewStep(Status(), rootMode = false, enabledMods = 0, wirelessMode = false, wirelessPaired = true, wirelessError = "不该出现")
        assertEquals(Kind.START_SHIZUKU, step.kind)
        assertEquals("打开 Shizuku", step.action)
        assertFalse("不该出现" in step.detail)
    }

    @Test
    fun unknownCacheVersionStillOffersInstallation() {
        assertEquals(Kind.INSTALL, step(cache.copy(supportedVersion = false)).kind)
    }

    @Test
    fun distinguishesHotUpdateFromBeingDisabledByTheUser() {
        val hotUpdated = step(installed.copy(unknownCacheHook = false))
        assertEquals(Kind.REINJECT, hotUpdated.kind)
        assertEquals("注入游戏", hotUpdated.action)
        assertEquals(Kind.ENABLE, step(installed.copy(supportedVersion = true)).kind)
        assertEquals("缓存已带入口就算就绪", Kind.READY, step(installed.copy(unknownCacheHook = true)).kind)
    }

    @Test
    fun brokenInstallationOffersReinstallNotLaunch() {
        val broken = step(cache.copy(injected = true, supportedVersion = true))
        assertEquals(Kind.INSTALL, broken.kind)
        assertFalse(broken.canPlayAnyway)
    }

    @Test
    fun readFailureAsksForARecheckEvenWithoutACachePath() {
        assertEquals(Kind.RECHECK, step(Status(shizukuGranted = true, note = StatusReadFailed)).kind)
    }

    @Test
    fun attentionBadgeOnlyShowsWhenSomethingIsWrong() {
        assertFalse(step(null).needsAttention)
        assertFalse(step(installed.copy(injected = true, supportedVersion = true)).needsAttention)
        assertTrue(step(installed.copy(supportedVersion = true)).needsAttention)
    }

    @Test
    fun readyTextMentionsModsOnlyWhenThereAreSome() {
        val ready = installed.copy(injected = true, supportedVersion = true)
        assertTrue("26 个模组" in step(ready, mods = 26).detail)
        assertFalse("0 个" in step(ready, mods = 0).detail)
    }
}
