package com.hiynet.aspatoys.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.components.Toasts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun OverlayAppearanceSync(settings: AppSettings) {
    val context = LocalContext.current.applicationContext
    val overlay = remember { BuiltinOverlay(context) }
    val mode by rememberThemeMode(settings)
    val systemDark = isSystemInDarkTheme()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumed++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var root by remember(settings) { mutableStateOf(settings.loaderRootPath) }
    DisposableEffect(settings) {
        root = settings.loaderRootPath
        val stop = settings.observeLoaderRoot { root = it }
        onDispose(stop)
    }
    val permission = ShizukuShell.permissionVersion
    // 授权可能晚于首次启动。首次可读时检查，此后同一次连接无需每次回到前台都读 DLL。
    var checked by remember(root, permission) { mutableStateOf(false) }
    LaunchedEffect(root, permission, resumed) {
        val target = root
        if (checked || target.isBlank()) return@LaunchedEffect
        val repaired = withContext(Dispatchers.IO) {
            if (!ShizukuShell.isServiceAlive() || !ShizukuShell.hasPermission()) return@withContext null
            runCatching { overlay.repairScreenKeyRuntime(target) }
                .onFailure { android.util.Log.w("ToysOverlay", "悬浮窗修复失败，下次连接时重试", it) }
                .getOrNull()
        } ?: return@LaunchedEffect
        checked = true
        if (repaired) Toasts.show(context, "已修复悬浮窗，重新启动游戏后生效")
    }
    // 主题颜色变了，游戏里的悬浮窗也要跟着换。拖色相时松手才算数。
    val color by rememberSavedThemeColor(settings)
    LaunchedEffect(mode, color, systemDark, root, permission, resumed) {
        withContext(Dispatchers.IO) {
            runCatching {
                val tokens = OverlayPalette.tokens(context)
                overlay.syncAppearance(root, mode, systemDark) { tokens }
                com.hiynet.aspatoys.data.settings.OverlayOptionsStore(context).sync(root)
            }
                .onFailure { android.util.Log.w("ToysOverlay", "主题同步失败，下次连接或安装时重试", it) }
        }
    }
}
