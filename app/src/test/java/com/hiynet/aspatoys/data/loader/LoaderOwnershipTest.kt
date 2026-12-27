package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two channel shapes, two different invariants.
 *
 * Root can `chown`, so it must still prove `st_uid == game uid` everywhere: a root-owned inode
 * inside the game's tree is unreadable for the game and the failure is silent (the injected
 * `<Module>.cctor` swallows the exception), which is why that check stays strict.
 *
 * A plain Shizuku channel (uid 2000) can never chown, so `st_uid` says nothing about whether the
 * game can read the file. Device evidence from a 24129PN74C / Android 16: the boot log the game
 * itself wrote reports `mods found: 24 / done: ok=24 failed=0` while every DLL it loaded was
 * `2000 1078 660`. So on that channel the only honest checks are "the channel can reach the path"
 * (probed with `test -r` / `test -x`) and "the bytes we wrote are the bytes on disk" (SHA-256,
 * enforced by the transport). Neither of those may be reported as proof that the game loaded them.
 */
class LoaderOwnershipTest {

    @Test
    fun unreadableOwnershipMustNotPassVerification() {
        val owner = LoaderOwnership(exec = { command ->
            when {
                command == "id -u" -> "0"
                command.startsWith("stat -c '%u %g'") -> "10331 1078"
                else -> throw IllegalStateException("Permission denied")
            }
        })
        assertTrue("missing/unreadable bootstrap must fail", owner.verify(listOf("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll")) != null)
    }

    private class RecordingExec(private val uid: Int = 0, private val accessible: Boolean = true) {
        val commands = mutableListOf<String>()

        fun run(script: String): String {
            commands += script
            return when {
                script.startsWith("id -u") -> uid.toString()
                script.startsWith("stat -c '%u %g'") -> "10331 1078"
                script.startsWith("stat -c %u") -> "10331"
                script.startsWith("if [ -d ") -> if (accessible) "accessible" else ""
                else -> ""
            }
        }

        fun chowns() = commands.filter { it.startsWith("chown ") }
        fun chmods() = commands.filter { it.contains("chmod ") }
    }

    // ---- root channel: unchanged, strict ----

    @Test
    fun rootChannelResolvesGameIdsFromTheDataDirectory() {
        val exec = RecordingExec()
        val owner = LoaderOwnership(exec = exec::run)

        assertEquals(LoaderOwnership.Ids(10331, 1078), owner.ids())
        assertTrue(owner.isSupported())
        assertTrue(exec.commands.any { it.contains("/sdcard/Android/data/com.feimo.astralparty") })
    }

    @Test
    fun adoptSinglePathUsesGameUidAndGid() {
        val exec = RecordingExec()
        val owner = LoaderOwnership(exec = exec::run)

        assertTrue(owner.adopt("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll"))

        val chown = exec.chowns().single()
        assertTrue(chown.startsWith("chown 10331:1078 "))
        assertTrue(chown.contains("bootstrap/x.dll"))
        assertFalse("single-file adopt must not be recursive", chown.contains("-R"))
    }

    @Test
    fun adoptTreeIsRecursiveSoOldRootOwnedFilesAreFixed() {
        val exec = RecordingExec()
        val owner = LoaderOwnership(exec = exec::run)

        owner.adoptTree("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader")

        assertTrue(exec.chowns().single().startsWith("chown -R 10331:1078 "))
    }

    @Test
    fun verifyReportsWhenFilesStillBelongToAnotherUid() {
        val exec = object {
            val commands = mutableListOf<String>()
            fun run(script: String): String {
                commands += script
                return when {
                    script.startsWith("id -u") -> "0"
                    script.startsWith("stat -c '%u %g'") -> "10331 1078"
                    script.startsWith("stat -c %u") && script.contains("bootstrap") -> "0"
                    script.startsWith("stat -c %u") -> "10331"
                    else -> ""
                }
            }
        }
        val owner = LoaderOwnership(exec = exec::run)

        val problem = owner.verify(
            listOf(
                "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll",
                "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/sdk/x.dll",
            ),
        )

        assertTrue("must name the offending file", problem!!.contains("bootstrap/x.dll"))
        assertFalse("healthy files must not be reported", problem.contains("sdk/x.dll"))
    }

    @Test
    fun verifyIsSilentWhenEverythingBelongsToTheGame() {
        val exec = RecordingExec()
        val owner = LoaderOwnership(exec = exec::run)

        assertNull(owner.verify(listOf("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll")))
    }

    @Test
    fun chownFailureIsReportedButDoesNotThrow() {
        val owner = LoaderOwnership(exec = { script ->
            when {
                script.startsWith("id -u") -> "0"
                script.startsWith("stat -c '%u %g'") -> "10331 1078"
                script.startsWith("chown") -> throw IllegalStateException("Operation not permitted")
                else -> ""
            }
        })

        assertFalse(owner.adopt("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/x.dll"))
        assertTrue(owner.lastError!!.contains("Operation not permitted"))
    }

    @Test
    fun identityMustNeverResolveToRootOrShell() {
        for (uid in listOf(0, 2000, -1, 99999)) {
            val owner = LoaderOwnership(exec = { if (it == "id -u") "0" else "$uid 1078" })
            assertEquals(null, owner.ids())
            assertFalse(owner.adopt("/game/file"))
        }
    }

    @Test
    fun reconnectAndGameReinstallMustNotReuseCachedIdentities() {
        var channel = 2000
        var game = 10331
        val owner = LoaderOwnership(exec = { if (it == "id -u") "$channel" else "$game 1078" })
        assertFalse(owner.isSupported())
        assertEquals(10331, owner.ids()!!.uid)
        channel = 0
        game = 10400
        assertTrue(owner.isSupported())
        assertEquals(10400, owner.ids()!!.uid)
    }

    @Test
    fun successfulChownWithWrongResultMustFail() {
        val owner = LoaderOwnership(exec = {
            when {
                it == "id -u" -> "0"
                it.startsWith("stat -c '%u %g'") -> "10331 1078"
                it.startsWith("stat -c %u") -> "0"
                else -> ""
            }
        })
        assertThrows(IllegalStateException::class.java) { owner.requireOwned("/game/file") }
    }

    @Test
    fun recursiveVerificationRejectsMissedChild() {
        val owner = LoaderOwnership(exec = {
            when {
                it == "id -u" -> "0"
                it.startsWith("stat -c '%u %g'") -> "10331 1078"
                it.startsWith("stat -c %u") -> "10331"
                it.startsWith("find ") -> "10331\n0\n10331"
                else -> ""
            }
        })
        assertThrows(IllegalStateException::class.java) { owner.requireOwned("/game/tree", true) }
    }

    // ---- non-root channel: no chown, access probe instead of st_uid ----

    @Test
    fun shellChannelCannotChownAndSaysSo() {
        val exec = RecordingExec(uid = 2000)
        val owner = LoaderOwnership(exec = exec::run)

        assertFalse(owner.isSupported())
        assertEquals(LoaderOwnership.Ids(10331, 1078), owner.ids())
        assertFalse(owner.adopt("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/x.dll"))
        assertTrue(exec.chowns().isEmpty())
    }

    @Test
    fun shellOwnedFilesThatTheChannelCanReachPassVerification() {
        val exec = RecordingExec(uid = 2000)
        val owner = LoaderOwnership(exec = exec::run)

        // Devicetruth: these carry st_uid 2000 and the game still reads them.
        assertNull(
            owner.verify(
                listOf(
                    "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll",
                    "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/mods",
                ),
            ),
        )
        assertTrue("non-root must not attempt chown", exec.chowns().isEmpty())
    }

    @Test
    fun nonRootRequireOwnedPassesWithoutChownWhenPathIsReachable() {
        val exec = RecordingExec(uid = 2000)
        val owner = LoaderOwnership(exec = exec::run)

        // Must not throw: this is the exact call that used to abort every non-root install.
        owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll")
        owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader", recursive = true)

        assertTrue(exec.chowns().isEmpty())
        assertTrue(exec.commands.any { it.startsWith("if [ -d ") })
        assertTrue("single file must chmod a+rw", exec.chmods().any { it.contains("chmod a+rw") })
        assertTrue("recursive tree must chmod dirs and files", exec.chmods().any { it.startsWith("find ") && it.contains("chmod a+rwx") && it.contains("chmod a+rw") })
    }

    @Test
    fun nonRootNeverChmodsOutsideLoaderRoot() {
        val exec = RecordingExec(uid = 2000)
        val owner = LoaderOwnership(exec = exec::run)

        owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/com.unity.addressables/AssetBundles/k/h/__data")
        owner.requireDirectories("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap")

        assertFalse(
            "must never chmod files/ parent or Addressables bundle",
            exec.chmods().any { it.contains("__data") || it.contains("'com.feimo.astralparty/files'") || it.contains("/files'") },
        )
        assertTrue(
            "must chmod CesiumLoader and bootstrap",
            exec.chmods().any { it.contains("/files/CesiumLoader'") && it.contains("/files/CesiumLoader/bootstrap'") },
        )
    }

    @Test
    fun nonRootChmodFailureDoesNotAbortInstall() {
        val owner = LoaderOwnership(exec = { script ->
            when {
                script == "id -u" -> "2000"
                script.contains("chmod ") -> throw IllegalStateException("Operation not permitted")
                script.startsWith("if [ -d ") -> "accessible"
                else -> ""
            }
        })

        // FUSE devices that reject chmod must still complete installation.
        owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll")
    }

    @Test
    fun rootChannelNeverRunsWorldChmod() {
        val exec = RecordingExec(uid = 0)
        val owner = LoaderOwnership(exec = exec::run)

        owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/bootstrap/x.dll")

        assertTrue(exec.chowns().isNotEmpty())
        assertTrue("root fixes owner via chown and must not chmod 777/666", exec.chmods().isEmpty())
    }

    @Test
    fun hasGameAccessPermissionDistinguishesGameOwnedAndOtherBits() {
        fun probe(statLine: String): Boolean? {
            val owner = LoaderOwnership(exec = { script ->
                when {
                    script == "id -u" -> "2000"
                    script.startsWith("stat -c '%u %g'") -> "10313 1078"
                    script.contains("stat -c '%u %a'") -> statLine
                    else -> ""
                }
            })
            return owner.hasGameAccessPermission("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader")
        }

        assertEquals(true, probe("d 10313 2770"))
        assertEquals(true, probe("d 2000 2777"))
        assertEquals(false, probe("d 2000 2770"))
        assertEquals(true, probe("f 2000 666"))
        assertEquals(false, probe("f 2000 660"))
        assertEquals(null, probe(""))
    }

    @Test
    fun nonRootUnreachablePathFailsVerification() {
        val exec = RecordingExec(uid = 2000, accessible = false)
        val owner = LoaderOwnership(exec = exec::run)

        val problem = owner.verify(listOf("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/mods"))
        assertTrue("unreachable path must be reported", problem!!.contains("Shizuku 无法访问路径"))
        assertThrows(IllegalStateException::class.java) {
            owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/mods")
        }
    }

    @Test
    fun nonRootMustNotClaimTheGameCanReadTheFiles() {
        val owner = LoaderOwnership(exec = RecordingExec(uid = 2000)::run)

        // A channel-side probe proves reachability only; it must never emit wording that claims
        // the game loaded anything (that is only provable from the game's own boot log).
        val problem = owner.verify(listOf("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/mods"))
        assertNull(problem)
        assertFalse(owner.isSupported())
    }

    @Test
    fun channelDisconnectIsReportedAsChannelFailureNotUnreachablePath() {
        val disconnectedAtUid = LoaderOwnership(exec = { throw IllegalStateException("Shizuku 没有运行") })
        val verifyError = disconnectedAtUid.verify(listOf("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/.stage-1"))
        assertTrue(verifyError.orEmpty().contains("提权通道已断开"))
        assertFalse(verifyError.orEmpty().contains("Shizuku 无法访问路径"))

        val requireError = assertThrows(IllegalStateException::class.java) {
            disconnectedAtUid.requireDirectories("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/.stage-1")
        }
        assertTrue(requireError.message.orEmpty().contains("提权通道已断开"))
        assertFalse(requireError.message.orEmpty().contains("Shizuku 无法访问路径"))

        // Mid-probe disconnect after `id -u` already succeeded (exact 11/5333 failure scenario).
        var probes = 0
        val disconnectedMidProbe = LoaderOwnership(exec = { script ->
            when {
                script == "id -u" -> "2000"
                script.contains("chmod ") -> ""
                script.startsWith("if [ -d ") -> {
                    probes++
                    if (probes <= 3) "accessible" else throw IllegalStateException("Shizuku 服务已断开或无响应（binder haven't been received）")
                }
                else -> ""
            }
        })
        val midError = assertThrows(IllegalStateException::class.java) {
            disconnectedMidProbe.requireDirectories("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/.stage-c0949aa7")
        }
        assertTrue(midError.message.orEmpty().contains("提权通道已断开"))
        assertTrue(midError.message.orEmpty().contains("binder haven't been received"))
        assertFalse(midError.message.orEmpty().contains("Shizuku 无法访问路径"))
    }

    @Test
    fun rootRecursiveVerificationBatchesStatInsteadOfSpawningPerFileShells() {
        val commands = mutableListOf<String>()
        val owner = LoaderOwnership(exec = { script ->
            commands += script
            when {
                script == "id -u" -> "0"
                script.startsWith("stat -c '%u %g'") -> "10331 1078"
                script.startsWith("stat -c %u") -> "10331"
                script.startsWith("find ") -> "10331\n10331"
                else -> ""
            }
        })
        owner.requireOwned("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/demo", recursive = true)
        val findCmd = commands.single { it.startsWith("find ") }
        assertTrue("root recursive check must use batch stat (+)", findCmd.contains("-exec stat -c %u {} +"))
        assertFalse("must never spawn per-file sh inside find", findCmd.contains("-exec sh"))
        assertEquals("id -u must only be probed once per requireOwned", 1, commands.count { it == "id -u" })
    }
}
