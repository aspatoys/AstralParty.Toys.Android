package com.hiynet.aspatoys.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.updates.UpdateProgressListener
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.MotionEasing
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.shimmerSweep
import com.hiynet.aspatoys.ui.theme.ToysMotion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * 多步骤操作的统一进度（装 / 卸加载器、市场下载安装……）。
 *
 * 页面调用 [start] 拿到一个 [Operation]，把底层的 `log` 回调接到 [Operation.log]，
 * 结束时调用 [Operation.succeed] / [Operation.fail]。界面由挂在 App 外壳上的
 * [OperationHost] 统一画成底部面板：
 *
 * - 进行中显示最新一行日志（底层没有结构化步骤，最新一行就是"现在在做什么"）；
 *   有真实进度时才显示确定进度条，不编步数。
 * - 结束后**不自动关闭**，结果和日志留给用户看、可以复制，点「完成」才关。
 * - 状态放在进程级单例里，切页签不会丢。
 *
 * 所有修改都 post 到主线程，保证日志行和结束状态按调用顺序生效
 * （底层的 `log` 回调跑在 IO 线程上）。
 */
object Operations {

    enum class Outcome { Running, Succeeded, Failed, Cancelled }

    private val main = Handler(Looper.getMainLooper())

    /** 日志行数上限：一次安装可能打几百行，全留着会让面板越来越卡。 */
    private const val MaxLogLines = 300

    /** 行尾计数「前缀 i / n」。 */
    internal val Counter = Regex("""^(.*?)\s*(\d+)\s*/\s*(\d+)$""")

    @Stable
    class Operation internal constructor(
        val title: String,
        private val onCancel: (() -> Unit)?,
    ) {
        /** 进行中：现在在做什么；结束后：结果说明。 */
        var headline by mutableStateOf("正在准备…")
            private set

        /** 0..1；为 null 时显示不确定进度条。 */
        var fraction by mutableStateOf<Float?>(null)
            private set

        /** 进度条下面的小字，例如「1.2 MB / 3.4 MB」。 */
        var detail by mutableStateOf<String?>(null)
            private set

        var logs by mutableStateOf<List<String>>(emptyList())
            private set

        var outcome by mutableStateOf(Outcome.Running)
            private set

        private var cancelAllowed by mutableStateOf(onCancel != null)

        val running: Boolean get() = outcome == Outcome.Running
        val cancellable: Boolean get() = running && onCancel != null && cancelAllowed

        /**
         * 底层的一行日志：记进日志，同时作为当前状态。
         *
         * 行尾是「3 / 20」这种计数时（卡面导入、加载器更新都这样报），换算成确定进度条；
         * 同一前缀的计数行只保留最新一条，不会刷出几百行。
         */
        fun log(line: String) = post {
            if (!running) return@post
            val text = line.trim()
            if (text.isEmpty()) return@post
            val counter = Counter.matchEntire(text)
            val previous = logs.lastOrNull()?.let { Counter.matchEntire(it) }
            logs = if (counter != null && previous != null && previous.groupValues[1] == counter.groupValues[1]) {
                logs.dropLast(1) + text
            } else {
                (logs + text).takeLast(MaxLogLines)
            }
            headline = text
            fraction = counter?.let {
                val done = it.groupValues[2].toFloat()
                val total = it.groupValues[3].toFloat()
                if (total > 0f) done / total else null
            }
            detail = null
        }

        /**
         * 换一个阶段（例如「正在校验 SHA-256…」）。
         * 阶段文字也记进日志，方便事后看到经过了哪几步；进度条随阶段重置。
         */
        fun status(text: String) = post {
            if (!running || text == headline) return@post
            logs = (logs + text).takeLast(MaxLogLines)
            headline = text
            fraction = null
            detail = null
        }

        /** 只更新进度条，不记日志（下载进度一秒能回调很多次）。 */
        fun progress(value: Float?, detailText: String?) = post {
            if (!running) return@post
            fraction = value?.coerceIn(0f, 1f)
            detail = detailText
        }

        /** 进入不能中断的阶段（例如 shell 命令已经发出去了）时关掉「取消」。 */
        fun allowCancel(allowed: Boolean) = post { cancelAllowed = allowed }

        fun cancel() {
            if (cancellable) onCancel?.invoke()
        }

        fun succeed(text: String) = finish(Outcome.Succeeded, text)
        fun fail(text: String) = finish(Outcome.Failed, text)
        fun cancelled(text: String) = finish(Outcome.Cancelled, text)

        private fun finish(result: Outcome, text: String) = post {
            if (!running) return@post
            logs = (logs + "—— $text").takeLast(MaxLogLines)
            headline = text
            fraction = null
            detail = null
            outcome = result
        }

        /** 复制用的纯文本：标题、结果、全部日志。 */
        fun transcript(): String = buildString {
            appendLine(title)
            logs.forEach { appendLine(it) }
        }.trimEnd()

        /** 结束时的震动只响一次（旋转屏幕、展开收起都会重新组合界面）。只在主线程读写。 */
        internal var announced = false
    }

    var current by mutableStateOf<Operation?>(null)
        private set

    /** 面板收起成了悬浮导航上方的小胶囊；操作照常进行。 */
    var collapsed by mutableStateOf(false)
        private set

    val busy: Boolean get() = current?.running == true

    /**
     * 开始一个操作并打开进度面板。上一个操作已经结束、但用户还没关面板时，直接换成新的。
     *
     * 上一个操作还没结束时返回 null（调用方什么都不做），并把那个操作的面板重新展开：
     * 用户能看到是什么在占着，不会以为按钮没反应（Win 版这时会提示「上一个操作还在处理」）。
     *
     * 只能在主线程调用。
     */
    fun start(title: String, onCancel: (() -> Unit)? = null): Operation? {
        if (busy) {
            collapsed = false
            return null
        }
        collapsed = false
        return Operation(title, onCancel).also { current = it }
    }

    /** 收起成胶囊（只有进行中的才收起；已经结束的直接关掉）。 */
    fun collapse() {
        if (busy) collapsed = true else dismiss()
    }

    /** 点胶囊：重新展开面板。 */
    fun expand() {
        collapsed = false
    }

    /** 用户看完结果、关掉面板。进行中的操作只能收起，不能关。 */
    fun dismiss() {
        if (busy) return
        current = null
        collapsed = false
    }

    /**
     * 把 `Updates` 里的下载类任务（加载器导入 / 更新、软件更新下载）接到进度面板上。
     *
     * [launch] 返回 false（没有开始）时直接把面板标成失败，免得面板一直转圈；[notStarted] 是那时显示的原因。
     * 下载阶段可以取消；下载结束、开始校验或写文件后，面板就不再显示「取消」。
     */
    fun runUpdateTask(
        title: String,
        onCancel: (() -> Unit)? = null,
        notStarted: String = "没有开始：另一个加载器操作还在进行，或者还没检查到可用版本。",
        launch: (UpdateProgressListener) -> Boolean,
    ) {
        val operation = start(title, onCancel) ?: return
        val listener = object : UpdateProgressListener {
            private var downloaded = false
            private var lastPercent = -1

            override fun step(text: String) {
                if (downloaded) operation.allowCancel(false)
                operation.log(text)
            }

            override fun download(received: Long, total: Long) {
                downloaded = true
                val percent = if (total > 0) (received * 100 / total).toInt() else null
                // 按百分比节流：底层每读一块都会回调。
                val bucket = percent ?: (received / (256 * 1024)).toInt()
                if (bucket == lastPercent) return
                lastPercent = bucket
                operation.progress(
                    percent?.let { it / 100f },
                    Formats.progressText(received, total.takeIf { it > 0 }, percent),
                )
            }

            override fun finished(success: Boolean, text: String) {
                if (success) operation.succeed(text) else operation.fail(text)
            }
        }
        if (!launch(listener)) operation.fail(notStarted)
    }

    private fun post(block: () -> Unit) {
        main.post(block)
    }
}

/**
 * 进度面板 + 收起后的胶囊。挂在 App 外壳最外层，任何页面发起的操作都画在这里。
 *
 * - 进行中下拉、点外面、按返回：收起成悬浮导航上方的胶囊，操作照常进行；点胶囊再展开。
 *   面板从底部来、往底部去，胶囊也停在底部——进出走同一条路，用户知道它去了哪。
 * - 结束后这些手势等于「完成」。收起时结束的，胶囊变成 ✓ / ! 留着，等用户点开看结果，不会自己消失。
 * - 结束时震一下：成功轻、失败重；过程中不震。
 *
 * [pillBottomPadding]：胶囊离底边的距离（竖屏要让开悬浮导航栏）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoxScope.OperationHost(pillBottomPadding: Dp) {
    val operation = Operations.current
    val reducedMotion = rememberReducedMotion()

    val haptics = LocalHapticFeedback.current
    if (operation != null) {
        LaunchedEffect(operation, operation.outcome) {
            if (operation.running || operation.announced) return@LaunchedEffect
            operation.announced = true
            when (operation.outcome) {
                Operations.Outcome.Succeeded -> haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                Operations.Outcome.Failed -> haptics.performHapticFeedback(HapticFeedbackType.Reject)
                else -> Unit
            }
        }
    }

    AnimatedVisibility(
        visible = operation != null && Operations.collapsed,
        modifier = Modifier
            .align(Alignment.BottomCenter)
            // 胶囊不消费 IME insets，避免软键盘弹起时被顶到输入框上方挡路。
            .windowInsetsPadding(
                WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
            )
            .padding(start = 24.dp, end = 24.dp, bottom = pillBottomPadding),
        // 不回弹的弹簧（阻尼 1）：从底部升起，跟面板收下去的方向一致。
        enter = if (reducedMotion) fadeIn(snap()) else
            slideInVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)) { it } + fadeIn(tween(ToysMotion.Enter)),
        exit = if (reducedMotion) fadeOut(snap()) else
            slideOutVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it } + fadeOut(tween(ToysMotion.Exit)),
    ) {
        // 退场动画期间 current 可能已经变成 null，用最后一次的值画完（普通容器，不是 State，不会引起重组）。
        val last = remember { arrayOfNulls<Operations.Operation>(1) }
        if (operation != null) last[0] = operation
        last[0]?.let { OperationPill(it, onClick = Operations::expand) }
    }

    if (operation == null || Operations.collapsed) return
    key(operation) {
        val scope = rememberCoroutineScope()
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        suspend fun hideThen(action: () -> Unit) {
            sheetState.hide()
            if (!sheetState.isVisible && Operations.current === operation) action()
        }
        ModalBottomSheet(
            onDismissRequest = { if (Operations.current === operation) Operations.collapse() },
            sheetState = sheetState,
        ) {
            OperationPanel(
                operation = operation,
                reducedMotion = reducedMotion,
                onCollapse = { scope.launch { hideThen(Operations::collapse) } },
                onClose = { hideThen(Operations::dismiss) },
            )
        }
    }
}

/** 收起后的小胶囊：状态标记 + 标题 + 现在在做什么。点它重新展开面板。 */
@Composable
private fun OperationPill(operation: Operations.Operation, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        // 和悬浮导航栏同一种材质：半透明表面 + 细描边，看起来是一家的。
        color = scheme.surfaceContainerHigh.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                when (operation.outcome) {
                    Operations.Outcome.Running -> {
                        val fraction = operation.fraction
                        if (fraction != null) CircularProgressIndicator(progress = { fraction }, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        else CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    else -> OutcomeDot(operation.outcome, size = 22.dp)
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    operation.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    operation.headline,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (operation.outcome == Operations.Outcome.Failed) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                if (operation.running) "展开" else "查看结果",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.primary,
            )
        }
    }
}

/** demo-14 的 spring(350, 30, mass 0.95)。 */
private fun <T> morphSpring() = MotionSprings.CardMorph.spec<T>()

/** 收敛成行之后停多久再把面板收下去：够看清「它变成了一行结果」，又不至于要用户等。 */
private const val SettleHoldMillis = 900L

/**
 * 进度面板本体。
 *
 * 点「完成」时不直接关（动效库 demo-14）：整块面板原地收敛成一行和 [OperationPill] 同款的结果胶囊——
 * 状态标记和标题平移缩放到行里，面板外框跟着收窄变矮（spring 350 / 30），停一下再随面板收下去。
 * 收敛期间点那一行可以反悔、重新展开。下拉 / 点外面关掉的不走这段，用户要的就是马上关。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun OperationPanel(
    operation: Operations.Operation,
    reducedMotion: Boolean,
    onCollapse: () -> Unit,
    onClose: suspend () -> Unit,
) {
    var settling by remember(operation) { mutableStateOf(false) }
    LaunchedEffect(operation, settling, reducedMotion) {
        if (!settling) return@LaunchedEffect
        if (!reducedMotion) delay(SettleHoldMillis)
        try {
            onClose()
        } finally {
            // 下拉被用户中途打断时恢复详情，允许再次点击完成。
            settling = false
        }
    }

    SharedTransitionLayout {
        AnimatedContent(
            targetState = settling && !reducedMotion,
            transitionSpec = {
                if (reducedMotion) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    fadeIn(tween(ToysMotion.Enter, delayMillis = 60)) togetherWith fadeOut(tween(ToysMotion.Fast)) using
                        SizeTransform(clip = false) { _, _ -> morphSpring() }
                }
            },
            contentAlignment = Alignment.BottomCenter,
            label = "operation.settle",
        ) { settled ->
            val shared = PanelShared(this@SharedTransitionLayout, this, reducedMotion)
            Box(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
                if (settled) {
                    SettledRow(operation, shared, onClick = { settling = false })
                } else {
                    PanelDetails(
                        operation = operation,
                        shared = shared,
                        reducedMotion = reducedMotion,
                        onCollapse = onCollapse,
                        onDone = { settling = true },
                    )
                }
            }
        }
    }
}

/**
 * 面板两种形态之间共享的元素（外框、状态标记、标题），对应原版的 layoutId / layout="position"。
 * 减少动画时什么都不挂，直接换形态。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
private class PanelShared(
    private val transition: SharedTransitionScope,
    private val visibility: AnimatedVisibilityScope,
    private val reducedMotion: Boolean,
) {
    private val bounds = BoundsTransform { _, _ -> morphSpring() }

    /** 外框：大面板 ⇄ 结果行，尺寸每帧重新量（原版的 layout 盒子收缩）。 */
    @Composable
    fun Modifier.frame(): Modifier = if (reducedMotion) this else with(transition) {
        sharedBounds(
            rememberSharedContentState("operation.frame"),
            visibility,
            boundsTransform = bounds,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        )
    }

    /** 状态标记：平移到行首。 */
    @Composable
    fun Modifier.glyph(): Modifier = if (reducedMotion) this else with(transition) {
        sharedElement(rememberSharedContentState("operation.glyph"), visibility, boundsTransform = bounds)
    }

    /** 标题：平移 + 按高度缩放到行里的小号字。 */
    @Composable
    fun Modifier.title(): Modifier = if (reducedMotion) this else with(transition) {
        sharedBounds(
            rememberSharedContentState("operation.title"),
            visibility,
            enter = fadeIn(snap()),
            exit = fadeOut(snap()),
            boundsTransform = bounds,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillHeight, Alignment.CenterStart),
        )
    }
}

/** 收敛后的结果行：和收起胶囊同一种材质，标记 + 标题 + 结果一行。 */
@Composable
private fun SettledRow(operation: Operations.Operation, shared: PanelShared, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = with(shared) { Modifier.fillMaxWidth().frame() },
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(with(shared) { Modifier.glyph() }) { OutcomeDot(operation.outcome) }
            Column(Modifier.weight(1f)) {
                Text(
                    operation.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = with(shared) { Modifier.title() },
                )
                Text(
                    operation.headline,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (operation.outcome == Operations.Outcome.Failed) scheme.error else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PanelDetails(
    operation: Operations.Operation,
    shared: PanelShared,
    reducedMotion: Boolean,
    onCollapse: () -> Unit,
    onDone: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val outcome = operation.outcome
    var logsOpen by remember(operation) { mutableStateOf(false) }
    // 失败时直接把日志展开：用户要看的就是原因。
    LaunchedEffect(outcome) { if (outcome == Operations.Outcome.Failed) logsOpen = true }
    // 每点一次「复制日志」加一，日志区据此扫一道光；按钮文字短暂变成「已复制」。
    var copyCount by remember(operation) { mutableIntStateOf(0) }
    var copied by remember(operation) { mutableStateOf(false) }
    LaunchedEffect(copyCount) {
        if (copyCount == 0) return@LaunchedEffect
        copied = true
        delay(1_600)
        copied = false
    }

    Column(
        modifier = with(shared) { Modifier.fillMaxWidth().frame() }
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutcomeGlyph(outcome, reducedMotion, with(shared) { Modifier.glyph() })
            Text(
                operation.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = with(shared) { Modifier.title() },
            )
        }

        Headline(operation, reducedMotion)

        AnimatedVisibility(visible = outcome == Operations.Outcome.Running, exit = fadeOut(tween(ToysMotion.Exit))) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val fraction = operation.fraction
                if (fraction != null) {
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                operation.detail?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }

        if (operation.logs.isNotEmpty()) {
            LogSection(
                lines = operation.logs,
                open = logsOpen,
                sweepKey = copyCount,
                reducedMotion = reducedMotion,
                onToggle = { logsOpen = !logsOpen },
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (outcome == Operations.Outcome.Running) {
                if (operation.cancellable) {
                    TextButton(onClick = operation::cancel) { Text("取消") }
                }
                // 不想干等：收起成胶囊，操作照常进行（下拉面板也是一样的效果）。
                OutlinedButton(onClick = onCollapse) { Text("收起到后台") }
            } else {
                val context = LocalContext.current
                OutlinedButton(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    clipboard?.setPrimaryClip(ClipData.newPlainText(operation.title, operation.transcript()))
                    // Android 13 起系统自己会提示「已复制」，旧版本补一句。
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) Toasts.show(context, "日志已复制")
                    copyCount++
                }) {
                    // 原版 Copy → Copied 的态变：文字换成主色的「已复制」，过一会儿换回来。
                    AnimatedContent(
                        targetState = copied,
                        transitionSpec = {
                            if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                            else fadeIn(tween(ToysMotion.Fast)) togetherWith fadeOut(tween(ToysMotion.Fast))
                        },
                        label = "operation.copy",
                    ) { done ->
                        if (done) Text("已复制 ✓", color = scheme.primary) else Text("复制日志")
                    }
                }
                Button(onClick = onDone) { Text("完成") }
            }
        }
    }
}

/**
 * 面板里的那一行「现在在做什么 / 结果」。
 *
 * 进行中（动效库 demo-13）：新的一行逐词着墨淡入，旧行往上淡出、两行交叉过渡。
 * 日志刷得很快时节流：每行至少停留 [InkDwellMillis]，期间来的行只保留最新一条（完整的都在详细日志里）。
 * 同一前缀的计数行（「导入卡面 3 / 20」→「4 / 20」）算同一行，只给变了的词重新着墨，不整行闪。
 * 结束后的结果说明不着墨，直接交叉过渡。
 */
@Composable
private fun Headline(operation: Operations.Operation, reducedMotion: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val outcome = operation.outcome
    var shown by remember(operation) { mutableStateOf(operation.headline) }
    LaunchedEffect(operation, reducedMotion) {
        snapshotFlow { operation.headline }
            .conflate()
            .collect { text ->
                shown = text
                if (!reducedMotion && operation.running) delay(InkDwellMillis)
            }
    }

    AnimatedContent(
        // 终态与操作按钮同步，不能让最后一条进度占用 260ms 的节流窗口。
        targetState = if (operation.running) shown else operation.headline,
        contentKey = ::headlineIdentity,
        transitionSpec = {
            if (reducedMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                // 新行自己逐词着墨，这里不再整体淡入；旧行上移淡出。
                fadeIn(snap()) togetherWith
                    (fadeOut(tween(ToysMotion.Enter, easing = ToysMotion.Easing)) +
                        slideOutVertically(tween(ToysMotion.Enter, easing = ToysMotion.Easing)) { -it / 3 }) using
                    SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 1f, stiffness = 500f) }
            }
        },
        contentAlignment = Alignment.TopStart,
        label = "operation.headline",
    ) { text ->
        InkLine(
            text = text,
            ink = outcome == Operations.Outcome.Running && !reducedMotion,
            color = when (outcome) {
                Operations.Outcome.Failed -> scheme.error
                Operations.Outcome.Running -> scheme.onSurfaceVariant
                else -> scheme.onSurface
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 计数行按前缀算同一行（见 [Operations.Operation.log]）；其余每行各算一行。 */
private fun headlineIdentity(text: String): String =
    Operations.Counter.matchEntire(text)?.let { "counter:" + it.groupValues[1] } ?: text

/** 每行最短停留：一秒最多换四行左右，每行起码能看清前半句着墨。 */
private const val InkDwellMillis = 260L

/** 相邻两个词的起墨间隔；词很多时压缩，整行的错峰总长不超过 [InkStaggerBudget]。 */
private const val InkStaggerMillis = 32
private const val InkStaggerBudget = 320

/** 原版：透明度 220ms 显出，颜色 420ms 从虹彩褪成正文色，曲线 (0.22, 1, 0.36, 1)。 */
private const val InkFadeMillis = 220
private const val InkColorMillis = 420
private val InkEasing = MotionEasing.Standard

/**
 * 逐词着墨的一行字：每个词按顺序先以主题的三种强调色（tertiary / primary / secondary，对应原版的粉蓝绿虹彩）
 * 淡入，再在 420ms 内沉淀成正文色 [color]。
 *
 * 整行还是一个 [Text]（一份排版、正常折行），只是每帧换一份带逐词颜色的 AnnotatedString；
 * 全部沉淀后换回纯文本，不再有每帧开销。原版每个词还有 3px 的上浮，这里省掉了——
 * 逐词位移就得把一行拆成一堆小块排版，中文按字折行会变差。
 *
 * 和上一次内容相比，首尾没变的词保持原样，只给中间变了的词着墨。
 */
@Composable
private fun InkLine(text: String, ink: Boolean, color: Color, style: TextStyle, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val tints = remember(scheme) { listOf(scheme.tertiary, scheme.primary, scheme.secondary) }
    val previous = remember { arrayOf<List<String>>(emptyList()) }
    val tokens = remember(text) { inkTokens(text) }
    // 每个词的起墨延迟（毫秒），-1 表示不用着墨。
    val delays = remember(tokens, ink) { if (ink) inkDelays(previous[0], tokens) else IntArray(tokens.size) { -1 } }
    SideEffect { previous[0] = tokens }

    val total = delays.maxOrNull()?.takeIf { it >= 0 }?.plus(InkColorMillis) ?: 0
    var elapsed by remember(tokens, ink) { mutableLongStateOf(0L) }
    LaunchedEffect(tokens, ink) {
        if (total == 0) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (elapsed < total) withFrameMillis { elapsed = it - start }
    }

    val content = if (total == 0 || elapsed >= total) {
        AnnotatedString(text)
    } else {
        buildAnnotatedString {
            tokens.forEachIndexed { i, token ->
                val delay = delays[i]
                if (delay < 0) {
                    append(token)
                } else {
                    val t = (elapsed - delay).toFloat()
                    val alpha = InkEasing.transform((t / InkFadeMillis).coerceIn(0f, 1f))
                    val settle = InkEasing.transform((t / InkColorMillis).coerceIn(0f, 1f))
                    val tint = lerp(tints[i % tints.size], color, settle)
                    withStyle(SpanStyle(color = tint.copy(alpha = tint.alpha * alpha))) { append(token) }
                }
            }
        }
    }
    Text(content, style = style, color = color, modifier = modifier)
}

/** 和上一版比，首尾相同的词不着墨；中间变了的词从 0 开始错峰。 */
private fun inkDelays(old: List<String>, tokens: List<String>): IntArray {
    var prefix = 0
    while (prefix < tokens.size && prefix < old.size && tokens[prefix] == old[prefix]) prefix++
    var suffix = 0
    while (suffix < tokens.size - prefix && suffix < old.size - prefix &&
        tokens[tokens.size - 1 - suffix] == old[old.size - 1 - suffix]
    ) suffix++
    val fresh = tokens.size - prefix - suffix
    val step = if (fresh <= 1) 0 else minOf(InkStaggerMillis, InkStaggerBudget / (fresh - 1))
    return IntArray(tokens.size) { i -> if (i < prefix || i >= tokens.size - suffix) -1 else (i - prefix) * step }
}

/**
 * 把一行拆成着墨用的「词」，拼回去和原文一字不差：
 * 中日韩文字一字一词；拉丁字母、数字连同中间的 `- . / :` 算一个词（`SHA-256`、`1.2`、`3/20`）；
 * 空格和句读跟在前一个词后面，开括号跟着后一个词。
 */
internal fun inkTokens(text: String): List<String> {
    val out = ArrayList<String>()
    val word = StringBuilder()
    fun flush() {
        if (word.isNotEmpty()) {
            out += word.toString()
            word.setLength(0)
        }
    }
    var inWord = false // 正在拼一个拉丁词
    var opening = false // 刚放进一个开括号，下一个字跟它连在一起
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val type = Character.getType(cp)
        when {
            Character.isWhitespace(cp) -> {
                word.appendCodePoint(cp)
                inWord = false
            }
            type == Character.START_PUNCTUATION.toInt() || type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() -> {
                if (!opening) flush()
                word.appendCodePoint(cp)
                inWord = false
                opening = true
            }
            isInkPunctuation(type) -> {
                word.appendCodePoint(cp)
                // 词中间的连字符、小数点、斜杠不断词；跟在汉字或空格后面的标点就粘到前一个词上。
                if (!inWord) opening = false
            }
            isCjk(cp) -> {
                if (!opening) flush()
                word.appendCodePoint(cp)
                inWord = false
                opening = false
            }
            else -> {
                if (!inWord && !opening) flush()
                word.appendCodePoint(cp)
                inWord = true
                opening = false
            }
        }
        i += Character.charCount(cp)
    }
    flush()
    return out
}

private fun isInkPunctuation(type: Int): Boolean =
    type == Character.OTHER_PUNCTUATION.toInt() ||
        type == Character.END_PUNCTUATION.toInt() ||
        type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
        type == Character.DASH_PUNCTUATION.toInt() ||
        type == Character.CONNECTOR_PUNCTUATION.toInt()

private fun isCjk(cp: Int): Boolean = when (Character.UnicodeScript.of(cp)) {
    Character.UnicodeScript.HAN,
    Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA,
    Character.UnicodeScript.HANGUL -> true
    else -> false
}

/** 左上角的状态标记：转圈 → 对勾 / 叹号。换状态时只缩放进来一次，不做持续动画。 */
@Composable
private fun OutcomeGlyph(outcome: Operations.Outcome, reducedMotion: Boolean, modifier: Modifier = Modifier) {
    AnimatedContent(
        targetState = outcome,
        modifier = modifier,
        transitionSpec = {
            if (reducedMotion) return@AnimatedContent EnterTransition.None togetherWith ExitTransition.None
            (scaleIn(spring(dampingRatio = 1f, stiffness = 600f), initialScale = 0.8f) + fadeIn(tween(ToysMotion.Fast))) togetherWith
                fadeOut(tween(ToysMotion.Fast))
        },
        label = "operation.glyph",
    ) { state ->
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            when (state) {
                Operations.Outcome.Running -> CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                else -> OutcomeDot(state)
            }
        }
    }
}

/** 结束状态的圆点：成功 ✓、失败 !、取消 –。 */
@Composable
private fun OutcomeDot(outcome: Operations.Outcome, size: Dp = 26.dp) {
    val scheme = MaterialTheme.colorScheme
    when (outcome) {
        Operations.Outcome.Succeeded -> GlyphDot("✓", scheme.primary, scheme.onPrimary, size)
        Operations.Outcome.Failed -> GlyphDot("!", scheme.error, scheme.onError, size)
        else -> GlyphDot("–", scheme.surfaceVariant, scheme.onSurfaceVariant, size)
    }
}

@Composable
private fun GlyphDot(symbol: String, container: Color, content: Color, size: Dp = 26.dp) {
    Box(
        Modifier.size(size).clip(CircleShape).background(container),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = content, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

/** demo-03 代码块高度用的 `smooth` 弹簧（420 / 34 / m.8）：展开收起不回弹、但有弹簧的跟手感。 */
private fun <T> heightSpring() = MotionSprings.Smooth.spec<T>()

/**
 * 详细日志（动效库 demo-03）：
 * - 展开 / 收起、展开时新日志把列表撑高，高度都用弹簧连续过渡，不跳；
 * - 每次「复制日志」（[sweepKey] 加一），整块日志区从左到右掠过一道主色淡光（公共基础件 shimmerSweep），确认复制的就是这些。
 */
@Composable
private fun LogSection(lines: List<String>, open: Boolean, sweepKey: Int, reducedMotion: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(scheme.surfaceContainerHigh)
            // 减弱动画时 shimmerSweep 自己不扫。
            .shimmerSweep(sweepKey, shape = RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                (if (open) "▾ " else "▸ ") + "详细日志（${lines.size} 行）",
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(
            visible = open,
            enter = if (reducedMotion) EnterTransition.None
                else expandVertically(heightSpring(), expandFrom = Alignment.Top) + fadeIn(tween(ToysMotion.Enter)),
            exit = if (reducedMotion) ExitTransition.None
                else shrinkVertically(heightSpring(), shrinkTowards = Alignment.Top) + fadeOut(tween(ToysMotion.Exit)),
        ) {
            val listState = rememberLazyListState()
            // 新日志进来时跟到最后一行。
            LaunchedEffect(lines.size) { if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex) }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (reducedMotion) Modifier else Modifier.animateContentSize(heightSpring()))
                    .heightIn(max = 220.dp)
                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(lines) { _, line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = scheme.onSurface,
                    )
                }
            }
        }
    }
}
