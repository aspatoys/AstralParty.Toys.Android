package com.hiynet.aspatoys.ui.market

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.market.StickerCount
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.ui.motion.MotionDurations
import com.hiynet.aspatoys.ui.motion.MotionEasing
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.rememberMotionReduced
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.specOrSnap
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil

/*
 * 贴纸回应的显示：列表行里的一排（StickerStrip）、详情里可以展开的一组（StickerSection）。
 * 选贴纸的面板在 StickerPicker.kt。
 */

private val PillHeight = 34.dp
private val IconSize = 22.dp
private val Gap = 6.dp
private val LineGap = 8.dp
private val PillStart = 8.dp
private val PillEnd = 11.dp
private val IconGap = 5.dp

/** 卡片里的一枚左右收紧这么多，手机上两列时一行才放得下两枚。 */
private val CompactTrim = 2.dp
private val AddWidth = 40.dp
private const val CollapsedLines = 3

/**
 * 列表行最下面的一排回应：只占一行，放不下的收成「+N」，行尾是添加按钮。没有回应时整排不显示。
 * 动图在这里只显示静态的一帧，滚动时跳过 BoxWithConstraints 子组合与逐位数字动画，避免掉帧。
 */
@Composable
internal fun StickerStrip(
    stickers: StickerController,
    target: StickerTarget,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    availableWidth: Dp = Dp.Unspecified,
) {
    val items = stickers.state(target)?.stickers.orEmpty()
    if (items.isEmpty()) return
    val content: @Composable (Int) -> Unit = { maxWidthPx ->
        val widths = rememberPillWidths(items)
        val measure = rememberCountMeasure()
        val density = LocalDensity.current
        val shown = remember(widths, maxWidthPx, density, measure) {
            with(density) {
                stickersThatFit(widths, Gap.roundToPx(), maxWidthPx, AddWidth.roundToPx()) { hidden ->
                    measure("+$hidden") + (PillEnd * 2).roundToPx()
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            items.take(shown).forEach { item ->
                key(item.stickerId) {
                    Box(Modifier.padding(end = Gap)) {
                        StickerPill(stickers, target, item, animate = false, lightweight = true)
                    }
                }
            }
            val hidden = items.size - shown
            if (hidden > 0) {
                PillSurface(
                    color = MaterialTheme.colorScheme.rowHighlight,
                    label = "还有 $hidden 种贴纸",
                    clickLabel = "打开详情",
                    onClick = onMore,
                    pressFeedback = false,
                ) {
                    Text(
                        "+$hidden",
                        modifier = Modifier.padding(horizontal = PillEnd),
                        style = countStyle(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            AddIcon(stickers, target)
        }
    }
    if (availableWidth != Dp.Unspecified) {
        Box(modifier.fillMaxWidth()) {
            content(with(LocalDensity.current) { availableWidth.roundToPx() })
        }
    } else {
        BoxWithConstraints(modifier.fillMaxWidth()) {
            content(constraints.maxWidth)
        }
    }
}

/** 一整行卡片的贴纸排布：一次测量同时算出共享行数和每张卡能放几枚，避免重复测字。 */
internal data class CardRowStickerLayout(val lines: Int, val fitsPerCard: List<Int>)

@Composable
internal fun rememberCardRowStickers(
    stickers: StickerController,
    targets: List<StickerTarget>,
    width: Dp,
    maxLines: Int,
): CardRowStickerLayout {
    val density = LocalDensity.current
    val gap = with(density) { Gap.roundToPx() }
    val available = with(density) { width.roundToPx() } + gap
    val widthLists = targets.map { target ->
        rememberPillWidths(stickers.state(target)?.stickers.orEmpty(), compact = true)
    }
    val lines = remember(widthLists, gap, available, maxLines) {
        widthLists.maxOfOrNull { stickerLineCount(it, gap, available, maxLines) } ?: 0
    }
    val fits = remember(widthLists, gap, available, lines) {
        if (lines <= 0) List(widthLists.size) { 0 }
        else widthLists.map { stickersInLines(it, gap, available, lines) }
    }
    return CardRowStickerLayout(lines, fits)
}

/** 卡片最下面的回应：[lines] 行贴纸，放不下的在详情里看；再下面是总次数和添加按钮。图片只显示静态的一帧。 */
@Composable
internal fun StickerCardSection(
    stickers: StickerController,
    target: StickerTarget,
    lines: Int,
    fits: Int,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val state = stickers.state(target)
    val items = state?.stickers.orEmpty()
    val height = (PillHeight + LineGap) * lines
    Column(modifier.fillMaxWidth()) {
        if (lines > 0) {
            Box(Modifier.height(height)) {
                // 每一枚后面都带着间距，行尾那份允许伸到卡片的边距里。
                FlowRow(
                    Modifier.wrapContentWidth(Alignment.Start, unbounded = true).width(width + Gap),
                    verticalArrangement = Arrangement.spacedBy(LineGap),
                    maxLines = lines,
                ) {
                    items.take(fits).forEach { item ->
                        key(item.stickerId) {
                            Box(Modifier.padding(end = Gap)) {
                                StickerPill(stickers, target, item, animate = false, compact = true, lightweight = true)
                            }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Total(state?.total ?: 0, start = 0.dp, animated = false) }
            AddIcon(stickers, target)
        }
    }
}

/** 详情里的回应：自动换行，超过三行先收起。后面跟着「贴纸」按钮和总次数。 */
@Composable
internal fun StickerSection(stickers: StickerController, target: StickerTarget, modifier: Modifier = Modifier) {
    val state = stickers.state(target)
    val items = state?.stickers.orEmpty()
    val total = state?.total ?: 0
    var expanded by rememberSaveable(target.id) { mutableStateOf(false) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val widths = rememberPillWidths(items)
        val gap = with(LocalDensity.current) { Gap.roundToPx() }
        val fits = stickersInLines(widths, gap, constraints.maxWidth, CollapsedLines)
        val pill: @Composable (StickerCount) -> Unit = { StickerPill(stickers, target, it, animate = true) }
        if (fits >= items.size) {
            StickerFlow {
                Pills(items) { pill(it) }
                AddPill(stickers, target)
                Total(total)
            }
        } else {
            Column {
                StickerFlow { Pills(items.take(fits)) { pill(it) } }
                MotionExpandable(expanded) {
                    StickerFlow(Modifier.padding(top = 8.dp)) { Pills(items.drop(fits)) { pill(it) } }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    AddPill(stickers, target)
                    Total(total)
                    Spacer(Modifier.weight(1f))
                    PillSurface(
                        color = Color.Transparent,
                        label = if (expanded) "收起贴纸" else "展开全部 ${items.size} 种贴纸",
                        clickLabel = null,
                        onClick = { expanded = !expanded },
                    ) {
                        Row(Modifier.padding(start = PillEnd, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (expanded) "收起" else "展开",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Icon(
                                painterResource(R.drawable.ic_expand_more),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp).rotateOnExpand(expanded),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StickerFlow(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    FlowRow(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** 只有图标的添加按钮，列表行和卡片用。 */
@Composable
private fun AddIcon(stickers: StickerController, target: StickerTarget) {
    PillSurface(Color.Transparent, "添加贴纸", "选一张贴纸", { stickers.openPicker(target) }, pressFeedback = false) {
        Icon(
            painterResource(R.drawable.ic_sticker_add),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(AddWidth).padding(start = 9.dp, end = 9.dp).size(IconSize),
        )
    }
}

@Composable
private fun AddPill(stickers: StickerController, target: StickerTarget) {
    PillSurface(MaterialTheme.colorScheme.rowHighlight, "添加贴纸", "选一张贴纸", { stickers.openPicker(target) }) {
        Row(
            Modifier.padding(start = PillStart + 2.dp, end = PillEnd + 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val color = MaterialTheme.colorScheme.primary
            Icon(painterResource(R.drawable.ic_sticker_add), contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
            Text("贴纸", style = MaterialTheme.typography.labelLarge, color = color)
        }
    }
}

@Composable
private fun Total(total: Int, start: Dp = 4.dp, animated: Boolean = true) {
    if (total <= 0) return
    if (animated) {
        RollingNumber(
            "共 $total 次回应",
            Modifier.padding(start = start),
            MaterialTheme.typography.bodySmall,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Text(
            "共 $total 次回应",
            modifier = Modifier.padding(start = start),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 一枚回应：贴纸和次数。我回应过的用主题色填充。点一下贴上或取消。 */
@Composable
private fun StickerPill(
    stickers: StickerController,
    target: StickerTarget,
    item: StickerCount,
    animate: Boolean,
    compact: Boolean = false,
    lightweight: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val container = if (lightweight) {
        if (item.mine) scheme.primaryContainer else scheme.rowHighlight
    } else {
        animateColorAsState(
            if (item.mine) scheme.primaryContainer else scheme.rowHighlight,
            tween(MotionDurations.Enter),
            label = "sticker-pill",
        ).value
    }
    val sticker = stickers.sticker(item.stickerId)
    val contentColor = if (item.mine) scheme.onPrimaryContainer else scheme.onSurfaceVariant
    PillSurface(
        color = container,
        label = "${sticker?.groupName?.let { "$it 的贴纸" } ?: "贴纸"}，${item.count} 次回应",
        clickLabel = if (item.mine) "取消回应" else "也贴一个",
        state = if (item.mine) "已回应" else "未回应",
        onClick = { stickers.press(target, item.stickerId, item.imageUrl) },
        pressFeedback = !lightweight,
    ) {
        Row(
            if (compact) Modifier.padding(start = PillStart - CompactTrim, end = PillEnd - CompactTrim) else Modifier.padding(start = PillStart, end = PillEnd),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(IconGap),
        ) {
            StickerImage(
                stickers = stickers,
                imageUrl = item.imageUrl,
                animate = animate,
                modifier = Modifier.size(IconSize).stickerPop(stickers.pop?.takeIf { it.target == target && it.stickerId == item.stickerId }),
            )
            if (lightweight) {
                Text(
                    item.count.toString(),
                    style = countStyle(),
                    color = contentColor,
                    maxLines = 1,
                )
            } else {
                RollingNumber(
                    item.count.toString(),
                    style = countStyle(),
                    color = contentColor,
                )
            }
        }
    }
}

/** 贴纸条上所有小件共用的胶囊底。不裁剪内容，弹出的粒子才能飞到外面。 */
@Composable
private fun PillSurface(
    color: Color,
    label: String,
    clickLabel: String?,
    onClick: () -> Unit,
    state: String? = null,
    pressFeedback: Boolean = true,
    content: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    Box(
        Modifier
            .then(if (pressFeedback) Modifier.toysPressFeedback(interactions) else Modifier)
            .background(color, ToysShape.Full)
            .clickable(interactions, indication = null, onClickLabel = clickLabel, role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = label
                if (state != null) stateDescription = state
            }
            .heightIn(min = PillHeight),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.clearAndSetSemantics { }) { content() }
    }
}

// ============================== 宽度 ==============================

/** 市场列表里所有行共用一份 TextMeasurer（共享字形测量缓存），免得每行各建一份。 */
internal val LocalStickerCountMeasure = staticCompositionLocalOf<((String) -> Int)?> { null }

@Composable
private fun countStyle(): TextStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")

@Composable
internal fun rememberSharedStickerCountMeasure(): (String) -> Int {
    val measurer = rememberTextMeasurer()
    val style = countStyle()
    return remember(measurer, style) { { text -> measurer.measure(text, style, maxLines = 1).size.width } }
}

@Composable
private fun rememberCountMeasure(): (String) -> Int =
    LocalStickerCountMeasure.current ?: rememberSharedStickerCountMeasure()

/** 每一枚的宽度。先算好才知道哪些放得下，放不下的不必组合，也就不会去下载图片。 */
@Composable
private fun rememberPillWidths(items: List<StickerCount>, compact: Boolean = false): List<Int> {
    val measure = rememberCountMeasure()
    val density = LocalDensity.current
    return remember(items, measure, density, compact) {
        val fixed = with(density) { ceil((PillStart + IconSize + IconGap + PillEnd - if (compact) CompactTrim * 2 else 0.dp).toPx()).toInt() }
        items.map { fixed + measure(it.count.toString()) }
    }
}

// ============================== 增减动画 ==============================

private class PillSlot(item: StickerCount, visible: Boolean) {
    var item by mutableStateOf(item)
    val visible = MutableTransitionState(visible).apply { targetState = true }
}

private class PillSlots {
    var slots: List<PillSlot> = emptyList()
    var started = false

    /** 按 [items] 更新；刚去掉的留在原位，等退场动画播完再移除。 */
    fun update(items: List<StickerCount>): List<PillSlot> {
        val known = slots.associateBy { it.item.stickerId }
        val next = items.mapTo(mutableListOf()) { item ->
            known[item.stickerId]?.also {
                if (it.item != item) it.item = item
                it.visible.targetState = true
            } ?: PillSlot(item, visible = !started)
        }
        val ids = items.mapTo(mutableSetOf()) { it.stickerId }
        slots.forEachIndexed { index, slot ->
            if (slot.item.stickerId in ids) return@forEachIndexed
            slot.visible.targetState = false
            if (slot.visible.currentState || !slot.visible.isIdle) next.add(index.coerceAtMost(next.size), slot)
        }
        started = true
        slots = next
        return next
    }
}

/** 一串贴纸，新来的弹出来，没有了的缩掉。间距算在每一枚里面，去掉时会一起收拢。 */
@Composable
private fun Pills(items: List<StickerCount>, pill: @Composable (StickerCount) -> Unit) {
    if (rememberMotionReduced()) {
        items.forEach { key(it.stickerId) { Box(Modifier.padding(end = Gap)) { pill(it) } } }
        return
    }
    val slots = remember { PillSlots() }
    slots.update(items).forEach { slot ->
        key(slot.item.stickerId) {
            PillVisibility(slot.visible) { Box(Modifier.padding(end = Gap)) { pill(slot.item) } }
        }
    }
}

@Composable
private fun PillVisibility(state: MutableTransitionState<Boolean>, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visibleState = state,
        enter = if (rememberMotionReduced()) EnterTransition.None else
            scaleIn(MotionSprings.Bouncy.spec(), initialScale = 0.5f) + fadeIn(tween(MotionDurations.Fade)) +
                expandHorizontally(MotionSprings.Smooth.spec(IntSize.VisibilityThreshold), clip = false),
        exit = if (rememberMotionReduced()) ExitTransition.None else
            scaleOut(MotionSprings.Snappy.spec(), targetScale = 0.5f) + fadeOut(tween(MotionDurations.Fade)) +
                shrinkHorizontally(MotionSprings.Smooth.spec(IntSize.VisibilityThreshold), clip = false),
        label = "sticker-pill",
    ) { content() }
}

// ============================== 点中时弹一下 ==============================

/** 三颗粒子的落点，照桌面版 `forge-telegram-particle`。 */
private val PopTargets = listOf(Offset(-14f, -18f), Offset(0f, -22f), Offset(14f, -18f))
private const val PopMillis = 700

/** [pop] 换成新的一次时，贴纸弹一下并飞出三颗小粒子（桌面版 `forge-telegram-pop`）。未命中时零状态开销。 */
@Composable
private fun Modifier.stickerPop(pop: StickerPop?): Modifier {
    if (pop == null) return this
    val reduced = rememberMotionReduced()
    if (reduced || SystemClock.uptimeMillis() - pop.at > PopMillis) return this
    val scale = remember(pop) { Animatable(1f) }
    val flight = remember(pop) { Animatable(1f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pop) {
        // 给一个初速度，弹簧自己冲到 1.4 倍左右再落回来。单独起协程，点别的贴纸时这一枚照样播完。
        scope.launch { scale.animateTo(1f, MotionSprings.Bouncy.spec(), initialVelocity = 22f) }
        scope.launch {
            flight.snapTo(0f)
            flight.animateTo(1f, tween(PopMillis, easing = MotionEasing.Standard))
        }
    }
    val colors = listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.tertiary)
    return this
        .drawWithContent {
            drawContent()
            val t = flight.value
            if (t >= 1f) return@drawWithContent
            val alpha = if (t < 0.25f) t / 0.25f else (1f - t) / 0.75f
            PopTargets.forEachIndexed { index, to ->
                drawCircle(
                    color = colors[index],
                    radius = 2.5.dp.toPx() * (0.4f + 0.7f * t),
                    center = center + Offset(to.x.dp.toPx(), to.y.dp.toPx()) * t,
                    alpha = alpha.coerceIn(0f, 1f),
                )
            }
        }
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

// ============================== 图片 ==============================

/**
 * 一张贴纸。先显示静态画面；[animate] 时再换成会动的，各处各播各的，离开屏幕就停掉释放。
 * 没下载好或加载失败时是一块浅色占位，下次出现会再试。
 */
@Composable
internal fun StickerImage(stickers: StickerController, imageUrl: String, modifier: Modifier = Modifier, animate: Boolean = false) {
    var still by remember(stickers, imageUrl) { mutableStateOf(stickers.cachedImage(imageUrl)) }
    LaunchedEffect(stickers, imageUrl) { if (still == null) still = stickers.image(imageUrl) }
    var player by remember(stickers, imageUrl) { mutableStateOf<StickerPlayer?>(null) }
    if (animate && !rememberMotionReduced()) {
        LaunchedEffect(stickers, imageUrl) {
            // 快速滑过的不解码。
            delay(200)
            val playing = StickerPlayer(stickers.animation(imageUrl) ?: return@LaunchedEffect)
            try {
                playing.start()
                player = playing
                awaitCancellation()
            } finally {
                player = null
                playing.stop()
            }
        }
    }
    Box(modifier) {
        val current = player
        val image = still
        when {
            current != null -> Box(Modifier.fillMaxSize().drawBehind { drawIntoCanvas { current.draw(it.nativeCanvas, size.width.toInt(), size.height.toInt()) } })
            image != null -> Image(image, contentDescription = null, modifier = Modifier.fillMaxSize())
            else -> Box(Modifier.fillMaxSize().padding(2.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), ToysShape.Full))
        }
    }
}

/** 把一个 [AnimatedImageDrawable] 接到 Compose 的绘制上：它要重画时让读过 [frame] 的画面重画。 */
private class StickerPlayer(private val drawable: AnimatedImageDrawable) : Drawable.Callback {
    private var frame by mutableIntStateOf(0)
    private val handler = Handler(Looper.getMainLooper())

    fun start() {
        // Drawable 只弱引用回调，由界面持有这个对象。
        drawable.callback = this
        drawable.repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
        drawable.start()
    }

    fun stop() {
        drawable.stop()
        drawable.callback = null
        handler.removeCallbacksAndMessages(null)
    }

    fun draw(canvas: android.graphics.Canvas, width: Int, height: Int) {
        frame
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
    }

    override fun invalidateDrawable(who: Drawable) { frame++ }
    override fun scheduleDrawable(who: Drawable, what: Runnable, time: Long) { handler.postAtTime(what, who, time) }
    override fun unscheduleDrawable(who: Drawable, what: Runnable) { handler.removeCallbacks(what, who) }
}
