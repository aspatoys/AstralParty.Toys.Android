package com.hiynet.aspatoys.data.diagnostics

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.RootShell
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.runtime.AndroidNativeRuntime
import com.hiynet.aspatoys.ui.components.Operations
import rikka.shizuku.Shizuku
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 导出诊断信息与日志压缩包，供问题排查时通过系统分享发送。
 *
 * 包含设备环境、Shizuku/Root 状态、加载器与热更缓存诊断、已装模组清单与脱敏后的模组配置，
 * 以及分离存储的游戏与工具箱 logcat 和加载器运行日志；排除 DLL/资源包二进制与完整已装应用列表。
 */
object DiagnosticExporter {

    private const val OutputDirName = "diagnostics"
    private const val KeepArchives = 3
    internal const val MaxLogFiles = 20
    internal const val MaxSingleFileBytes = 2 * 1024 * 1024
    internal const val MaxTotalLogBytes = 8 * 1024 * 1024
    internal const val MaxSingleConfigBytes = 256 * 1024
    internal const val MaxTotalConfigBytes = 2 * 1024 * 1024
    internal const val MaxLogcatBytes = 512 * 1024

    private val SensitiveJsonStringPattern = Regex(
        """("([^"\\]*(?:token|auth|secret|password|passwd|cookie|watchcode|adminkey|apikey|api_key|access_key|private_key|privatekey|credential|sessionid|session_id|jwt|sid|key))"\s*:\s*")((?:\\.|[^"\\])*)(")""",
        RegexOption.IGNORE_CASE,
    )
    private val SensitiveKeyValuePattern = Regex(
        """(?m)^(\s*[A-Za-z0-9_.-]*(?:token|auth|secret|password|passwd|cookie|watchcode|adminkey|apikey|api_key|access_key|private_key|privatekey|credential|sessionid|session_id|jwt|sid)\s*[:=]\s*)(.+)$""",
        RegexOption.IGNORE_CASE,
    )
    private val NonSensitiveKeySuffixes = setOf(
        "hotkey", "shortcutkey", "togglekey", "menukey", "panelkey", "bindingkey",
        "keybind", "keybinding", "keycode", "displaykey", "langkey", "sortkey",
    )

    data class ExportResult(
        val archive: File,
        val entryCount: Int,
        val gameLogCount: Int,
    )

    internal data class ZipEntryInput(
        val path: String,
        val bytes: ByteArray,
    )

    /** 采集当前设备环境、加载器状态、关键路径权限与日志并打包成 ZIP。需在后台线程调用。 */
    fun export(
        context: Context,
        settings: AppSettings = AppSettings(context.applicationContext),
        fs: LoaderFs = ShizukuLoaderFs(),
        operationTranscript: String? = Operations.latestTranscript(),
    ): ExportResult {
        val app = context.applicationContext
        val now = Date()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(now)
        val outDir = File(app.cacheDir, OutputDirName).apply { mkdirs() }
        pruneOldArchives(outDir, keep = KeepArchives - 1)

        val entries = linkedMapOf<String, ByteArray>()
        fun addText(path: String, text: String) {
            if (text.isNotBlank()) entries[path] = text.toByteArray(Charsets.UTF_8)
        }

        val gamePackage = settings.gamePackage
        val loaderRoot = settings.loaderRootPath.trimEnd('/')
        val installer = LoaderInstaller(app, gamePackage)
        val status = runCatching { installer.status() }.getOrNull()
        val privilegeReady = ShizukuShell.isServiceAlive() && ShizukuShell.hasPermission()
        val exec: (String) -> String = { script -> ShizukuShell.exec(script) }

        val summary = buildSummary(
            app = app,
            now = now,
            settings = settings,
            gamePackage = gamePackage,
            loaderRoot = loaderRoot,
            installer = installer,
            status = status,
            privilegeReady = privilegeReady,
            exec = exec,
        )
        entries["summary.txt"] = summary.toByteArray(Charsets.UTF_8)

        if (!operationTranscript.isNullOrBlank()) {
            addText("logs/last-operation.txt", operationTranscript)
        }

        // Toys 工具箱自身 logcat（本进程日志 + 提权通道下的 Toys/Shizuku 过滤日志，与游戏日志分开存储）。
        captureToysLogcat(privilegeReady, exec)?.let { addText("logs/logcat-toys.txt", it) }

        // 通过 Shizuku / Root 采集独立的游戏 Unity/Crash logcat、加载器元数据、已装模组与配置、运行日志。
        var gameLogCount = 0
        if (privilegeReady) {
            captureGameLogcat(gamePackage, exec)?.let { addText("logs/logcat-game.txt", it) }

            for (relative in listOf(
                "installed.json",
                "enabled.json",
                "data/toys-appearance.txt",
                "data/toys-overlay.txt",
            )) {
                val content = runCatching { fs.readText("$loaderRoot/$relative") }.getOrNull()
                if (!content.isNullOrBlank()) {
                    addText("loader/$relative", content)
                }
            }

            for (item in collectModEntries(loaderRoot, fs)) {
                entries[item.path] = item.bytes
            }

            val logEntries = collectRemoteLogEntries(loaderRoot, fs)
            gameLogCount = logEntries.size
            for (item in logEntries) {
                entries[item.path] = item.bytes
            }
        }

        val target = File(outDir, "aspatoys-diagnostics-$stamp.zip")
        writeZipAtomic(target, redactIdentity(entries.map { (path, bytes) -> ZipEntryInput(path, bytes) }, settings.marketVoterIdOrNull))
        return ExportResult(archive = target, entryCount = entries.size, gameLogCount = gameLogCount)
    }

    /** 贴纸回应的匿名身份本来就不写日志；万一出现在某份文本里，打包前抹掉。 */
    internal fun redactIdentity(entries: List<ZipEntryInput>, voterId: String?): List<ZipEntryInput> {
        if (voterId.isNullOrBlank()) return entries
        return entries.map { entry ->
            val text = entry.bytes.toString(Charsets.UTF_8)
            if (!text.contains(voterId, ignoreCase = true)) entry
            else entry.copy(bytes = text.replace(voterId, "[已隐藏]", ignoreCase = true).toByteArray(Charsets.UTF_8))
        }
    }

    /** 拉起 Android 系统分享面板发送诊断压缩包。 */
    fun shareArchive(context: Context, archive: File) {
        require(archive.isFile && archive.length() > 0L) { "诊断压缩包不存在或为空" }
        val authority = "${context.packageName}.updates"
        val uri = FileProvider.getUriForFile(context, authority, archive)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, archive.name)
            putExtra(Intent.EXTRA_TITLE, archive.name)
            clipData = ClipData.newRawUri(archive.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, "分享诊断日志").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    internal fun collectModEntries(
        loaderRoot: String,
        fs: LoaderFs,
        maxSingleBytes: Int = MaxSingleConfigBytes,
        maxTotalBytes: Int = MaxTotalConfigBytes,
    ): List<ZipEntryInput> {
        val base = loaderRoot.trimEnd('/')
        val summary = StringBuilder()
        val entries = mutableListOf<ZipEntryInput>()
        var totalConfigBytes = 0

        fun addConfigText(entryPath: String, rawText: String, redact: Boolean) {
            if (totalConfigBytes >= maxTotalBytes) return
            val cleaned = if (redact) redactSensitiveConfig(rawText) else rawText
            val bytes = cleaned.toByteArray(Charsets.UTF_8)
            val budget = minOf(maxSingleBytes, maxTotalBytes - totalConfigBytes)
            if (budget <= 0) return
            val clipped = clipTail(bytes, budget)
            totalConfigBytes += clipped.size
            entries += ZipEntryInput(entryPath, clipped)
        }

        for ((side, label) in listOf("mods" to "Enabled (mods/)", "disabled_mods" to "Disabled (disabled_mods/)")) {
            val sideDir = "$base/$side"
            summary.appendLine("== $label ==")

            val flatFiles = runCatching { fs.listFiles(sideDir) }.getOrDefault(emptyList())
                .mapNotNull(::sanitizeEntryName)
                .sorted()
            if (flatFiles.isNotEmpty()) {
                summary.appendLine("[flat files]")
                for (name in flatFiles) {
                    val size = runCatching { fs.fileSize("$sideDir/$name") }.getOrDefault(0L)
                    summary.appendLine("  - $name ($size B)")
                    if (name.endsWith(".json", ignoreCase = true) || name.equals("mod.cfg", ignoreCase = true)) {
                        runCatching { fs.readText("$sideDir/$name") }.getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?.let { addConfigText("loader/$side/$name", it, redact = name.equals("config.json", true) || name.equals("mod.cfg", true)) }
                    }
                }
            }

            val scans = runCatching { fs.scanSubdirectories(sideDir, "config.json") }
                .getOrDefault(emptyList())
                .sortedBy { it.name.lowercase(Locale.ROOT) }
            if (scans.isEmpty() && flatFiles.isEmpty()) {
                summary.appendLine("(empty)")
            }
            for (scan in scans) {
                val safeDir = sanitizeEntryName(scan.name) ?: continue
                val files = scan.files.mapNotNull(::sanitizeEntryName).sorted()
                val dlls = files.filter { it.endsWith(".dll", ignoreCase = true) }
                val sidecars = files.filter { it.endsWith(".json", ignoreCase = true) && !it.equals("config.json", ignoreCase = true) }
                val hasConfig = scan.content != null || files.any { it.equals("config.json", ignoreCase = true) }
                val hasLegacyCfg = files.any { it.equals("mod.cfg", ignoreCase = true) }

                val sidecarSummary = mutableListOf<String>()
                for (sidecar in sidecars) {
                    val text = runCatching { fs.readText("$sideDir/$safeDir/$sidecar") }.getOrNull()
                    if (!text.isNullOrBlank()) {
                        addConfigText("loader/$side/$safeDir/$sidecar", text, redact = false)
                        val ver = Regex("\"version\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
                        val sdk = Regex("\"sdkVersion\"\\s*:\\s*\"([^\"]+)\"").find(text)?.groupValues?.get(1)
                        val desc = listOfNotNull(ver?.let { "v$it" }, sdk?.let { "sdk=$it" }).joinToString(" ")
                        if (desc.isNotBlank()) sidecarSummary += desc
                    }
                }

                val dllSummary = if (dlls.isEmpty()) "no dll" else dlls.joinToString(", ")
                val meta = if (sidecarSummary.isEmpty()) "" else " [${sidecarSummary.joinToString("; ")}]"
                val cfgTag = buildList {
                    if (hasConfig) add("config.json")
                    if (hasLegacyCfg) add("mod.cfg")
                }.joinToString("+").ifEmpty { "no config" }
                summary.appendLine("- $safeDir$meta | dll: $dllSummary | $cfgTag")

                val configContent = scan.content
                    ?: if (hasConfig) runCatching { fs.readText("$sideDir/$safeDir/config.json") }.getOrNull() else null
                if (!configContent.isNullOrBlank()) {
                    addConfigText("loader/$side/$safeDir/config.json", configContent, redact = true)
                }
                if (hasLegacyCfg) {
                    runCatching { fs.readText("$sideDir/$safeDir/mod.cfg") }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?.let { addConfigText("loader/$side/$safeDir/mod.cfg", it, redact = true) }
                }
            }
            summary.appendLine()
        }

        val summaryText = summary.toString().trimEnd()
        return if (summaryText.isEmpty()) {
            entries
        } else {
            listOf(ZipEntryInput("loader/mods-summary.txt", summaryText.toByteArray(Charsets.UTF_8))) + entries
        }
    }

    /** 脱敏模组配置中的凭据/密钥字段，保留常规开关、倍率、热键等全部配置项。 */
    internal fun redactSensitiveConfig(text: String): String {
        val jsonRedacted = SensitiveJsonStringPattern.replace(text) { match ->
            val keyName = match.groupValues[2].lowercase(Locale.ROOT)
            val isKeyBind = keyName in NonSensitiveKeySuffixes ||
                (keyName.endsWith("key") && keyName != "key" &&
                    !keyName.contains("api") && !keyName.contains("admin") &&
                    !keyName.contains("secret") && !keyName.contains("access") &&
                    !keyName.contains("private") && !keyName.contains("auth"))
            if (isKeyBind) match.value
            else "${match.groupValues[1]}[REDACTED]${match.groupValues[4]}"
        }
        return SensitiveKeyValuePattern.replace(jsonRedacted) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
    }

    internal fun collectRemoteLogEntries(
        loaderRoot: String,
        fs: LoaderFs,
        maxFiles: Int = MaxLogFiles,
        maxSingleBytes: Int = MaxSingleFileBytes,
        maxTotalBytes: Int = MaxTotalLogBytes,
    ): List<ZipEntryInput> {
        val logsDir = "${loaderRoot.trimEnd('/')}/logs"
        val names = runCatching { fs.listFiles(logsDir) }.getOrDefault(emptyList())
            .mapNotNull(::sanitizeEntryName)
            .distinct()
        if (names.isEmpty()) return emptyList()

        val sorted = names
            .map { name -> name to runCatching { fs.fileModifiedEpochMs("$logsDir/$name") }.getOrDefault(0L) }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenByDescending { it.first })
            .take(maxFiles)

        val result = mutableListOf<ZipEntryInput>()
        var total = 0
        for ((name, _) in sorted) {
            if (total >= maxTotalBytes) break
            val raw = runCatching { fs.readBytes("$logsDir/$name") }.getOrNull() ?: continue
            val budget = minOf(maxSingleBytes, maxTotalBytes - total)
            if (budget <= 0) break
            val clipped = clipTail(raw, budget)
            total += clipped.size
            result += ZipEntryInput("loader/logs/$name", clipped)
        }
        return result
    }

    internal fun sanitizeEntryName(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        if (trimmed.any { it == '/' || it == '\\' || it.code < 32 }) return null
        return trimmed
    }

    internal fun clipTail(bytes: ByteArray, maxBytes: Int): ByteArray {
        if (maxBytes <= 0) return ByteArray(0)
        if (bytes.size <= maxBytes) return bytes
        val notice = "[truncated: kept last $maxBytes of ${bytes.size} bytes]\n".toByteArray(Charsets.UTF_8)
        if (maxBytes <= notice.size) return bytes.copyOfRange(bytes.size - maxBytes, bytes.size)
        val keep = maxBytes - notice.size
        val out = ByteArray(maxBytes)
        System.arraycopy(notice, 0, out, 0, notice.size)
        System.arraycopy(bytes, bytes.size - keep, out, notice.size, keep)
        return out
    }

    internal fun writeZipAtomic(target: File, entries: List<ZipEntryInput>) {
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(temp))).use { zip ->
                for (entry in entries) {
                    val normalized = entry.path.trimStart('/')
                    require(
                        normalized.isNotEmpty() &&
                            normalized.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
                            '\\' !in normalized,
                    ) { "诊断压缩包条目路径非法：$normalized" }
                    zip.putNextEntry(ZipEntry(normalized))
                    zip.write(entry.bytes)
                    zip.closeEntry()
                }
            }
            if (target.exists()) target.delete()
            check(temp.renameTo(target)) { "无法生成诊断压缩包：${target.absolutePath}" }
        } catch (error: Throwable) {
            temp.delete()
            throw error
        }
    }

    internal fun pruneOldArchives(dir: File, keep: Int) {
        val files = dir.listFiles { file ->
            file.isFile && file.name.startsWith("aspatoys-diagnostics-") && file.name.endsWith(".zip")
        }?.sortedByDescending { it.lastModified() }.orEmpty()
        for (stale in files.drop(keep.coerceAtLeast(0))) {
            runCatching { stale.delete() }
        }
    }

    private fun buildSummary(
        app: Context,
        now: Date,
        settings: AppSettings,
        gamePackage: String,
        loaderRoot: String,
        installer: LoaderInstaller,
        status: LoaderInstaller.Status?,
        privilegeReady: Boolean,
        exec: (String) -> String,
    ): String {
        val localFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US)
        val utcFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val sb = StringBuilder()

        fun section(title: String) {
            if (sb.isNotEmpty()) sb.appendLine()
            sb.appendLine("== $title ==")
        }

        fun kv(key: String, value: Any?) {
            sb.append(key).append(": ").append(value ?: "null").appendLine()
        }

        section("Generated")
        kv("local", localFmt.format(now))
        kv("utc", utcFmt.format(now))

        section("App")
        kv("package", app.packageName)
        kv("versionName", BuildConfig.VERSION_NAME)
        kv("versionCode", BuildConfig.VERSION_CODE)
        kv("buildType", BuildConfig.BUILD_TYPE)
        kv("targetSdk", app.applicationInfo.targetSdkVersion)
        kv("storageAccessGranted", StorageAccess.hasAccess(app))
        kv("storagePermissionLabel", StorageAccess.permissionLabel)

        section("Device")
        kv("manufacturer", Build.MANUFACTURER)
        kv("brand", Build.BRAND)
        kv("model", Build.MODEL)
        kv("device", Build.DEVICE)
        kv("product", Build.PRODUCT)
        kv("hardware", Build.HARDWARE)
        kv("androidRelease", Build.VERSION.RELEASE)
        kv("sdkInt", Build.VERSION.SDK_INT)
        kv("securityPatch", Build.VERSION.SECURITY_PATCH)
        kv("display", Build.DISPLAY)
        kv("supportedAbis", Build.SUPPORTED_ABIS.joinToString(", "))

        section("NativeRuntime")
        val runtimeBin = File(app.applicationInfo.nativeLibraryDir, AndroidNativeRuntime.BINARY_NAME)
        kv("nativeLibraryDir", app.applicationInfo.nativeLibraryDir)
        kv("binaryExists", runtimeBin.isFile)
        kv("binaryBytes", if (runtimeBin.isFile) runtimeBin.length() else 0)
        kv("binaryExecutable", runtimeBin.canExecute())
        val runtimeVersion = runCatching { AndroidNativeRuntime(app).version().toString() }
            .getOrElse { "error: ${it.message}" }
        kv("runtimeVersion", runtimeVersion)

        section("Privilege")
        kv("selectedMode", settings.privilegeMode)
        kv("activeMode", ShizukuShell.modeName())
        kv("serviceAlive", ShizukuShell.isServiceAlive())
        kv("permissionGranted", ShizukuShell.hasPermission())
        kv("rootLastError", RootShell.lastError ?: "(none)")
        kv("wirelessSupported", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.isSupported())
        kv("wirelessPaired", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.isPaired())
        kv("wirelessDaemonUid", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.currentDaemonInfo()?.uid ?: -1)
        kv("wirelessDaemonPid", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.currentDaemonInfo()?.pid ?: -1)
        kv("wirelessWriteSecureSettings", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.hasWriteSecureSettings())
        kv("wirelessLastError", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.lastError ?: "(none)")
        kv("wirelessLastErrorDetail", com.hiynet.aspatoys.installer.wireless.WirelessShellManager.lastErrorDetail ?: "(none)")
        kv("wirelessEnvironment", com.hiynet.aspatoys.installer.wireless.inspectWireless(app))
        kv("shizukuApp", describePackage(app, "moe.shizuku.privileged.api"))
        kv("shizukuApiVersion", runCatching { Shizuku.getVersion() }.getOrElse { "unavailable (${it.message})" })
        kv("shizukuUid", runCatching { Shizuku.getUid() }.getOrElse { "unavailable (${it.message})" })
        kv("shizukuPreV11", runCatching { Shizuku.isPreV11() }.getOrElse { "unavailable" })

        section("TargetGame")
        kv("gamePackage", gamePackage)
        kv("gameLabel", InstalledAppRepository.appLabel(app, gamePackage))
        kv("gameApp", describePackage(app, gamePackage))
        kv("loaderRootPath", loaderRoot)
        kv("forceChannelCompatibility", settings.forceChannelCompatibility)

        section("LoaderStatus")
        if (status == null) {
            sb.appendLine("status: failed to read")
        } else {
            kv("shizukuAlive", status.shizukuAlive)
            kv("shizukuGranted", status.shizukuGranted)
            kv("bundlePath", status.bundlePath)
            kv("bundleSha256", status.bundleSha256)
            kv("cacheState", status.cacheState)
            kv("injected", status.injected)
            kv("supportedVersion", status.supportedVersion)
            kv("hasBackup", status.hasBackup)
            kv("loaderPayload", status.loaderPayload)
            kv("ownershipWarning", status.ownershipWarning ?: "(none)")
            kv("overlayState", status.overlayState)
            kv("legacyBootstrapFound", status.legacyBootstrapFound)
            kv("latestBootLog", status.latestBootLog ?: "(none)")
            kv("note", status.note)
        }
        if (privilegeReady) {
            kv("hasBootHook", runCatching { installer.hasBootHook() }.getOrElse { "error: ${it.message}" })
            kv("hasAssetHooks", runCatching { installer.hasAssetHooks() }.getOrElse { "error: ${it.message}" })
            kv("catalogRuntimeHash", runCatching { LoaderInstaller.resolveCatalogRuntimeHash(gamePackage) }.getOrElse { "error: ${it.message}" } ?: "(unresolved)")
        }

        if (privilegeReady) {
            val owner = if (gamePackage == LoaderInstaller.GAME_PACKAGE) LoaderOwnership.default else LoaderOwnership(gamePackage)
            section("ShellEnvironment")
            kv("channelUid", owner.channelUid())
            kv("chownSupported", owner.isSupported())
            kv("gameDataIds", owner.ids()?.spec ?: owner.lastError ?: "unknown")
            appendShellOutput(sb, "id", exec, "id")
            appendShellOutput(sb, "uname", exec, "uname -a")
            appendShellOutput(sb, "selinux", exec, "getenforce 2>/dev/null || echo unavailable")
            appendShellOutput(sb, "umask", exec, "umask")
            appendShellOutput(
                sb,
                "installedGamePackages",
                exec,
                "pm list packages --user current 2>/dev/null || pm list packages",
                transform = { raw -> LoaderInstaller.parseInstalledGamePackages(raw).joinToString("\n").ifBlank { "(none)" } },
            )
            appendShellOutput(
                sb,
                "storageMounts",
                exec,
                "mount 2>/dev/null | grep -E 'emulated|sdcard|Android/data|fuse|sdcardfs' | head -n 25; true",
            )

            val dataDir = "/sdcard/Android/data/$gamePackage"
            val filesDir = "$dataDir/files"
            val addressablesDir = "$filesDir/com.unity.addressables"
            val bundleBase = "$addressablesDir/AssetBundles/${LoaderInstaller.BUNDLE_KEY}"
            val q = ShizukuShell::quote

            section("FilesystemPermissions")
            val statTargets = listOf(
                dataDir,
                filesDir,
                loaderRoot,
                "$loaderRoot/bootstrap",
                "$loaderRoot/sdk",
                "$loaderRoot/mods",
                "$loaderRoot/disabled_mods",
                "$loaderRoot/logs",
                "$loaderRoot/data",
                "$loaderRoot/bootstrap/CesiumLoader.Mobile.Bootstrap.dll",
                "$loaderRoot/bootstrap/CesiumLoader.Android.Bootstrap.dll",
                "$loaderRoot/sdk/CesiumLoader.SDK.dll",
                "$loaderRoot/CesiumLoader.Mobile.API.dll",
                "$loaderRoot/installed.json",
            )
            val statScript = statTargets.joinToString("; ") { path ->
                "p=${q(path)}; if [ -e \"\$p\" ]; then stat -c '%u:%g %a %s %Y %n' \"\$p\" 2>/dev/null || ls -ld \"\$p\"; else echo \"MISSING \$p\"; fi"
            } + "; true"
            appendShellOutput(sb, "keyPathsStat", exec, statScript)

            section("AddressablesBundles")
            appendShellOutput(
                sb,
                "catalogFiles",
                exec,
                "ls -la ${q(addressablesDir)}/catalog_*.json 2>/dev/null || echo '(no catalog_*.json)'",
            )
            appendShellOutput(
                sb,
                "runtimeBundleDirs",
                exec,
                "ls -la ${q(bundleBase)} 2>/dev/null || echo '(bundleKey dir missing)'",
            )
            appendShellOutput(
                sb,
                "runtimeBundleData",
                exec,
                "for f in ${q(bundleBase)}/*/__data; do " +
                    "[ -e \"\$f\" ] || continue; " +
                    "stat -c '%u:%g %a %s %Y %n' \"\$f\" 2>/dev/null || ls -la \"\$f\"; " +
                    "sha256sum \"\$f\" 2>/dev/null || true; " +
                    "done; true",
            )
            appendShellOutput(
                sb,
                "runtimeBundleInfo",
                exec,
                "for f in ${q(bundleBase)}/*/__info; do " +
                    "[ -e \"\$f\" ] || continue; " +
                    "echo \"--- \$f ---\"; cat \"\$f\" 2>/dev/null || true; echo ''; " +
                    "done; true",
            )

            section("LoaderDirectories")
            appendShellOutput(sb, "logsDir", exec, "ls -la ${q("$loaderRoot/logs")} 2>/dev/null || echo '(missing)'")
            appendShellOutput(sb, "modsDir", exec, "ls -la ${q("$loaderRoot/mods")} 2>/dev/null || echo '(missing)'")
            appendShellOutput(sb, "disabledModsDir", exec, "ls -la ${q("$loaderRoot/disabled_mods")} 2>/dev/null || echo '(missing)'")
        } else {
            section("ShellEnvironment")
            sb.appendLine("privilege channel not ready; skipped remote filesystem inspection and game log collection.")
        }

        section("LocalInstallerWorkspace")
        sb.appendLine(describeLocalWorkspace(app, gamePackage))

        return sb.toString()
    }

    private fun describePackage(context: Context, packageName: String): String {
        val info: PackageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
        } catch (_: Exception) {
            return "not installed"
        }
        return "${info.versionName ?: "?"} (${info.longVersionCode})"
    }

    private fun describeLocalWorkspace(context: Context, gamePackage: String): String {
        val base = File(context.getExternalFilesDir(null) ?: context.filesDir, "loader-installer")
        val dir = if (gamePackage == LoaderInstaller.GAME_PACKAGE) base else File(base.parentFile, "loader-installer-channels/$gamePackage")
        if (!dir.isDirectory) return "(workspace missing: ${dir.name})"
        val lines = dir.walkTopDown()
            .maxDepth(5)
            .filter { it != dir }
            .sortedBy { it.relativeTo(dir).invariantSeparatorsPath }
            .take(120)
            .map { file ->
                val rel = file.relativeTo(dir).invariantSeparatorsPath
                if (file.isDirectory) "$rel/" else "$rel (${file.length()} B)"
            }
            .toList()
        return if (lines.isEmpty()) "(empty)" else lines.joinToString("\n")
    }

    private fun appendShellOutput(
        sb: StringBuilder,
        label: String,
        exec: (String) -> String,
        script: String,
        transform: (String) -> String = { it },
    ) {
        sb.append("--- ").append(label).appendLine(" ---")
        val text = runCatching { transform(exec(script)).trim() }
            .getOrElse { "error: ${it.message}" }
        sb.appendLine(text.ifEmpty { "(empty)" })
    }

    /** 单独抓取游戏侧日志（按 Unity/崩溃标签全缓冲区抓取，不被切回工具箱后的系统 UI 日志挤掉）。 */
    private fun captureGameLogcat(gamePackage: String, exec: (String) -> String): String? {
        val escapedPkg = gamePackage.replace(".", "\\.")
        val unityAndCrash = runCatching {
            exec("logcat -d -v time -s Unity:* AndroidRuntime:E DEBUG:* libc:F 2>/dev/null | tail -n 1000; true")
        }.getOrNull()?.trim().orEmpty()
        val packageAndCesium = runCatching {
            exec(
                "logcat -d -v time 2>/dev/null " +
                    "| grep -iE '$escapedPkg|Cesium|il2cpp|HybridCLR|UnauthorizedAccess|FileNotFound|Access.*denied|MissingMethod|TypeLoad' " +
                    "| grep -viE 'com\\.hiynet\\.aspatoys|CesiumLoaderFs|ImeTracker|WindowManagerShell|GoogleInputMethodService' " +
                    "| tail -n 800; true",
            )
        }.getOrNull()?.trim().orEmpty()
        if (unityAndCrash.isEmpty() && packageAndCesium.isEmpty()) return null
        val combined = buildString {
            if (unityAndCrash.isNotEmpty()) {
                appendLine("== Unity & Crash Tags ==")
                appendLine(unityAndCrash)
            }
            if (packageAndCesium.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine("== Game Package & Cesium Matches ==")
                appendLine(packageAndCesium)
            }
        }.trim()
        return clipTail(combined.toByteArray(Charsets.UTF_8), MaxLogcatBytes).toString(Charsets.UTF_8)
    }

    /** 单独抓取工具箱自身日志（本进程 logcat + 提权模式下 Shizuku / CesiumLoaderFs 相关日志）。 */
    private fun captureToysLogcat(privilegeReady: Boolean, exec: (String) -> String): String? {
        val local = captureLocalAppLogcat().orEmpty()
        val privileged = if (!privilegeReady) {
            ""
        } else {
            runCatching {
                exec(
                    "logcat -d -v time 2>/dev/null " +
                        "| grep -iE 'CesiumLoaderFs|com\\.hiynet\\.aspatoys|libaspatoysrt|shizuku' " +
                        "| tail -n 600; true",
                )
            }.getOrNull()?.trim().orEmpty()
        }
        if (local.isEmpty() && privileged.isEmpty()) return null
        val combined = buildString {
            if (local.isNotEmpty()) {
                appendLine("== Toys Process Logcat ==")
                appendLine(local)
            }
            if (privileged.isNotEmpty()) {
                if (isNotEmpty()) appendLine()
                appendLine("== Toys & Shizuku System Logcat ==")
                appendLine(privileged)
            }
        }.trim()
        return clipTail(combined.toByteArray(Charsets.UTF_8), MaxLogcatBytes).toString(Charsets.UTF_8)
    }

    private fun captureLocalAppLogcat(): String? {
        val pid = android.os.Process.myPid()
        return runCatching {
            val process = ProcessBuilder("logcat", "-d", "-v", "time", "--pid=$pid", "-t", "1000")
                .redirectErrorStream(true)
                .start()
            val bytes = process.inputStream.use { it.readBytes() }
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly()
            }
            val text = clipTail(bytes, MaxLogcatBytes / 2).toString(Charsets.UTF_8).trim()
            text.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }
}
