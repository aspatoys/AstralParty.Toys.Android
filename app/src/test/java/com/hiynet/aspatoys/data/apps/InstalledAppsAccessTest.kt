package com.hiynet.aspatoys.data.apps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstalledAppsAccessTest {
    @Test
    fun treatsEmptyOrNearlyEmptyAppListAsRestricted() {
        assertTrue(InstalledAppsAccess.isInstalledCountRestricted(0))
        assertTrue(InstalledAppsAccess.isInstalledCountRestricted(1))
        assertTrue(InstalledAppsAccess.isInstalledCountRestricted(2))
        assertFalse(InstalledAppsAccess.isInstalledCountRestricted(3))
        assertFalse(InstalledAppsAccess.isInstalledCountRestricted(120))
    }

    @Test
    fun ignoresPlaceholderUninstalledEntriesWhenCheckingRestriction() {
        val placeholderOnly = listOf(
            TargetApp(packageName = "com.feimo.astralparty", installed = false, knownChannel = true),
        )
        assertTrue(InstalledAppsAccess.isListLikelyRestricted(placeholderOnly))

        val normalList = placeholderOnly + listOf(
            TargetApp(packageName = "com.android.settings", installed = true),
            TargetApp(packageName = "com.feimo.astralparty.bili", installed = true, knownChannel = true),
            TargetApp(packageName = "moe.shizuku.privileged.api", installed = true),
        )
        assertFalse(InstalledAppsAccess.isListLikelyRestricted(normalList))
    }
}
