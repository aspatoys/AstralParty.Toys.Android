package com.hiynet.aspatoys.installer.wireless

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.service.quicksettings.TileService

/** 实际打开了哪一页；没能打开想要的那一页时，界面要补一句怎么走过去。 */
internal enum class SystemPage { WIRELESS_DEBUGGING, DEVELOPER_OPTIONS, ABOUT_PHONE, SETTINGS, NONE }

/** 打开系统设置页，一个打不开就退到更外层的一页。 */
internal object SystemPages {
    private const val SettingsPackage = "com.android.settings"

    /**
     * 直接打开「无线调试」那一页，用户不用知道还要点进去。
     *
     * 走的是长按快捷设置里「无线调试」开关的入口；没有这个入口的系统打开开发者选项，
     * 并让它滚到「无线调试」那一行。
     *
     * @param keepWindow 配对码窗口正开着：只切回去，不重新打开，否则窗口会被关掉。
     */
    fun openWirelessDebugging(context: Context, keepWindow: Boolean = false): SystemPage {
        val fresh = if (keepWindow) 0 else Intent.FLAG_ACTIVITY_CLEAR_TASK
        val tile = Intent(TileService.ACTION_QS_TILE_PREFERENCES)
            .setPackage(SettingsPackage)
            .putExtra(
                Intent.EXTRA_COMPONENT_NAME,
                ComponentName(SettingsPackage, "$SettingsPackage.development.qstile.DevelopmentTiles\$WirelessDebugging"),
            )
        // 只认开发者选项自己的页面，别的应用或设置页也可能响应这个动作。
        val handler = runCatching { context.packageManager.resolveActivity(tile, 0)?.activityInfo?.name }.getOrNull()
        if (handler != null && "Development" in handler && open(context, tile, fresh)) return SystemPage.WIRELESS_DEBUGGING

        val options = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
            .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
        if (open(context, options, fresh)) return SystemPage.DEVELOPER_OPTIONS
        return openAboutPhone(context)
    }

    fun openDeveloperOptions(context: Context): Boolean =
        open(context, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))

    fun openAboutPhone(context: Context): SystemPage = when {
        open(context, Intent(Settings.ACTION_DEVICE_INFO_SETTINGS)) -> SystemPage.ABOUT_PHONE
        open(context, Intent(Settings.ACTION_SETTINGS)) -> SystemPage.SETTINGS
        else -> SystemPage.NONE
    }

    /** 优先用从底部弹出的 Wi-Fi 面板，不离开应用。 */
    fun openWifi(context: Context): Boolean =
        open(context, Intent(Settings.Panel.ACTION_WIFI)) ||
            open(context, Intent(Settings.ACTION_WIFI_SETTINGS)) ||
            open(context, Intent(Settings.ACTION_SETTINGS))

    fun openNotificationSettings(context: Context): Boolean =
        open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) ||
            open(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))

    private fun open(context: Context, intent: Intent, flags: Int = 0): Boolean {
        // 已经在分屏里时，让设置页开在另一半。
        val beside = if ((context as? Activity)?.isInMultiWindowMode == true) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0
        return runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or flags or beside)) }.isSuccess
    }
}

/** 没能直接打开目标页时补的那句话；打开了就是 null。 */
internal fun wirelessPageHint(page: SystemPage): String? = when (page) {
    SystemPage.WIRELESS_DEBUGGING, SystemPage.DEVELOPER_OPTIONS -> null
    SystemPage.ABOUT_PHONE, SystemPage.SETTINGS -> "没能直接打开那一页。请在系统设置里搜索「无线调试」。"
    SystemPage.NONE -> "打不开系统设置。请自己进「设置」，搜索「无线调试」。"
}
