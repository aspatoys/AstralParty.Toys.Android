package com.hiynet.aspatoys.installer.wireless

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings

internal const val AdbWifiEnabled = "adb_wifi_enabled"

/** Android 17 起，targetSdk 37 的应用要有这个权限才能在局域网里找服务。 */
internal const val LocalNetworkPermission = "android.permission.ACCESS_LOCAL_NETWORK"
private const val LocalNetworkSdk = 37

/** 读一遍手机状态。任何一项读不出来都按「可能没问题」处理，不把人拦在前面。 */
internal fun inspectWireless(context: Context): WirelessEnvironment = WirelessEnvironment(
    supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
    wifiConnected = runCatching { isWifiConnected(context) }.getOrDefault(true),
    developerOptions = runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) != 0
    }.getOrDefault(true),
    wirelessDebugging = readWirelessDebugging(context),
    notifications = runCatching { canNotify(context) }.getOrDefault(true),
    localNetwork = hasLocalNetwork(context),
    canToggleDebugging = canToggleDebugging(context),
)

/** 开着 VPN 时活动网络不是 Wi-Fi，能上网的也可能是流量，所以逐个网络看。 */
@Suppress("DEPRECATION")
internal fun isWifiConnected(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return true
    return manager.allNetworks.any {
        manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }
}

/** 系统不让普通应用读这个开关时返回 null。 */
internal fun readWirelessDebugging(context: Context): Boolean? = runCatching {
    Settings.Global.getString(context.contentResolver, AdbWifiEnabled)?.toIntOrNull()?.let { it != 0 }
}.getOrNull()

internal fun canToggleDebugging(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

internal fun hasLocalNetwork(context: Context): Boolean = Build.VERSION.SDK_INT < LocalNetworkSdk ||
    context.checkSelfPermission(LocalNetworkPermission) == PackageManager.PERMISSION_GRANTED

private fun canNotify(context: Context): Boolean {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return false
    if (!manager.areNotificationsEnabled()) return false
    // 应用的通知开着，但单独关掉了这一类。
    return manager.getNotificationChannel(WirelessNoticeChannel)?.importance != NotificationManager.IMPORTANCE_NONE
}

internal const val WirelessNoticeChannel = "wireless_pairing"

/** 走通知栏输配对码之前还缺的运行时权限。 */
internal fun missingWirelessPermissions(context: Context, notifications: Boolean): List<String> = buildList {
    if (notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) add(Manifest.permission.POST_NOTIFICATIONS)
    if (!hasLocalNetwork(context)) add(LocalNetworkPermission)
}
