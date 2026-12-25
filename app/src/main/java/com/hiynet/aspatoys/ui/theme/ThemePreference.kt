package com.hiynet.aspatoys.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.ThemeMode

/** Observes only appearance preferences; data-controller reload callbacks stay untouched. */
@Composable
fun rememberThemeMode(settings: AppSettings): State<ThemeMode> {
    val mode = remember(settings) { mutableStateOf(settings.themeMode) }
    DisposableEffect(settings) {
        val unsubscribe = settings.observeThemeMode { mode.value = it }
        mode.value = settings.themeMode
        onDispose { unsubscribe() }
    }
    return mode
}

/** 已经保存的主题颜色，连同从背景图里取到的那个颜色：任何一个变了，导出给悬浮窗的配色就不一样。 */
@Composable
internal fun rememberSavedThemeColor(settings: AppSettings): State<Pair<String, Int?>> {
    fun read() = settings.themeColor.let { it to if (it == ThemeColor.Image.preferenceValue) settings.backgroundSeed else null }
    val color = remember(settings) { mutableStateOf(read()) }
    DisposableEffect(settings) {
        val unsubscribe = settings.observeAppearance { color.value = read() }
        color.value = read()
        onDispose { unsubscribe() }
    }
    return color
}
