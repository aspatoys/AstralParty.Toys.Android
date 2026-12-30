package com.hiynet.aspatoys.installer.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WirelessSessionTest {
    private val daemon = DaemonInfo(1, 2000, 18251)

    @Test
    fun onlyOurOwnLastOrUnknownTransportRequiresConsentToKeepEnabled() {
        for (usb in listOf(true, false, null)) {
            assertFalse(needsDebuggingChoice(false, usb, true))
            assertFalse(needsDebuggingChoice(true, usb, false))
        }
        assertFalse(needsDebuggingChoice(true, true, true))
        assertTrue(needsDebuggingChoice(true, false, true))
        assertTrue(needsDebuggingChoice(true, null, null))
    }

    @Test
    fun ignoreFirstTwoTransientFailuresOnColdReconnectAndAfterRestore() {
        for (restored in listOf(true, false)) {
            val waits = mutableListOf<Long>()
            val attempts = mutableListOf<Int>()
            val info = verifyWirelessSession(daemon, restored, { waits += it }) {
                attempts += it
                daemon.takeIf { attempts.size == 3 }
            }
            assertEquals(daemon, info)
            assertEquals(listOf(800, 1200, 2000), attempts)
            assertEquals(if (restored) listOf(1200L, 200L, 400L) else listOf(200L, 400L), waits)
        }
    }

    @Test
    fun delayedDeathAfterRestoreCannotPublishReadyOrAcceptAnUnrelatedPid() {
        for (late in listOf(null, daemon.copy(pid = 3333))) {
            var elapsed = 0L
            val result = runCatching {
                verifyWirelessSession(daemon, true, { elapsed += it }) {
                    if (elapsed < 1000L) daemon else late
                }
            }
            assertEquals(WirelessFailureKind.LOST_AFTER_RESTORE, (result.exceptionOrNull() as WirelessException).kind)
        }
        val failed = runCatching { verifyWirelessSession(daemon, false, {}) { null } }
        assertEquals(WirelessFailureKind.SERVICE_LOST, (failed.exceptionOrNull() as WirelessException).kind)
    }

    @Test
    fun onlyStructuredBootstrapFieldsReachDiagnostics() {
        val secret = "ad".repeat(32)
        val reply = "ADBD:99\nUSB:0\nPORT:43312\nPID:18251\nPARENT:1\nCG:0::/uid_0/pid_99\nCG:bad $secret\n$secret"
        val launch = parseWirelessLaunch(reply)
        assertEquals(WirelessLaunch(43312, 18251, false, 1, "0::/uid_0/pid_99", 99), launch)
        assertNull(parseWirelessLaunch("PORT:43312\nPID:18251\nUSB:null").adbEnabled)
        val error = runCatching { parseWirelessLaunch("PORT:65536\nPID:2\n$secret") }.exceptionOrNull()
        assertTrue(error is WirelessException)
        assertFalse(wirelessFailureOf(error!!).detail.contains(secret))
    }

    @Test
    fun bootstrapHasNoUsbWriteOrTokenFileAndFitsAdbOpen() {
        val script = wirelessBootstrapScript("com.hiynet.aspatoys", 10000, "com.hiynet.aspatoys.installer.wireless.ShellDaemon")
        assertTrue(script.contains("settings get global adb_enabled"))
        assertFalse(script.contains("settings put"))
        assertFalse(script.contains(".aspatoys_tok"))
        assertTrue(script.contains("--nice-name=aspatoys_shell_10000"))
        assertTrue("shell,v2,raw:$script\u0000".encodeToByteArray().size <= AdbProtocol.A_MAXDATA)
    }
}
