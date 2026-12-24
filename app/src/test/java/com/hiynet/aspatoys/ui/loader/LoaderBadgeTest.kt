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

    private val unknownCache = LoaderInstaller.Status(
        shizukuGranted = true, loaderPayload = true, bundleSha256 = "aa".repeat(32),
    )

    @Test
    fun hotUpdatedCacheWithoutEntryAsksForReinjection() {
        assertEquals(LoaderBadge.REINJECT, loaderBadge(unknownCache.copy(unknownCacheHook = false)))
    }

    @Test
    fun cacheThatAlreadyCarriesTheEntryIsReadyEvenWithoutARecord() {
        assertEquals(LoaderBadge.READY, loaderBadge(unknownCache.copy(unknownCacheHook = true)))
    }

    @Test
    fun reinjectionIsNeverSuggestedWithoutEvidence() {
        val missingEntry = unknownCache.copy(unknownCacheHook = false)
        assertEquals("包读不懂", LoaderBadge.UNKNOWN, loaderBadge(unknownCache))
        assertEquals("读不到指纹", LoaderBadge.UNKNOWN, loaderBadge(missingEntry.copy(bundleSha256 = null)))
        assertEquals("加载器文件不在", LoaderBadge.UNKNOWN, loaderBadge(missingEntry.copy(loaderPayload = false)))
        assertEquals("用户主动停用", LoaderBadge.DISABLED, loaderBadge(missingEntry.copy(supportedVersion = true)))
        assertEquals("没授权", LoaderBadge.UNAUTHORIZED, loaderBadge(missingEntry.copy(shizukuGranted = false)))
    }
}
