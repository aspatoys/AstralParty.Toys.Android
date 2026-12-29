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
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates APT's built-in wireless-debugging shell daemon:
 * - Persists RSA keypair, pairing state, ephemeral loopback port, and private 256-bit auth token.
 * - Connects to `127.0.0.1:<daemonPort>` for zero-prompt, Wi-Fi-independent, SELinux-Enforcing-safe
 *   shell execution.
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
    private val operating = AtomicBoolean(false)
    private val probing = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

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
            if (System.currentTimeMillis() - lastPingAtMs > 1500L) refresh()
            return cachedInfo != null
        }
        return probeSaved() != null
    }

    /** Re-checks the daemon in the background and tells everyone when it came up or went away. */
    fun refresh() {
        if (!isSupported() || prefs == null || breaker.paused || !probing.compareAndSet(false, true)) return
        background {
            try {
                val before = cachedInfo != null
                val now = probeSaved() != null
                // An operation in progress reports its own result.
                if (before != now && !operating.get()) {
                    if (before && !autoConnectSuspended) {
                        postState { failure = WirelessFailure(WirelessFailureKind.SERVICE_LOST, "daemon stopped answering") }
                    }
                    notifyStateChanged()
                }
            } finally {
                probing.set(false)
            }
        }
    }

    /** One slow answer under load must not look like a dead daemon: that would abort a running install. */
    private fun probeSaved(): DaemonInfo? = breaker.check {
        val port = savedDaemonPort()
        val info = checkLocalService(cachedInfo != null) { probe(port, it) }
        applyProbe(info)
        info
    }

    private fun applyProbe(info: DaemonInfo?) {
        if (info != null) breaker.reset()
        cachedInfo = info
        lastPingAtMs = System.currentTimeMillis()
        if (alive != (info != null) || info != null && failure?.kind == WirelessFailureKind.SERVICE_LOST) {
            postState {
                alive = cachedInfo != null
                if (alive && failure?.kind == WirelessFailureKind.SERVICE_LOST) failure = null
            }
        }
    }

    private fun probe(port: Int, timeoutMs: Int): DaemonInfo? {
        if (port !in 1..65535) return null
        return runCatching {
            val token = getOrCreateTokenBytes()
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), timeoutMs)
                socket.soTimeout = timeoutMs
                val out = DataOutputStream(socket.getOutputStream())
                val inp = DataInputStream(socket.getInputStream())
                ShellDaemonProtocol.writeRequestHeader(out, token, ShellDaemonProtocol.CMD_PING)
                ShellDaemonProtocol.readPingResponse(inp).takeIf { it.protocolVersion == ShellDaemonProtocol.PROTOCOL_VERSION }
            }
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

    /** Starts a remote `sh -c <script>` process through the running private daemon. */
    fun startProcess(script: String): Process {
        check(isSupported()) { "内置授权需要 Android 11 或更高版本" }
        val port = savedDaemonPort()
        check(port in 1..65535) { "内置授权还没启动，先回概览页启动它" }
        val token = getOrCreateTokenBytes()
        return try {
            val socket = retryLocalConnect {
                val candidate = Socket()
                try {
                    candidate.tcpNoDelay = true
                    candidate.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1500)
                    candidate
                } catch (error: Throwable) {
                    runCatching { candidate.close() }
                    throw error
                }
            }
            try {
                BuiltinRemoteProcess(
                    connection = socket,
                    rawIn = socket.getInputStream(),
                    rawOut = socket.getOutputStream(),
                    token = token,
                    script = script,
                )
            } catch (error: Throwable) {
                runCatching { socket.close() }
                throw error
            }
        } catch (error: java.io.IOException) {
            if (probeSaved() != null) {
                throw IllegalStateException("命令通信失败，内置服务仍在线，请检查操作结果后再试", error)
            }
            val lost = WirelessFailure(WirelessFailureKind.SERVICE_LOST, error.toString())
            postState { failure = lost }
            notifyStateChanged()
            throw IllegalStateException("内置授权断开了（${error.message ?: error.javaClass.simpleName}），回概览页重新启动它", error)
        }
    }

    // ---------------------------------------------------------------- operations

    /**
     * One-tap start for an already paired phone:
     * 1. Already running → done.
     * 2. Wireless debugging already on → connect and start the daemon.
     * 3. Otherwise, with `WRITE_SECURE_SETTINGS` and Wi-Fi, switch it on, start, and switch it off again.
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
                    socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1000)
                    socket.soTimeout = 1000
                    val out = DataOutputStream(socket.getOutputStream())
                    ShellDaemonProtocol.writeRequestHeader(out, token, ShellDaemonProtocol.CMD_SHUTDOWN)
                    runCatching { DataInputStream(socket.getInputStream()).readByte() }
                }
            }
        }
        saveDaemonPort(-1)
        applyProbe(null)
    }

    /** Runs [block] in the background unless another operation is still going. */
    private fun operate(text: String, block: () -> DaemonInfo): Boolean {
        if (!isSupported() || !operating.compareAndSet(false, true)) return false
        postState {
            busy = true
            statusText = text
            failure = null
        }
        background {
            val result = runCatching { synchronized(operationLock) { block() } }
            val failed = result.exceptionOrNull()?.let(::wirelessFailureOf)
            // These two need the user to look at that page or to answer the system prompt first.
            if (failed?.kind != WirelessFailureKind.PORT_NOT_FOUND && failed?.kind != WirelessFailureKind.AUTO_ENABLE_BLOCKED) {
                restoreDebugging()
            }
            operating.set(false)
            finish(if (failed == null) "内置授权已就绪" else null, failed)
            if (failed == null) notifyStateChanged()
        }
        return true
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
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            WirelessDiscovery.connect?.let { return it }
            if (System.currentTimeMillis() >= deadline || stop()) return null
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
        awaitConnect(2500)?.let { return it }
        // On a network it has not seen before, Android switches the setting back off and asks the user first.
        if (readWirelessDebugging(context) == false) status("如果弹出提示，勾选「始终允许」，再点「允许」")
        awaitConnect(12_000)?.let { return it }
        val kind = if (readWirelessDebugging(context) == true) WirelessFailureKind.PORT_NOT_FOUND else WirelessFailureKind.AUTO_ENABLE_BLOCKED
        throw WirelessException(kind, "no port after enabling")
    }

    private fun restoreDebugging() {
        if (!closeDebuggingWhenDone) return
        closeDebuggingWhenDone = false
        appContext?.let { runCatching { Settings.Global.putInt(it.contentResolver, AdbWifiEnabled, 0) } }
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
        val pidFile = "/data/local/tmp/.aspatoys_shell_$uid.pid"
        val portFile = "/data/local/tmp/.aspatoys_port_$uid"
        val daemonClass = ShellDaemon::class.java.name

        val script = buildString {
            append("APK=\$(pm path ").append(pkg).append(" | grep 'base\\.apk\$' | head -n 1 | sed 's/^package://'); ")
            append("if [ -z \"\$APK\" ]; then APK=\$(pm path ").append(pkg).append(" | head -n 1 | sed 's/^package://'); fi; ")
            append("if [ -z \"\$APK\" ]; then echo 'ERR:apk_not_found'; exit 1; fi; ")
            append("umask 077; ")
            append("rm -f '").append(portFile).append("' '").append(portFile).append(".tmp'; ")
            append("TOK=\"/data/local/tmp/.aspatoys_tok_\$\$\"; ")
            append("printf '%s\\n' '").append(tokenHex).append("' > \"\$TOK\"; ")
            append("if command -v setsid >/dev/null 2>&1; then ")
            append("setsid env CLASSPATH=\"\$APK\" app_process / ").append(daemonClass)
            append(' ').append(uid).append(" '").append(portFile).append("' \"\$TOK\" '").append(pidFile)
            append("' </dev/null >/dev/null 2>&1 & ")
            append("else ")
            append("nohup env CLASSPATH=\"\$APK\" app_process / ").append(daemonClass)
            append(' ').append(uid).append(" '").append(portFile).append("' \"\$TOK\" '").append(pidFile)
            append("' </dev/null >/dev/null 2>&1 & ")
            append("fi; ")
            append("pm grant ").append(pkg).append(" android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true; ")
            append("i=0; while [ \$i -lt 50 ]; do [ -s '").append(portFile).append("' ] && break; sleep 0.1; i=\$((i+1)); done; ")
            append("if [ -s '").append(portFile).append("' ]; then printf 'PORT:%s\\n' \"\$(cat '").append(portFile).append("')\"; else echo 'ERR:port_timeout'; fi")
        }

        val output = try {
            AdbClient(endpoint.host, endpoint.port, key).use { adb ->
                adb.connect()
                adb.shellCommand(script)
            }
        } catch (error: AdbStageException) {
            if (error.stage == AdbStage.CONNECT) WirelessDiscovery.forget(endpoint)
            throw error
        }
        if ("ERR:apk_not_found" in output) {
            throw WirelessException(WirelessFailureKind.SERVICE_START, "apk path not found")
        }
        val boundPort = Regex("PORT:(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
            ?.takeIf { it in 1..65535 }
            ?: throw WirelessException(WirelessFailureKind.SERVICE_START, "no port in: ${output.takeLast(200)}")
        saveDaemonPort(boundPort)

        val deadline = System.currentTimeMillis() + 5000L
        while (System.currentTimeMillis() < deadline) {
            probe(boundPort, timeoutMs = 600)?.let {
                applyProbe(it)
                return it
            }
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                break
            }
        }
        throw WirelessException(WirelessFailureKind.SERVICE_START, "daemon on port $boundPort did not answer")
    }

    private fun createAdbKey(): AdbKey {
        val p = checkNotNull(prefs) { "应用未初始化" }
        return AdbKey(PreferenceAdbKeyStore(p))
    }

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

    private const val Loopback = "127.0.0.1"
}
