package com.hiynet.aspatoys.ui.settings

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.ToysChoiceRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.theme.Appearance
import com.hiynet.aspatoys.ui.theme.PresetColor
import com.hiynet.aspatoys.ui.theme.ThemeColor
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.hexOf
import com.hiynet.aspatoys.ui.theme.isDark
import com.hiynet.aspatoys.ui.theme.parseHex
import com.hiynet.aspatoys.ui.theme.scheme
import com.hiynet.aspatoys.ui.theme.tint
import com.hiynet.aspatoys.ui.theme.toneColor

/** 主题颜色：选一个，整个应用和游戏内悬浮窗一起换配色。 */
@Composable
internal fun ThemeColorSettings(bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val appearance = remember(context) { Appearance.get(context) }
    val choice = appearance.themeColor

    ToysPage(bottomInset) {
        ToysTopBar("主题颜色", onBack = onBack, subtitle = "整个应用和游戏内悬浮窗一起换颜色。")
        ToysGroup {
            ToysChoiceRow(
                "跟随系统壁纸",
                choice == ThemeColor.Wallpaper,
                { appearance.choose(ThemeColor.Wallpaper) },
                subtitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "换手机壁纸时跟着变" else "这台手机的系统不支持，用应用自带的颜色",
                modifier = Modifier.testTag("theme.color.wallpaper"),
            )
            ToysChoiceRow(
                "跟随应用背景",
                choice == ThemeColor.Image,
                { appearance.choose(ThemeColor.Image) },
                subtitle = if (appearance.hasImage) "从背景图里取色，换图后跟着变" else "先到「应用背景」选一张图",
                enabled = appearance.hasImage || choice == ThemeColor.Image,
                modifier = Modifier.testTag("theme.color.image"),
            )
        }
        ToysGroup(title = "预设") { PresetSwatches((choice as? ThemeColor.Preset)?.color) { appearance.choose(ThemeColor.Preset(it)) } }
        ToysGroup(title = "自定义") { CustomColor(appearance) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetSwatches(selected: PresetColor?, onPick: (PresetColor) -> Unit) {
    val dark = MaterialTheme.colorScheme.isDark
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup().padding(8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        maxItemsInEachRow = 5,
    ) {
        PresetColor.entries.forEach { preset ->
            val scheme = remember(preset, dark) { preset.scheme(dark) }
            val active = preset == selected
            Column(
                Modifier
                    .clip(ToysShape.Medium)
                    .selectable(selected = active, role = Role.RadioButton) { onPick(preset) }
                    .testTag("theme.color.${preset.id}")
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ColorDot(scheme.primary, 44.dp, active, scheme.onPrimary)
                Text(
                    preset.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // 最后一行没满时补空位，和上一行对齐。
        repeat((5 - PresetColor.entries.size % 5) % 5) { Box(Modifier.size(56.dp)) }
    }
}

/** 颜色圆点。选中时外面多一圈，里面打勾。 */
@Composable
internal fun ColorDot(color: Color, size: Dp, selected: Boolean = false, onColor: Color = Color.White) {
    val ring = MaterialTheme.colorScheme.onSurface
    Box(
        Modifier
            .size(size)
            .then(if (selected) Modifier.border(2.dp, ring, CircleShape).padding(4.dp) else Modifier)
            .background(color, CircleShape)
            .then(if (selected) Modifier else Modifier.border(1.dp, ring.copy(alpha = 0.18f), CircleShape)),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = onColor, modifier = Modifier.size(size / 2))
    }
}

/** 拖色相，或者直接填色值。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomColor(appearance: Appearance) {
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    val custom = (appearance.themeColor as? ThemeColor.Custom)?.color
    val hue = (custom ?: scheme.primary).tint().hue.toFloat()
    // 拖动时以滑杆自己的位置为准：颜色取整后再算回来的色相会有一点误差，滑块会抖。
    var dragged by remember { mutableStateOf<Float?>(null) }
    var typing by remember { mutableStateOf<String?>(null) }
    val shown = typing ?: custom?.let(::hexOf).orEmpty()
    val invalid = typing?.let { it.isNotBlank() && parseHex(it) == null } == true
    val rainbow = remember { Brush.horizontalGradient(List(13) { toneColor(it * 30.0, 0.15, 64.0) }) }

    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("拖动选颜色", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = dragged ?: hue,
            onValueChange = {
                typing = null
                dragged = it
                appearance.previewThemeColor(ThemeColor.Custom(toneColor(it.toDouble(), 0.17, 60.0)))
            },
            onValueChangeFinished = { dragged = null; appearance.commit() },
            valueRange = 0f..360f,
            track = { Box(Modifier.fillMaxWidth().height(14.dp).clip(CircleShape).background(rainbow)) },
            modifier = Modifier
                .testTag("theme.color.hue")
                .semantics { contentDescription = "色相"; stateDescription = hueName(dragged ?: hue) },
        )
        OutlinedTextField(
            value = shown,
            onValueChange = { text ->
                typing = text.take(7)
                parseHex(text)?.let { appearance.choose(ThemeColor.Custom(it)) }
            },
            label = { Text("色值") },
            placeholder = { Text("例如 #F43F7E") },
            supportingText = if (invalid) ({ Text("写成 # 加 6 位，例如 #F43F7E") }) else null,
            isError = invalid,
            singleLine = true,
            shape = ToysShape.Small,
            trailingIcon = custom?.let { { Box(Modifier.clearAndSetSemantics { }) { ColorDot(it, 22.dp) } } },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { typing = null; focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().testTag("theme.color.hex"),
        )
    }
}

private val HueNames = listOf("粉", "红", "橙", "金", "黄绿", "绿", "青", "浅蓝", "蓝", "靛蓝", "紫", "紫红")

/** 色相滑杆给读屏念的颜色名。 */
internal fun hueName(hue: Float): String = HueNames[(((hue + 15f) / 30f).toInt()) % HueNames.size]
