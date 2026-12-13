package com.hiynet.aspatoys

import android.os.Bundle
import android.content.res.Configuration
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.ToysApp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import com.hiynet.aspatoys.ui.theme.rememberThemeMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                ToysApp()
            }
        }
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
