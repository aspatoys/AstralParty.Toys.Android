package com.hiynet.aspatoys.ui.components

import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 一次性的轻提示（启用、停用、保存这类很快、做完就完的操作）。
 *
 * 停留时间按字数估算并结合系统 [AccessibilityManager.getRecommendedTimeoutMillis]
 * 尊重用户设置的无障碍停留时长；新提示直接替换旧的，不排队。
 */
object Snackbars {

    val host = SnackbarHostState()

    private val scope = MainScope()
    private var current: Job? = null

    @Volatile
    private var accessibilityManager: AccessibilityManager? = null

    internal fun bindAccessibilityManager(manager: AccessibilityManager?) {
        accessibilityManager = manager
    }

    /** 可以在任何线程调用。 */
    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        if (text.isBlank()) return
        scope.launch {
            // 取消上一条的协程，SnackbarHostState 会把它立刻收起。
            current?.cancel()
            current = launch {
                val timeoutMs = recommendedTimeoutMillis(text, hasAction = !actionLabel.isNullOrBlank())
                val timer = launch {
                    delay(timeoutMs)
                    host.currentSnackbarData?.dismiss()
                }
                val result = host.showSnackbar(
                    message = text,
                    actionLabel = actionLabel,
                    duration = SnackbarDuration.Indefinite,
                )
                timer.cancel()
                if (result == SnackbarResult.ActionPerformed) onAction?.invoke()
            }
        }
    }

    /** 和 Win 版 `TOAST_REWRITES` 那边一致：字数 × 90ms，3.8～10 秒。 */
    internal fun durationMillis(text: String): Long = (text.length * 90L).coerceIn(3_800L, 10_000L)

    private fun recommendedTimeoutMillis(text: String, hasAction: Boolean): Long {
        val base = durationMillis(text)
        val manager = accessibilityManager ?: return base
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return base
        val flags = AccessibilityManager.FLAG_CONTENT_TEXT or
            if (hasAction) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
        return runCatching {
            manager.getRecommendedTimeoutMillis(base.toInt(), flags).toLong().coerceAtLeast(base)
        }.getOrDefault(base)
    }
}

/** 挂在 App 外壳上；竖屏放在悬浮导航栏上方，横屏放在内容区底部。 */
@Composable
fun ToysSnackbarHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        Snackbars.bindAccessibilityManager(manager)
        onDispose { Snackbars.bindAccessibilityManager(null) }
    }
    SnackbarHost(hostState = Snackbars.host, modifier = modifier)
}
