package com.hiynet.aspatoys.installer.wireless

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.RequiresApi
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Coordinates APT's built-in wireless-debugging shell daemon:
 * - Persists RSA keypair, pairing state, ephemeral loopback port, and private 256-bit auth token.
 * - Connects to `127.0.0.1:<daemonPort>` for zero-prompt, Wi-Fi-independent, SELinux-Enforcing-safe
 *   shell execution.
 * - Optionally leverages `WRITE_SECURE_SETTINGS` (self-granted once on first ADB connect) to
 *   auto-enable Wireless Debugging after a reboot when Wi-Fi is connected.
 */
object WirelessShellManager {

    private const val PREFS_NAME = "aspatoys_wireless"
    private const val KEY_PAIRED = "paired"
    private const val KEY_AUTH_TOKEN = "daemon_token"
    private const val KEY_DAEMON_PORT = "daemon_port"
    private const val KEY_AUTO_ENABLE = "auto_enable_wifi_adb"

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var onStateChangedCallback: (() -> Unit)? = null

    @Volatile
    private var cachedAlive: Boolean = false

    @Volatile
    private var cachedInfo: DaemonInfo? = null

    @Volatile
    private var lastPingAtMs: Long = 0L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val operationLock = Any()

    /** Compose-observable reactive states for setup UI & overview. */
    var stateVersion by mutableIntStateOf(0)
        private set

    var busy by mutableStateOf(false)
        private set

    var statusText by mutableStateOf<String?>(null)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    var pairingPort by mutableStateOf<Int?>(null)
        private set

    var pairingHost by mutableStateOf<String?>(null)
        private set

    var connectPort by mutableStateOf<Int?>(null)
        private set

    var connectHost by mutableStateOf<String?>(null)
        private set

    var serviceSearching by mutableStateOf(false)
        private set

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun init(context: Context, onStateChanged: () -> Unit) {
        val app = context.applicationContext
        appContext = app
        if (prefs == null) {
            prefs = app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        onStateChangedCallback = onStateChanged
        // Probe existing daemon asynchronously on app startup (survives app restarts!).
        if (isSupported()) {
            Thread {
                val alive = pingDaemon(timeoutMs = 600) != null
                if (alive) notifyStateChanged()
            }.apply { isDaemon = true; start() }
        }
    }

    fun isPaired(): Boolean = prefs?.getBoolean(KEY_PAIRED, false) == true

    var autoEnableWirelessDebugging: Boolean
        get() = prefs?.getBoolean(KEY_AUTO_ENABLE, true) ?: true
        set(value) {
            prefs?.edit()?.putBoolean(KEY_AUTO_ENABLE, value)?.apply()
            bumpUiState()
        }

    fun hasWriteSecureSettings(): Boolean {
        val ctx = appContext ?: return false
        return ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    }

    fun currentDaemonInfo(): DaemonInfo? = cachedInfo

    private fun savedDaemonPort(): Int = prefs?.getInt(KEY_DAEMON_PORT, -1) ?: -1

    private fun saveDaemonPort(port: Int) {
        prefs?.edit()?.putInt(KEY_DAEMON_PORT, port)?.apply()
    }

    internal fun updateDiscoveredEndpoints(pairing: AdbEndpoint?, connect: AdbEndpoint?) {
        mainHandler.post {
            pairingHost = pairing?.host
            pairingPort = pairing?.port
            connectHost = connect?.host
            connectPort = connect?.port
            stateVersion++
        }
    }

    internal fun updateServiceSearching(searching: Boolean) {
        mainHandler.post {
            serviceSearching = searching
            stateVersion++
        }
    }

    /**
     * Checks whether the private uid-2000 daemon is alive and matches our protocol/token.
     * Safe to call on main thread (returns cached state and triggers background refresh).
     */
    fun isAlive(): Boolean {
        if (!isSupported()) return false
        if (Looper.myLooper() == Looper.getMainLooper()) {
            val now = System.currentTimeMillis()
            if (now - lastPingAtMs > 1500L) {
                Thread {
                    val before = cachedAlive
                    val after = pingDaemon(timeoutMs = 600) != null
                    if (before != after) notifyStateChanged()
                }.apply { isDaemon = true; start() }
            }
            return cachedAlive
        }
        return pingDaemon(timeoutMs = 800) != null
    }

    /** Starts a remote `sh -c <script>` process through the running private daemon. */
    fun startProcess(script: String): Process {
        check(isSupported()) { "内置无线调试需要 Android 11 或更高版本" }
        val port = savedDaemonPort()
        check(port in 1..65535) { "内置提权服务尚未启动，请先连接无线调试" }
        val token = getOrCreateTokenBytes()
        val socket = Socket()
        return try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 1500)
            BuiltinRemoteProcess(
                connection = socket,
                rawIn = socket.getInputStream(),
                rawOut = socket.getOutputStream(),
                token = token,
                script = script,
            )
        } catch (error: Throwable) {
            runCatching { socket.close() }
            cachedAlive = false
            cachedInfo = null
            notifyStateChanged()
            val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
            throw IllegalStateException("内置提权服务已断开（$detail），请重新连接无线调试", error)
        }
    }

    /** Pairs with Android 11+ Wireless Debugging and immediately tries to start the daemon. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun pairAndStart(host: String, port: Int, pairCode: String): Result<DaemonInfo?> {
        return synchronized(operationLock) {
            setBusy(true, "正在配对无线调试…", clearError = true)
            try {
                val cleanCode = pairCode.filter { it.isDigit() }
                require(cleanCode.length == 6) { "配对码必须是 6 位数字" }
                require(port in 1..65535) { "配对端口无效：$port" }

                val key = createAdbKey()
                val pairedOk = AdbPairingClient(host, port, cleanCode, key).use { it.start() }
                check(pairedOk) { "配对握手未完成，请核对配对码和端口" }

                prefs?.edit()?.putBoolean(KEY_PAIRED, true)?.apply()
                setBusy(true, "配对成功，正在启动内置服务…", clearError = false)

                val connectTarget = resolveConnectEndpoint(timeoutMs = 6000)
                val info = if (connectTarget != null) {
                    runCatching { bootstrapDaemonOverAdb(connectTarget.host, connectTarget.port, key) }.getOrNull()
                } else null

                if (info != null) {
                    setFinishedSuccess("内置服务已就绪（uid ${info.uid}）")
                } else {
                    setFinishedSuccess("配对成功，点击「一键启动内置服务」即可连接")
                }
                notifyStateChanged()
                Result.success(info)
            } catch (error: Throwable) {
                val msg = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                setFinishedError("配对失败：$msg")
                Result.failure(error)
            }
        }
    }

    /** Connects to a known wireless debugging port and launches [ShellDaemon]. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun connectAndStart(host: String, port: Int): Result<DaemonInfo> {
        return synchronized(operationLock) {
            setBusy(true, "正在连接无线调试（$port）…", clearError = true)
            try {
                require(port in 1..65535) { "连接端口无效：$port" }
                val key = createAdbKey()
                val info = bootstrapDaemonOverAdb(host, port, key)
                setFinishedSuccess("内置服务已就绪（uid ${info.uid}）")
                notifyStateChanged()
                Result.success(info)
            } catch (error: Throwable) {
                val msg = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                setFinishedError("启动失败：$msg")
                Result.failure(error)
            }
        }
    }

    /**
     * One-tap start flow:
     * 1. Already running → return immediately.
     * 2. Wireless debugging already enabled (mDNS discovers port) → connect & start daemon.
     * 3. If `WRITE_SECURE_SETTINGS` was previously self-granted & Wi-Fi is connected → temporarily
     *    enable `adb_wifi_enabled`, wait for mDNS port, launch daemon, and restore `adb_wifi_enabled` to 0.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun tryAutoStart(): Result<DaemonInfo> {
        return synchronized(operationLock) {
            setBusy(true, "正在检测内置服务…", clearError = true)
            var enabledByUs = false
            val ctx = appContext ?: run {
                setFinishedError("应用未初始化")
                return Result.failure(IllegalStateException("应用未初始化"))
            }
            try {
                pingDaemon(timeoutMs = 800)?.let { existing ->
                    setFinishedSuccess("内置服务已就绪（uid ${existing.uid}）")
                    notifyStateChanged()
                    return Result.success(existing)
                }

                // Step 1: check if wireless debugging is already advertising via mDNS.
                setBusy(true, "正在查找无线调试端口…", clearError = false)
                var target = resolveConnectEndpoint(timeoutMs = 2500)

                // Step 2: if not found, try auto-enabling wireless debugging via WRITE_SECURE_SETTINGS.
                if (target == null && autoEnableWirelessDebugging && hasWriteSecureSettings()) {
                    if (!isWifiConnected(ctx)) {
                        throw IllegalStateException("未连接 Wi-Fi，系统无法自动开启无线调试")
                    }
                    val currentlyEnabled = runCatching {
                        Settings.Global.getInt(ctx.contentResolver, "adb_wifi_enabled", 0)
                    }.getOrDefault(0)
                    if (currentlyEnabled == 0) {
                        setBusy(true, "正在自动开启无线调试…", clearError = false)
                        val wrote = runCatching {
                            Settings.Global.putInt(ctx.contentResolver, "adb_wifi_enabled", 1)
                        }.getOrDefault(false)
                        if (wrote) {
                            enabledByUs = true
                            target = resolveConnectEndpoint(timeoutMs = 7000)
                        }
                    }
                }

                if (target == null) {
                    throw IllegalStateException("未发现无线调试端口，请先在开发者选项中打开「无线调试」")
                }

                setBusy(true, "正在启动内置服务…", clearError = false)
                val info = bootstrapDaemonOverAdb(target.host, target.port, createAdbKey())
                prefs?.edit()?.putBoolean(KEY_PAIRED, true)?.apply()
                setFinishedSuccess("内置服务已就绪（uid ${info.uid}）")
                notifyStateChanged()
                Result.success(info)
            } catch (error: Throwable) {
                val msg = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
                setFinishedError(msg)
                Result.failure(error)
            } finally {
                if (enabledByUs) {
                    runCatching { Settings.Global.putInt(ctx.contentResolver, "adb_wifi_enabled", 0) }
                }
            }
        }
    }

    fun stopDaemon() {
        Thread {
            synchronized(operationLock) {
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
                cachedAlive = false
                cachedInfo = null
                lastPingAtMs = System.currentTimeMillis()
                setFinishedSuccess("内置服务已停止")
                notifyStateChanged()
            }
        }.apply { isDaemon = true; start() }
    }

    fun resetPairing() {
        stopDaemon()
        val p = prefs ?: return
        PreferenceAdbKeyStore(p).clear()
        p.edit().putBoolean(KEY_PAIRED, false).apply()
        setFinishedSuccess("已重置配对密钥，请重新配对")
        notifyStateChanged()
    }

    private fun bootstrapDaemonOverAdb(host: String, port: Int, key: AdbKey): DaemonInfo {
        val ctx = checkNotNull(appContext) { "应用未初始化" }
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

        val output = AdbClient(host, port, key).use { adb ->
            adb.connect()
            adb.shellCommand(script)
        }
        if ("ERR:apk_not_found" in output) {
            throw IllegalStateException("系统未能解析本应用安装包路径")
        }
        val boundPort = Regex("PORT:(\\d+)").find(output)?.groupValues?.get(1)?.toIntOrNull()
            ?: throw IllegalStateException("内置服务未返回监听端口，请重试")
        if (boundPort !in 1..65535) {
            throw IllegalStateException("内置服务监听端口无效：$boundPort")
        }
        saveDaemonPort(boundPort)

        val deadline = System.currentTimeMillis() + 5000L
        while (System.currentTimeMillis() < deadline) {
            pingDaemon(timeoutMs = 600, explicitPort = boundPort)?.let { return it }
            try {
                Thread.sleep(100)
            } catch (_: InterruptedException) {
                break
            }
        }
        throw IllegalStateException("内置服务已监听端口 $boundPort，但心跳校验超时，请重试")
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun resolveConnectEndpoint(timeoutMs: Long): AdbEndpoint? {
        val existingHost = connectHost
        val existingPort = connectPort
        if (existingHost != null && existingPort != null) {
            return AdbEndpoint(existingHost, existingPort)
        }
        val ctx = appContext ?: return null
        val latch = CountDownLatch(1)
        val found = AtomicReference<AdbEndpoint?>(null)
        val mdns = AdbMdns(ctx, AdbMdns.TLS_CONNECT) { endpoint ->
            if (endpoint != null && found.compareAndSet(null, endpoint)) {
                latch.countDown()
            }
        }
        return try {
            mdns.start()
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
            found.get()
        } finally {
            mdns.stop()
        }
    }

    private fun pingDaemon(timeoutMs: Int, explicitPort: Int = savedDaemonPort()): DaemonInfo? {
        if (explicitPort !in 1..65535) {
            cachedAlive = false
            cachedInfo = null
            lastPingAtMs = System.currentTimeMillis()
            return null
        }
        val token = runCatching { getOrCreateTokenBytes() }.getOrNull() ?: return null
        val info = runCatching {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), explicitPort), timeoutMs)
                socket.soTimeout = timeoutMs
                val out = DataOutputStream(socket.getOutputStream())
                val inp = DataInputStream(socket.getInputStream())
                ShellDaemonProtocol.writeRequestHeader(out, token, ShellDaemonProtocol.CMD_PING)
                val resp = ShellDaemonProtocol.readPingResponse(inp)
                if (resp.protocolVersion != ShellDaemonProtocol.PROTOCOL_VERSION) null else resp
            }
        }.getOrNull()
        cachedAlive = info != null
        cachedInfo = info
        lastPingAtMs = System.currentTimeMillis()
        return info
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

    private fun isWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    private fun setBusy(isBusy: Boolean, text: String?, clearError: Boolean) {
        mainHandler.post {
            busy = isBusy
            statusText = text
            if (clearError) lastError = null
            stateVersion++
        }
    }

    private fun setFinishedSuccess(text: String) {
        mainHandler.post {
            busy = false
            lastError = null
            statusText = text
            stateVersion++
        }
    }

    private fun setFinishedError(message: String) {
        mainHandler.post {
            busy = false
            lastError = message
            statusText = message
            stateVersion++
        }
    }

    private fun bumpUiState() {
        mainHandler.post { stateVersion++ }
    }

    private fun notifyStateChanged() {
        bumpUiState()
        onStateChangedCallback?.invoke()
    }
}
