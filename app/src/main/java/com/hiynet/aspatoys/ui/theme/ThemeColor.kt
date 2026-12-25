package com.hiynet.aspatoys.ui.theme

import android.content.Context
import android.os.Build
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.hiynet.aspatoys.data.settings.AppSettings

/** 整个应用的配色从哪来。存成一个短字符串，见 [preferenceValue]。 */
internal sealed interface ThemeColor {
    /** Android 12 起跟随系统壁纸，低版本用应用自带的配色。 */
    data object Wallpaper : ThemeColor

    /** 从应用背景图里取。 */
    data object Image : ThemeColor

    data class Preset(val color: PresetColor) : ThemeColor

    data class Custom(val color: Color) : ThemeColor

    val preferenceValue: String
        get() = when (this) {
            Wallpaper -> ""
            Image -> "image"
            is Preset -> "preset:${color.id}"
            is Custom -> hexOf(color)
        }

    companion object {
        fun fromPreference(value: String): ThemeColor = when {
            value == "image" -> Image
            value.startsWith("preset:") ->
                PresetColor.entries.firstOrNull { it.id == value.removePrefix("preset:") }?.let(::Preset) ?: Wallpaper
            else -> parseHex(value)?.let(::Custom) ?: Wallpaper
        }
    }
}

/** 预设颜色。[dark]、[light] 是钉死的主色，不写就从 [seed] 生成。 */
internal enum class PresetColor(val id: String, val label: String, val seed: Color, val dark: Color? = null, val light: Color? = null) {
    PINK("pink", "粉", Color(0xFFF43F7E), dark = Color(0xFFF43F7E), light = Color(0xFFD91B60)),
    RED("red", "红", Color(0xFFE5432D)),
    ORANGE("orange", "橙", Color(0xFFE8830C)),
    GOLD("gold", "金", Color(0xFFE3CB1C)),
    GREEN("green", "绿", Color(0xFF35A853)),
    TEAL("teal", "青", Color(0xFF12A5A5)),
    BLUE("blue", "蓝", Color(0xFF2F7DEB)),
    PURPLE("purple", "紫", Color(0xFF8B5CF6)),
    GRAPHITE("graphite", "石墨", Color(0xFF7A8290)),
}

internal fun hexOf(color: Color): String = "#%06X".format(color.toArgb() and 0xFFFFFF)

/** 接受 `#RRGGBB`、`RRGGBB` 和 `#RGB`，看不懂就是 null。 */
internal fun parseHex(text: String): Color? {
    val digits = text.trim().removePrefix("#")
    val full = when (digits.length) {
        6 -> digits
        3 -> digits.map { "$it$it" }.joinToString("")
        else -> return null
    }
    if (full.any { it.digitToIntOrNull(16) == null }) return null
    return Color(full.toInt(16) or (0xFF shl 24))
}

/** [choice] 对应的整套配色。[imageSeed] 是从背景图取到的颜色，还没取到时先用默认配色。 */
internal fun themeScheme(context: Context, dark: Boolean, choice: ThemeColor, imageSeed: Color?): ColorScheme = when (choice) {
    ThemeColor.Wallpaper -> defaultScheme(context, dark)
    ThemeColor.Image -> imageSeed?.let { seedScheme(it, dark) } ?: defaultScheme(context, dark)
    is ThemeColor.Preset -> choice.color.scheme(dark)
    is ThemeColor.Custom -> seedScheme(choice.color, dark)
}

internal fun PresetColor.scheme(dark: Boolean): ColorScheme = seedScheme(seed, dark, if (dark) this.dark else light)

/** 已经保存的主题颜色对应的配色；导出给悬浮窗用。 */
internal fun savedScheme(context: Context, dark: Boolean): ColorScheme {
    val settings = AppSettings(context)
    return themeScheme(context, dark, ThemeColor.fromPreference(settings.themeColor), settings.backgroundSeed?.let(::Color))
}

private fun defaultScheme(context: Context, dark: Boolean): ColorScheme = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    dark -> DarkColorScheme
    else -> LightColorScheme
}
