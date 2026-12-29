package com.hiynet.aspatoys

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.core.AspatoysProtocol
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import com.hiynet.aspatoys.ui.IncomingProtocolLink
import com.hiynet.aspatoys.ui.ToysApp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import com.hiynet.aspatoys.ui.theme.rememberThemeMode

class MainActivity : ComponentActivity() {
    private var nextProtocolLinkId = 0L
    private var pendingProtocolLink by mutableStateOf<IncomingProtocolLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            dispatchProtocolIntent(intent)
        }
        // 平板和手机都跟随系统旋转：按窗口宽度自适应切换底部 Dock 与左侧 NavigationRail。
        val settings = AppSettings(applicationContext)
        val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        updateSystemBars(settings.themeMode.resolveDark(systemDark))
        ShizukuShell.init(applicationContext)
        ShizukuShell.setMode(settings.privilegeMode)
        setContent {
            val themeMode by rememberThemeMode(settings)
            val darkTheme = themeMode.resolveDark(isSystemInDarkTheme())
            DisposableEffect(darkTheme) {
                updateSystemBars(darkTheme)
                onDispose {}
            }
            AstralPartyToysTheme(darkTheme = darkTheme) {
                ToysApp(
                    pendingLink = pendingProtocolLink,
                    onConsumeLink = { id ->
                        if (pendingProtocolLink?.id == id) pendingProtocolLink = null
                    },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // 离开期间内置授权可能被系统清掉，也可能刚在通知栏里配对好。
        if (ShizukuShell.isWirelessMode()) WirelessShellManager.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dispatchProtocolIntent(intent)
    }

    private fun dispatchProtocolIntent(intent: Intent?) {
        if (intent == null) return
        if ((intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) return
        if (intent.action != Intent.ACTION_VIEW) return
        val parsed = AspatoysProtocol.parse(intent.dataString) ?: return
        pendingProtocolLink = IncomingProtocolLink(++nextProtocolLinkId, parsed)
    }

    private fun updateSystemBars(darkTheme: Boolean) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { darkTheme },
            // 保留 AndroidX 标准三键导航栏对比度保护（手势导航下系统自动透明）。
            navigationBarStyle = SystemBarStyle.auto(DefaultLightScrim, DefaultDarkScrim) { darkTheme },
        )
    }

    private companion object {
        val DefaultLightScrim = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
        val DefaultDarkScrim = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
    }
}
