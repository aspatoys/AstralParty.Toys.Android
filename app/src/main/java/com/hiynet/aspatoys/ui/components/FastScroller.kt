package com.hiynet.aspatoys.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.specOrSnap
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.onPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 滑轨只映射数据行。列表触底时最后一行可能无法滚到顶部。 */
internal fun scrollFraction(firstVisible: Int, headerCount: Int, count: Int, canScrollForward: Boolean): Float =
    when {
        count <= 1 -> 0f
        !canScrollForward -> 1f
        else -> ((firstVisible - headerCount).toFloat() / (count - 1)).coerceIn(0f, 1f)
    }

internal fun scrollIndex(fraction: Float, count: Int): Int =
    (fraction.coerceIn(0f, 1f) * (count - 1).coerceAtLeast(0)).roundToInt()

/**
 * 纤细主题色悬浮快滑条：
 * - 平时完全隐藏；列表滚动时在卡片右侧留白中浮出一条 6dp 宽全圆角主题色药丸（绝不碰触或割断卡片边框）；
 * - 保留 48dp 隐形触控热区与 `systemGestureExclusion()`，按住拖动时药丸平滑加粗高亮，
 *   并在左侧弹出与主题协调的分组气泡，跨过分组边界时伴随轻触觉反馈。
 */
@Composable
fun BoxScope.FastScroller(
    listState: LazyListState,
    itemCount: Int,
    firstItemIndex: Int,
    labelForIndex: (Int) -> String,
    modifier: Modifier = Modifier,
    subtitleForIndex: ((Int) -> String)? = null,
) {
    val canScroll by remember(listState, itemCount) {
        derivedStateOf {
            itemCount >= 5 && (listState.canScrollForward || listState.canScrollBackward)
        }
    }
    if (!canScroll) return

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()

    val latestItemCount by rememberUpdatedState(itemCount)
    val latestFirstIndex by rememberUpdatedState(firstItemIndex)
    val latestLabelForIndex by rememberUpdatedState(labelForIndex)

    var visible by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var activeItemIndex by remember { mutableIntStateOf(0) }
    var lastHapticLabel by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(listState.isScrollInProgress, dragging) {
        if (listState.isScrollInProgress || dragging) {
            visible = true
        } else if (visible) {
            delay(1_200L)
            visible = false
        }
    }

    val scrollFraction by remember(listState, itemCount, firstItemIndex) {
        derivedStateOf {
            scrollFraction(listState.firstVisibleItemIndex, firstItemIndex, itemCount, listState.canScrollForward)
        }
    }

    val effectiveFraction = if (dragging) dragFraction else scrollFraction

    val touchHeightDp = 56.dp
    val touchHeightPx = with(density) { touchHeightDp.toPx() }
    val topMarginPx = with(density) { 12.dp.toPx() }
    val bottomMarginPx = with(density) { 12.dp.toPx() }
    val usableTrackPx = (trackHeightPx - touchHeightPx - topMarginPx - bottomMarginPx).coerceAtLeast(1f)
    val thumbTopPx = (topMarginPx + effectiveFraction * usableTrackPx).roundToInt()

    val latestUsableTrackPx by rememberUpdatedState(usableTrackPx)
    val latestEffectiveFraction by rememberUpdatedState(effectiveFraction)

    val currentIdx = if (dragging) {
        activeItemIndex.coerceIn(0, (itemCount - 1).coerceAtLeast(0))
    } else {
        scrollIndex(scrollFraction, itemCount)
    }
    val bubbleLabel = remember(currentIdx, itemCount, labelForIndex) {
        if (itemCount > 0) labelForIndex(currentIdx) else ""
    }
    val bubbleSubtitle = remember(currentIdx, itemCount, subtitleForIndex) {
        if (itemCount > 0) subtitleForIndex?.invoke(currentIdx).orEmpty() else ""
    }

    val scheme = MaterialTheme.colorScheme
    val pillWidth by animateDpAsState(
        targetValue = if (dragging) 10.dp else 6.dp,
        animationSpec = MotionSprings.Snappy.specOrSnap(reducedMotion, 0.5.dp),
        label = "fast-scroll-pill-width",
    )
    val pillHeight by animateDpAsState(
        targetValue = if (dragging) 56.dp else 48.dp,
        animationSpec = MotionSprings.Snappy.specOrSnap(reducedMotion, 0.5.dp),
        label = "fast-scroll-pill-height",
    )
    val pillColor by animateColorAsState(
        targetValue = if (dragging) scheme.primary else scheme.primary.copy(alpha = 0.68f),
        animationSpec = if (reducedMotion) snap() else tween(ToysMotion.Fast),
        label = "fast-scroll-pill-color",
    )

    Box(
        modifier = modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height.toFloat() },
    ) {
        // 拖动时在药丸左侧弹出与主题融合的分组胶囊气泡
        AnimatedVisibility(
            visible = dragging && bubbleLabel.isNotEmpty(),
            enter = if (reducedMotion) fadeIn(snap())
            else fadeIn(tween(110)) + scaleIn(
                animationSpec = MotionSprings.Spec520x36.spec(),
                initialScale = 0.86f,
                transformOrigin = TransformOrigin(1f, 0.5f),
            ),
            exit = if (reducedMotion) fadeOut(snap())
            else fadeOut(tween(150)) + scaleOut(
                animationSpec = MotionSprings.Snappy.spec(),
                targetScale = 0.92f,
                transformOrigin = TransformOrigin(1f, 0.5f),
            ),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = 0, y = (thumbTopPx - with(density) { 4.dp.roundToPx() }).coerceAtLeast(0)) }
                .padding(end = 30.dp),
        ) {
            Surface(
                modifier = if (reducedMotion) Modifier else Modifier.animateContentSize(MotionSprings.Snappy.spec(IntSize(1, 1))),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                color = scheme.onPage(scheme.secondaryContainer).copy(alpha = 0.96f),
                contentColor = scheme.onSecondaryContainer,
                border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.35f)),
                shadowElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(min = 52.dp, max = 196.dp)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = bubbleLabel,
                        style = if (bubbleLabel.length <= 2) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (bubbleSubtitle.isNotBlank()) {
                        Text(
                            text = bubbleSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 右侧留白走廊里的 6dp 纤细药丸（48dp 隐形触控热区 + systemGestureExclusion）
        AnimatedVisibility(
            visible = visible || dragging,
            enter = fadeIn(tween(if (reducedMotion) 0 else 150)),
            exit = fadeOut(tween(if (reducedMotion) 0 else 280)),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(x = 0, y = thumbTopPx) },
        ) {
            Box(
                modifier = Modifier
                    .systemGestureExclusion()
                    .width(48.dp)
                    .height(touchHeightDp)
                    .pointerInput(Unit) {
                        var currentY = 0f
                        detectVerticalDragGestures(
                            onDragStart = {
                                dragging = true
                                visible = true
                                val track = latestUsableTrackPx
                                val frac = latestEffectiveFraction
                                currentY = frac * track
                                dragFraction = frac
                                val count = latestItemCount
                                if (count > 0) {
                                    val idx = scrollIndex(frac, count)
                                    activeItemIndex = idx
                                    lastHapticLabel = latestLabelForIndex(idx)
                                }
                            },
                            onDragEnd = {
                                dragging = false
                                lastHapticLabel = null
                            },
                            onDragCancel = {
                                dragging = false
                                lastHapticLabel = null
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val track = latestUsableTrackPx
                                currentY = (currentY + dragAmount).coerceIn(0f, track)
                                val frac = (currentY / track).coerceIn(0f, 1f)
                                dragFraction = frac
                                val count = latestItemCount
                                if (count > 0) {
                                    val idx = scrollIndex(frac, count)
                                    if (idx != activeItemIndex) {
                                        activeItemIndex = idx
                                        val label = latestLabelForIndex(idx)
                                        if (label != lastHapticLabel) {
                                            lastHapticLabel = label
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        scope.launch {
                                            listState.scrollToItem(latestFirstIndex + idx)
                                        }
                                    }
                                }
                            },
                        )
                    }
                    .padding(end = 6.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(
                    modifier = Modifier
                        .width(pillWidth)
                        .height(pillHeight)
                        .clip(CircleShape)
                        .background(pillColor),
                )
            }
        }
    }
}
