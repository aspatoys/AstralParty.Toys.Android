package com.hiynet.aspatoys.data.apps

import com.hiynet.aspatoys.data.settings.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class TargetAppsTest {

    @Test
    fun pinsLikelyGamesAboveOrdinaryAppsWithDataDirs() {
        val ranked = TargetApps.rank(
            listOf(
                TargetApp("com.tencent.mm", label = "微信", installed = true, hasDataDir = true),
                TargetApp("com.example.notes", label = "便签", installed = true, hasDataDir = false),
                TargetApp("com.unknown.store.game", label = "吉星派对", installed = true, hasDataDir = false),
                TargetApp(AppSettings.GamePackage, label = "", installed = false, knownChannel = true),
                TargetApp("com.feimo.astralparty.bili", label = "吉星派对", installed = true, knownChannel = true),
                TargetApp("com.custom.coexist", label = "共存包", installed = true, hasLoader = true),
            ),
        )

        assertEquals(
            listOf(
                "com.custom.coexist",
                "com.feimo.astralparty.bili",
                "com.unknown.store.game",
                AppSettings.GamePackage,
                "com.tencent.mm",
                "com.example.notes",
            ),
            ranked.map { it.packageName },
        )
    }

    @Test
    fun installedOfficialPackageStaysAboveOtherChannelsWithoutLoader() {
        val ranked = TargetApps.rank(
            listOf(
                TargetApp("com.feimo.astralparty.bili", label = "吉星派对", installed = true, knownChannel = true),
                TargetApp(AppSettings.GamePackage, label = "吉星派对", installed = true, knownChannel = true),
                TargetApp("com.other.app", label = "A应用", installed = true, hasDataDir = true),
            ),
        )

        assertEquals(
            listOf(
                AppSettings.GamePackage,
                "com.feimo.astralparty.bili",
                "com.other.app",
            ),
            ranked.map { it.packageName },
        )
    }

    @Test
    fun searchesAcrossAllAppsPreservingRank() {
        val ranked = TargetApps.rank(
            listOf(
                TargetApp("com.example.alpha", label = "Alpha", installed = true),
                TargetApp("com.feimo.astralparty.bili", label = "吉星派对 B服", installed = true, knownChannel = true),
            ),
        )
        assertEquals(2, TargetApps.visible(ranked, "").size)
        assertEquals(listOf("com.feimo.astralparty.bili"), TargetApps.visible(ranked, "b服").map { it.packageName })
        assertEquals(listOf("com.example.alpha"), TargetApps.visible(ranked, "alpha").map { it.packageName })
    }
}
