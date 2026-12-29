package com.hiynet.aspatoys.installer

import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import rikka.shizuku.Shizuku
import java.lang.reflect.Method

/**
 * Shizuku 通道。
 *
 * 安装器要写游戏的私有目录 `/sdcard/Android/data/<游戏包名>/…`：这个位置对自己以外的应用
 * 一律不可见（Android 11+ 把别的应用的 `Android/data` 排除在存储权限之外），
 * 所以只能借 Shizuku 以 `shell`(uid 2000) 身份执行命令 —— 与 `adb shell` 同级。
 *
 * 这里只做三件事：探测服务、申请权限、跑一段 `sh -c`。
 */
object ShizukuShell {

    /** 与 MainActivity.onRequestPermissionsResult 里判断的值保持一致。 */
    const val PERMISSION_REQUEST_CODE = 4711

    /** 权限状态变化时自增，UI 观察它来刷新。 */
    var permissionVersion by mutableIntStateOf(0)
        private set

    private var initialized = false
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 用户在「概览」页选的模式：`wireless`、`shizuku` 或 `root`。 */
    @Volatile
    private var privilegeMode = "shizuku"

    // Invalidate a deployment immediately, even before the UI receives the Binder callback.
    private val generation = java.util.concurrent.atomic.AtomicLong()
    internal val channelGeneration: Long get() = generation.get()

    /** 启动时调用一次：注册授权与 Binder 生命周期回调，初始化内置无线通道并在后台探测。 */
    fun init(context: Context) {
        if (initialized) return
        initialized = true
        WirelessShellManager.init(context) { onPermissionResult() }
        runCatching {
            Shizuku.addRequestPermissionResultListener { _, _ -> onPermissionResult() }
        }
        runCatching {
            Shizuku.addBinderReceivedListenerSticky { onPermissionResult() }
            Shizuku.addBinderDeadListener { onPermissionResult() }
        }
        if (privilegeMode == "root") {
            Thread {
                RootShell.isAvailable()
            }.apply { isDaemon = true }.start()
        }
    }

    /** 由 MainActivity 在启动时把持久化的选择灌进来。 */
    fun setMode(mode: String) {
        privilegeMode = when (mode) {
            "root" -> "root"
            "wireless" -> if (WirelessShellManager.isSupported()) "wireless" else "shizuku"
            else -> "shizuku"
        }
        generation.incrementAndGet()
        // 换通道等于换 uid：之前缓存的 uid/属主结论全部作废，下次写盘重新探测。
        LoaderOwnership.default.reset()
        if (privilegeMode == "root") {
            RootShell.reset()
            Thread { RootShell.isAvailable() }.apply { isDaemon = true }.start()
        }
        permissionVersion++
    }

    fun selectedMode(): String = privilegeMode

    /** 当前实际使用的提权方式。 */
    fun modeName(): String = when {
        isRootMode() -> "Root"
        isWirelessMode() -> "内置授权"
        else -> "Shizuku"
    }

    fun isRootMode(): Boolean = privilegeMode == "root" && RootShell.isAvailable()

    fun isWirelessMode(): Boolean = privilegeMode == "wireless" && WirelessShellManager.isSupported()

    /**
     * 是否已有可用的提权通道。
     *
     * 名字保留 `isServiceAlive` 是为了不动调用方；
     * Root 模式只认 root，内置模式只认内置私有服务，Shizuku 模式只认外部 Shizuku。
     */
    fun isServiceAlive(): Boolean {
        return when (privilegeMode) {
            "root" -> RootShell.isAvailable()
            "wireless" -> WirelessShellManager.isAlive()
            "shizuku" -> runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            else -> RootShell.isAvailable() || runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        }
    }

    /**
     * 等提权通道就绪。
     *
     * Root 直接可用；否则等 Shizuku 的 binder（它由 `ShizukuProvider` 异步接上）。
     */
    fun awaitBinder(timeoutMs: Long = 3000): Boolean {
        if (isServiceAlive()) return true
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            try { Thread.sleep(100) } catch (_: InterruptedException) { return false }
            if (isServiceAlive()) return true
        }
        return false
    }

    fun hasPermission(): Boolean {
        if (privilegeMode == "root") return RootShell.isAvailable()
        if (privilegeMode == "wireless") return WirelessShellManager.isAlive()
        if (!isServiceAlive()) return false
        return runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    /** 不看当前模式，外部 Shizuku 是不是已经在运行并授权给了本应用。没装 Shizuku 时立刻返回。 */
    fun externalShizukuGranted(context: Context, timeoutMs: Long = 1500): Boolean {
        val installed = runCatching { context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0) }.isSuccess
        if (!installed) return false
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
                return runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
            }
            if (System.currentTimeMillis() >= deadline) return false
            Thread.sleep(100)
        }
    }

    fun requestPermission() {
        if (privilegeMode == "root" || privilegeMode == "wireless") return
        if (!isServiceAlive()) return
        runCatching { Shizuku.requestPermission(PERMISSION_REQUEST_CODE) }
    }

    /** 由 Shizuku 权限/Binder 回调转发进来；保证在主线程刷新 Compose 状态。 */
    fun onPermissionResult() {
        generation.incrementAndGet()
        if (Looper.myLooper() == Looper.getMainLooper()) {
            permissionVersion++
        } else {
            mainHandler.post { permissionVersion++ }
        }
    }

    /**
     * 执行一段 `sh` 脚本并返回标准输出；退出码非零时抛出带 stderr 的异常。
     *
     * 调用方要放在 IO 线程上（会阻塞等待进程结束）。
     */
    fun exec(script: String): String = execBytes(script).toString(Charsets.UTF_8)

    /**
     * 同上，但按字节返回。
     *
     * 读文件必须走这个入口：`bufferedReader().readText()` 会把二进制内容按 `UTF-8` 解坏，
     * 拿回来的字节数都不对。
     */
    fun execBytes(script: String): ByteArray {
        val process = start(script)
        try {
            val out = process.inputStream.use { it.readBytes() }
            val err = process.errorStream.bufferedReader().use { it.readText() }
            val code = process.waitFor()
            if (code != 0) {
                throw IllegalStateException(
                    "命令失败（退出码 $code）：" + (err.ifBlank { "没有输出" }).trim().take(400),
                )
            }
            return out
        } catch (error: Throwable) {
            runCatching { process.destroy() }
            throw error
        }
    }

    /**
     * 把 [source] 的字节写进远端文件（`cat > <path>`，走子进程的标准输入）。
     *
     * 不能改用「本机中转文件 + `cat local > remote`」：App 私有目录里的文件是 `0600`、
     * 目录是 `0700`，以 `shell` 身份运行的 Shizuku 读不到，会直接失败。标准输入没有权限问题，
     * 也省了一份落盘。
     */
    fun writeStream(script: String, source: java.io.InputStream) {
        ProcessStreamWriter.write(start(script), source)
    }

    internal fun writeBatch(script: String, source: java.io.InputStream): String =
        ProcessStreamWriter.writeBatch(start(script), source)

    internal fun writeBatch(
        script: String,
        source: java.io.InputStream,
        onLine: (String) -> Unit,
    ): String = ProcessStreamWriter.writeBatch(start(script), source, onLine = onLine)

    internal fun writeBatch(
        script: String,
        source: java.io.InputStream,
        timeoutSeconds: Long,
        onLine: (String) -> Unit,
    ): String = ProcessStreamWriter.writeBatch(start(script), source, timeoutSeconds = timeoutSeconds, onLine = onLine)

    internal fun readStream(
        script: String,
        timeoutSeconds: Long = 120,
        onStream: (java.io.InputStream) -> Unit,
    ) {
        ProcessStreamWriter.readStream(start(script), timeoutSeconds = timeoutSeconds, onStream = onStream)
    }

    private fun start(script: String): Process {
        if (privilegeMode == "root" && RootShell.isAvailable()) {
            return RootShell.start(script)
        }
        if (privilegeMode == "wireless") {
            return WirelessShellManager.startProcess(script)
        }
        check(isServiceAlive()) { if (privilegeMode == "root") "Root 不可用：${RootShell.lastError}" else "Shizuku 没有运行" }
        check(hasPermission()) { if (privilegeMode == "root") "Root 不可用：${RootShell.lastError}" else "还没拿到 Shizuku 权限" }

        val method = newProcessMethod ?: throw IllegalStateException("这个 Shizuku 版本没有 newProcess，无法执行命令")
        return try {
            method.invoke(null, arrayOf("sh", "-c", script), null, null) as? Process
                ?: throw IllegalStateException("Shizuku 起不了 shell")
        } catch (error: java.lang.reflect.InvocationTargetException) {
            val cause = error.targetException ?: error
            val detail = cause.message?.takeIf { it.isNotBlank() } ?: cause.javaClass.simpleName
            throw IllegalStateException("Shizuku 服务已断开或无响应（$detail），请重新启动 Shizuku", cause)
        }
    }

    /**
     * `Shizuku.newProcess` 在 13.1.5 的公开 AAR 里是 private（只有 shell 通道用得到），
     * 但 `ShizukuRemoteProcess` 是 public 且继承 [Process]，所以按方法签名反射取。
     */
    private val newProcessMethod: Method? by lazy {
        runCatching {
            Shizuku::class.java
                .getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
                .apply { isAccessible = true }
        }.getOrNull()
    }

    /** 转义成单引号包裹的 shell 字面量。 */
    fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
