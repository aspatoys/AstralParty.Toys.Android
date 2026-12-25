package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import com.hiynet.aspatoys.ui.theme.segmentPill
import com.hiynet.aspatoys.ui.theme.segmentTrack
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt

/*
 * 滑动高亮：Compose 版 framer-motion `layoutId` 共享底板。
 *
 * 原版做法是「选中项里渲染一个带同一 layoutId 的底板」，换选中项时 framer 自动做 FLIP。
 * 这里换成：容器记录每个锚点（highlightAnchor）相对容器的矩形，底板只画一份，
 * 选中 key 变化时用弹簧把矩形从旧锚点滑到新锚点；锚点自身尺寸变化（比如展开）时底板直接贴合。
 *
 * 同一个核心同时支撑：
 * - 横向胶囊分段器 / 指示器（demo-03/05）→ [SlidingHighlightBox]、[SlidingPillSegmentedRow]
 * - 纵向游走高亮底板（demo-09）→ [GlidingSurfaceColumn]
 */

/** [SlidingHighlightBox] 内容的作用域：给参与高亮的子项挂上 [highlightAnchor]。 */
interface SlidingHighlightScope {
    /**
     * 把这个元素登记为 key 对应的锚点；选中 key 等于它时，底板滑到它身后并与它等大。
     * 同一个 key 只挂一处。元素离开组合时自动注销。
     */
    fun Modifier.highlightAnchor(key: Any): Modifier
}

/** 锚点矩形登记表（相对容器坐标）。只在命中 [activeKey] 时才写入快照状态，列表滚动时零重组开销。 */
@Stable
internal class SlidingHighlightState {
    val nodes = HashMap<Any, HighlightAnchorNode>()
    var container: LayoutCoordinates? = null
    var activeKey: Any? = null
    var activeTarget by mutableStateOf<Pair<Any, Rect>?>(null)

    fun syncActive(key: Any?) {
        activeKey = key
        val rect = key?.let { nodes[it]?.computeRect() }
        val next = if (key != null && rect != null) key to rect else null
        if (activeTarget != next) activeTarget = next
    }

    fun refreshActive() {
        val key = activeKey ?: return
        val rect = nodes[key]?.computeRect()
        val next = rect?.let { key to it }
        if (activeTarget != next) activeTarget = next
    }

    fun onNodeChanged(key: Any, node: HighlightAnchorNode) {
        if (key != activeKey) return
        val rect = node.computeRect()
        val next = rect?.let { key to it }
        if (activeTarget != next) activeTarget = next
    }

    fun onNodeRemoved(key: Any, node: HighlightAnchorNode) {
        if (nodes[key] === node) nodes.remove(key)
        if (key == activeKey && activeTarget != null) activeTarget = null
    }
}

private class SlidingHighlightScopeImpl(private val state: SlidingHighlightState) : SlidingHighlightScope {
    override fun Modifier.highlightAnchor(key: Any): Modifier = this then HighlightAnchorElement(key, state)
}

/**
 * 滑动高亮容器：在内容身后画一块共享底板，选中项变化时底板以弹簧在锚点间滑移（含宽高变化）。
 *
 * 用法——包住现有的 chip / 按钮行，给每一项挂 `highlightAnchor(key)`，并把它们自身的选中背景设成透明：
 * ```
 * SlidingHighlightBox(
 *     selectedKey = sort,
 *     highlight = { SlidingHighlightDefaults.Pill(MaterialTheme.colorScheme.secondaryContainer, FilterChipDefaults.shape, 0.dp, FilterChipDefaults.Height) },
 * ) {
 *     FlowRow {
 *         sorts.forEach { s ->
 *             FilterChip(
 *                 selected = s == sort, onClick = { sort = s }, label = { Text(s.label) },
 *                 colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color.Transparent),
 *                 modifier = Modifier.highlightAnchor(s),
 *             )
 *         }
 *     }
 * }
 * ```
 *
 * 行为：
 * - 首次出现 / 从无选中变为有选中：底板直接出现在目标处并淡入，不从角落飞过来；
 * - 选中 key 不变但锚点尺寸 / 位置变化（展开、换行）：底板直接贴合，不额外弹；
 * - 滑移途中目标又变：弹簧带着当前速度改道；
 * - 选中 key 为 null 或找不到锚点：底板淡出；
 * - 减弱动画：底板直接跳到目标处。
 *
 * 注意：锚点坐标是相对本容器的，所以本容器应放在滚动内容**里面**（包住列表内容），
 * 不要包在 LazyColumn 外面，否则滚动时底板会慢一帧。
 *
 * @param selectedKey 当前选中项的 key（与 highlightAnchor 的 key 用 equals 比较）。
 * @param highlight 底板的样子，会被测量成锚点大小；默认 [SlidingHighlightDefaults.Pill]。
 * @param spring 滑移弹簧，默认 [MotionSprings.Snappy]（原版 `spring('snappy')`）。
 */
@Composable
fun SlidingHighlightBox(
    selectedKey: Any?,
    modifier: Modifier = Modifier,
    highlight: @Composable () -> Unit = { SlidingHighlightDefaults.Pill() },
    spring: MotionSpring = MotionSprings.Snappy,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable SlidingHighlightScope.() -> Unit,
) {
    val state = remember { SlidingHighlightState() }
    val scope = remember(state) { SlidingHighlightScopeImpl(state) }
    val reduced = rememberMotionReduced()

    state.activeKey = selectedKey
    SideEffect { state.syncActive(selectedKey) }

    val target = state.activeTarget?.takeIf { selectedKey != null && it.first == selectedKey }?.second
    val rect = remember { Animatable(Rect.Zero, Rect.VectorConverter, Rect.VisibilityThreshold) }
    val alpha = remember { Animatable(0f) }
    val tracker = remember { SettleTracker() }

    val visible = target != null
    LaunchedEffect(visible, reduced) {
        // 页面初次出现时底板直接在位（原版 layoutId 首帧不做动画）；之后的显隐才淡入淡出。
        if (visible && !tracker.everVisible) {
            tracker.everVisible = true
            alpha.snapTo(1f)
            return@LaunchedEffect
        }
        val goal = if (visible) 1f else 0f
        alpha.animateTo(goal, if (reduced) snap() else tween(MotionDurations.Swap))
    }
    LaunchedEffect(selectedKey, reduced) {
        if (selectedKey == null) {
            tracker.shown = false
            return@LaunchedEffect
        }
        val firstTarget = snapshotFlow {
            val current = state.activeTarget
            if (current != null && current.first == selectedKey) current.second else null
        }
            .filterNotNull()
            .first()
        when {
            // 第一次出现 / 减弱动画：直接到位。
            !tracker.shown || reduced -> {
                rect.snapTo(firstTarget)
                tracker.shown = true
                tracker.settledKey = selectedKey
            }
            // 换了选中项：弹簧滑过去，不被后续同 key 高度微调打断协程。
            tracker.settledKey != selectedKey -> {
                rect.animateTo(firstTarget, spring.spec(Rect.VisibilityThreshold))
                tracker.settledKey = selectedKey
            }
            else -> rect.snapTo(firstTarget)
        }
        snapshotFlow {
            val current = state.activeTarget
            if (current != null && current.first == selectedKey) current.second else null
        }.collect { next ->
            if (next == null) {
                tracker.shown = false
            } else {
                tracker.shown = true
                if (rect.targetValue != next || !rect.isRunning) {
                    rect.snapTo(next)
                }
            }
        }
    }

    Box(
        modifier.onPlaced { coords ->
            state.container = coords
            state.refreshActive()
        },
        contentAlignment = contentAlignment,
    ) {
        // 底板：matchParentSize 不撑大容器；在布局阶段读动画值，滑移时不触发重组。
        Box(
            Modifier
                .matchParentSize()
                .layout { measurable, constraints ->
                    val r = rect.value
                    val placeable = measurable.measure(
                        Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), r.height.roundToInt().coerceAtLeast(0)),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.placeWithLayer(r.left.roundToInt(), r.top.roundToInt()) { this.alpha = alpha.value }
                    }
                },
        ) { highlight() }
        scope.content()
    }
}

private class SettleTracker {
    var everVisible = false
    var shown = false
    var settledKey: Any? = null
}

private data class HighlightAnchorElement(
    val key: Any,
    val state: SlidingHighlightState,
) : ModifierNodeElement<HighlightAnchorNode>() {
    override fun create() = HighlightAnchorNode(key, state)

    override fun update(node: HighlightAnchorNode) {
        if (node.state !== state) {
            node.state.onNodeRemoved(node.key, node)
            node.state = state
            node.key = key
            state.nodes[key] = node
            state.onNodeChanged(key, node)
        } else if (node.key != key) {
            node.state.onNodeRemoved(node.key, node)
            node.key = key
            state.nodes[key] = node
            state.onNodeChanged(key, node)
        }
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "highlightAnchor"
        properties["key"] = key
    }
}

internal class HighlightAnchorNode(
    var key: Any,
    var state: SlidingHighlightState,
) : Modifier.Node(), GlobalPositionAwareModifierNode {
    private var lastCoords: LayoutCoordinates? = null

    override fun onAttach() {
        state.nodes[key] = this
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        lastCoords = coordinates
        state.onNodeChanged(key, this)
    }

    fun computeRect(): Rect? {
        val coordinates = lastCoords ?: return null
        val container = state.container ?: return null
        if (!container.isAttached || !coordinates.isAttached) return null
        return container.localBoundingBoxOf(coordinates, clipBounds = false)
    }

    override fun onDetach() {
        lastCoords = null
        state.onNodeRemoved(key, this)
    }
}

/** [SlidingHighlightBox] 常用底板样式。 */
object SlidingHighlightDefaults {
    /**
     * 胶囊底板（demo-03/05）：浮起的白卡（深色下是 surface），带一点阴影。
     *
     * @param height 指定时底板在锚点内垂直居中、只取这个高度。包 Material 组件（FilterChip 等）时要用：
     * 它们的布局高度含 48dp 最小触控区，比看得见的 32dp 高，传 `FilterChipDefaults.Height` 即可对齐。
     */
    @Composable
    fun Pill(
        color: Color = MaterialTheme.colorScheme.surface,
        shape: Shape = CircleShape,
        shadowElevation: Dp = 1.dp,
        height: Dp = Dp.Unspecified,
    ) {
        val sized = if (height != Dp.Unspecified) Modifier.fillMaxSize().wrapContentHeight(Alignment.CenterVertically).fillMaxWidth().height(height) else Modifier.fillMaxSize()
        Box(sized.shadow(shadowElevation, shape, clip = false).background(color, shape))
    }

    /** 底部指示条：底板贴底、只画一条细线，适合下划线式标签。 */
    @Composable
    fun Underline(
        color: Color = MaterialTheme.colorScheme.primary,
        thickness: Dp = 3.dp,
        horizontalInset: Dp = 12.dp,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .wrapContentHeight(Alignment.Bottom)
                .padding(horizontal = horizontalInset)
                .fillMaxWidth()
                .height(thickness)
                .background(color, CircleShape),
        )
    }
}

/**
 * 现成的滑动胶囊分段器（demo-05 通勤方式切换的样子）：浅色轨道 + 弹簧滑移的浮起胶囊，选中文字颜色渐变。
 *
 * 适合 Shizuku/Root 二选一、定制页 Tab、市场排序这类 2–5 个互斥选项。读屏按 Tab 组播报。
 *
 * @param options 选项列表，元素本身就是 key（需要稳定的 equals）。
 * @param selected 当前选中项。
 * @param equalWidth true 时各项等分宽度（需要外部给定宽度，例如 fillMaxWidth）；false 时按内容宽度排列。
 * @param label 每项的内容；已经用 LocalContentColor 提供了随选中渐变的颜色。
 */
@Composable
fun <T : Any> SlidingPillSegmentedRow(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    equalWidth: Boolean = true,
    /** 放在面板里时传 true：面板已经垫了一层，轨道不用再盖实。 */
    onPanel: Boolean = false,
    label: @Composable (option: T, selected: Boolean) -> Unit,
) {
    // 轨道内边距 4dp，内外圆角正好差 4dp，两条弧线同心。
    val trackShape = ToysShape.Medium
    val pillShape = ToysShape.Small
    val reduced = rememberMotionReduced()
    val scheme = MaterialTheme.colorScheme
    // 半透明的滑块下面会透出阴影，看着像脏了一块。
    val lift = if (scheme.segmentPill.alpha < 1f) 0.dp else 1.dp
    SlidingHighlightBox(
        selectedKey = selected,
        modifier = modifier.clip(trackShape).background(if (onPanel) scheme.segmentTrack else scheme.onPage(scheme.segmentTrack)).padding(4.dp),
        highlight = { SlidingHighlightDefaults.Pill(color = scheme.segmentPill, shape = pillShape, shadowElevation = lift) },
    ) {
        Row(
            Modifier.then(if (equalWidth) Modifier.fillMaxWidth() else Modifier).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val interactionSource = remember(option) { MutableInteractionSource() }
                val contentColor by animateColorAsState(
                    targetValue = when {
                        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        isSelected -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = if (reduced) snap() else tween(MotionDurations.Enter),
                    label = "segment-color",
                )
                Box(
                    Modifier
                        .then(if (equalWidth) Modifier.weight(1f) else Modifier)
                        .highlightAnchor(option)
                        .clip(pillShape)
                        .selectable(
                            selected = isSelected,
                            enabled = enabled,
                            role = Role.Tab,
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onSelect(option) },
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CompositionLocalProvider(LocalContentColor provides contentColor) { label(option, isSelected) }
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "滑动胶囊分段器")
@Composable
private fun SlidingPillSegmentedRowPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        var mode by remember { mutableStateOf("Shizuku") }
        var sort by remember { mutableStateOf("最新") }
        Column(Modifier.padding(16.dp)) {
            SlidingPillSegmentedRow(listOf("Shizuku", "Root"), mode, { mode = it }, Modifier.fillMaxWidth()) { option, sel ->
                Text(option, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
            }
            Box(Modifier.padding(top = 12.dp)) {
                SlidingHighlightBox(sort, highlight = { SlidingHighlightDefaults.Pill(MaterialTheme.colorScheme.secondaryContainer, FilterChipDefaults.shape, 0.dp, FilterChipDefaults.Height) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("最新", "最多下载", "名称").forEach { s ->
                            FilterChip(
                                selected = s == sort, onClick = { sort = s }, label = { Text(s) },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color.Transparent),
                                modifier = Modifier.highlightAnchor(s),
                            )
                        }
                    }
                }
            }
        }
    }
}
