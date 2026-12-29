package com.hiynet.aspatoys.installer.wireless

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.annotation.RequiresApi
import com.hiynet.aspatoys.MainActivity
import com.hiynet.aspatoys.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service that discovers Android 11+ wireless debugging ports via mDNS:
 * - Shows a RemoteInput notification when a pairing port appears so users can type the 6-digit
 *   code directly from the Wireless Debugging settings screen.
 * - Automatically connects and launches [ShellDaemon] as soon as a connect port appears for an
 *   already-paired device.
 */
@RequiresApi(Build.VERSION_CODES.R)
class WirelessPairingService : Service() {

    private var pairingMdns: AdbMdns? = null
    private var connectMdns: AdbMdns? = null

    @Volatile
    private var pairingEndpoint: AdbEndpoint? = null

    @Volatile
    private var connectEndpoint: AdbEndpoint? = null

    private val connecting = AtomicBoolean(false)
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "aspatoys-wireless-svc").apply { isDaemon = true }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_REPLY_CODE -> {
                val input = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_PAIRING_CODE)?.toString()
                val endpoint = pairingEndpoint
                if (!input.isNullOrBlank() && endpoint != null) {
                    updateNotification(buildWorkingNotification("正在配对无线调试…"))
                    worker.execute {
                        val result = WirelessShellManager.pairAndStart(endpoint.host, endpoint.port, input)
                        if (result.isSuccess && result.getOrNull() != null) {
                            showResultNotification("内置服务已就绪", "配对并启动成功，可以返回应用继续操作。")
                            stopSelf()
                        } else if (result.isSuccess) {
                            showResultNotification("配对成功", "请确保「无线调试」开关已开启，服务将自动连接。")
                            updateNotification(buildSearchingNotification())
                        } else {
                            val err = result.exceptionOrNull()?.message ?: "配对失败"
                            updateNotification(buildPairingNotification(endpoint.port, errorHint = err))
                        }
                    }
                } else {
                    updateNotification(buildSearchingNotification())
                }
                return START_NOT_STICKY
            }

            else -> {
                startForegroundCompat(buildSearchingNotification())
                startDiscovery()
                return START_NOT_STICKY
            }
        }
    }

    private fun startDiscovery() {
        WirelessShellManager.updateServiceSearching(true)
        if (pairingMdns == null) {
            pairingMdns = AdbMdns(this, AdbMdns.TLS_PAIRING) { endpoint ->
                pairingEndpoint = endpoint
                WirelessShellManager.updateDiscoveredEndpoints(pairingEndpoint, connectEndpoint)
                if (endpoint != null) {
                    updateNotification(buildPairingNotification(endpoint.port))
                } else {
                    updateNotification(buildSearchingNotification())
                }
            }.apply { start() }
        }
        if (connectMdns == null) {
            connectMdns = AdbMdns(this, AdbMdns.TLS_CONNECT) { endpoint ->
                connectEndpoint = endpoint
                WirelessShellManager.updateDiscoveredEndpoints(pairingEndpoint, connectEndpoint)
                if (endpoint != null && WirelessShellManager.isPaired() && !WirelessShellManager.isAlive()) {
                    tryConnectOnDiscovery(endpoint)
                } else if (pairingEndpoint == null) {
                    updateNotification(buildSearchingNotification())
                }
            }.apply { start() }
        }
    }

    private fun tryConnectOnDiscovery(endpoint: AdbEndpoint) {
        if (!connecting.compareAndSet(false, true)) return
        worker.execute {
            try {
                updateNotification(buildWorkingNotification("发现无线调试端口 ${endpoint.port}，正在启动内置服务…"))
                val res = WirelessShellManager.connectAndStart(endpoint.host, endpoint.port)
                if (res.isSuccess) {
                    showResultNotification("内置服务已就绪", "无线调试连接成功，可以返回应用继续操作。")
                    stopSelf()
                } else {
                    updateNotification(buildSearchingNotification())
                }
            } finally {
                connecting.set(false)
            }
        }
    }

    override fun onDestroy() {
        pairingMdns?.stop()
        connectMdns?.stop()
        pairingMdns = null
        connectMdns = null
        WirelessShellManager.updateServiceSearching(false)
        WirelessShellManager.updateDiscoveredEndpoints(null, null)
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "内置无线调试配对",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "用于在开发者选项页面输入无线调试配对码并自动启动内置服务"
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun updateNotification(notification: Notification) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIFICATION_ID, notification)
    }

    private fun showResultNotification(title: String, text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val openApp = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_settings_storage)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        nm.notify(RESULT_NOTIFICATION_ID, notification)
    }

    private fun buildSearchingNotification(): Notification {
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WirelessPairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val detectedConnect = connectEndpoint
        val (title, subtitle) = when {
            WirelessShellManager.isPaired() ->
                "正在等待无线调试…" to "请开启「无线调试」开关，系统会自动连接；重新配对请点「使用配对码配对设备」。"
            detectedConnect != null ->
                "已检测到无线调试（端口 ${detectedConnect.port}）" to
                    "请点进「无线调试」→「使用配对码配对设备」，出现 6 位配对码后直接在通知栏输入。"
            else ->
                "正在等待无线调试…" to "请先开启「无线调试」，再点进「使用配对码配对设备」即可在通知栏输入配对码。"
        }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_settings_storage)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setStyle(Notification.BigTextStyle().bigText(subtitle))
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "停止搜索", stopIntent).build())
            .build()
    }

    private fun buildPairingNotification(port: Int, errorHint: String? = null): Notification {
        val remoteInput = RemoteInput.Builder(KEY_PAIRING_CODE)
            .setLabel("输入 6 位配对码")
            .build()
        val replyIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, WirelessPairingService::class.java).setAction(ACTION_REPLY_CODE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val replyAction = Notification.Action.Builder(null, "输入配对码", replyIntent)
            .addRemoteInput(remoteInput)
            .build()
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, WirelessPairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val text = errorHint ?: "已找到配对服务（端口 $port），点击下方按钮直接输入 6 位配对码。"
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_settings_storage)
            .setContentTitle("已找到配对服务")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setOngoing(true)
            .addAction(replyAction)
            .addAction(Notification.Action.Builder(null, "停止", stopIntent).build())
            .build()
    }

    private fun buildWorkingNotification(message: String): Notification {
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_settings_storage)
            .setContentTitle("内置无线调试")
            .setContentText(message)
            .setOngoing(true)
            .setProgress(0, 0, true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "wireless_pairing"
        private const val NOTIFICATION_ID = 4721
        private const val RESULT_NOTIFICATION_ID = 4722
        private const val ACTION_START = "com.hiynet.aspatoys.action.WIRELESS_START"
        private const val ACTION_STOP = "com.hiynet.aspatoys.action.WIRELESS_STOP"
        private const val ACTION_REPLY_CODE = "com.hiynet.aspatoys.action.WIRELESS_REPLY_CODE"
        private const val KEY_PAIRING_CODE = "pairing_code"

        fun start(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            val intent = Intent(context, WirelessPairingService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            context.stopService(Intent(context, WirelessPairingService::class.java))
        }
    }
}
