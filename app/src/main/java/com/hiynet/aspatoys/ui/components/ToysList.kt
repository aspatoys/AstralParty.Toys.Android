package com.hiynet.aspatoys.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.motion.GlidingSurfaceColumn
import com.hiynet.aspatoys.ui.motion.GlidingSurfaceScope
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPanel

/** [ToysGroup] 的作用域：行用 [ToysRow]、[ToysSwitchRow]、[ToysExpandableRow]，也可以直接放别的内容。 */
@Stable
class ToysGroupScope internal constructor(
    surface: GlidingSurfaceScope,
    /** 当前被按住（或键盘聚焦、鼠标悬停）的行。 */
    internal val active: MutableState<Any?>,
) : GlidingSurfaceScope by surface

/**
 * 分组列表：一块面板里放若干行，行与行之间不画分隔线。
 *
 * 面板里有一块游走的浅灰底板（demo-09）：按住哪一行，底板就用弹簧滑到哪一行；
 * 松手后回到 [restingKey]（例如刚从哪个分类返回），没有就淡出。
 */
@Composable
fun ToysGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    restingKey: Any? = null,
    content: @Composable ToysGroupScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.labelMedium.onPage(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        val active = remember { mutableStateOf<Any?>(null) }
        GlidingSurfaceColumn(
            selectedKey = active.value ?: restingKey,
            modifier = Modifier.fillMaxWidth().toysPanel().padding(4.dp),
            shape = ToysShape.Medium,
            color = MaterialTheme.colorScheme.rowHighlight,
        ) {
            val surface = this
            val scope = remember(surface, active) { ToysGroupScope(surface, active) }
            scope.content()
        }
    }
}

/** 行被按住、聚焦或悬停时，把自己报给所在的 [ToysGroup]。底板就是反馈，所以行上不再叠水波纹。 */
@Composable
private fun ToysGroupScope.TrackActive(key: Any, interactions: InteractionSource) {
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val engaged = pressed || focused || hovered
    LaunchedEffect(engaged, key) {
        if (engaged) active.value = key else if (active.value == key) active.value = null
    }
}

/**
 * 列表里的一行：图标、标题、一句说明、当前值、行尾内容，都按需要传。
 *
 * - 传 [onClick] 就整行可点；[trailing] 为空时行尾自动画箭头，表示会进入下一页。
 * - 当前值写在 [value]，用户不点开就能看到；说明写在 [subtitle]，只在标题说不清时才写。
 * - [danger] 用于卸载、删除，标题变成错误色。
 *
 * @param key 游走底板用的标识，同一个 [ToysGroup] 里要唯一，默认取标题。
 * @param rollingSubtitle 说明会随状态变化时传 true，换字时上下滚动（demo-10）。
 * @param leadingTitle 接在标题前面的内容，例如会滚动的数字。
 */
@Composable
fun ToysGroupScope.ToysRow(
    title: String,
    modifier: Modifier = Modifier,
    key: Any = title,
    subtitle: String? = null,
    icon: Int? = null,
    value: String? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 2,
    rollingSubtitle: Boolean = false,
    leadingTitle: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    if (onClick != null) TrackActive(key, interactions)
    RowLayout(
        title = title,
        subtitle = subtitle,
        icon = icon,
        value = value,
        enabled = enabled,
        danger = danger,
        titleMaxLines = titleMaxLines,
        subtitleMaxLines = subtitleMaxLines,
        rollingSubtitle = rollingSubtitle,
        leadingTitle = leadingTitle,
        trailing = trailing ?: if (onClick != null && !danger) ({ RowChevron() }) else null,
        modifier = Modifier
            .highlightAnchor(key)
            .then(modifier)
            .clip(ToysShape.Medium)
            .then(
                if (onClick == null) Modifier
                else Modifier.clickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ),
            ),
    )
}

/** 整行都能点的开关行。 */
@Composable
fun ToysGroupScope.ToysSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    key: Any = title,
    subtitle: String? = null,
    icon: Int? = null,
    enabled: Boolean = true,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 2,
) {
    val interactions = remember { MutableInteractionSource() }
    TrackActive(key, interactions)
    RowLayout(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        titleMaxLines = titleMaxLines,
        subtitleMaxLines = subtitleMaxLines,
        trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        modifier = Modifier
            .highlightAnchor(key)
            .then(modifier)
            .clip(ToysShape.Medium)
            .toggleable(
                value = checked,
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
    )
}

/** 一组单选里的一项，整行可点，选中时行尾弹出对勾。几项放进同一个 [ToysGroup] 就是一组。[footer] 画在说明下面。 */
@Composable
fun ToysGroupScope.ToysChoiceRow(
    title: String,
    selected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    key: Any = title,
    subtitle: String? = null,
    icon: Int? = null,
    enabled: Boolean = true,
    footer: (@Composable () -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    TrackActive(key, interactions)
    RowLayout(
        title = title,
        subtitle = subtitle,
        icon = icon,
        enabled = enabled,
        footer = footer,
        trailing = {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                val reduced = rememberReducedMotion()
                androidx.compose.animation.AnimatedVisibility(
                    visible = selected,
                    enter = if (reduced) EnterTransition.None else scaleIn(MotionSprings.Bouncy.spec(), initialScale = 0.4f) + fadeIn(),
                    exit = if (reduced) ExitTransition.None else fadeOut(tween(ToysMotion.Fast)),
                    label = "choice-check",
                ) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        },
        modifier = Modifier
            .highlightAnchor(key)
            .then(modifier)
            .clip(ToysShape.Medium)
            .selectable(
                selected = selected,
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect,
            ),
    )
}

/** 点开是菜单的一行：当前值写在行尾，选完留在原地，不用再进一页。 */
@Composable
fun ToysGroupScope.ToysMenuRow(
    title: String,
    items: List<ToysMenuItem>,
    modifier: Modifier = Modifier,
    key: Any = title,
    subtitle: String? = null,
    icon: Int? = null,
    value: String? = null,
    enabled: Boolean = true,
    rollingSubtitle: Boolean = false,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 2,
) {
    val group = this
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        group.ToysRow(
            title = title,
            modifier = modifier,
            key = key,
            subtitle = subtitle,
            icon = icon,
            value = value,
            enabled = enabled,
            rollingSubtitle = rollingSubtitle,
            titleMaxLines = titleMaxLines,
            subtitleMaxLines = subtitleMaxLines,
            onClick = { open = true },
            trailing = {
                Icon(
                    painterResource(R.drawable.ic_expand_more),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    modifier = Modifier.size(20.dp),
                )
            },
        )
        ToysMenu(open = open, onDismiss = { open = false }, items = items, alignEnd = true)
    }
}

/** 带滑杆的一行：标题在左，当前值在右，滑杆在下面。 */
@Composable
fun ToysSliderRow(
    title: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    /** 松手（或键盘调完）时调用，适合在这里保存。 */
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.45f).padding(start = 12.dp, end = 12.dp, top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            RollingNumber(valueText, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            enabled = enabled,
            valueRange = range,
            modifier = Modifier.semantics { contentDescription = title; stateDescription = valueText },
        )
    }
}

/**
 * 可展开的一行（demo-09 手风琴）：底板连同展开的内容一起包住，箭头翻转，高度走弹簧。
 *
 * [content] 里可以继续放普通的行；它们不带图标时会和标题左对齐。
 */
@Composable
fun ToysGroupScope.ToysExpandableRow(
    title: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    key: Any = title,
    subtitle: String? = null,
    icon: Int? = null,
    value: String? = null,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 2,
    content: @Composable ToysGroupScope.() -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    TrackActive(key, interactions)
    Column(Modifier.fillMaxWidth().highlightAnchor(key)) {
        RowLayout(
            title = title,
            subtitle = subtitle,
            icon = icon,
            value = value,
            titleMaxLines = titleMaxLines,
            subtitleMaxLines = subtitleMaxLines,
            trailing = {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    // 图标本身朝右，先转成朝下，展开时再翻半圈。
                    modifier = Modifier.size(20.dp).rotate(90f).rotateOnExpand(expanded),
                )
            },
            modifier = modifier
                .clip(ToysShape.Medium)
                .clickable(
                    interactionSource = interactions,
                    indication = null,
                    role = Role.Button,
                    onClick = { onExpandedChange(!expanded) },
                )
                .semantics { stateDescription = if (expanded) "已展开" else "已收起" },
        )
        val group = this@ToysExpandableRow
        MotionExpandable(expanded = expanded) { group.content() }
    }
}

/** 这一页（或其中一部分）现在用不了：说清原因，给一个能解决它的按钮。 */
@Composable
fun ToysGroupScope.BlockedRow(title: String, reason: String, action: String, onAction: () -> Unit, enabled: Boolean = true) =
    ToysRow(title, subtitle = reason, titleMaxLines = 2, subtitleMaxLines = 5, trailing = { ToysPillButton(action, onAction, enabled = enabled) })

@Composable
fun BlockedGroup(title: String, reason: String, action: String, onAction: () -> Unit) =
    ToysGroup { BlockedRow(title, reason, action, onAction) }

@Composable
private fun RowLayout(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
    value: String? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    titleMaxLines: Int = 1,
    subtitleMaxLines: Int = 2,
    rollingSubtitle: Boolean = false,
    leadingTitle: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = if (danger) scheme.error else scheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                leadingTitle?.invoke()
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (danger) scheme.error else scheme.onSurface,
                    maxLines = titleMaxLines,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!subtitle.isNullOrBlank()) {
                val text: @Composable (String) -> Unit = {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = subtitleMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (rollingSubtitle) RollingReel(subtitle, label = "row-subtitle") { text(it) } else text(subtitle)
            }
            footer?.invoke()
        }
        if (!value.isNullOrBlank()) {
            Text(
                value,
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
        }
        trailing?.invoke()
    }
}

/** 行尾箭头：会进入下一页。 */
@Composable
internal fun RowChevron() {
    Icon(
        painter = painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
        modifier = Modifier.size(20.dp),
    )
}

@Preview(showBackground = true, name = "分组列表")
@Composable
private fun ToysGroupPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var overlay by remember { mutableStateOf(true) }
        var open by remember { mutableStateOf(true) }
        Column(
            Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ToysTopBar(title = "加载器", onBack = {})
            ToysGroup {
                ToysRow("加载器", icon = R.drawable.ic_customize_patcher, value = "4.6.1", onClick = {})
                ToysSwitchRow("游戏内悬浮窗", overlay, { overlay = it }, subtitle = "模组开关和变速")
            }
            ToysGroup(title = "其他", restingKey = "技术详情") {
                ToysExpandableRow("技术详情", open, { open = it }) {
                    Text("缓存状态：已安装", Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                }
                ToysRow("强制卸载加载器", subtitle = "同时删除全部模组和配置", danger = true, onClick = {})
            }
            ToysPrimaryButton("启动游戏", onClick = {})
            ToysPillButton("检查更新", onClick = {})
        }
    }
}
