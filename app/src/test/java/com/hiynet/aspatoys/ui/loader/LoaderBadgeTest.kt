package com.hiynet.aspatoys.ui.loader

import com.hiynet.aspatoys.installer.LoaderInstaller
import org.junit.Assert.assertEquals
import org.junit.Test

class LoaderBadgeTest {
    @Test
    fun requiresBothInjectionAndPayloadBeforeReportingReady() {
        val state = LoaderInstaller.Status(shizukuGranted = true, injected = true)
        assertEquals(LoaderBadge.CHECKING, loaderBadge(null))
        assertEquals(LoaderBadge.MISSING, loaderBadge(state))
        assertEquals(LoaderBadge.READY, loaderBadge(state.copy(loaderPayload = true)))
        assertEquals(LoaderBadge.UNKNOWN, loaderBadge(state.copy(injected = false)))
        assertEquals(LoaderBadge.DISABLED, loaderBadge(state.copy(injected = false, supportedVersion = true, loaderPayload = true)))
    }
}
