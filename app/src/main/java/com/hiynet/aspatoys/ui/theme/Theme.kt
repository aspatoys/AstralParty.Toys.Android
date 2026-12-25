package com.hiynet.aspatoys.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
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
 * 设了背景图时再由 [glassOf] 把这些底色变成半透明。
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
    get() = when {
        !isDark -> surfaceContainerLowest
        // 半透明时下面可能是很亮的图，滑块少提亮一点，字才够清楚。
        segmentTrack.alpha < 1f -> onSurface.copy(alpha = 0.13f).compositeOver(segmentTrack)
        else -> onSurface.copy(alpha = 0.16f).compositeOver(segmentTrack)
    }

/** 悬浮在列表上方的底栏。 */
internal val ColorScheme.dock: Color get() = if (isDark) surfaceContainerHigh else surface

/**
 * 应用主题。配色来自设置里的「主题颜色」，默认是壁纸动态配色（Android 12 以下用备用配色）；
 * 设了背景图时再换成半透明的版本，见 [Glass]。
 *
 * @param dynamicColor 传 false 时不看设置，固定用备用配色，给预览和测试用。
 */
@Composable
fun AstralPartyToysTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val appearance = if (dynamicColor && !LocalInspectionMode.current) remember(context) { Appearance.get(context) } else null
    val source = if (appearance == null) { if (darkTheme) DarkColorScheme else LightColorScheme } else {
        val configuration = LocalConfiguration.current // 系统换壁纸会触发配置变化，动态配色要跟着重新读。
        remember(context, configuration, darkTheme, appearance.themeColor, appearance.imageSeed) {
            themeScheme(context, darkTheme, appearance.themeColor, appearance.imageSeed)
        }
    }
    val solid = remember(source) { source.layered() }
    val glass = if (appearance?.hasImage != true) null else {
        val tone = appearance.tone
        val transparency = appearance.transparency
        remember(solid, transparency, tone) { glassOf(solid, transparency, tone) }
    }

    CompositionLocalProvider(LocalGlass provides glass) {
        MaterialTheme(
            colorScheme = glass?.scheme ?: solid,
            typography = Typography,
            shapes = ToysShapes,
            content = content,
        )
    }
}
