package com.hiynet.aspatoys.ui.components

import androidx.compose.animation.AnimatedVisibility
import com.hiynet.aspatoys.ui.theme.ToysFloating
import com.hiynet.aspatoys.ui.theme.ToysShape
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.theme.ToysMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.BorderStroke

/**
 * 一次性的轻提示（启用、停用、保存这类很快、做完就完的操作）。
 *
 * 停留时间按字数估算并结合系统 [AccessibilityManager.getRecommendedTimeoutMillis]
 * 尊重用户设置的无障碍停留时长；新提示直接替换旧的，不排队。
 */
object Snackbars {

    val host = SnackbarHostState()

    private val scope = MainScope()
    private var current: Job? = null

    @Volatile
    private var accessibilityManager: AccessibilityManager? = null

    internal fun bindAccessibilityManager(manager: AccessibilityManager?) {
        accessibilityManager = manager
    }

    // 普通提示可互相替换。删除的撤销窗口由发起操作的工作区持有，超时从真正显示时算起。
    private val display = Mutex()

    fun show(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
        if (text.isBlank()) return
        scope.launch {
            current?.cancel()
            current = launch {
                if (present(text, actionLabel) == SnackbarResult.ActionPerformed) onAction?.invoke()
            }
        }
    }

    /** 仅完整倒计时结束返回 false。切包取消协程或外部关闭都不能触发删除。 */
    internal suspend fun awaitUndo(text: String): Boolean {
        current?.cancel()
        return present(text, "撤销") != null
    }

    private suspend fun present(text: String, action: String?): SnackbarResult? = display.withLock {
        withTimeoutOrNull(recommendedTimeoutMillis(text, !action.isNullOrBlank())) {
            host.showSnackbar(text, actionLabel = action, duration = SnackbarDuration.Indefinite)
        }
    }

    /** 和 Win 版 `TOAST_REWRITES` 那边一致：字数 × 90ms，3.8～10 秒。 */
    internal fun durationMillis(text: String): Long = (text.length * 90L).coerceIn(3_800L, 10_000L)

    private fun recommendedTimeoutMillis(text: String, hasAction: Boolean): Long {
        val base = durationMillis(text)
        val manager = accessibilityManager ?: return base
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return base
        val flags = AccessibilityManager.FLAG_CONTENT_TEXT or
            if (hasAction) AccessibilityManager.FLAG_CONTENT_CONTROLS else 0
        return runCatching {
            manager.getRecommendedTimeoutMillis(base.toInt(), flags).toLong().coerceAtLeast(base)
        }.getOrDefault(base)
    }
}

/**
 * 挂在 App 外壳上；竖屏放在悬浮导航栏上方，横屏放在内容区底部。
 *
 * 画成深色的悬浮撤销条（动效库 demo-04）：
 * - 出现时从下方弹入（spring 360 / 30，带一点点回弹），新提示替换旧的时旧条往下沉、新条顶上来；
 * - 带操作（例如「撤销」）时，右侧是一颗醒目的实心胶囊按钮；
 * - 点了「撤销」后，条里的元素从左到右错峰 38ms 回弹收起，再整条退场——
 *   和「到点自己消失」区分开，用户能看出撤销确实生效了。
 *
 * 颜色见 [undoBarColors]：浅色主题用反色表面画深条；深色主题不再反成刺眼的浅条，
 * 改用最高一级的深色容器 + 细描边，按钮用主色，和页面拉开层次但不晃眼。
 */
@Composable
fun ToysSnackbarHost(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    DisposableEffect(context) {
        val manager = context.getSystemService(AccessibilityManager::class.java)
        Snackbars.bindAccessibilityManager(manager)
        onDispose { Snackbars.bindAccessibilityManager(null) }
    }
    val reducedMotion = rememberReducedMotion()
    // 被「撤销」收起的那一条：它退场时走错峰收起，而不是普通的下沉。
    var undone by remember { mutableStateOf<SnackbarData?>(null) }

    AnimatedContent(
        targetState = Snackbars.host.currentSnackbarData,
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.BottomCenter,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else {
                val enter = if (targetState == null) EnterTransition.None else
                    slideInVertically(UndoBarSpring()) { it / 2 + it } +
                        scaleIn(UndoBarSpring(), initialScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 1f)) +
                        fadeIn(tween(ToysMotion.Enter))
                val exit = when {
                    initialState == null -> ExitTransition.None
                    // 撤销：内部元素先错峰收起，整条稍后再缩走（等子元素的动画跑完）。
                    initialState === undone ->
                        scaleOut(Delayed(UndoStagger * 3, tween(ToysMotion.Exit)), targetScale = 0.92f) +
                            fadeOut(Delayed(UndoStagger * 3, tween(ToysMotion.Exit)))
                    else ->
                        slideOutVertically(spring(dampingRatio = 1f, stiffness = 700f)) { it } +
                            fadeOut(tween(ToysMotion.Exit))
                }
                enter togetherWith exit using SizeTransform(clip = false)
            }
        },
        label = "snackbar",
    ) { data ->
        if (data == null) {
            Box(Modifier.fillMaxWidth())
        } else {
            UndoBar(
                data = data,
                reducedMotion = reducedMotion,
                onAction = {
                    undone = data
                    data.performAction()
                },
            )
        }
    }
}

/** 撤销逐项错峰的间隔（原版 38ms）。 */
private const val UndoStagger = 38

/** demo-04 的 spring(360, 30)：阻尼比 ≈ 0.79，进场能看到一点点回弹。 */
private fun <T> UndoBarSpring() = MotionSprings.Spec360x30.spec<T>()

@Composable
private fun AnimatedVisibilityScope.UndoBar(data: SnackbarData, reducedMotion: Boolean, onAction: () -> Unit) = ToysFloating {
    val colors = undoBarColors()
    val visuals = data.visuals
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.BottomCenter) {
        Surface(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            shape = ToysShape.Medium,
            color = colors.container,
            contentColor = colors.content,
            border = colors.border,
            shadowElevation = 8.dp,
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 54.dp)
                    .padding(start = 18.dp, end = if (visuals.actionLabel != null) 8.dp else 18.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    visuals.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.content,
                    maxLines = 3,
                    modifier = Modifier
                        .weight(1f)
                        .then(staggered(index = 0, reducedMotion = reducedMotion)),
                )
                visuals.actionLabel?.let { label ->
                    // 按下时轻轻缩一下（原版 whileTap scale 0.94）。
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val pressScale by animateFloatAsState(
                        targetValue = if (pressed && !reducedMotion) 0.94f else 1f,
                        animationSpec = UndoBarSpring(),
                        label = "snackbar.press",
                    )
                    Surface(
                        onClick = onAction,
                        modifier = staggered(index = 1, reducedMotion = reducedMotion)
                            .graphicsLayer { scaleX = pressScale; scaleY = pressScale },
                        interactionSource = interaction,
                        shape = ToysShape.Full,
                        // 实心主色胶囊：条上最醒目的那一个点。
                        color = colors.action,
                        contentColor = colors.onAction,
                    ) {
                        Text(
                            if (label == "撤销") "↶ $label" else label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 停在底栏上方的操作条，和撤销条同一套配色与弹簧（demo-04）；用于「有未保存的更改」这类要一直挂着的提示。
 */
@Composable
fun ToysFloatingBar(
    visible: Boolean,
    text: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) = FloatingSurface(visible, modifier) { colors ->
    Row(
        Modifier.heightIn(min = 54.dp).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Surface(onClick = onAction, enabled = enabled, shape = ToysShape.Full, color = colors.action, contentColor = colors.onAction) {
            Text(
                actionLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }
    }
}

/** 浮在页面底部的深色条：从下方弹入，退场时下沉。 */
@Composable
private fun FloatingSurface(visible: Boolean, modifier: Modifier, content: @Composable (UndoBarColors) -> Unit) = ToysFloating {
    val reducedMotion = rememberReducedMotion()
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reducedMotion) fadeIn() else
            slideInVertically(UndoBarSpring<IntOffset>()) { it / 2 } + scaleIn(UndoBarSpring(), initialScale = 0.96f) + fadeIn(tween(ToysMotion.Fast)),
        exit = if (reducedMotion) fadeOut() else
            slideOutVertically(tween(ToysMotion.Exit)) { it / 3 } + scaleOut(tween(ToysMotion.Exit), targetScale = 0.97f) + fadeOut(tween(ToysMotion.Exit)),
    ) {
        val colors = undoBarColors()
        Surface(
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp).widthIn(max = 560.dp).fillMaxWidth(),
            shape = ToysShape.Medium,
            color = colors.container,
            contentColor = colors.content,
            border = colors.border,
            shadowElevation = 8.dp,
        ) {
            content(colors)
        }
    }
}

/** 多选时浮在列表下方的操作条，样子和 [ToysFloatingBar] 一致。没有勾选时按钮不可点。 */
@Composable
fun SelectionBar(
    visible: Boolean,
    count: Int,
    enabled: Boolean,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) = FloatingSurface(visible, modifier) { colors ->
    val active = enabled && count > 0
    Row(
        Modifier.heightIn(min = 60.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for ((label, action) in listOf("启用" to onEnable, "停用" to onDisable)) {
            Surface(
                onClick = action,
                enabled = active,
                shape = ToysShape.Full,
                color = colors.action.copy(alpha = if (active) 1f else 0.35f),
                contentColor = colors.onAction,
                modifier = Modifier.weight(1f),
            ) {
                Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Surface(onClick = onDelete, enabled = active, shape = ToysShape.Full, color = Color.Transparent, contentColor = colors.content.copy(alpha = if (active) 1f else 0.4f), modifier = Modifier.weight(1f)) {
            Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) { Text("删除", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

private class UndoBarColors(
    val container: Color,
    val content: Color,
    val action: Color,
    val onAction: Color,
    val border: BorderStroke?,
)

/**
 * 撤销条配色。按当前表面色亮度判断深浅（跟随 App 自己的主题设置，而不只是系统深色模式）：
 * - 浅色：反色表面深条 + 反色主色按钮（demo-04 原样）；
 * - 深色：surfaceContainerHighest 深色条 + outlineVariant 细描边 + primary 实心按钮。
 */
@Composable
private fun undoBarColors(): UndoBarColors {
    val scheme = MaterialTheme.colorScheme
    return if (scheme.surface.luminance() < 0.5f) {
        UndoBarColors(
            container = scheme.surfaceContainerHighest,
            content = scheme.onSurface,
            action = scheme.primary,
            onAction = scheme.onPrimary,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
        )
    } else {
        UndoBarColors(
            container = scheme.inverseSurface,
            content = scheme.inverseOnSurface,
            action = scheme.inversePrimary,
            onAction = scheme.inverseSurface,
            border = null,
        )
    }
}

/**
 * 条里的第 [index] 个元素：进场跟着整条一起弹进来；
 * 退场时按序号错峰 38ms，先轻微上抬缩小再淡出（「回弹收起」）。
 * 普通退场时整条往下沉、这些元素的退场看不出来；撤销时整条延后缩走，错峰才露出来。
 */
private fun AnimatedVisibilityScope.staggered(index: Int, reducedMotion: Boolean): Modifier {
    if (reducedMotion) return Modifier
    val delay = index * UndoStagger
    return Modifier.animateEnterExit(
        enter = fadeIn(Delayed(40 + delay, tween(ToysMotion.Enter))),
        exit = slideOutVertically(Delayed(delay, UndoBarSpring<IntOffset>())) { -it / 3 } +
            scaleOut(Delayed(delay, UndoBarSpring()), targetScale = 0.86f) +
            fadeOut(Delayed(delay, tween(ToysMotion.Exit))),
        label = "snackbar.item$index",
    )
}

/**
 * 给任意动画规格加一段起始延迟。Compose 的 [spring] 本身不能设延迟，
 * 错峰回弹需要「晚 n 毫秒开始的弹簧」，所以包一层。
 */
private class Delayed<T>(private val delayMillis: Int, private val spec: FiniteAnimationSpec<T>) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        DelayedVectorized(delayMillis * 1_000_000L, spec.vectorize(converter))
}

private class DelayedVectorized<V : AnimationVector>(
    private val delayNanos: Long,
    private val inner: VectorizedFiniteAnimationSpec<V>,
) : VectorizedFiniteAnimationSpec<V> {
    override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        if (playTimeNanos < delayNanos) initialValue
        else inner.getValueFromNanos(playTimeNanos - delayNanos, initialValue, targetValue, initialVelocity)

    override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
        if (playTimeNanos < delayNanos) initialVelocity
        else inner.getVelocityFromNanos(playTimeNanos - delayNanos, initialValue, targetValue, initialVelocity)

    override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
        delayNanos + inner.getDurationNanos(initialValue, targetValue, initialVelocity)
}
