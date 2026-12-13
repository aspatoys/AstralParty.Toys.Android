package com.hiynet.aspatoys.ui.customize

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntSize
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.motionSpec
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.toysPanel

/** 页签行 + 右侧「刷新」：页签横向可滚动，6 个分类在窄屏上也不会挤掉刷新按钮。 */
@Composable
fun CustomizeTabRow(tabSelector: (@Composable () -> Unit)?, busy: Boolean, onRefresh: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { tabSelector?.invoke() }
        TextButton(onClick = onRefresh, enabled = !busy) { Text("刷新") }
    }
}

/** 页面底部：小操作的进度条与结果提示（走进度面板的操作由面板显示）。 */
@Composable
fun CustomizeFooter(tasks: CustomizeTasks) {
    if (tasks.busy && !Operations.busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(tasks.progress, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
    }
    tasks.notice?.let { message ->
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodySmall,
                color = if (tasks.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            TextButton(onClick = tasks::clearNotice) { Text("关闭") }
        }
    }
}

@Composable
fun CustomizePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().toysPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun PanelTitle(title: String, subtitle: String? = null) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun HintText(text: String, modifier: Modifier = Modifier, error: Boolean = false) {
    Text(text, modifier, style = MaterialTheme.typography.bodySmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 小标签（使用中 / 已替换 / 缺图…）。 */
@Composable
fun Badge(text: String, color: Color = MaterialTheme.colorScheme.primaryContainer, content: Color = MaterialTheme.colorScheme.onPrimaryContainer) {
    Surface(shape = RoundedCornerShape(8.dp), color = color) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall, color = content, maxLines = 1)
    }
}

/** 下拉选择：按钮显示当前项，点开列出全部（长列表可滚动）。 */
@Composable
fun <T> PickerField(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled && options.isNotEmpty(), modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
                Text(options.firstOrNull { it.first == selected }?.second ?: "请选择", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("▾")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(value) })
                }
            }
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

/**
 * 输入框校验外壳（demo-02）：[error] 从无到有时把 [field] 横向阻尼抖动一次（0.42s），
 * 并在下方用弹簧弹出错误态胶囊；错误消失时胶囊收起。减弱动画时不抖、胶囊直接出现。
 *
 * [field] 收到的 Modifier 要原样交给输入框（里面带着抖动与宽度）。
 */
@Composable
fun ValidatedField(error: String?, modifier: Modifier = Modifier, field: @Composable (Modifier) -> Unit) {
    val reduced = rememberReducedMotion()
    var shakeTick by remember { mutableIntStateOf(0) }
    var wasError by remember { mutableStateOf(error != null) }
    // 只在「无错 → 有错」那一下抖，连续输错字符不会一直抖。
    LaunchedEffect(error != null) {
        if (error != null && !wasError) shakeTick++
        wasError = error != null
    }
    Column(modifier) {
        field(Modifier.fillMaxWidth().shake(shakeTick))
        AnimatedVisibility(
            visible = error != null,
            enter = if (reduced) EnterTransition.None else expandVertically(motionSpec(MotionSprings.Bouncy, IntSize(1, 1)), expandFrom = Alignment.Top) +
                scaleIn(motionSpec(MotionSprings.Bouncy), initialScale = 0.84f, transformOrigin = TransformOrigin(0f, 0f)) + fadeIn(),
            exit = if (reduced) ExitTransition.None else shrinkVertically(motionSpec(MotionSprings.Smooth, IntSize(1, 1))) + fadeOut(),
        ) {
            // 退出动画期间 error 已经是 null，沿用最后一次的文字。
            var last by remember { mutableStateOf(error.orEmpty()) }
            if (error != null) last = error
            ErrorPill(last, Modifier.padding(top = 6.dp, start = 4.dp))
        }
    }
}

/** 错误态胶囊：圆角满的小条，错误容器色 + 「!」圆点，跟随深浅色主题。 */
@Composable
private fun ErrorPill(text: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.clip(RoundedCornerShape(50)).background(scheme.errorContainer).padding(start = 4.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(16.dp).clip(CircleShape).background(scheme.error), contentAlignment = Alignment.Center) {
            Text("!", style = MaterialTheme.typography.labelSmall, color = scheme.onError, fontWeight = FontWeight.Bold)
        }
        Text(text, style = MaterialTheme.typography.labelMedium, color = scheme.onErrorContainer)
    }
}

/**
 * 带滚动数字的提示行：「[before] 数字 [after]」，数字变化时按位滚动（demo-05 RollingNumber），
 * 前后文字过长时省略号截断。
 */
@Composable
fun HintNumber(before: String, number: String, after: String, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (before.isNotEmpty()) Text(before, Modifier.weight(1f, fill = false), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        RollingNumber(number, style = style, color = color)
        if (after.isNotEmpty()) Text(after, Modifier.weight(1f, fill = false), style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 对话框里放较长内容时的滚动容器。 */
@Composable
fun DialogColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}
