package com.hiynet.aspatoys.installer

import android.content.Context
import com.hiynet.aspatoys.data.loader.LoaderFs
import android.content.ContextWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * Wrapper wiring tests for [LoaderInstaller]: injected candidate order + mtime must be honored,
 * an unknown newest cache must never fall back to an older supported cache, and status must expose
 * the three-state classification without claiming an unknown hash is injected.
 *
 * The transaction itself (install/restore/atomic publication) is covered by
 * LoaderBundleTransactionTest and LoaderBundleTransactionRealBundleTest.
 */
class LoaderInstallerRecoveryTest {

    private lateinit var root: File
    private lateinit var io: FakeIo
    private lateinit var originalBytes: ByteArray
    private lateinit var patchedBytes: ByteArray

    private val remotePath =
        "/sdcard/Android/data/${LoaderInstaller.GAME_PACKAGE}/files/com.unity.addressables/" +
            "AssetBundles/${LoaderInstaller.BUNDLE_KEY}/0c6650c5e9eccffde61b8397d4694f72/__data"

    @Before
    fun setUp() {
        root = Files.createTempDirectory("loader-installer-test").toFile()
        io = FakeIo()
        originalBytes = InstallerFixtures.original
        patchedBytes = InstallerFixtures.patched
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun stubOwnership(): LoaderOwnership = LoaderOwnership(exec = { script ->
        when {
            script == "id -u" -> "2000"
            script.startsWith("stat -c '%u %g'") -> "10313 1078"
            script.contains("stat -c '%u %a'") -> "d 2000 2777"
            script.startsWith("if [ -d ") -> "accessible"
            else -> ""
        }
    })

    private fun installer(
        candidates: List<String> = listOf(remotePath),
        loaderFs: LoaderFs = FakeLoaderFs(),
        owner: LoaderOwnership = stubOwnership(),
    ): LoaderInstaller =
        LoaderInstaller(
            context = FakeContext(root),
            bundleIo = io,
            originalSource = { originalBytes },
            candidatePaths = { candidates },
            serviceAvailable = { true },
            permissionGranted = { true },
            loaderFs = loaderFs,
            owner = owner,
        )

    private fun sha(bytes: ByteArray) = LoaderBundleTransaction.sha256(bytes)

    private fun seedNewestByMtime(names: List<String>): List<String> {
        // Real files, real mtimes; the production wrapper is expected to consume the supplied order.
        return names.mapIndexed { index, name ->
            val file = File(root, "$name/__data")
            file.parentFile.mkdirs()
            file.writeBytes(ByteArray(16) { (index + 1).toByte() })
            file.setLastModified(10_000L + index * 1_000L)
            file
        }.sortedByDescending { it.lastModified() }
            .map { "/sdcard/Android/data/${LoaderInstaller.GAME_PACKAGE}/files/com.unity.addressables/" +
                "AssetBundles/${LoaderInstaller.BUNDLE_KEY}/${it.parentFile.name}/__data" }
    }

    @Test
    fun statusMustNotCallAnUnknownHashInjected() {
        io.hashes[remotePath] = "aa".repeat(32)

        val status = installer().status()

        assertEquals("aa".repeat(32), status.bundleSha256)
        assertFalse("an unknown SHA-256 is not proof that the bundle was injected", status.injected)
        assertFalse("an unknown SHA-256 is not a supported version", status.supportedVersion)
        assertEquals("未知版本", status.cacheState)
        assertTrue(status.note.contains("未知缓存版本"))
    }

    @Test
    fun statusExposesOriginalInstalledAndUnknownThreeStates() {
        io.hashes[remotePath] = LoaderInstaller.ORIGINAL_SHA256
        assertEquals("原版", installer().status().cacheState)
        assertFalse(installer().status().injected)

        io.hashes[remotePath] = LoaderInstaller.PATCHED_SHA256
        val installed = installer().status()
        assertEquals("已安装", installed.cacheState)
        assertTrue(installed.injected)
        assertTrue(installed.supportedVersion)

        io.hashes[remotePath] = "bb".repeat(32)
        val unknown = installer().status()
        assertEquals("未知版本", unknown.cacheState)
        assertFalse(unknown.injected)
        assertFalse(unknown.supportedVersion)
    }

    @Test
    fun newestMtimeUnknownCacheIsSelectedAndDoesNotFallBackToOlderKnownCache() {
        val candidates = seedNewestByMtime(listOf("a".repeat(32), "b".repeat(32)))
        // seedNewestByMtime orders by real mtime descending, so newest is first.
        io.hashes[candidates[0]] = "cc".repeat(32)
        io.hashes[candidates[1]] = LoaderInstaller.ORIGINAL_SHA256

        val status = installer(candidates).status()

        assertEquals(candidates[0], status.bundlePath)
        assertEquals("cc".repeat(32), status.bundleSha256)
        assertEquals("未知版本", status.cacheState)
        assertFalse(status.supportedVersion)
        assertFalse(status.injected)
    }

    @Test
    fun newestMtimeKnownOriginalIsSelectedEvenWhenOlderNameSortsFirst() {
        val candidates = seedNewestByMtime(listOf("c".repeat(32), "d".repeat(32)))
        io.hashes[candidates[0]] = LoaderInstaller.ORIGINAL_SHA256
        io.hashes[candidates[1]] = LoaderInstaller.PATCHED_SHA256

        val status = installer(candidates).status()

        assertEquals(candidates[0], status.bundlePath)
        assertEquals(LoaderInstaller.ORIGINAL_SHA256, status.bundleSha256)
        assertEquals("原版", status.cacheState)
    }

    @Test
    fun statusHasBackupForKnownVersionAndPayloadFromIoRead() {
        io.hashes[remotePath] = LoaderInstaller.PATCHED_SHA256
        val canonical = File(root, "loader-installer/backups/${LoaderInstaller.ORIGINAL_SHA256}/__data.orig")
        canonical.parentFile.mkdirs()
        canonical.writeBytes(originalBytes)
        io.files["${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1, 2, 3)

        val status = installer().status()

        assertTrue("a verified original backup is available", status.hasBackup)
        assertTrue("payload must be detected through BundleIo.read", status.loaderPayload)
    }

    @Test
    fun unknownVersionDoesNotAdvertiseBackupAvailability() {
        io.hashes[remotePath] = "dd".repeat(32)
        val canonical = File(root, "loader-installer/backups/${LoaderInstaller.ORIGINAL_SHA256}/__data.orig")
        canonical.parentFile.mkdirs()
        canonical.writeBytes(originalBytes)

        val status = installer().status()

        assertFalse("unknown versions must not expose a recovery source", status.hasBackup)
    }

    @Test
    fun serviceAndPermissionFailuresAreReportedWithoutResolvingCandidates() {
        var candidatesAsked = false
        val installer = LoaderInstaller(
            context = FakeContext(root),
            bundleIo = io,
            originalSource = { originalBytes },
            candidatePaths = { candidatesAsked = true; listOf(remotePath) },
            serviceAvailable = { false },
            permissionGranted = { true },
        )

        val status = installer.status()

        assertFalse(status.shizukuAlive)
        assertFalse(candidatesAsked)
        assertNotNull(status.note)
    }

    @Test
    fun disablingRestoresOnlyTheEntryPointAndDeletesNoPayload() {
        val fs = FakeLoaderFs().apply {
            files["${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1, 2, 3)
            files["${LoaderInstaller.LOADER_ROOT}/mods/FontMod/FontMod.dll"] = byteArrayOf(4, 5)
            files["${LoaderInstaller.LOADER_ROOT}/configs/loader.json"] = """{"theme":"dark"}""".toByteArray()
        }
        val before = fs.files.mapValues { it.value.copyOf() }
        io.files[remotePath] = patchedBytes
        io.hashes[remotePath] = LoaderInstaller.PATCHED_SHA256

        installer(loaderFs = fs).setEnabled(false) { }

        assertEquals("disable only writes the original bundle back", LoaderInstaller.ORIGINAL_SHA256, io.hashes[remotePath])
        assertEquals("the game bundle is restored exactly once", 1, io.publishCount)
        assertEquals("no loader file may be deleted by disable", 0, fs.deletes)
        assertEquals(before.keys, fs.files.keys)
        before.forEach { (path, bytes) -> assertTrue("$path must stay byte-identical", bytes.contentEquals(fs.files[path])) }
    }

    @Test
    fun enablingAnAlreadyInjectedBundleNeverPublishesTheBundledSdkOverTheOnlineOne() {
        val fs = FakeLoaderFs()
        val onlineSdk = byteArrayOf(9, 9, 9, 9)
        io.files["${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"] = onlineSdk
        io.files[remotePath] = patchedBytes
        io.hashes[remotePath] = LoaderInstaller.PATCHED_SHA256

        installer(loaderFs = fs).setEnabled(true) { }

        assertEquals("re-enabling must not rewrite the game bundle", 0, io.publishCount)
        assertEquals(LoaderInstaller.PATCHED_SHA256, io.hashes[remotePath])
        assertTrue(
            "the online SDK must survive re-enable",
            onlineSdk.contentEquals(io.files["${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"]),
        )
        assertEquals(0, fs.deletes)
    }

    @Test
    fun enablingWithoutPayloadIsRefusedBeforeTouchingTheBundle() {
        io.files[remotePath] = originalBytes
        io.hashes[remotePath] = LoaderInstaller.ORIGINAL_SHA256

        val failure = runCatching { installer().setEnabled(true) { } }.exceptionOrNull()

        assertNotNull(failure)
        assertEquals("请先安装内置加载器", failure?.message)
        assertEquals(0, io.publishCount)
    }

    @Test
    fun hookDetectionDistinguishesOfficialInjectedAndUnreadableBundles() {
        assertEquals(false, LoaderInstaller.hookState(originalBytes))
        assertEquals(true, LoaderInstaller.hookState(patchedBytes))
        assertEquals(null, LoaderInstaller.hookState(ByteArray(64) { 7 }))
    }

    private val sdkPath = "${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"

    @Test
    fun hotUpdatedCacheWithoutEntryIsReportedForReinjectionAndReadOnlyOnce() {
        io.files[sdkPath] = byteArrayOf(1)
        io.files[remotePath] = originalBytes
        io.hashes[remotePath] = "a1".repeat(32)

        val status = installer().status()
        repeat(3) { installer().status() }

        assertEquals(false, status.unknownCacheHook)
        assertTrue(status.needsReinject)
        assertFalse(status.entryPresent)
        assertEquals("the whole bundle is read once per sha256", 1, io.reads.count { it == remotePath })
    }

    @Test
    fun unrecordedCacheThatAlreadyCarriesTheEntryIsNotReportedForReinjection() {
        io.files[sdkPath] = byteArrayOf(1)
        io.files[remotePath] = patchedBytes
        io.hashes[remotePath] = "a2".repeat(32)

        val status = installer().status()

        assertEquals("未知版本", status.cacheState)
        assertTrue(status.entryPresent)
        assertFalse(status.needsReinject)
    }

    @Test
    fun unreadableCacheIsNotGuessedNorReadAgain() {
        io.files[sdkPath] = byteArrayOf(1)
        io.files[remotePath] = ByteArray(64) { 7 }
        io.hashes[remotePath] = "a3".repeat(32)

        val status = installer().status()
        installer().status()

        assertEquals(null, status.unknownCacheHook)
        assertFalse(status.needsReinject)
        assertEquals(1, io.reads.count { it == remotePath })
    }

    @Test
    fun bundleIsNotReadWhenTheCacheIsKnownOrThePayloadIsMissing() {
        io.files[remotePath] = originalBytes
        io.hashes[remotePath] = "a4".repeat(32)
        assertFalse(installer().status().needsReinject)

        io.files[sdkPath] = byteArrayOf(1)
        io.hashes[remotePath] = LoaderInstaller.ORIGINAL_SHA256
        val disabled = installer().status()
        assertTrue(disabled.supportedVersion)
        assertFalse(disabled.needsReinject)
        assertEquals(0, io.reads.count { it == remotePath })
    }

    @Test
    fun forceUninstallRestoresEveryCacheWhateverItsStateAndDeletesTheLoader() {
        fun cache(name: String) = "/sdcard/Android/data/${LoaderInstaller.GAME_PACKAGE}/files/com.unity.addressables/" +
            "AssetBundles/${LoaderInstaller.BUNDLE_KEY}/$name/__data"
        val installed = cache("1".repeat(32))      // 已注入，靠内置原包还原
        val orphan = cache("2".repeat(32))         // 未知指纹但带加载器入口，没有原包 → 清除
        val cleanUnknown = cache("3".repeat(32))   // 未知指纹、没有入口（官方新版）→ 保留
        val original = cache("4".repeat(32))       // 已是原版 → 保留
        io.files[installed] = patchedBytes; io.hashes[installed] = LoaderInstaller.PATCHED_SHA256
        io.files[orphan] = patchedBytes; io.hashes[orphan] = "ee".repeat(32)
        io.files[cleanUnknown] = originalBytes; io.hashes[cleanUnknown] = "ff".repeat(32)
        io.files[original] = originalBytes; io.hashes[original] = LoaderInstaller.ORIGINAL_SHA256
        val fs = FakeLoaderFs().apply {
            files["${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1)
            files["${LoaderInstaller.LOADER_ROOT}/mods/AudioSkinMod/config.json"] = "{}".toByteArray()
        }
        val evicted = mutableListOf<String>()
        val installer = LoaderInstaller(
            context = FakeContext(root), bundleIo = io, originalSource = { originalBytes },
            candidatePaths = { listOf(installed, orphan, cleanUnknown, original, "/sdcard/evil/__data") },
            serviceAvailable = { true }, permissionGranted = { true }, loaderFs = fs,
            evictCacheDir = { dir -> evicted += dir; io.files.remove("$dir/__data"); io.hashes.remove("$dir/__data") },
        )

        installer.forceUninstall { }

        assertEquals(LoaderInstaller.ORIGINAL_SHA256, io.hashes[installed])
        assertEquals(listOf(orphan.removeSuffix("/__data")), evicted)
        assertEquals("ff".repeat(32), io.hashes[cleanUnknown])
        assertEquals(LoaderInstaller.ORIGINAL_SHA256, io.hashes[original])
        assertTrue("the whole loader directory is removed", fs.files.keys.none { it.startsWith(LoaderInstaller.LOADER_ROOT) })
        assertTrue(io.stopCount >= 1)
    }

    @Test
    fun forceUninstallStillDeletesTheLoaderWhenNoCacheExists() {
        val fs = FakeLoaderFs().apply { files["${LoaderInstaller.LOADER_ROOT}/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1) }
        LoaderInstaller(
            context = FakeContext(root), bundleIo = io, originalSource = { originalBytes }, candidatePaths = { emptyList() },
            serviceAvailable = { true }, permissionGranted = { true }, loaderFs = fs,
        ).forceUninstall { }
        assertTrue(fs.files.isEmpty())
    }

    private class FakeLoaderFs : LoaderFs {
        val files = linkedMapOf<String, ByteArray>()
        val directories = linkedSetOf<String>()
        var deletes = 0

        private fun gone(path: String) {
            files.keys.removeAll { it == path || it.startsWith("$path/") }
            directories.removeAll { it == path || it.startsWith("$path/") }
        }

        override fun isAvailable() = true
        override fun exists(path: String) = path in files || path in directories
        override fun readText(path: String) = files[path]?.toString(Charsets.UTF_8)
        override fun writeText(path: String, text: String) { files[path] = text.toByteArray() }
        override fun readBytes(path: String) = files[path]
        override fun fileSize(path: String) = files[path]?.size?.toLong() ?: 0L
        override fun listDirectories(path: String) = directories.filter { it.startsWith("$path/") }
            .map { it.removePrefix("$path/").substringBefore('/') }.distinct()
        override fun listFiles(path: String) = files.keys.filter { it.startsWith("$path/") }
            .map { it.removePrefix("$path/") }.filter { !it.contains('/') }
        override fun makeDirectories(path: String) { directories += path }
        override fun move(from: String, to: String) {
            val bytes = files.remove(from) ?: error("move 源不存在：$from")
            files[to] = bytes
        }
        override fun copyIn(localFile: File, remotePath: String) { files[remotePath] = localFile.readBytes() }
        override fun delete(path: String) { deletes++; gone(path) }
        override val lastError: String? = null
    }

    private fun projectRoot(): File {
        var dir = File(System.getProperty("user.dir")).absoluteFile
        while (dir.parentFile != null && !File(dir, "settings.gradle.kts").isFile) {
            dir = dir.parentFile
        }
        return dir
    }

    private class FakeIo : BundleIo {
        val files = mutableMapOf<String, ByteArray>()
        val hashes = mutableMapOf<String, String>()
        val reads = mutableListOf<String>()
        var stopCount = 0
        var publishCount = 0

        override fun read(path: String): ByteArray {
            reads += path
            return files[path] ?: ByteArray(0)
        }

        override fun hash(path: String): String = hashes[path] ?: sha(files[path] ?: ByteArray(0))

        override fun publish(path: String, bytes: ByteArray, expectedSha256: String) {
            require(sha(bytes) == expectedSha256)
            publishCount++
            files[path] = bytes.copyOf()
            hashes[path] = expectedSha256
        }

        override fun stopGame() {
            stopCount++
        }

        private fun sha(bytes: ByteArray) = LoaderBundleTransaction.sha256(bytes)
    }

    private class FakeContext(private val dir: File) : ContextWrapper(null as Context?) {
        override fun getExternalFilesDir(type: String?): File = dir
        override fun getFilesDir(): File = dir
    }
}
