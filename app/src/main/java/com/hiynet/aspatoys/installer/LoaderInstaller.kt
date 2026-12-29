package com.hiynet.aspatoys.installer

import android.content.Context
import android.content.res.Configuration
import com.hiynet.aspatoys.data.loader.BuiltinModDeployer
import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.loader.PayloadBatch
import com.hiynet.aspatoys.data.loader.PayloadScript
import com.hiynet.aspatoys.ui.theme.OverlayPalette
import com.hiynet.cesiumloader.core.AndroidPaths
import com.hiynet.cesiumloader.core.unity.TextAssetPatch
import com.hiynet.cesiumloader.core.unity.UnityFs
import com.hiynet.cesiumloader.core.unity.UnityFsWriter
import java.io.File
import java.security.MessageDigest

/**
 * 加载器安装器：把引导调用写进游戏的热更缓存包，并把 SDK / 引导 DLL 放到加载器目录。
 *
 * 全部写盘都经 [ShizukuShell]（`shell` 身份）完成，因为目标在游戏的私有目录里。
 *
 * 已知旧版使用随包校验过的产物。其它版本在本机编辑当前缓存内的程序集。
 * 恢复记录按缓存路径和修改前后的 SHA-256 保存。
 */
class LoaderInstaller(
    private val context: Context,
    private val gamePackage: String = GAME_PACKAGE,
    private val bundleIo: BundleIo = ShizukuBundleIo(File(workspace(context, gamePackage), "transport"), gamePackage),
    private val originalSource: () -> ByteArray = { context.assets.open(ORIGINAL_ASSET).use { it.readBytes() } },
    private val candidatePaths: () -> List<String> = { discoverBundlePaths(gamePackage) },
    private val serviceAvailable: () -> Boolean = { ShizukuShell.isServiceAlive() },
    private val permissionGranted: () -> Boolean = { ShizukuShell.hasPermission() },
    private val loaderFs: LoaderFs = ShizukuLoaderFs(),
    private val editAssembly: (ByteArray) -> ByteArray = OfflineAssemblyPatcher(context, gamePackage)::patch,
    private val checkNativeLoader: () -> Unit = { rejectNativeLoader(gamePackage) },
    /** 删除一个热更缓存版本目录，让游戏下次启动重新下载官方资源（强制卸载的最后手段）。 */
    private val evictCacheDir: (String) -> Unit = { dir ->
        ShizukuShell.exec("rm -rf " + ShizukuShell.quote(dir))
        check(ShizukuShell.exec("test -e " + ShizukuShell.quote(dir) + " && echo yes; true").trim() != "yes") { "缓存目录删除失败：$dir" }
    },
    private val owner: LoaderOwnership = if (gamePackage != GAME_PACKAGE) LoaderOwnership(gamePackage) else LoaderOwnership.default,
) {

    companion object {
        const val GAME_PACKAGE = "com.feimo.astralparty"
        const val BUNDLE_KEY = "4da1f23c112208b0f8df2a1327b4e4ce"
        const val ASSEMBLY = "AstralParty.Runtime.dll"

        /** 旧版 3.3.0-1.0.0 的原包及内置恢复对应指纹。 */
        const val ORIGINAL_SHA256 = "77da946bf7d331351a93ff16707aab426f534b7577a771f21267478b7bc70c87"
        const val PATCHED_SHA256 = "37fc6d8576529a501c9a3aa0bef25ad70ad13881c0b811f9d245d434eac57991"
        /** 官服 3.3.0-2.0.0 原版缓存，用本机编辑器处理并独立备份。 */
        private const val HOT_UPDATE_2_0_0_SHA256 = "50b19244b64c1087465eb7af9533fe7a12788787cc800add91216ca9a3664641"
        const val ORIGINAL_ASSET = "cesium/recovery/original.bundle"

        /** 随包注入产物的指纹，防止 assets 被换掉。 */
        const val INJECTED_SHA256 = "b5ed46ddef35842d1695476ca6edfc2849f8938f22f02ddb05c608dd91ab4b2c"

        const val SDK_ASSET = "cesium/sdk/CesiumLoader.SDK.dll"
        const val BOOTSTRAP_ASSET = "cesium/bootstrap/CesiumLoader.Mobile.Bootstrap.dll"
        const val MODS_ASSET_DIR = "cesium/mods"
        const val INJECTED_ASSET = "cesium/AstralParty.Runtime.injected.dll"

        /** `syncLoaderAssets` 从发行版 zip 写出来的加载器版本。 */
        const val LOADER_VERSION_ASSET = "cesium/loader.json"

        /** 读不到 loader.json 时用的基线版本。 */
        const val FALLBACK_LOADER_VERSION = "3.8.7"

        val LOADER_ROOT = "/sdcard/Android/data/$GAME_PACKAGE/files/CesiumLoader"

        /** 与 [com.hiynet.cesiumloader.core.CesiumLayout] 保持一致：SDK 在 sdk/，引导在 bootstrap/。 */
        val BOOTSTRAP_REMOTE = "$LOADER_ROOT/bootstrap/CesiumLoader.Mobile.Bootstrap.dll"

        private fun workspace(context: Context, gamePackage: String): File {
            require(AndroidPaths.isValidPackageName(gamePackage))
            val base = File(context.getExternalFilesDir(null) ?: context.filesDir, "loader-installer")
            return if (gamePackage == GAME_PACKAGE) base else File(base.parentFile, "loader-installer-channels/$gamePackage")
        }

        fun installedGamePackages(exec: (String) -> String = { ShizukuShell.exec(it) }): List<String> {
            val output = runCatching { exec("pm list packages --user current") }
                .getOrNull()?.takeIf { it.isNotBlank() }
                ?: exec("pm list packages")
            return parseInstalledGamePackages(output)
        }

        internal fun parseInstalledGamePackages(pmOutput: String): List<String> =
            pmOutput.lineSequence()
                .map { it.removePrefix("package:").trim() }
                .filter(AndroidPaths::isGamePackage)
                .distinct()
                .sorted()
                .toList()

        /**
         * Pick an installed channel package when the user has not explicitly chosen one yet:
         * - if only one game package is installed, select it;
         * - if the default package is not installed at all, select the first installed channel package.
         */
        fun autoSelectPackage(installed: List<String>, current: String, selected: String?): String? {
            if (selected != null || installed.isEmpty()) return null
            val single = installed.singleOrNull()
            if (single != null) return single.takeIf { it != current }
            return if (current in installed) null else installed.first()
        }

        private val HookAscii = "CesiumLoader".toByteArray(Charsets.US_ASCII)
        private val HookUtf16 = "CesiumLoader".toByteArray(Charsets.UTF_16LE)
        private val AssetHooksAscii = "__CesiumAssetHooks".toByteArray(Charsets.US_ASCII)
        private val AssetHooksUtf16 = "__CesiumAssetHooks".toByteArray(Charsets.UTF_16LE)

        /**
         * 缓存包里的热更程序集是否带加载器入口：true = 带，false = 干净，null = 包读不懂。
         * 官方程序集不会出现 "CesiumLoader"；注入版在元数据名（ASCII）或字符串常量（UTF-16）里都有。
         */
        internal fun hookState(bundle: ByteArray): Boolean? = runCatching {
            val container = UnityFs.parse(bundle)
            container.nodes.any { node ->
                val data = container.readNode(node)
                indexOf(data, HookAscii) >= 0 || indexOf(data, HookUtf16) >= 0
            }
        }.getOrNull()

        /** 按 `(bundlePath, sha256)` 缓存资源钩子与引导钩子检测结果，避免重复解压 18 MB 缓存包。 */
        private val assetHooksCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
        private val bootHookCache = java.util.concurrent.ConcurrentHashMap<String, BootHook>()

        /** 读不懂的包也要记下来，否则每次刷新都会重读一遍。 */
        private enum class BootHook(val present: Boolean?) {
            PRESENT(true), ABSENT(false), UNREADABLE(null);

            companion object {
                fun of(state: Boolean?) = entries.first { it.present == state }
            }
        }

        /** 按 `(catalogPath, size, mtime)` 缓存 `catalog_*.json` 中 `AstralParty.Runtime.dll` 的目标哈希。 */
        private val catalogHashCache = java.util.concurrent.ConcurrentHashMap<String, String>()

        /**
         * 缓存包里的热更程序集是否已织入 `__CesiumAssetHooks`（Content Patcher 贴图/音频/视频钩子）：
         * true = 已织入，false = 未织入，null = 包读不懂。
         */
        internal fun assetHooksState(bundle: ByteArray): Boolean? = runCatching {
            val container = UnityFs.parse(bundle)
            container.nodes.any { node ->
                val data = container.readNode(node)
                indexOf(data, AssetHooksAscii) >= 0 || indexOf(data, AssetHooksUtf16) >= 0
            }
        }.getOrNull()

        private fun indexOf(data: ByteArray, needle: ByteArray): Int {
            if (needle.isEmpty() || data.size < needle.size) return -1
            val first = needle[0]
            outer@ for (i in 0..data.size - needle.size) {
                if (data[i] != first) continue
                for (j in 1 until needle.size) if (data[i + j] != needle[j]) continue@outer
                return i
            }
            return -1
        }

        /**
         * 解析当前游戏最新 `catalog_*.json` 中 `AstralParty.Runtime.dll` 对应的 32 位内容哈希。
         * 结果按 `(路径, 大小, mtime)` 缓存，避免每次刷新都通过 Shizuku 重读 ~9 MB 的 catalog。
         */
        internal fun resolveCatalogRuntimeHash(gamePackage: String): String? = runCatching {
            val addressablesDir = File(AndroidPaths.gameFilesDir(gamePackage), "com.unity.addressables").invariantSeparatorsPath
            val catalogPath = ShizukuShell.exec("ls -t " + ShizukuShell.quote(addressablesDir) + "/catalog_*.json 2>/dev/null | head -n 1; true")
                .trim()
                .takeIf { it.isNotEmpty() && it.endsWith(".json") }
                ?: return@runCatching null
            val stat = ShizukuShell.exec("stat -c '%s %Y' " + ShizukuShell.quote(catalogPath) + " 2>/dev/null; true").trim()
            val cacheKey = if (stat.isNotEmpty()) "$catalogPath#$stat" else null
            if (cacheKey != null) {
                catalogHashCache[cacheKey]?.let { return@runCatching it.ifEmpty { null } }
            }
            val bytes = ShizukuShell.execBytes("cat " + ShizukuShell.quote(catalogPath))
            val resolved = AddressablesCatalog.parse(bytes).bundleHashFor(ASSEMBLY)
            if (cacheKey != null) {
                if (catalogHashCache.size > 16) catalogHashCache.clear()
                catalogHashCache[cacheKey] = resolved.orEmpty()
            }
            resolved
        }.getOrNull()

        /**
         * 将 `catalog_*.json` 指向的当前生效缓存提升到候选列表首位，避免旧热更缓存因 `mtime` 较新被误选。
         */
        internal fun prioritizeCatalogBundle(
            candidates: List<String>,
            catalogHash: String?,
            crossKeyMatches: List<String> = emptyList(),
        ): List<String> {
            val normalized = catalogHash?.lowercase()?.takeIf { it.matches(Regex("[a-f0-9]{32}")) }
                ?: return candidates.distinct()
            val suffix = "/$normalized/__data"
            val matchedInCandidates = candidates.filter { it.endsWith(suffix) }
            val promoted = if (matchedInCandidates.isNotEmpty()) {
                matchedInCandidates
            } else {
                crossKeyMatches.filter { it.endsWith(suffix) }
            }
            return (promoted + candidates).distinct()
        }

        private fun discoverBundlePaths(gamePackage: String): List<String> {
            val bundleRoot = AndroidPaths.bundleCacheDir(gamePackage).invariantSeparatorsPath
            val base = File(bundleRoot, BUNDLE_KEY).invariantSeparatorsPath
            val pattern = ShizukuShell.quote(base) + "/*/__data"
            // Unity leaves old version folders behind; prefer the newest cache as fallback when catalog is unavailable.
            val byMtime = ShizukuShell.exec("ls -t $pattern 2>/dev/null; true")
                .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val catalogHash = resolveCatalogRuntimeHash(gamePackage)
            if (catalogHash == null) return byMtime
            val suffix = "/$catalogHash/__data"
            val crossKeyMatches = if (byMtime.any { it.endsWith(suffix) }) {
                emptyList()
            } else {
                val crossPattern = ShizukuShell.quote(bundleRoot) + "/*/$catalogHash/__data"
                ShizukuShell.exec("ls -t $crossPattern 2>/dev/null; true")
                    .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            }
            return prioritizeCatalogBundle(byMtime, catalogHash, crossKeyMatches)
        }

        private fun rejectNativeLoader(gamePackage: String) {
            val quoted = ShizukuShell.quote(gamePackage)
            val rawPaths = runCatching { ShizukuShell.exec("pm path --user current $quoted") }
                .getOrNull()?.takeIf { it.contains("package:") }
                ?: ShizukuShell.exec("pm path $quoted")
            val paths = rawPaths.lineSequence()
                .filter { it.startsWith("package:") }
                .map { it.removePrefix("package:").trim() }
                .toList()
            require(paths.isNotEmpty()) { "当前用户空间没有安装所选游戏：$gamePackage" }
            for (path in paths) {
                require(!ApkZipScanner.containsNativeLoader(path)) { "检测到原生加载器，拒绝叠加安装。请先恢复官方客户端。" }
            }
        }
    }

    data class Status(
        val shizukuAlive: Boolean = false,
        val shizukuGranted: Boolean = false,
        val bundlePath: String? = null,
        val bundleSha256: String? = null,
        val injected: Boolean = false,
        val supportedVersion: Boolean = false,
        val hasBackup: Boolean = false,
        val loaderPayload: Boolean = false,
        val note: String = "",
        val cacheState: String = "未检测",
        /** 加载器文件属主有问题时的说明（游戏会读不到，表现为「装了但没模组」）。 */
        val ownershipWarning: String? = null,
        val overlayState: BuiltinOverlay.State? = null,
        val legacyBootstrapFound: Boolean = false,
        /** `logs/bootstrap-*.log` 中最新一份文件名；为空说明游戏尚未成功进入托管引导或无日志写入权限。 */
        val latestBootLog: String? = null,
        /**
         * 缓存版本不认识、但加载器文件还在时，实际查一遍缓存包里有没有加载器入口：
         * `true` = 有，只是本机没有恢复记录（换过设备、清过数据），游戏照常加载；
         * `false` = 没有，多半是游戏热更新换了新缓存；`null` = 没查或包读不懂。
         */
        val unknownCacheHook: Boolean? = null,
    ) {
        /** 游戏启动时会经过加载器入口，不管本机认不认识这份缓存。 */
        val entryPresent: Boolean get() = injected || unknownCacheHook == true

        /** 加载器文件还在，只差把入口重新写进当前缓存。用户主动停用的不算。 */
        val needsReinject: Boolean
            get() = shizukuGranted && bundleSha256 != null && loaderPayload && !injected &&
                !supportedVersion && unknownCacheHook == false
    }

    private val isChannel = gamePackage != GAME_PACKAGE
    private val loaderRoot = AndroidPaths.gameLoaderDir(gamePackage).invariantSeparatorsPath
    private val bootstrapPath = "$loaderRoot/bootstrap/CesiumLoader.Mobile.Bootstrap.dll"
    private val workDir: File get() = workspace(context, gamePackage).apply { mkdirs() }

    private val originalPayload by lazy { originalSource() }
    private val channelCompatibility by lazy {
        ChannelRuntimeCompatibility.bundled(context, editAssembly, OfflineAssemblyPatcher(context, gamePackage)::patchReference)
    }
    private val transaction by lazy {
        val editor = CurrentCacheEditor { input, log ->
            val force = AppSettings(context).forceChannelCompatibility
            if (isChannel || force) channelCompatibility.patch(input, force, log)
            else editAssembly(input)
        }
        LoaderBundleTransaction(
            workDir, bundleIo, { originalPayload }, ::patchBundle, ::deployPayload,
            ORIGINAL_SHA256, PATCHED_SHA256, editor::patch,
            useLegacyProfile = !isChannel,
            needsBundleUpgrade = { assetHooksState(it) == false },
            allowInPlaceUpgrade = { hookState(it) == true && assetHooksState(it) == false },
            alreadyPatched = { hookState(it) == true },
            verifiedOriginalHashes = if (isChannel) emptySet() else setOf(HOT_UPDATE_2_0_0_SHA256),
        )
    }

    /**
     * 检查当前游戏最新热更缓存包是否已织入 `__CesiumAssetHooks`：
     * - `true`：已织入，Content Patcher 的贴图/音效/视频钩子可用；
     * - `false`：未织入（原版包或旧版加载器注入包），需在加载器页重新安装/补织；
     * - `null`：尚未授权或找不到缓存包。
     */
    fun hasAssetHooks(): Boolean? {
        if (!serviceAvailable() || !permissionGranted()) return null
        val path = runCatching { resolveBundle() }.getOrNull() ?: return null
        val sha = runCatching { bundleIo.hash(path) }.getOrNull() ?: return null
        val cacheKey = "$path#$sha"
        assetHooksCache[cacheKey]?.let { return it }
        val bytes = runCatching { bundleIo.read(path) }.getOrNull() ?: return null
        bootHookCache[cacheKey] = BootHook.of(hookState(bytes))
        val state = assetHooksState(bytes) ?: return null
        assetHooksCache[cacheKey] = state
        return state
    }

    /** 检查当前游戏最新热更缓存包是否包含 `CesiumLoader` 引导入口。 */
    fun hasBootHook(): Boolean? {
        if (!serviceAvailable() || !permissionGranted()) return null
        val path = runCatching { resolveBundle() }.getOrNull() ?: return null
        val sha = runCatching { bundleIo.hash(path) }.getOrNull() ?: return null
        return bootHookIn(path, sha)
    }

    /** 要读整个缓存包，所以同一份内容只查一次；读取失败不记，下次再试。 */
    private fun bootHookIn(path: String, sha: String): Boolean? {
        val cacheKey = "$path#$sha"
        bootHookCache[cacheKey]?.let { return it.present }
        val bytes = runCatching { bundleIo.read(path) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        assetHooksState(bytes)?.let { assetHooksCache[cacheKey] = it }
        return BootHook.of(hookState(bytes)).also { bootHookCache[cacheKey] = it }.present
    }

    // ---------------------------------------------------------------- 状态

    fun status(): Status {
        owner.reset()
        val selectedMode = ShizukuShell.selectedMode()
        val rootSelected = selectedMode == com.hiynet.aspatoys.data.settings.AppSettings.PrivilegeRoot
        val wirelessSelected = selectedMode == com.hiynet.aspatoys.data.settings.AppSettings.PrivilegeWireless
        if (!serviceAvailable()) {
            return Status(
                note = when {
                    rootSelected -> "Root 不可用：${RootShell.lastError ?: "没有找到 su"}"
                    wirelessSelected -> com.hiynet.aspatoys.installer.wireless.WirelessShellManager.lastError
                        ?: "内置无线调试服务没有运行：先配对或连接无线调试"
                    else -> "Shizuku 没有运行：先启动 Shizuku 服务"
                },
            )
        }
        if (!permissionGranted()) {
            return Status(
                shizukuAlive = true,
                note = when {
                    rootSelected -> "Root 不可用：${RootShell.lastError ?: "没有拿到 su 权限"}"
                    wirelessSelected -> "内置无线调试服务未就绪"
                    else -> "还没授权 Shizuku"
                },
            )
        }

        val resolution = runCatching { resolveBundle() }
        val path = resolution.getOrNull()
            ?: return Status(shizukuAlive = true, shizukuGranted = true,
                note = resolution.exceptionOrNull()?.message ?: "找不到游戏缓存包：先启动一次游戏")
        val sha = runCatching { bundleIo.hash(path) }.getOrNull()
        val state = transaction.classify(sha, path)

        val payloadReady = runCatching { hasPayload() }.getOrDefault(false)
        val unknownCacheHook =
            if (state == LoaderBundleTransaction.State.UNKNOWN && payloadReady && sha != null) bootHookIn(path, sha) else null
        val latestBootLog = if (!payloadReady) null else runCatching {
            loaderFs.listFiles("$loaderRoot/logs")
                .filter { it.startsWith("bootstrap-") && it.endsWith(".log") }
                .maxOrNull()
        }.getOrNull()
        val ownershipWarning = if (!payloadReady) null else owner.verify(
            listOf(path, loaderRoot, "$loaderRoot/logs", bootstrapPath, "$loaderRoot/sdk/CesiumLoader.SDK.dll"),
        ) ?: if (!owner.isSupported() && latestBootLog == null &&
            (owner.hasGameAccessPermission(loaderRoot) == false || owner.hasGameAccessPermission(bootstrapPath) == false)
        ) {
            "加载器目录权限仍为 2770/660 且属主非游戏，部分机型游戏进程无法读取；请点击「重新安装 / 重新注入」放开权限，若仍无效请改用 Root 模式或 Root 启动 Shizuku"
        } else {
            null
        }

        return Status(
            shizukuAlive = true,
            shizukuGranted = true,
            bundlePath = path,
            bundleSha256 = sha,
            injected = state == LoaderBundleTransaction.State.INSTALLED,
            supportedVersion = state != LoaderBundleTransaction.State.UNKNOWN,
            hasBackup = transaction.backupAvailable(sha, path),
            loaderPayload = payloadReady,
            note = when {
                sha == null -> "读不到缓存包指纹"
                state == LoaderBundleTransaction.State.ORIGINAL -> "原版缓存包，可以安装"
                state == LoaderBundleTransaction.State.INSTALLED -> "已识别当前缓存的加载器入口，可更新或还原"
                unknownCacheHook == true -> "当前缓存已带加载器入口，但本机没有它的恢复记录，游戏可以正常加载"
                unknownCacheHook == false -> "当前缓存里没有加载器入口，重新注入即可"
                else -> "未知缓存版本，安装时将在本机检查并编辑当前程序集"
            },
            cacheState = when (state) {
                LoaderBundleTransaction.State.ORIGINAL -> "原版"
                LoaderBundleTransaction.State.INSTALLED -> "已安装"
                LoaderBundleTransaction.State.UNKNOWN -> "未知版本"
            },
            ownershipWarning = ownershipWarning,
            overlayState = runCatching { BuiltinOverlay(context, loaderFs).state(loaderRoot) }.getOrNull(),
            legacyBootstrapFound = runCatching {
                loaderFs.exists("$loaderRoot/${com.hiynet.aspatoys.data.updates.ManagedLoaderUpdate.LEGACY_BOOTSTRAP_RELATIVE}")
            }.getOrDefault(false),
            latestBootLog = latestBootLog,
            unknownCacheHook = unknownCacheHook,
        )
    }

    // ---------------------------------------------------------------- 安装

    /** 安装：备份原包 → 注入程序集 → 重封装容器 → 部署载荷 → 写回。返回安装后的状态。 */
    fun install(log: (String) -> Unit): Status {
        require(permissionGranted()) { "先给 Shizuku / Root 授权" }
        owner.reset()
        if (isChannel) checkNativeLoader()
        // Reject links before the state snapshot can read or restore any configuration.
        if (loaderFs is ShizukuLoaderFs) ShizukuShell.exec(PayloadScript(loaderRoot, null).guard())
        // 重新安装内置版本：继承每个模组原来的启用 / 停用状态与玩家配置。
        com.hiynet.aspatoys.data.loader.ModStatePreserver(loaderFs).preserve(loaderRoot, log) {
            transaction.install(resolveBundle(), log)
        }
        return status()
    }

    /** 还原：把备份的原包写回去。损坏的旧备份不会被当作原版；内置恢复资源也必须通过指纹校验。 */
    fun restore(log: (String) -> Unit): Status {
        require(permissionGranted()) { "先给 Shizuku / Root 授权" }
        transaction.restore(resolveBundle(), log)
        return status()
    }

    /** 仅把加载器入口重新注入到当前最新的游戏热更缓存（适合游戏热更新后使用，不覆盖现有 SDK、模组与配置）。 */
    fun injectGame(log: (String) -> Unit): Status {
        require(permissionGranted()) { "先给 Shizuku / Root 授权" }
        owner.reset()
        val path = resolveBundle()
        if (isChannel) checkNativeLoader()
        check(hasPayload()) { "未检测到已安装的加载器文件，请先点击「安装内置加载器」" }
        adoptOwnership(log)
        transaction.enable(path, log)
        log("已完成游戏缓存注入；请完全退出并重新启动游戏")
        return status()
    }

    /** Keep all payload/configuration files while switching only the verified game entry point. */
    fun setEnabled(enabled: Boolean, log: (String) -> Unit): Status {
        require(permissionGranted()) { "先给 Shizuku / Root 授权" }
        owner.reset()
        val path = resolveBundle()
        if (enabled) {
            if (isChannel) checkNativeLoader()
            check(hasPayload()) { "请先安装内置加载器" }
            // Enabling must not deploy the bundled SDK over an online update.
            adoptOwnership(log)
            transaction.enable(path, log)
        } else {
            transaction.restore(path, log)
        }
        log(if (enabled) "已启用加载器；请重新启动游戏" else "已禁用加载器；模组、配置和预设全部保留")
        return status()
    }

    /** Remove payload and backups only after the game bundle is restored and verified. */
    fun uninstall(log: (String) -> Unit): Status {
        require(permissionGranted()) { "先给 Shizuku / Root 授权" }
        owner.reset()
        val path = resolveBundle()
        LoaderRemoval.remove(loaderFs, loaderRoot,
            restoreOriginal = {
                val restored = transaction.restore(path, log)
                check(bundleIo.hash(path) == restored) { "原包校验失败，未删除加载器文件" }
                for (other in validatedBundlePaths().filter { it != path }) {
                    if (transaction.classify(bundleIo.hash(other), other) == LoaderBundleTransaction.State.INSTALLED) {
                        transaction.restore(other, log)
                    }
                }
            },
            cleanupLocal = {
                check(workDir.deleteRecursively()) { "游戏加载器已删除，但安装缓存清理失败" }
                val updateCache = File(context.cacheDir, "updates")
                check(File(updateCache, "loader.zip").let { !it.exists() || it.delete() }) { "加载器下载包清理失败" }
                updateCache.listFiles()?.filter { it.name.startsWith("loader-stage-") }?.forEach {
                    check(it.deleteRecursively()) { "加载器临时文件清理失败" }
                }
            }, gamePackage = gamePackage)
        log("加载器、模组、配置、预设和安装备份已删除，游戏原包已恢复")
        return status()
    }

    /**
     * 强制卸载：不看当前状态、不要求有备份，先把**每一个**热更缓存恢复成官方原样，再删掉整个加载器目录。
     *
     * 每个缓存版本按顺序处理：
     * 1. 已是原版 → 不动；
     * 2. 已注入且有校验过的原包（备份 / 恢复记录 / 内置原包）→ 写回并校验；
     * 3. 未知版本但程序集里找不到加载器入口（例如游戏更新后的官方包）→ 不动；
     * 4. 其余（含加载器入口却没有对应原包、写回失败、包已损坏读不懂）→ 删除该缓存版本目录，
     *    游戏下次启动会重新下载官方资源。
     * 某一步失败不会中断后面的步骤；加载器目录无论如何都会删除，最后汇总报告。
     */
    fun forceUninstall(log: (String) -> Unit): Status {
        check(serviceAvailable() && permissionGranted()) { "请先连接 Shizuku / Root 并授权" }
        owner.reset()
        val problems = mutableListOf<String>()
        GameProcess.stopOrLog(log) { bundleIo.stopGame() }
        val bundleRoot = AndroidPaths.bundleCacheDir(gamePackage).invariantSeparatorsPath
        val valid = Regex(Regex.escape(bundleRoot) + "/[a-f0-9]{32}/[a-f0-9]{32}/__data")
        val paths = runCatching { candidatePaths().distinct() }.getOrElse { problems += "读取缓存列表失败：${it.message}"; emptyList() }
        if (paths.isEmpty()) log("没有找到游戏热更缓存，跳过恢复")
        var evicted = 0
        for (path in paths) {
            if (!valid.matches(path)) { log("跳过异常缓存路径：$path"); continue }
            runCatching { if (forceRestoreBundle(path, log)) evicted++ }
                .onFailure { problems += "${path.substringBeforeLast('/').substringAfterLast('/')}：${it.message}" }
        }
        log("正在删除加载器目录：$loaderRoot")
        runCatching { LoaderRemoval.remove(loaderFs, loaderRoot, restoreOriginal = {}, cleanupLocal = {}, gamePackage = gamePackage) }
            .onSuccess { log("加载器、模组、配置、皮肤、预设和日志已删除") }
            .onFailure { problems += it.message ?: "加载器目录删除失败" }
        if (problems.isEmpty()) {
            // 所有缓存都已是官方原样，本地备份与恢复记录不再有用。
            runCatching { workDir.deleteRecursively() }
            runCatching {
                val updateCache = File(context.cacheDir, "updates")
                File(updateCache, "loader.zip").delete()
                updateCache.listFiles()?.filter { it.name.startsWith("loader-stage-") }?.forEach { it.deleteRecursively() }
            }
        }
        check(problems.isEmpty()) { "强制卸载未完全完成（本地原包备份已保留）：\n" + problems.joinToString("\n") }
        log(if (evicted > 0) "完成。已清除 $evicted 个无法还原的缓存，下次启动游戏会重新下载官方资源（需要联网）" else "完成。游戏资源已是官方原样")
        return status()
    }

    /** 返回 true 表示该缓存被删除、需要游戏重新下载。 */
    private fun forceRestoreBundle(path: String, log: (String) -> Unit): Boolean {
        val version = path.substringBeforeLast('/').substringAfterLast('/')
        val sha = runCatching { bundleIo.hash(path) }.getOrNull()
        when (transaction.classify(sha, path)) {
            LoaderBundleTransaction.State.ORIGINAL -> {
                log("缓存 $version 已是原版")
                return false
            }
            LoaderBundleTransaction.State.INSTALLED -> {
                val restored = runCatching { transaction.restore(path, log) }
                if (restored.isSuccess && runCatching { bundleIo.hash(path) }.getOrNull() == restored.getOrNull()) {
                    log("缓存 $version 已还原为原包")
                    return false
                }
                log("缓存 $version 无法按原包还原（${restored.exceptionOrNull()?.message ?: "校验失败"}）")
            }
            LoaderBundleTransaction.State.UNKNOWN -> {
                val bytes = runCatching { bundleIo.read(path) }.getOrNull()
                if (bytes != null && bytes.isNotEmpty() && hookState(bytes) == false) {
                    log("缓存 $version 是未知版本，但没有加载器入口，保留")
                    return false
                }
                log("缓存 $version 含加载器入口或无法识别，且没有对应原包")
            }
        }
        val dir = path.substringBeforeLast('/')
        evictCacheDir(dir)
        log("已清除缓存 $version，游戏下次启动会重新下载官方资源")
        return true
    }

    // ---------------------------------------------------------------- 内部

    /** Update the in-game overlay without rewriting the game's resource bundle. */
    fun installOverlay(log: (String) -> Unit): Status {
        installOverlayAt(loaderRoot, log, beforeWrite = { GameProcess.stopOrLog(log) { bundleIo.stopGame() } })
        return status()
    }

    /** Re-enable a disabled built-in overlay mod directly from the Loader screen. */
    fun enableOverlay(log: (String) -> Unit): Status {
        BuiltinOverlay(context, loaderFs).enableOverlay(loaderRoot, log)
        return status()
    }

    private fun installOverlayAt(
        root: String,
        log: (String) -> Unit,
        fs: LoaderFs = loaderFs,
        beforeWrite: () -> Unit = {},
    ) {
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        BuiltinOverlay(context, fs).install(root, AppSettings(context).themeMode, dark, log, beforeWrite) {
            OverlayPalette.tokens(context)
        }
    }

    private fun patchBundle(original: ByteArray, log: (String) -> Unit): ByteArray {
        val injected = context.assets.open(INJECTED_ASSET).use { it.readBytes() }
        val injectedSha = sha256(injected)
        require(injectedSha == INJECTED_SHA256) { "随包注入产物指纹不对：$injectedSha" }

        val container = UnityFs.parse(original)
        require(container.nodes.size == 1) { "缓存包里应当只有一个节点，实际 ${container.nodes.size}" }
        val node = container.nodes.first()
        val serialized = container.readNode(node)

        val slot = TextAssetPatch.findSlot(serialized, TextAssetPatch.readDataOffset(serialized), ASSEMBLY)
        val patchedSerialized = TextAssetPatch.replace(serialized, ASSEMBLY, injected)
        log("程序集替换完成：${injected.size} B（槽位容量 ${slot.capacity} B）")

        return UnityFsWriter.writeSingleNode(
            versionPlayer = container.versionPlayer,
            versionEngine = container.versionEngine,
            payload = patchedSerialized,
            originalHash = container.blocksInfoHash,
            nodePath = node.path,
            nodeFlags = node.flags,
            containerVersion = container.version,
        )
    }

    private fun deployPayload(log: (String) -> Unit) {
        val started = System.nanoTime()
        val batch = PayloadBatch(loaderFs, loaderRoot, owner)
        val prepared = System.nanoTime()
        val messages = mutableListOf<String>()
        for ((asset, relative) in listOf(
            SDK_ASSET to "sdk/CesiumLoader.SDK.dll",
            BOOTSTRAP_ASSET to "bootstrap/CesiumLoader.Mobile.Bootstrap.dll",
        )) {
            val bytes = context.assets.open(asset).use { it.readBytes() }
            batch.enqueue("$loaderRoot/$relative", bytes)
            messages.add("$relative  ${bytes.size} B")
        }
        deployBuiltInMods(batch, messages::add)
        installOverlayAt(loaderRoot, messages::add, batch)
        val planned = System.nanoTime()
        batch.publish()
        messages.forEach(log)
        val published = System.nanoTime()
        val legacyBootstrap = "$loaderRoot/${com.hiynet.aspatoys.data.updates.ManagedLoaderUpdate.LEGACY_BOOTSTRAP_RELATIVE}"
        if (loaderFs.exists(legacyBootstrap)) {
            runCatching { loaderFs.delete(legacyBootstrap) }
                .onSuccess { log("已清理旧版引导残留 ${com.hiynet.aspatoys.data.updates.ManagedLoaderUpdate.LEGACY_BOOTSTRAP_RELATIVE}") }
        }

        com.hiynet.aspatoys.data.loader.LegacyModMigration.transitionToContentPatcher(
            fs = loaderFs,
            root = loaderRoot,
            enableContentPatcher = false,
            log = log,
        )
        writeInstalledIndex(batch, log)
        android.util.Log.d("LoaderInstall", "payload ms prepare=${(prepared - started) / 1_000_000} " +
            "plan=${(planned - prepared) / 1_000_000} publish=${(published - planned) / 1_000_000} " +
            "migration+index=${(System.nanoTime() - published) / 1_000_000}")
    }

    /**
     * 把整个加载器目录的属主交回游戏。
     *
     * 这一步不是「优化」而是**必需**：加载器目录是 `drwxr-s--- u0_a331 ext_data_rw`，
     * 组没有写权限，而游戏进程的 groups 里根本没有 1078，所以属主不是游戏的
     * 文件，游戏一律读不到。注入进 `AstralParty.Runtime.dll` 的 `<Module>.cctor`
     * 会去 `File.ReadAllBytes(bootstrap)`，读失败被 try/catch 吞掉 —— 结果就是
     * 「装好了、游戏能开、一个模组都不加载、日志也没有」。
     *
     * 顺带修掉旧版本（1.1.2/1.1.3）留下的 root 属主文件：它们是用
     * `临时文件 + mv -f` 写出来的，属主变成了执行者。
     */
    private fun adoptOwnership(log: (String) -> Unit) {
        owner.reset()
        owner.requireDirectories(loaderRoot)
        owner.requireOwned(loaderRoot, recursive = true)
        log(
            when {
                owner.isSupported() -> "加载器目录属主已校验（${owner.ids()?.spec}）"
                owner.hasGameAccessPermission(loaderRoot) == true ->
                    "已通过 Shizuku 放开加载器目录权限（a+rwx / a+rw）；文件写入逐项核对 SHA-256"
                else ->
                    "Shizuku 目录访问已校验（系统未允许放开权限位，游戏加载结果需重启后确认）"
            },
        )
    }

    /**
     * 随包加载器的版本号。
     *
     * 由 `syncLoaderAssets` 从发行版 zip 的清单里取出来写到 `assets/cesium/loader.json`，
     * 所以换加载器版本只需要换 zip，不必改这里。读不到就退回当前基线版本。
     */
    private fun loaderVersion(): String {
        return try {
            val text = context.assets.open(LOADER_VERSION_ASSET).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
                ?.takeIf { it.isNotBlank() } ?: FALLBACK_LOADER_VERSION
        } catch (_: Exception) {
            FALLBACK_LOADER_VERSION
        }
    }

    /** 记下这次的装载状态：加载器版本、SDK 版本、内置模组清单，供模组页与 SDK 门槛检查读取。 */
    private fun writeInstalledIndex(batch: PayloadBatch, log: (String) -> Unit) {
        val modIds = context.assets.list(MODS_ASSET_DIR).orEmpty()
            .sorted()
        val version = loaderVersion()
        val payload = buildString {
            appendLine("{")
            appendLine("  \"layout\": 2,")
            appendLine("  \"loaderPackage\": \"com.hiynet.cesiumloader.core\",")
            appendLine("  \"sdkVersion\": \"$version\",")
            appendLine("  \"bootstrap\": \"bootstrap/CesiumLoader.Mobile.Bootstrap.dll\",")
            appendLine("  \"sdk\": \"sdk/CesiumLoader.SDK.dll\",")
            appendLine("  \"installedAt\": \"${java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US).format(java.util.Date())}\",")
            append("  \"builtInMods\": [")
            append(modIds.joinToString(", ") { "\"$it\"" })
            appendLine("]")
            appendLine("}")
        }
        batch.writeText("$loaderRoot/installed.json", payload)
        batch.publish()
        log("installed.json 已写入（${modIds.size} 个内置模组）")
    }
    /**
     * 内置模组投放：位置由 [BuiltinModDeployer]（内部走 [com.hiynet.aspatoys.data.loader.ModStateStore]）决定，
     * 停用过的继续保持停用，绝不再往 `mods/` 新造一份副本。
     */
    private fun deployBuiltInMods(fs: LoaderFs, log: (String) -> Unit) {
        BuiltinModDeployer(
            fs = fs,
            listAssets = { dir -> context.assets.list(dir).orEmpty().toList() },
            readAsset = { asset -> context.assets.open(asset).use { it.readBytes() } },
        ).deploy(loaderRoot, log = log)
    }

    private fun hasPayload(): Boolean {
        return runCatching { bundleIo.read("$loaderRoot/sdk/CesiumLoader.SDK.dll").isNotEmpty() }.getOrDefault(false)
    }

    private fun resolveBundle(): String = validatedBundlePaths().first()

    private fun validatedBundlePaths(): List<String> {
        val bundleRoot = AndroidPaths.bundleCacheDir(gamePackage).invariantSeparatorsPath
        val valid = Regex(Regex.escape(bundleRoot) + "/[a-f0-9]{32}/[a-f0-9]{32}/__data")
        val paths = candidatePaths().distinct()
        require(paths.isNotEmpty()) { "在设备上找不到游戏缓存包（先启动一次游戏）" }
        require(paths.all { valid.matches(it) }) { "发现异常缓存路径，未修改任何资源" }
        // Catalog-active cache comes first when available; remaining caches stay ordered by mtime.
        return paths
    }

    private fun sha256(file: File): String = sha256(file.readBytes())

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
