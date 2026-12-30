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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.annotation.RequiresApi
import com.hiynet.aspatoys.MainActivity
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.installer.ShizukuShell

/**
 * Keeps the search for wireless debugging alive while the user is in system settings, and takes the
 * 6-digit code straight from the notification so they never have to switch back to the app.
 *
 * All work happens in [WirelessShellManager]; this service only holds [WirelessDiscovery], turns the
 * current state into one notification (see [wirelessNotice]) and passes replies on.
 */
@RequiresApi(Build.VERSION_CODES.R)
class WirelessPairingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val onState: () -> Unit = { render() }
    private var active = false
    private var shown: WirelessNotice? = null

    /** Explains why the last reply could not be used. */
    private var hint: String? = null
    private var searchedLong = false

    /** A code that arrived before the pairing window was found. */
    private var pendingCode: String? = null

    private val searchedLongElapsed = Runnable {
        searchedLong = true
        render()
    }
    private val pendingExpired = Runnable {
        if (pendingCode != null) {
            pendingCode = null
            hint = "没找到配对码窗口。请回复「配对码 空格 端口」，例如 123456 37123，端口是 IP 地址冒号后面的数字。"
            render(force = true)
        }
    }
    private val giveUp = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        begin()
        if (intent?.action == ACTION_REPLY_CODE) {
            onReply(RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_PAIRING_CODE)?.toString().orEmpty())
        }
        return START_NOT_STICKY
    }

    private fun begin() {
        if (!active) {
            active = true
            ensureChannel()
            // A reply may revive the process after the system killed it.
            WirelessShellManager.init(this) { ShizukuShell.onPermissionResult() }
            WirelessShellManager.addListener(onState)
            WirelessDiscovery.acquire(this, this)
        }
        val notice = currentNotice()
        shown = notice
        startForegroundCompat(build(notice))
        handler.removeCallbacks(searchedLongElapsed)
        handler.postDelayed(searchedLongElapsed, SEARCHED_LONG_MS)
        handler.removeCallbacks(giveUp)
        handler.postDelayed(giveUp, GIVE_UP_MS)
    }

    private fun onReply(text: String) {
        hint = null
        val reply = parsePairingReply(text)
        val port = reply?.port ?: WirelessDiscovery.pairing?.port
        when {
            reply == null -> hint = "没认出配对码，只填那 6 位数字就行。"
            port != null -> WirelessShellManager.pair(port, reply.code)
            else -> {
                pendingCode = reply.code
                handler.removeCallbacks(pendingExpired)
                handler.postDelayed(pendingExpired, PENDING_CODE_MS)
            }
        }
        // The system keeps spinning on the reply until the notification is posted again.
        render(force = true)
    }

    private fun render(force: Boolean = false) {
        if (!active) return
        if (WirelessShellManager.alive) {
            showSuccess()
            stopSelf()
            return
        }
        val code = pendingCode
        val port = WirelessDiscovery.pairing?.port
        if (code != null && port != null && WirelessShellManager.pair(port, code)) pendingCode = null

        val notice = currentNotice()
        // Re-posting an unchanged notification would throw away what the user is typing into it.
        if (!force && notice == shown) return
        shown = notice
        getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(notice))
    }

    private fun currentNotice(): WirelessNotice = wirelessNotice(
        paired = WirelessShellManager.isPaired(),
        busyText = when {
            pendingCode != null -> "收到配对码，正在找配对码窗口…"
            WirelessShellManager.busy -> WirelessShellManager.statusText ?: "正在处理…"
            else -> null
        },
        failure = WirelessShellManager.failure,
        progress = pairProgress(readWirelessDebugging(this), WirelessDiscovery.connect?.port, WirelessDiscovery.pairing?.port),
        hint = hint,
        searchedLong = searchedLong,
    )

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        WirelessShellManager.removeListener(onState)
        WirelessDiscovery.release(this)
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
        val channel = NotificationChannel(WirelessNoticeChannel, "填写配对码", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "授权时在通知里直接填配对码"
            setSound(null, null)
            enableVibration(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this,
        10,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun showSuccess() {
        val text = when {
            WirelessShellManager.restoreFailed -> "请回应用检查无线调试开关。"
            WirelessShellManager.needsOfflineAdvice -> "授权完成。要断开 Wi-Fi，请先回应用查看离线使用说明。"
            else -> "授权完成，点这里回到应用继续。"
        }
        val notification = Notification.Builder(this, WirelessNoticeChannel)
            .setSmallIcon(R.drawable.ic_check)
            .setContentTitle("可以了")
            .setContentText(text)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java)?.notify(RESULT_NOTIFICATION_ID, notification)
    }

    private fun build(notice: WirelessNotice): Notification {
        val builder = Notification.Builder(this, WirelessNoticeChannel)
            .setSmallIcon(R.drawable.ic_settings_storage)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .setStyle(Notification.BigTextStyle().bigText(notice.text))
            .setContentIntent(openApp())
            .setOngoing(true)
        // Stay out of the way until there is a code to type: a pop-up would cover the switch itself.
        if (!notice.alert) builder.setGroup(QUIET_GROUP).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        if (notice.working) return builder.setProgress(0, 0, true).build()
        if (notice.acceptsCode) builder.addAction(replyAction())
        val stop = PendingIntent.getService(
            this,
            1,
            Intent(this, WirelessPairingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return builder.addAction(Notification.Action.Builder(null, "取消", stop).build()).build()
    }

    private fun replyAction(): Notification.Action {
        // RemoteInput writes the typed text into this intent, so it has to be mutable.
        val reply = PendingIntent.getService(
            this,
            2,
            Intent(this, WirelessPairingService::class.java).setAction(ACTION_REPLY_CODE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return Notification.Action.Builder(null, "输入配对码", reply)
            .addRemoteInput(RemoteInput.Builder(KEY_PAIRING_CODE).setLabel("6 位数字").build())
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 4721
        private const val RESULT_NOTIFICATION_ID = 4722
        private const val ACTION_START = "com.hiynet.aspatoys.action.WIRELESS_START"
        private const val ACTION_STOP = "com.hiynet.aspatoys.action.WIRELESS_STOP"
        private const val ACTION_REPLY_CODE = "com.hiynet.aspatoys.action.WIRELESS_REPLY_CODE"
        private const val QUIET_GROUP = "wireless_progress"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val SEARCHED_LONG_MS = 25_000L
        private const val PENDING_CODE_MS = 10_000L
        private const val GIVE_UP_MS = 15 * 60_000L

        /** Returns false when the system refuses; the sheet then still works while it is on screen. */
        fun start(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
            val intent = Intent(context, WirelessPairingService::class.java).setAction(ACTION_START)
            return runCatching { context.startForegroundService(intent) }.isSuccess
        }

        fun stop(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
            context.stopService(Intent(context, WirelessPairingService::class.java))
        }
    }
}
