package com.hiynet.aspatoys.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** 备用浅色配色（系统低于 Android 12 或不支持动态配色时使用）。 */
internal val LightColorScheme = lightColorScheme(
    primary = Raspberry,
    onPrimary = Color.White,
    primaryContainer = RaspberryContainer,
    onPrimaryContainer = OnRaspberryContainer,
    secondary = Denim,
    onSecondary = Color.White,
    secondaryContainer = DenimContainer,
    onSecondaryContainer = OnDenimContainer,
    tertiary = Gold,
    onTertiary = Color.White,
    tertiaryContainer = GoldContainer,
    onTertiaryContainer = OnGoldContainer,
    background = Paper,
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = PaperVariant,
    onSurfaceVariant = InkVariant,
    outline = Color(0xFF85899B),
    outlineVariant = Color(0xFFDADCE6),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xEDFFFFFF),
    surfaceContainer = Color(0xFFF1F0F6),
    surfaceContainerHigh = Color(0xFFE9E8F0),
    surfaceContainerHighest = Color(0xFFE3E3ED),
    surfaceTint = Color.Transparent,
    inverseSurface = Ink,
    inverseOnSurface = Paper,
    inversePrimary = RaspberryLight,
)

/** 备用深色配色。 */
internal val DarkColorScheme = darkColorScheme(
    primary = RaspberryLight,
    onPrimary = Color(0xFF300014),
    primaryContainer = RaspberryContainerDark,
    onPrimaryContainer = RaspberryContainer,
    secondary = DenimLight,
    onSecondary = Color(0xFF132048),
    secondaryContainer = DenimContainerDark,
    onSecondaryContainer = DenimContainer,
    tertiary = GoldLight,
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = GoldContainerDark,
    onTertiaryContainer = GoldContainer,
    background = Night,
    onBackground = Color(0xFFF3F5FA),
    surface = Color(0xFF1A1D2E),
    onSurface = Color(0xFFF3F5FA),
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = Color(0xFFC6CDDB),
    outline = Color(0xFF8B92AA),
    outlineVariant = Color(0xFF3A3F55),
    surfaceContainerLowest = Color(0xFF0D0F18),
    surfaceContainerLow = Color(0xD91A1D2E),
    surfaceContainer = Color(0xFF20243A),
    surfaceContainerHigh = Color(0xFF282D45),
    surfaceContainerHighest = Color(0xFF323851),
    surfaceTint = Color.Transparent,
    inverseSurface = Paper,
    inverseOnSurface = Ink,
    inversePrimary = Raspberry,
)

/**
 * 圆角只分四档，页面里不要再写别的数字：
 * - [Small]：缩略图、图标底、提示条、小按钮；
 * - [Medium]：列表行、输入框、主按钮，以及单独成块的列表项；
 * - [Large]：分组面板；
 * - [Sheet]：弹窗和底部面板。
 *
 * 胶囊（标签、分段器里的计数、撤销按钮）用 [Full]。
 */
object ToysShape {
    val Small = RoundedCornerShape(12.dp)
    val Medium = RoundedCornerShape(16.dp)
    val Large = RoundedCornerShape(20.dp)
    val Sheet = RoundedCornerShape(28.dp)
    val Full = RoundedCornerShape(50)
}

private val ToysShapes = Shapes(
    extraSmall = ToysShape.Small,
    small = ToysShape.Small,
    medium = ToysShape.Medium,
    large = ToysShape.Large,
    extraLarge = ToysShape.Sheet,
)

/**
 * 页面靠底色分层，不靠描边：页面是一层浅灰，分组面板浮在上面。
 *
 * 全应用的约定是「页面底色用 `background`，面板用 `surfaceContainerLow`」，所以只在这里换这两个角色，
 * 取值仍然来自当前配色（默认跟随壁纸），不写死颜色：
 * - 浅色：页面 = surfaceContainer，面板 = surfaceContainerLowest（白）；
 * - 深色：页面 = background，面板 = surfaceContainer（比页面亮一档）。
 *
 * 游戏内悬浮窗取的是未换过的原始配色（见 [OverlayPalette.scheme]），不受影响。
 */
internal fun ColorScheme.layered(): ColorScheme =
    if (isDark) copy(surfaceContainerLow = surfaceContainer)
    else copy(background = surfaceContainer, surfaceContainerLow = surfaceContainerLowest)

/** 当前配色是不是深色。跟随应用自己的主题设置，而不只是系统深色模式。 */
internal val ColorScheme.isDark: Boolean get() = surface.luminance() < 0.5f

/** 面板里被按住 / 选中的那一行的浅灰底板（demo-09 的游走底板），也用作面板里再分一层的底色。 */
val ColorScheme.rowHighlight: Color get() = if (isDark) surfaceContainerHigh else surfaceContainer

/** 分段器的轨道和滑块（demo-05）。滑块必须比轨道亮，看起来才是浮起来的。 */
internal val ColorScheme.segmentTrack: Color get() = if (isDark) surfaceContainerHigh else surfaceContainerHighest
internal val ColorScheme.segmentPill: Color
    get() = if (isDark) onSurface.copy(alpha = 0.16f).compositeOver(segmentTrack) else surfaceContainerLowest

/** 悬浮在列表上方的底栏。 */
internal val ColorScheme.dock: Color get() = if (isDark) surfaceContainerHigh else surface

/**
 * Android 原生主题：
 * 默认开启 Material You 动态配色（基于用户壁纸生成调色板），
 * 低于 Android 12 (API 31) 时回退至经典配色。
 */
@Composable
fun AstralPartyToysTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = remember(colorScheme) { colorScheme.layered() },
        typography = Typography,
        shapes = ToysShapes,
        content = content,
    )
}
