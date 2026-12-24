package com.hiynet.aspatoys.ui.customize

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysIconButton
import com.hiynet.aspatoys.ui.components.ToysMenu
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.ValidatedField
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysInset
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlinx.coroutines.delay

/**
 * 自定义二级页的外框：内容铺满整页，小操作的进度浮在底栏上方，结果用轻提示说。
 * 走进度面板的操作由面板显示，这里不重复。
 */
@Composable
internal fun CustomizeFrame(
    busy: Boolean,
    progress: String,
    notice: String?,
    onNoticeShown: () -> Unit,
    bottomInset: Dp,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    LaunchedEffect(notice) {
        if (notice != null) {
            Snackbars.show(notice)
            onNoticeShown()
        }
    }
    val waiting = busy && !Operations.busy && progress.isNotBlank()
    // 一闪而过的读取不显示。
    val slow by produceState(false, waiting) {
        value = false
        if (waiting) {
            delay(400)
            value = true
        }
    }
    Box(modifier.fillMaxSize()) {
        content()
        ProgressPill(slow, progress, Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset + 8.dp))
    }
}

@Composable
internal fun CustomizeFrame(tasks: CustomizeTasks, bottomInset: Dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    CustomizeFrame(tasks.busy, tasks.progress, tasks.notice, tasks::clearNotice, bottomInset, modifier, content)

@Composable
private fun ProgressPill(visible: Boolean, text: String, modifier: Modifier) {
    val reduced = rememberReducedMotion()
    // 收起时文字已经清空，留着最后一句陪它退场。
    var shown by remember { mutableStateOf(text) }
    if (text.isNotBlank()) shown = text
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduced) fadeIn() else slideInVertically(MotionSprings.Spec360x30.spec(IntOffset(1, 1))) { it } + fadeIn(),
        exit = fadeOut(),
        label = "customize-progress",
    ) {
        Surface(shape = ToysShape.Full, color = MaterialTheme.colorScheme.surfaceContainerHighest, shadowElevation = 4.dp) {
            Row(
                Modifier.heightIn(min = 40.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(shown, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** 二级页右上角的「刷新」。 */
@Composable
internal fun RefreshAction(busy: Boolean, onRefresh: () -> Unit) = ToysPillButton("刷新", onRefresh, enabled = !busy, tonal = false)

/** 右上角的「更多」菜单。 */
@Composable
internal fun MoreMenu(items: List<ToysMenuItem>, icon: Int = R.drawable.ic_more, label: String = "更多操作", modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ToysIconButton(icon, label, { open = true })
        ToysMenu(open = open, onDismiss = { open = false }, items = items, alignEnd = true)
    }
}

/** 这一页（或其中一部分）现在用不了：说清原因，给一个能解决它的按钮。 */
@Composable
internal fun ToysGroupScope.BlockedRow(title: String, reason: String, action: String, onAction: () -> Unit, enabled: Boolean = true) =
    ToysRow(title, subtitle = reason, titleMaxLines = 2, subtitleMaxLines = 5, trailing = { ToysPillButton(action, onAction, enabled = enabled) })

@Composable
internal fun BlockedGroup(title: String, reason: String, action: String, onAction: () -> Unit) =
    ToysGroup { BlockedRow(title, reason, action, onAction) }

@Composable
fun CustomizePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().toysPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun HintText(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 小标签（使用中 / 已替换 / 缺图…）。 */
@Composable
fun Badge(text: String, color: Color = MaterialTheme.colorScheme.primaryContainer, content: Color = MaterialTheme.colorScheme.onPrimaryContainer) {
    Surface(shape = ToysShape.Small, color = color) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

/** 下拉选择：显示当前项，点开列出全部。放在表单和对话框里；成行的设置用 `ToysMenuRow`。 */
@Composable
fun <T> PickerField(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    val usable = enabled && options.isNotEmpty()
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .toysInset(ToysShape.Small)
                    .clickable(enabled = usable, role = Role.DropdownList) { open = true }
                    .heightIn(min = 48.dp)
                    .alpha(if (usable) 1f else 0.45f)
                    .padding(start = 14.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    options.firstOrNull { it.first == selected }?.second ?: "请选择",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, modifier = Modifier.size(20.dp))
            }
            ToysMenu(open, { open = false }, options.map { (value, text) -> ToysMenuItem(text, selected = value == selected) { onSelect(value) } })
        }
    }
}

/**
 * 数字输入：输入非法时保留文本，由调用方在保存时校验。
 *
 * 写不成数字（整数框写成小数也算）时框体横向抖一下，下方弹出错误胶囊；[error] 是调用方的额外校验
 * （范围、重复…），非空时同样处理。
 */
@Composable
fun NumberField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, decimal: Boolean = true, error: String? = null) {
    val malformed = value.isNotBlank() && (if (decimal) value.toDoubleOrNull() == null else value.toIntOrNull() == null)
    val message = if (malformed) (if (decimal) "请输入数字" else "请输入整数") else error
    ValidatedField(message, modifier) { fieldModifier ->
        OutlinedTextField(value, onValueChange, modifier = fieldModifier, label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
            isError = message != null)
    }
}

/** 对话框里放较长内容时的滚动容器。 */
@Composable
fun DialogColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}
