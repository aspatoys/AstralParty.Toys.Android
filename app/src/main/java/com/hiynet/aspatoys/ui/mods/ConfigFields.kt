package com.hiynet.aspatoys.ui.mods

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.mods.ConfigControl
import com.hiynet.aspatoys.data.mods.ConfigField
import com.hiynet.aspatoys.data.mods.ConfigFieldHints
import com.hiynet.aspatoys.data.mods.KeyNames
import com.hiynet.aspatoys.data.mods.ModConfigText
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight

/**
 * 模组配置的表单：每个字段一行，标题和说明取自配置里的 `_comments`（见 [ConfigFieldHints]）。
 *
 * 开关整行可点；快捷键点开键盘面板；有固定取值的点开菜单；数字和文字点开后在行下面改，
 * 一次只展开一行。
 */
@Composable
internal fun ConfigFieldGroup(
    modId: String,
    fields: List<ConfigField>,
    showKeys: Boolean,
    enabled: Boolean,
    onChange: (ConfigField, String) -> Unit,
) {
    var openKey by remember(modId) { mutableStateOf<String?>(null) }
    var picking by remember(modId) { mutableStateOf<String?>(null) }
    ToysGroup {
        fields.forEach { field ->
            // 控件按打开时的内容定下来。改值途中会经过「超出范围」「不是可选值」这类状态，不能边改边换控件。
            val hints = remember(modId, field.key, field.description) { ConfigFieldHints.of(field) }
            ConfigFieldRow(
                field = field,
                hints = hints,
                note = listOfNotNull(field.key.takeIf { showKeys && hints.title != field.key }, hints.note.ifBlank { null }).joinToString("\n"),
                open = openKey == field.key,
                enabled = enabled,
                onOpen = { openKey = if (it) field.key else null },
                onPickKey = { picking = field.key },
                onChange = { token -> onChange(field, token) },
            )
        }
    }
    fields.firstOrNull { it.key == picking }?.let { field ->
        val hints = remember(modId, field.key) { ConfigFieldHints.of(field) }
        KeyPickerSheet(
            title = hints.title,
            current = field.display,
            defaultKey = hints.defaultToken?.trim('"'),
            // 说明里写了「留空」的才写空串；其余写 None，有些模组把空串当成「用默认键」。
            cleared = if ('空' in field.description) "" else "None",
            onPick = { onChange(field, ModConfigText.quote(it)) },
            onDismiss = { picking = null },
        )
    }
}

@Composable
private fun ToysGroupScope.ConfigFieldRow(
    field: ConfigField,
    hints: ConfigFieldHints,
    note: String,
    open: Boolean,
    enabled: Boolean,
    onOpen: (Boolean) -> Unit,
    onPickKey: () -> Unit,
    onChange: (String) -> Unit,
) {
    when (val control = hints.control) {
        ConfigControl.Toggle -> ToysSwitchRow(
            title = hints.title,
            key = field.key,
            checked = field.token == "true",
            onCheckedChange = { onChange(it.toString()) },
            // 开关不展开，说明直接写全。
            subtitle = note,
            titleMaxLines = 2,
            subtitleMaxLines = 12,
            enabled = enabled,
        )

        ConfigControl.Key -> ToysRow(
            title = hints.title,
            key = field.key,
            subtitle = note,
            titleMaxLines = 2,
            subtitleMaxLines = 3,
            enabled = enabled,
            onClick = onPickKey,
            trailing = { KeyCap(KeyNames.label(field.display), selected = !KeyNames.isUnbound(field.display)) },
        )

        is ConfigControl.Choice -> ToysMenuRow(
            title = hints.title,
            key = field.key,
            subtitle = note,
            titleMaxLines = 2,
            subtitleMaxLines = 3,
            value = field.display,
            enabled = enabled,
            items = control.options.map { option ->
                ToysMenuItem(option, selected = option == field.display) { onChange(ModConfigText.quote(option)) }
            },
        )

        ConfigControl.ReadOnly -> ToysRow(hints.title, key = field.key, subtitle = note, titleMaxLines = 2, value = field.token)

        is ConfigControl.Range, is ConfigControl.Number, ConfigControl.Text -> ToysExpandableRow(
            title = hints.title,
            key = field.key,
            // 长文字放在行尾会把标题挤成窄条，收起时改写在标题下面；展开后下面就是输入框，不用再写一遍。
            subtitle = if (open || field.display.length <= ShortValue) note else field.display,
            value = field.display.ifBlank { "空" }.takeIf { !open && it.length <= ShortValue },
            expanded = open,
            onExpandedChange = onOpen,
            titleMaxLines = 2,
            subtitleMaxLines = if (open) Int.MAX_VALUE else 2,
        ) {
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (control) {
                    is ConfigControl.Range -> {
                        RangeSlider(field, control, enabled, onChange)
                        NumberEditor(field, control.step, control.min..control.max, enabled, onChange)
                    }
                    is ConfigControl.Number -> NumberEditor(field, control.step, null, enabled, onChange)
                    else -> TextEditor(field, enabled, onChange)
                }
                hints.defaultToken?.takeIf { it != field.token && it.toDoubleOrNull() != field.token.toDoubleOrNull() }?.let { default ->
                    // 文字按钮有内边距，往左让一点才和上面对齐。
                    ToysPillButton("恢复默认 ${default.trim('"')}", { onChange(default) }, Modifier.offset(x = (-14).dp), enabled = enabled, tonal = false)
                }
            }
        }
    }
}

/** 当前值不超过这么多字才写在行尾。 */
private const val ShortValue = 10

/** 拖动时只动画面上的滑块，松手才写进配置：每次写都要重新解析整份 JSON。 */
@Composable
private fun RangeSlider(field: ConfigField, control: ConfigControl.Range, enabled: Boolean, onChange: (String) -> Unit) {
    val current = field.display.toDoubleOrNull() ?: control.min
    var dragging by remember(field.key) { mutableStateOf<Double?>(null) }
    val shown = (dragging ?: current).coerceIn(control.min, control.max)
    val label = ConfigFieldHints.numberToken(shown, field.token)
    Column {
        Slider(
            value = shown.toFloat(),
            onValueChange = { dragging = ConfigFieldHints.snap(it.toDouble(), control) },
            onValueChangeFinished = {
                dragging?.let { onChange(ConfigFieldHints.numberToken(it, field.token)) }
                dragging = null
            },
            valueRange = control.min.toFloat()..control.max.toFloat(),
            enabled = enabled,
            modifier = Modifier.semantics { contentDescription = "$label，范围 ${plain(control.min)} 到 ${plain(control.max)}" },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            val style = MaterialTheme.typography.labelSmall
            val color = MaterialTheme.colorScheme.onSurfaceVariant
            Text(plain(control.min), Modifier.weight(1f), style = style, color = color)
            if (dragging != null) Text(label, style = style, color = MaterialTheme.colorScheme.primary)
            Text(plain(control.max), Modifier.weight(1f), style = style, color = color, textAlign = TextAlign.End)
        }
    }
}

private fun plain(value: Double) = ConfigFieldHints.numberToken(value, "")

/**
 * 减、直接输入、加。
 *
 * 敲出不是数字的内容时（demo-02）输入框抖一下、下面弹出红色胶囊；这时配置里还是上一个合法的值。
 */
@Composable
private fun NumberEditor(
    field: ConfigField,
    step: Double,
    range: ClosedFloatingPointRange<Double>?,
    enabled: Boolean,
    onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    // 草稿只跟字段名绑定：模型值会随输入实时变化，拿它当 key 会让每敲一个字都重建草稿、丢掉光标。
    var draft by remember(field.key) { mutableStateOf(field.display) }
    LaunchedEffect(field.key, field.display) { if (field.display != draft) draft = field.display }
    var shakes by remember(field.key) { mutableIntStateOf(0) }
    val typed = draft.trim().toDoubleOrNull()?.takeIf { it.isFinite() }

    fun nudge(direction: Int) {
        val base = field.display.toDoubleOrNull() ?: return
        val next = base + direction * step
        onChange(ConfigFieldHints.numberToken(if (range == null) next else next.coerceIn(range), field.token))
    }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToysPillButton("−", { nudge(-1) }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "减少" })
            OutlinedTextField(
                value = draft,
                onValueChange = { text ->
                    val was = draft.trim().toDoubleOrNull() != null
                    draft = text
                    val number = text.trim().toDoubleOrNull()
                    if (number != null && number.isFinite()) onChange(text.trim()) else if (was) shakes++
                },
                enabled = enabled,
                singleLine = true,
                isError = typed == null,
                shape = ToysShape.Small,
                textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
                modifier = Modifier.width(120.dp).shake(shakes),
            )
            ToysPillButton("+", { nudge(1) }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "增加" })
        }
        ErrorCapsule(if (typed == null) "需要数字，还没写入" else null)
    }
}

@Composable
private fun TextEditor(field: ConfigField, enabled: Boolean, onChange: (String) -> Unit) {
    var draft by remember(field.key) { mutableStateOf(field.display) }
    LaunchedEffect(field.key, field.display) { if (field.display != draft) draft = field.display }
    OutlinedTextField(
        value = draft,
        onValueChange = {
            draft = it
            onChange(ModConfigText.quote(it))
        },
        enabled = enabled,
        shape = ToysShape.Small,
        maxLines = 6,
        modifier = Modifier.fillMaxWidth(),
    )
}

// ============================== 快捷键 ==============================

/** 选一个键：点了就生效并收起。手机上没有键盘，所以把键盘摊开来选。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyPickerSheet(
    title: String,
    current: String,
    defaultKey: String?,
    cleared: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        KeyPickerContent(title, current, defaultKey, cleared) {
            onPick(it)
            onDismiss()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KeyPickerContent(title: String, current: String, defaultKey: String?, cleared: String, onPick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Text("现在：${KeyNames.label(current)}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (!KeyNames.isUnbound(current)) ToysPillButton("清除", { onPick(cleared) }, tonal = false)
        }
        Text(
            "手机上按不到键盘：进游戏后，在悬浮窗的「按键」页把它放到屏幕上点。",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        if (defaultKey != null && !defaultKey.equals(current, ignoreCase = true)) {
            ToysPillButton(if (KeyNames.isUnbound(defaultKey)) "恢复默认（不设置）" else "恢复默认 ${KeyNames.label(defaultKey)}", { onPick(defaultKey) })
        }
        KeyNames.Groups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(group.title, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.keys.forEach { key ->
                        KeyCap(KeyNames.label(key).removePrefix("小键盘").trim(), selected = key.equals(current.trim(), ignoreCase = true)) { onPick(key) }
                    }
                }
            }
        }
    }
}

/** 一颗键帽。传 [onClick] 时是选择面板里的键，不传时只用来显示当前绑定。 */
@Composable
private fun KeyCap(label: String, selected: Boolean, onClick: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(ToysShape.Small)
            .background(if (selected) scheme.primaryContainer else scheme.rowHighlight)
            .then(
                if (onClick == null) Modifier
                else Modifier.semantics { this.selected = selected }.clickable(role = Role.Button, onClick = onClick),
            )
            .defaultMinSize(minWidth = 46.dp, minHeight = if (onClick == null) 36.dp else 46.dp)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onPrimaryContainer else if (onClick == null) scheme.onSurfaceVariant else scheme.onSurface,
            maxLines = 1,
        )
    }
}
