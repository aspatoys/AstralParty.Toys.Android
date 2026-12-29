package com.hiynet.aspatoys.installer.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessSetupFlowTest {
    private val ready = WirelessEnvironment(
        supported = true, wifiConnected = true, developerOptions = true, wirelessDebugging = false, notifications = true,
    )

    private fun step(
        env: WirelessEnvironment = ready,
        paired: Boolean = false,
        alive: Boolean = false,
        discovered: Boolean = false,
        skipped: Set<WirelessStep> = emptySet(),
    ) = wirelessStep(env, paired, alive, discovered, skipped)

    @Test
    fun walksANewUserFromAnUnpreparedPhoneToReady() {
        assertEquals(WirelessStep.WIFI, step(ready.copy(wifiConnected = false, developerOptions = false)))
        assertEquals(WirelessStep.DEVELOPER_OPTIONS, step(ready.copy(developerOptions = false)))
        assertEquals(WirelessStep.PAIR, step())
        assertEquals(WirelessStep.START, step(paired = true))
        assertEquals(WirelessStep.READY, step(paired = true, alive = true))
    }

    @Test
    fun oldAndroidIsSentElsewhereWhateverElseIsTrue() {
        assertEquals(WirelessStep.UNSUPPORTED, step(ready.copy(supported = false), paired = true, discovered = true))
    }

    @Test
    fun runningServiceNeedsNeitherWifiNorDeveloperOptions() {
        val offline = ready.copy(wifiConnected = false, developerOptions = false)
        assertEquals(WirelessStep.READY, step(offline, paired = true, alive = true))
    }

    @Test
    fun evidenceOfWirelessDebuggingOverridesMisreportedChecks() {
        val misreported = ready.copy(wifiConnected = false, developerOptions = false, wirelessDebugging = null)
        assertEquals(WirelessStep.PAIR, step(misreported, discovered = true))
        assertEquals(WirelessStep.PAIR, step(misreported.copy(wirelessDebugging = true)))
    }

    @Test
    fun everyPreparationStepCanBeSkippedByHand() {
        val misreported = ready.copy(wifiConnected = false, developerOptions = false, wirelessDebugging = null)
        assertEquals(WirelessStep.DEVELOPER_OPTIONS, step(misreported, skipped = setOf(WirelessStep.WIFI)))
        assertEquals(WirelessStep.PAIR, step(misreported, skipped = setOf(WirelessStep.WIFI, WirelessStep.DEVELOPER_OPTIONS)))
    }

    @Test
    fun rebootedPhoneThatCanFlipTheSwitchItselfOnlyNeedsWifi() {
        val rebooted = ready.copy(developerOptions = false, canToggleDebugging = true)
        assertEquals(WirelessStep.START, step(rebooted, paired = true))
        assertEquals(WirelessStep.WIFI, step(rebooted.copy(wifiConnected = false), paired = true))
        assertEquals(WirelessStep.DEVELOPER_OPTIONS, step(rebooted.copy(canToggleDebugging = false), paired = true))
    }

    @Test
    fun phasesOnlyMoveForward() {
        val order = listOf(WirelessStep.WIFI, WirelessStep.DEVELOPER_OPTIONS, WirelessStep.PAIR, WirelessStep.START, WirelessStep.READY)
        assertEquals(order.map(::wirelessPhase).sorted(), order.map(::wirelessPhase))
        assertEquals(WirelessPhaseCount, wirelessPhase(WirelessStep.READY))
    }

    @Test
    fun pairingProgressFollowsWhatTheUserDidInSettings() {
        assertEquals(PairProgress.SWITCH_OFF, pairProgress(null, null, null))
        assertEquals(PairProgress.WINDOW_CLOSED, pairProgress(true, null, null))
        assertEquals(PairProgress.WINDOW_CLOSED, pairProgress(null, 40001, null))
        assertEquals("开关明确关着时，不说已经打开", PairProgress.SWITCH_OFF, pairProgress(false, 40001, null))
        assertEquals(PairProgress.WINDOW_OPEN, pairProgress(null, null, 37123))
    }

    @Test
    fun notificationIsPreferredUntilItCannotWork() {
        assertEquals(PairRoute.NOTIFICATION, pairRoute(null, notifications = true, refused = false, splitScreen = false))
        assertEquals("还没申请过权限，先按能用处理", PairRoute.NOTIFICATION, pairRoute(null, false, refused = false, splitScreen = false))
        assertEquals(PairRoute.IN_APP, pairRoute(null, false, refused = true, splitScreen = false))
        assertEquals(PairRoute.IN_APP, pairRoute(PairRoute.NOTIFICATION, false, refused = true, splitScreen = false))
        assertEquals("后来在系统里开了通知", PairRoute.NOTIFICATION, pairRoute(PairRoute.NOTIFICATION, true, refused = true, splitScreen = false))
        assertEquals(PairRoute.IN_APP, pairRoute(null, true, refused = false, splitScreen = true))
        assertEquals(PairRoute.NOTIFICATION, pairRoute(PairRoute.NOTIFICATION, true, refused = false, splitScreen = true))
    }

    @Test
    fun portAcceptsPastedAddressesAndFullWidthDigits() {
        assertEquals(37123, parsePort("37123"))
        assertEquals(37123, parsePort(" 192.168.1.5:37123 "))
        assertEquals(37123, parsePort("192.168.1.5：３７１２３"))
        assertNull(parsePort(""))
        assertNull(parsePort("0"))
        assertNull(parsePort("70000"))
        assertEquals("37123", portInputOf("371234"))
    }

    @Test
    fun repliesAreRecognizedTheWayPeopleTypeThem() {
        assertEquals(PairingReply("123456", null), parsePairingReply("123456"))
        assertEquals(PairingReply("123456", null), parsePairingReply(" 123 456 "))
        assertEquals(PairingReply("123456", null), parsePairingReply("１２３４５６"))
        assertEquals(PairingReply("123456", null), parsePairingReply("配对码：123456"))
        assertEquals(PairingReply("123456", 37123), parsePairingReply("123456 37123"))
        assertEquals(PairingReply("123456", 37123), parsePairingReply("123 456 37123"))
        assertEquals(PairingReply("123456", 37123), parsePairingReply("123456 192.168.1.5:37123"))
        assertEquals(PairingReply("012345", null), parsePairingReply("012345"))
    }

    @Test
    fun unusableRepliesAreRejectedInsteadOfGuessed() {
        listOf("", "没有", "12345", "1234567", "123456 99999", "123456 1 2").forEach { assertNull(it, parsePairingReply(it)) }
    }

    @Test
    fun developerGuideMatchesTheBrandAndAlwaysHasThreeSteps() {
        fun brand(manufacturer: String, brand: String = "") = DeveloperOptionsGuides.of(manufacturer, brand).brand
        assertEquals("小米 / 红米", brand("Xiaomi", "Redmi"))
        assertEquals("OPPO / 一加 / 真我", brand("OnePlus"))
        assertEquals("vivo / iQOO", brand("vivo", "iQOO"))
        assertEquals("华为 / 荣耀", brand("HONOR"))
        assertEquals("三星", brand("samsung"))
        assertEquals("其他手机", brand("Google"))
        assertEquals("其他手机", brand(""))
        DeveloperOptionsGuides.all.forEach { guide ->
            assertEquals(3, guide.steps.size)
            assertTrue(guide.brand, "7 次" in guide.steps[1])
        }
    }

    @Test
    fun notificationAsksForACodeOnlyWhenOneCanBeUsed() {
        fun notice(paired: Boolean = false, busy: String? = null, failure: WirelessFailure? = null, connect: Int? = null, pairing: Int? = null, hint: String? = null, long: Boolean = false) =
            wirelessNotice(paired, busy, failure, pairProgress(null, connect, pairing), hint, long)

        assertFalse(notice().acceptsCode)
        assertFalse(notice(connect = 40001).acceptsCode)
        assertTrue(notice(connect = 40001, pairing = 37123).let { it.acceptsCode && it.alert })
        assertTrue("一直找不到时可以连端口一起回复", notice(connect = 40001, long = true).acceptsCode)
        assertTrue(notice(pairing = 37123, failure = WirelessFailure(WirelessFailureKind.CODE_REJECTED)).acceptsCode)
        assertTrue(notice(hint = "再填一次").acceptsCode)
        assertTrue(notice(busy = "正在配对…", pairing = 37123).let { it.working && !it.acceptsCode })
        assertFalse("配对过的手机不再要配对码", notice(paired = true, long = true).acceptsCode)
        assertFalse(notice(paired = true, failure = WirelessFailure(WirelessFailureKind.PORT_NOT_FOUND)).acceptsCode)
    }

    @Test
    fun landingOnTheWrongSettingsPageComesWithDirections() {
        assertNull(wirelessPageHint(SystemPage.WIRELESS_DEBUGGING))
        assertNull(wirelessPageHint(SystemPage.DEVELOPER_OPTIONS))
        listOf(SystemPage.ABOUT_PHONE, SystemPage.SETTINGS, SystemPage.NONE).forEach {
            assertTrue(it.name, "无线调试" in wirelessPageHint(it).orEmpty())
        }
    }
}
