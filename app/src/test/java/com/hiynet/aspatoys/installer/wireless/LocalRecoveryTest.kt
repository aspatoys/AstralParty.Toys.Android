package com.hiynet.aspatoys.installer.wireless

import java.net.ConnectException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRecoveryTest {
    @Test fun repeatedFailuresPauseUntilReset() {
        val breaker = ProbeBreaker()
        var attempts = 0
        repeat(1000) { breaker.check<Int> { attempts++; null } }
        assertEquals(3, attempts)
        assertTrue(breaker.paused)
        breaker.reset()
        assertEquals("ready", breaker.check { "ready" })
        assertFalse(breaker.paused)
    }

    @Test fun successBreaksTheFailureStreak() {
        val breaker = ProbeBreaker()
        repeat(2) { breaker.check<Int> { null } }
        breaker.check { true }
        repeat(2) { breaker.check<Int> { null } }
        assertFalse(breaker.paused)
    }

    @Test fun transientConnectFailureRetriesOnce() {
        var attempts = 0
        val result = retryLocalConnect {
            if (++attempts == 1) throw ConnectException()
            "connected"
        }
        assertEquals("connected", result)
        assertEquals(2, attempts)
    }

    @Test fun permanentConnectFailureIsBounded() {
        var attempts = 0
        val result = runCatching { retryLocalConnect<Unit> { attempts++; throw ConnectException() } }
        assertTrue(result.exceptionOrNull() is ConnectException)
        assertEquals(2, attempts)
    }
}
