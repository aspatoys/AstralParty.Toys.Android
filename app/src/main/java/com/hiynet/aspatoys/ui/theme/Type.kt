package com.hiynet.aspatoys.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** 中文不加字距；Material 默认的字距是按拉丁字母调的，放在汉字上会显得松散。 */
private fun style(size: TextUnit, line: TextUnit, weight: FontWeight) =
    TextStyle(fontSize = size, lineHeight = line, fontWeight = weight, letterSpacing = 0.sp)

/**
 * 字号阶梯。正文和说明最小 13sp，只有标签用 12sp。
 *
 * - headlineLarge：概览页那句状态；
 * - headlineMedium：一级页面标题；titleLarge：二级页面标题、弹窗标题；
 * - titleMedium：面板标题；titleSmall：列表行标题；
 * - bodyMedium：正文、行尾的当前值；bodySmall：说明文字。
 */
val Typography = Typography(
    headlineLarge = style(28.sp, 36.sp, FontWeight.Bold),
    headlineMedium = style(24.sp, 32.sp, FontWeight.Bold),
    headlineSmall = style(22.sp, 30.sp, FontWeight.SemiBold),
    titleLarge = style(20.sp, 28.sp, FontWeight.SemiBold),
    titleMedium = style(16.sp, 24.sp, FontWeight.SemiBold),
    titleSmall = style(15.sp, 22.sp, FontWeight.Medium),
    bodyLarge = style(16.sp, 24.sp, FontWeight.Normal),
    bodyMedium = style(14.sp, 21.sp, FontWeight.Normal),
    bodySmall = style(13.sp, 18.sp, FontWeight.Normal),
    labelLarge = style(14.sp, 20.sp, FontWeight.Medium),
    labelMedium = style(13.sp, 18.sp, FontWeight.Medium),
    labelSmall = style(12.sp, 16.sp, FontWeight.Medium),
)
