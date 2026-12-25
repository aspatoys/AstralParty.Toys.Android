package com.hiynet.aspatoys.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.theme.ToysFloating
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysShape

/** [ToysMenu] 的一项。[note] 显示在行尾，例如当前的升降序；[danger] 用于删除。 */
class ToysMenuItem(
    val label: String,
    val selected: Boolean = false,
    val note: String? = null,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** 从按钮上弹出的菜单。和触发它的按钮放在同一个 `Box` 里。 */
@Composable
fun ToysMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    items: List<ToysMenuItem>,
    alignEnd: Boolean = false,
) {
    ToysPopover(open = open, onDismiss = onDismiss, alignEnd = alignEnd) {
        val scheme = MaterialTheme.colorScheme
        items.forEach { item ->
            val color = when {
                item.danger -> scheme.error
                item.selected -> scheme.onSecondaryContainer
                else -> scheme.onSurface
            }.copy(alpha = if (item.enabled) 1f else 0.4f)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
                    .clip(ToysShape.Small)
                    .background(if (item.selected) scheme.secondaryContainer else Color.Transparent)
                    .semantics { selected = item.selected }
                    .clickable(enabled = item.enabled, role = Role.Button) {
                        onDismiss()
                        item.onClick()
                    }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(item.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 1)
                item.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1) }
            }
        }
    }
}

/** 右上角的「更多」菜单。 */
@Composable
fun MoreMenu(items: List<ToysMenuItem>, icon: Int = R.drawable.ic_more, label: String = "更多操作", modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        ToysIconButton(icon, label, { open = true })
        ToysMenu(open = open, onDismiss = { open = false }, items = items, alignEnd = true)
    }
}

/**
 * 挂在锚点（所在 Box）下方的弹簧浮层（demo-12）：从锚点那一角以 0.92 → 1 弹出，关闭时轻缩消失，
 * 等退场动画播完才移除弹窗。系统关闭动画时只淡入淡出，不缩放不位移。
 *
 * [alignEnd] 为 true 时和锚点右边对齐，用于顶栏右侧的按钮。
 */
@Composable
fun ToysPopover(
    open: Boolean,
    onDismiss: () -> Unit,
    alignEnd: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = open
    if (!state.currentState && !state.targetState) return
    val reducedMotion = rememberReducedMotion()
    val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
    var placedAbove by remember { mutableStateOf(false) }
    val origin = TransformOrigin(if (alignEnd) 1f else 0f, if (placedAbove) 1f else 0f)
    Popup(
        popupPositionProvider = remember(gap, alignEnd) { BelowAnchor(gap, alignEnd) { placedAbove = it } },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = state,
            enter = if (reducedMotion) fadeIn(tween(ToysMotion.Fast))
            else fadeIn(tween(ToysMotion.Fast)) +
                scaleIn(PopoverSpring, initialScale = 0.92f, transformOrigin = origin) +
                slideInVertically(PopoverOffsetSpring) { if (placedAbove) it / 12 else -it / 12 },
            exit = if (reducedMotion) fadeOut(tween(ToysMotion.Fast))
            else fadeOut(tween(ToysMotion.Fast)) +
                scaleOut(tween(ToysMotion.Exit), targetScale = 0.94f, transformOrigin = origin),
        ) {
            ToysFloating {
                Surface(
                    shape = ToysShape.Medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shadowElevation = 6.dp,
                    // 四周留出阴影的位置，否则会被弹窗边界裁掉。
                    modifier = Modifier.padding(8.dp).widthIn(min = 160.dp, max = 260.dp),
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp), content = content)
                }
            }
        }
    }
}

/** 把弹窗放在锚点正下方（放不下时翻转到上方并贴住窗口边缘）。 */
private class BelowAnchor(
    private val gap: Int,
    private val alignEnd: Boolean,
    private val onPlacedAbove: (Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val wanted = if (alignEnd) anchorBounds.right - popupContentSize.width else anchorBounds.left
        val x = wanted.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val below = anchorBounds.bottom + gap
        val flipAbove = below + popupContentSize.height > windowSize.height
        onPlacedAbove(flipAbove)
        val y = if (!flipAbove) below else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

/** 锚定浮层弹簧（demo-12：520 / 36）。 */
private val PopoverSpring = MotionSprings.Spec520x36.spec<Float>()
private val PopoverOffsetSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)
