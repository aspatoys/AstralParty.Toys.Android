package com.hiynet.aspatoys.installer.wireless

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates APT's built-in wireless-debugging shell daemon:
 * - Persists RSA keypair, pairing state, ephemeral loopback port, and private 256-bit auth token.
 * - Connects to `127.0.0.1:<daemonPort>` for local shell execution.
 * - Optionally leverages `WRITE_SECURE_SETTINGS` (self-granted once on first ADB connect) to
 *   auto-enable Wireless Debugging after a reboot when Wi-Fi is connected.
 *
 * [start], [pair] and [connect] run in the background, one at a time; the outcome shows up in the
 * observable properties below. While [WirelessDiscovery] is searching, an already paired phone is
 * connected as soon as its port appears.
 */
object WirelessShellManager {

    private const val PREFS_NAME = "aspatoys_wireless"
    private const val KEY_PAIRED = "paired"
    private const val KEY_AUTH_TOKEN = "daemon_token"
    private const val KEY_DAEMON_PORT = "daemon_port"
    private const val KEY_DAEMON_BOOT = "daemon_boot"
    private const val KEY_AUTO_ENABLE = "auto_enable_wifi_adb"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var onStateChangedCallback: (() -> Unit)? = null

    @Volatile
    private var cachedInfo: DaemonInfo? = null

    @Volatile
    private var lastPingAtMs: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val operationLock = Any()
    private val probeLock = Any()
    private val operating = AtomicBoolean(false)
    private val probing = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile private var probeError: String? = null
    @Volatile private var probeDenied = false
    @Volatile private var setupDismissed = false
    @Volatile private var pendingChoice: CompletableFuture<Boolean>? = null

    internal var choosingDebugging by mutableStateOf(false)
        private set

    internal val restoreFailed: Boolean
        get() = prefs?.getString("restore", null) in listOf("write_failed", "still_enabled", "unconfirmed")

    internal val needsOfflineAdvice: Boolean
        get() = prefs?.getString("usb_at_launch", null) != "true" &&
            prefs?.getString("restore", null) != "verified"

    internal fun diagnostics(context: Context): Map<String, Any?> = mapOf(
        "adbEnabledAtLaunch" to prefs?.getString("usb_at_launch", null),
        "adbWifiEnabled" to readWirelessDebugging(context),
        "adbdPidAtLaunch" to prefs?.getInt("adbd_pid", -1),
        "wirelessTransport" to "IPv4 loopback",
        "wirelessDaemonBoot" to prefs?.getInt(KEY_DAEMON_BOOT, -1),
        "wirelessCurrentBoot" to bootCount(),
        "wirelessLastPid" to prefs?.getInt("launch_pid", -1),
        "wirelessParentAtLaunch" to prefs?.getInt("launch_parent", -1),
        "wirelessCgroupAtLaunch" to prefs?.getString("launch_cgroup", null),
        "wirelessRestore" to prefs?.getString("restore", null),
        "wirelessRestoreTimeMs" to prefs?.getLong("restore_time", 0L),
        "wirelessLastDisconnect" to prefs?.getString("disconnect", null),
        "wirelessLastProbeError" to probeError,
    )

    /** Set while wireless debugging was switched on by us, so it gets switched off again afterwards. */
    @Volatile
    private var closeDebuggingWhenDone = false

    /** The user stopped the daemon on purpose; do not reconnect behind their back. */
    @Volatile
    private var autoConnectSuspended = false

    // Main thread only.
    private var autoEndpoint: AdbEndpoint? = null

    /** Compose-observable reactive states for setup UI & overview. Written on the main thread. */
    var stateVersion by mutableIntStateOf(0)
        private set

    var busy by mutableStateOf(false)
        private set

    var statusText by mutableStateOf<String?>(null)
        private set

    internal var failure by mutableStateOf<WirelessFailure?>(null)
        private set

    /** The daemon answered the most recent probe. */
    var alive by mutableStateOf(false)
        private set

    var pairingPort by mutableStateOf<Int?>(null)
        private set

    var connectPort by mutableStateOf<Int?>(null)
        private set

    val lastError: String? get() = failure?.summary

    /** Raw exception text of the last failure, for the diagnostic log. */
    val lastErrorDetail: String? get() = failure?.detail

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private val breaker = ProbeBreaker()
    internal val automaticStartAllowed: Boolean get() = !breaker.paused && !autoConnectSuspended
    private val watchingWifi = AtomicBoolean(false)

    private fun watchWifi(context: Context) {
        if (!isSupported() || !watchingWifi.compareAndSet(false, true)) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching {
            val cm = checkNotNull(context.getSystemService(ConnectivityManager::class.java))
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    breaker.reset()
                    mainHandler.post {
                        if (!autoConnectSuspended && cachedInfo == null && isPaired()) {
                            autoEndpoint = null
                            refresh()
                            autoConnect()
                        }
                    }
                }
            })
        }.onFailure { watchingWifi.set(false) }
    }

    fun init(context: Context, onStateChanged: () -> Unit) {
        val app = context.applicationContext
        appContext = app
        if (prefs == null) {
            prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        onStateChangedCallback = onStateChanged
        WirelessDiscovery.onChanged = { mainHandler.post(::onEndpointsChanged) }
        watchWifi(app)
        // Probe existing daemon asynchronously on app startup (survives app restarts!).
        refresh()
    }

    fun isPaired(): Boolean = prefs?.getBoolean(KEY_PAIRED, false) == true

    private fun savePaired(paired: Boolean) {
        prefs?.edit()?.putBoolean(KEY_PAIRED, paired)?.apply()
    }

    var autoEnableWirelessDebugging: Boolean
        get() = prefs?.getBoolean(KEY_AUTO_ENABLE, true) ?: true
        set(value) {
            prefs?.edit()?.putBoolean(KEY_AUTO_ENABLE, value)?.apply()
            postState {}
        }

    fun hasWriteSecureSettings(): Boolean = appContext?.let(::canToggleDebugging) == true

    fun currentDaemonInfo(): DaemonInfo? = cachedInfo

    /** Called on the main thread after any state change. */
    internal fun addListener(listener: () -> Unit) {
        listeners += listener
    }

    internal fun removeListener(listener: () -> Unit) {
        listeners -= listener
    }

    // ---------------------------------------------------------------- liveness

    /**
     * Checks whether the private uid-2000 daemon is alive and matches our protocol/token.
     * Safe to call on main thread (returns cached state and triggers background refresh).
     */
    fun isAlive(): Boolean {
        if (!isSupported()) return false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (SystemClock.elapsedRealtime() - lastPingAtMs > 1500L) refresh()
            return cachedInfo != null
        }
        return checkSession() != null
    }

    fun refresh() {
        if (!isSupported() || prefs == null || operating.get() || breaker.paused || !probing.compareAndSet(false, true)) return
        background {
            try {
                checkSession()
            } finally {
                probing.set(false)
            }
        }
    }

    // Serialize foreground, loader and periodic checks. A stale failure cannot overwrite
    // a subsequent successful start. Only a verified transition invalidates an install.
    private fun checkSession(): DaemonInfo? = synchronized(probeLock) {
        if (operating.get()) return cachedInfo
        val before = cachedInfo
        // Share negative results briefly across isServiceAlive / hasPermission and
        // callers queued behind this same probe. Do not hold them through more retries.
        if (before == null && lastPingAtMs != 0L && SystemClock.elapsedRealtime() - lastPingAtMs < 500) return null
        val coldReconnect = lastPingAtMs == 0L && savedDaemonPort() in 1..65535
        val current = breaker.check { probeSaved() }
        if (operating.get()) return cachedInfo
        applyProbe(current)
        if ((before != current || coldReconnect) && !autoConnectSuspended) {
            if (current == null) {
                val reason = "probe: $probeError, wifiAdb=${appContext?.let(::readWirelessDebugging)}"
                recordDisconnect(reason)
                val kind = when {
                    probeDenied -> WirelessFailureKind.LOCAL_BLOCKED
                    coldReconnect && prefs?.getString("restore", null) == "probe_failed" -> WirelessFailureKind.LOST_AFTER_RESTORE
                    else -> WirelessFailureKind.SERVICE_LOST
                }
                postState { failure = WirelessFailure(kind, reason) }
            }
            notifyStateChanged()
        }
        current
    }

    private fun probeSaved(): DaemonInfo? {
        val port = savedDaemonPort()
        if (port !in 1..65535) return null
        return retryWirelessProbe { probe(port, it) }
    }

    private fun recordDisconnect(reason: String) {
        prefs?.edit()?.putString("disconnect", "${System.currentTimeMillis()} $reason")?.apply()
    }

    private fun applyProbe(info: DaemonInfo?) {
        if (info != null) breaker.reset()
        val changed = cachedInfo != info
        cachedInfo = info
        lastPingAtMs = SystemClock.elapsedRealtime()
        if (changed || (info != null && failure?.kind in connectionFailures)) postState {
            alive = cachedInfo != null
            if (alive && failure?.kind in connectionFailures) {
                failure = null
            }
        }
    }

    private fun probe(port: Int, timeoutMs: Int): DaemonInfo? {
        if (port !in 1..65535) return null
        return runCatching {
            val token = getOrCreateTokenBytes()
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(InetAddress.getByName(Loopback), port), timeoutMs)
                socket.soTimeout = timeoutMs
                val out = DataOutputStream(socket.getOutputStream())
                val inp = DataInputStream(socket.getInputStream())
                ShellDaemonProtocol.writeRequestHeader(out, token, ShellDaemonProtocol.CMD_PING)
                ShellDaemonProtocol.readPingResponse(inp).also {
                    check(it.protocolVersion == ShellDaemonProtocol.PROTOCOL_VERSION && it.uid == 2000 && it.pid > 1)
                }
            }
        }.onSuccess {
            probeError = null
            probeDenied = false
        }.onFailure { error ->
            val errno = generateSequence(error) { it.cause }.filterIsInstance<android.system.ErrnoException>().firstOrNull()?.errno
            probeDenied = error is SecurityException || errno == android.system.OsConstants.EACCES || errno == android.system.OsConstants.EPERM
            probeError = "${error.javaClass.simpleName} errno=${errno ?: "unknown"}"
        }.getOrNull()
    }

    /** The daemon never survives a reboot, and by then another app may own its old port. */
    private fun savedDaemonPort(): Int {
        val p = prefs ?: return -1
        val boot = p.getInt(KEY_DAEMON_BOOT, -1)
        if (boot != -1 && boot != bootCount()) return -1
        return p.getInt(KEY_DAEMON_PORT, -1)
    }

    private fun saveDaemonPort(port: Int) {
        prefs?.edit()?.putInt(KEY_DAEMON_PORT, port)?.putInt(KEY_DAEMON_BOOT, bootCount())?.apply()
    }

    private fun bootCount(): Int = appContext?.let {
        runCatching { Settings.Global.getInt(it.contentResolver, Settings.Global.BOOT_COUNT, -1) }.getOrNull()
    } ?: -1

    // Retry only the TCP connect. Once a command has been sent it may have changed files.
    private fun commandSocket(port: Int): Socket {
        val address = InetSocketAddress(InetAddress.getByName(Loopback), port)
        fun connect(): Socket {
            val socket = Socket()
            try {
                socket.tcpNoDelay = true
                socket.connect(address, 1500)
                socket.soTimeout = 5000
                return socket
            } catch (error: Exception) {
                runCatching { socket.close() }
                throw error
            }
        }
        return try {
            connect()
        } catch (_: IOException) {
            Thread.sleep(200)
            check(port == savedDaemonPort()) { "内置授权已更改" }
            connect()
        }
    }

    /** Starts a remote `sh -c <script>` process through the running private daemon. */
    fun startProcess(script: String): Process {
        check(isSupported()) { "内置授权需要 Android 11 或更高版本" }
        val port = savedDaemonPort()
        check(port in 1..65535) { "内置授权还没启动，先回概览页启动它" }
        val token = getOrCreateTokenBytes()
        var connection: Socket? = null
        return try {
            val socket = commandSocket(port).also { connection = it }
            BuiltinRemoteProcess(
                connection = socket,
                rawIn = socket.getInputStream(),
                rawOut = socket.getOutputStream(),
                token = token,
                script = script,
                onAccepted = { socket.soTimeout = 0 },
            )
        } catch (error: Throwable) {
            runCatching { connection?.close() }
            // A failed spawn or single reset does not prove the service died.
            refresh()
            throw IllegalStateException("内置命令启动失败（${error.javaClass.simpleName}），正在复查授权状态", error)
        }
    }

    // ---------------------------------------------------------------- operations

    /**
     * One-tap start for an already paired phone:
     * 1. Already running → done.
     * 2. Wireless debugging already on → connect and start the daemon.
     * 3. Otherwise, temporarily enable debugging and verify the service after restoring it.
     */
    internal fun start(): Boolean = operate("正在启动…") {
        breaker.reset()
        autoConnectSuspended = false
        val existing = probeSaved()
        if (existing != null) existing else {
            val context = requireContext()
            if (!isWifiConnected(context)) throw WirelessException(WirelessFailureKind.NO_WIFI)
            holdingDiscovery(context) {
                val endpoint = findDebugging(context)
                status("正在启动…")
                bootstrap(endpoint, createAdbKey()).also { savePaired(true) }
            }
        }
    }

    /** Pairs with the code shown in system settings, then starts the daemon without another tap. */
    internal fun pair(port: Int?, codeText: String): Boolean = operate("正在配对…") {
        breaker.reset()
        autoConnectSuspended = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) throw WirelessException(WirelessFailureKind.SYSTEM_UNSUPPORTED)
        val context = requireContext()
        val code = digitsOf(codeText)
        if (code.length != PairingCodeLength) throw WirelessException(WirelessFailureKind.CODE_INCOMPLETE)
        if (port == null || port !in 1..65535) throw WirelessException(WirelessFailureKind.PAIR_PORT_INVALID)
        // The two ports sit on two similar looking screens and get mixed up easily.
        if (port == WirelessDiscovery.connect?.port) throw WirelessException(WirelessFailureKind.PAIR_PORT_WRONG)
        val host = WirelessDiscovery.pairing?.takeIf { it.port == port }?.host ?: Loopback

        holdingDiscovery(context) {
            val key = createAdbKey()
            AdbPairingClient(host, port, code, key).use { it.start() }
            savePaired(true)
            status("配对好了，正在启动…")
            val endpoint = awaitConnect(8000) ?: throw WirelessException(WirelessFailureKind.PORT_NOT_FOUND, "paired, no connect port")
            // The system stores a freshly paired key asynchronously; connecting right away may still be refused.
            bootstrapWithRetry(endpoint, key, attempts = 4) { it == AdbStage.AUTH }
        }
    }

    /** Starts the daemon through a port the user typed in. */
    internal fun connect(port: Int?): Boolean = operate("正在连接…") {
        breaker.reset()
        autoConnectSuspended = false
        if (port == null || port !in 1..65535) throw WirelessException(WirelessFailureKind.PORT_INVALID)
        val host = WirelessDiscovery.connect?.takeIf { it.port == port }?.host ?: Loopback
        bootstrap(AdbEndpoint(host, port), createAdbKey()).also { savePaired(true) }
    }

    internal fun clearFailure() = postState { failure = null }

    /** The user is about to flip the switch by hand: leave it as they set it, and connect once it is on. */
    internal fun expectManualDebugging() {
        closeDebuggingWhenDone = false
        breaker.reset()
        autoConnectSuspended = false
        postState {
            failure = null
            autoEndpoint = null
            autoConnect()
        }
    }

    /** The user closed the setup sheet: do not leave a switch on that we turned on ourselves. */
    internal fun abandonSetup() {
        setupDismissed = true
        pendingChoice?.complete(false)
        if (!operating.get()) restoreDebugging()
    }

    fun stopDaemon() {
        autoConnectSuspended = true
        background {
            synchronized(operationLock) { shutDown() }
            finish("内置授权已停止", null)
            notifyStateChanged()
        }
    }

    /** Forgets the key pair. The next pairing starts from scratch. */
    fun resetPairing() {
        autoConnectSuspended = true
        background {
            synchronized(operationLock) {
                shutDown()
                prefs?.let { PreferenceAdbKeyStore(it).clear() }
                savePaired(false)
            }
            finish(null, null)
            notifyStateChanged()
        }
    }

    private fun shutDown() {
        val port = savedDaemonPort()
        if (port in 1..65535) {
            runCatching {
                val token = getOrCreateTokenBytes()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(InetAddress.getByName(Loopback), port), 1000)
                    socket.soTimeout = 1000
                    val out = DataOutputStream(socket.getOutputStream())
                    ShellDaemonProtocol.writeRequestHeader(out, token, ShellDaemonProtocol.CMD_SHUTDOWN)
                    runCatching { DataInputStream(socket.getInputStream()).readByte() }
                }
            }
        }
        saveDaemonPort(-1)
        synchronized(probeLock) { applyProbe(null) }
        recordDisconnect("user stop")
    }

    /** Runs [block] in the background unless another operation is still going. */
    private fun operate(text: String, block: () -> DaemonInfo): Boolean {
        if (!isSupported() || !operating.compareAndSet(false, true)) return false
        setupDismissed = false
        postState {
            busy = true
            statusText = text
            failure = null
        }
        background {
            synchronized(operationLock) {
                val result = runCatching {
                    val info = block()
                    val restored = settleDebugging()
                    if (restored) status("正在确认关闭无线调试后仍可用…")
                    val port = savedDaemonPort()
                    verifyWirelessSession(info, restored) { probe(port, it) }.also {
                        if (restored) {
                            recordRestore(when (readWirelessDebugging(requireContext())) {
                                false -> "verified"
                                true -> "still_enabled"
                                null -> "unconfirmed"
                            })
                        }
                    }
                }
                val failed = result.exceptionOrNull()?.let(::wirelessFailureOf)
                if (failed != null) {
                    if (failed.kind == WirelessFailureKind.LOST_AFTER_RESTORE) {
                        recordRestore("probe_failed")
                        recordDisconnect("after restore: $probeError")
                    } else if (failed.kind in connectionFailures) {
                        recordDisconnect("startup: $probeError")
                    }
                    // Manual port entry and the system authorization prompt still need the switch.
                    if (setupDismissed || failed.kind !in listOf(WirelessFailureKind.PORT_NOT_FOUND, WirelessFailureKind.AUTO_ENABLE_BLOCKED)) {
                        restoreDebugging()
                    }
                }
                synchronized(probeLock) {
                    if (result.isSuccess || failed?.kind in connectionFailures) {
                        applyProbe(result.getOrNull())
                    }
                    operating.set(false)
                }
                if (setupDismissed) restoreDebugging()
                finish(if (failed == null) "内置授权已就绪" else null, failed)
                if (failed == null || failed.kind in connectionFailures) notifyStateChanged()
            }
        }
        return true
    }

    internal fun resolveDebugging(keepOn: Boolean) {
        pendingChoice?.complete(keepOn)
    }

    private fun settleDebugging(): Boolean {
        if (!closeDebuggingWhenDone) return false
        val usb = prefs?.getString("usb_at_launch", null)?.toBooleanStrictOrNull()
        if (!setupDismissed && needsDebuggingChoice(closeDebuggingWhenDone, usb, readWirelessDebugging(requireContext()))) {
            val choice = CompletableFuture<Boolean>()
            pendingChoice = choice
            if (setupDismissed) choice.complete(false)
            postState { choosingDebugging = true }
            val keep = try {
                choice.get(60, TimeUnit.SECONDS)
            } catch (_: Exception) {
                false
            } finally {
                pendingChoice = null
                postState { choosingDebugging = false }
            }
            if (keep) {
                closeDebuggingWhenDone = false
                recordRestore("kept_by_user")
                return false
            }
        }
        return restoreDebugging()
    }

    private fun status(text: String) = postState { statusText = text }

    private fun finish(text: String?, failed: WirelessFailure?) = postState {
        busy = operating.get()
        statusText = text
        failure = failed
        if (failed == null || failed.kind == WirelessFailureKind.PORT_NOT_FOUND) autoConnect()
    }

    // ---------------------------------------------------------------- finding wireless debugging

    private fun onEndpointsChanged() {
        pairingPort = WirelessDiscovery.pairing?.port
        connectPort = WirelessDiscovery.connect?.port
        stateChanged()
        autoConnect()
    }

    /** Main thread. Connects a paired phone as soon as its port is known, once per port. */
    private fun autoConnect() {
        val endpoint = WirelessDiscovery.connect ?: return
        if (autoConnectSuspended || !isPaired() || cachedInfo != null || operating.get()) return
        if (breaker.paused || endpoint == autoEndpoint) return
        if (!runCatching { isWifiConnected(requireContext()) }.getOrDefault(false)) return
        autoEndpoint = endpoint
        operate("找到无线调试了，正在启动…") {
            probeSaved() ?: run {
                if (breaker.paused) throw WirelessException(WirelessFailureKind.SERVICE_LOST)
                if (!isWifiConnected(requireContext())) throw WirelessException(WirelessFailureKind.NO_WIFI)
                bootstrapWithRetry(endpoint, createAdbKey(), attempts = 2) { it != AdbStage.AUTH }
            }
        }
    }

    private inline fun <T> holdingDiscovery(context: Context, block: () -> T): T {
        val owner = Any()
        WirelessDiscovery.acquire(context, owner)
        return try {
            block()
        } finally {
            WirelessDiscovery.release(owner)
        }
    }

    private fun awaitConnect(timeoutMs: Long, stop: () -> Boolean = { false }): AdbEndpoint? {
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (true) {
            WirelessDiscovery.connect?.let { return it }
            if (SystemClock.elapsedRealtime() >= deadline || stop()) return null
            Thread.sleep(100)
        }
    }

    private fun findDebugging(context: Context): AdbEndpoint {
        val enabled = readWirelessDebugging(context)
        if (enabled != false) {
            status("正在找无线调试…")
            // A port that failed earlier is not announced again, so search from scratch.
            if (WirelessDiscovery.connect == null) WirelessDiscovery.restart(context)
            awaitConnect(if (enabled == true) 6000 else 2500)?.let { return it }
            if (enabled == true) throw WirelessException(WirelessFailureKind.PORT_NOT_FOUND)
        }
        if (!isWifiConnected(context)) throw WirelessException(WirelessFailureKind.NO_WIFI)
        if (!autoEnableWirelessDebugging || !canToggleDebugging(context)) throw WirelessException(WirelessFailureKind.DEBUGGING_OFF)
        return enableDebugging(context)
    }

    private fun enableDebugging(context: Context): AdbEndpoint {
        status("正在打开无线调试…")
        WirelessDiscovery.connect?.let(WirelessDiscovery::forget)
        val written = runCatching { Settings.Global.putInt(context.contentResolver, AdbWifiEnabled, 1) }.getOrDefault(false)
        if (!written) throw WirelessException(WirelessFailureKind.AUTO_ENABLE_BLOCKED, "putInt refused")
        closeDebuggingWhenDone = true
        WirelessDiscovery.restart(context)
        awaitConnect(2500)?.let { return it }
        // On a network it has not seen before, Android switches the setting back off and asks the user first.
        if (readWirelessDebugging(context) == false) status("如果弹出提示，勾选「始终允许」，再点「允许」")
        WirelessDiscovery.restart(context)
        awaitConnect(12_000)?.let { return it }
        val kind = if (readWirelessDebugging(context) == true) WirelessFailureKind.PORT_NOT_FOUND else WirelessFailureKind.AUTO_ENABLE_BLOCKED
        throw WirelessException(kind, "no port after enabling")
    }

    private fun recordRestore(result: String) {
        prefs?.edit()?.putString("restore", result)?.putLong("restore_time", System.currentTimeMillis())?.apply()
    }

    private fun restoreDebugging(): Boolean {
        if (!closeDebuggingWhenDone) return false
        closeDebuggingWhenDone = false
        val restored = runCatching { Settings.Global.putInt(requireContext().contentResolver, AdbWifiEnabled, 0) }.getOrDefault(false)
        recordRestore(if (restored) "requested" else "write_failed")
        return restored
    }

    // ---------------------------------------------------------------- bootstrap

    private fun bootstrapWithRetry(endpoint: AdbEndpoint, key: AdbKey, attempts: Int, retryOn: (AdbStage) -> Boolean): DaemonInfo {
        repeat(attempts - 1) {
            try {
                return bootstrap(endpoint, key)
            } catch (error: AdbStageException) {
                if (!retryOn(error.stage)) throw error
                Thread.sleep(700)
            }
        }
        return bootstrap(endpoint, key)
    }

    private fun bootstrap(endpoint: AdbEndpoint, key: AdbKey): DaemonInfo {
        val ctx = requireContext()
        val pkg = ctx.packageName
        val uid = ctx.applicationInfo.uid
        val tokenHex = getOrCreateTokenHex()
        val script = wirelessBootstrapScript(pkg, uid, ShellDaemon::class.java.name)
        val output = try {
            AdbClient(endpoint.host, endpoint.port, key).use { adb ->
                adb.connect()
                adb.shellCommand(script, "$tokenHex\n".encodeToByteArray())
            }
        } catch (error: AdbStageException) {
            if (error.stage == AdbStage.CONNECT) WirelessDiscovery.forget(endpoint)
            throw error
        }
        val launch = parseWirelessLaunch(output)
        val boundPort = launch.port
        prefs?.edit()?.putString("usb_at_launch", launch.adbEnabled?.toString())
            ?.putInt("adbd_pid", launch.adbdPid ?: -1)
            ?.putInt("launch_pid", launch.pid)?.putInt("launch_parent", launch.ppid ?: -1)
            ?.putString("launch_cgroup", launch.cgroup)?.apply()
        recordRestore(if (closeDebuggingWhenDone) "pending" else "manual")
        saveDaemonPort(boundPort)

        val deadline = SystemClock.elapsedRealtime() + 5000L
        while (SystemClock.elapsedRealtime() < deadline) {
            probe(boundPort, timeoutMs = 600)?.takeIf { it.pid == launch.pid }?.let { return it }
            Thread.sleep(100)
        }
        val kind = if (probeDenied) WirelessFailureKind.LOCAL_BLOCKED else WirelessFailureKind.SERVICE_START
        throw WirelessException(kind, "daemon did not answer: $probeError")
    }

    private fun createAdbKey(): AdbKey {
        val p = checkNotNull(prefs) { "应用未初始化" }
        return AdbKey(PreferenceAdbKeyStore(p))
    }

    @Synchronized
    private fun getOrCreateTokenHex(): String {
        val p = checkNotNull(prefs) { "应用未初始化" }
        val existing = p.getString(KEY_AUTH_TOKEN, null)
        if (existing != null && existing.length == ShellDaemonProtocol.TOKEN_BYTES * 2) return existing
        val bytes = ByteArray(ShellDaemonProtocol.TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        val hex = bytes.joinToString("") { "%02x".format(it) }
        p.edit().putString(KEY_AUTH_TOKEN, hex).apply()
        return hex
    }

    private fun getOrCreateTokenBytes(): ByteArray {
        val hex = getOrCreateTokenHex()
        return ByteArray(ShellDaemonProtocol.TOKEN_BYTES) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun requireContext(): Context = checkNotNull(appContext) { "应用未初始化" }

    // ---------------------------------------------------------------- state plumbing

    private fun background(block: () -> Unit) {
        Thread(block, "aspatoys-wireless").apply { isDaemon = true; start() }
    }

    private fun postState(change: () -> Unit) {
        mainHandler.post {
            change()
            stateChanged()
        }
    }

    private fun stateChanged() {
        stateVersion++
        listeners.forEach { it() }
    }

    private fun notifyStateChanged() {
        onStateChangedCallback?.invoke()
    }

    private val connectionFailures = setOf(
        WirelessFailureKind.SERVICE_LOST, WirelessFailureKind.LOST_AFTER_RESTORE, WirelessFailureKind.LOCAL_BLOCKED,
    )
    private const val Loopback = "127.0.0.1"
}
