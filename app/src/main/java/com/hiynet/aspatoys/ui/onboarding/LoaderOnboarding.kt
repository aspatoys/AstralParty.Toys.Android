package com.hiynet.aspatoys.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.RootShell
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.installer.wireless.WirelessPairingService
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import com.hiynet.aspatoys.ui.loader.WirelessSetupSheet
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.ParticleArcOverlay
import com.hiynet.aspatoys.ui.components.ParticleArcState
import com.hiynet.aspatoys.ui.components.SegmentedProgressRing
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.centerInRoot
import com.hiynet.aspatoys.ui.components.rememberParticleArcState
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.loader.TargetAppList
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 引导清单里的三项。完成与否全看真实状态（确认过目标 / 拿到提权 / 加载器已在目标包名下），
 * 「了解说明」和「重启游戏」不算项：前者没有可判定的完成态，后者 App 这边检测不到。
 */
private enum class ChecklistItem(val title: String, val description: String) {
    Target("选择目标游戏", "加载器装在游戏自己的目录里，先确认是哪个游戏。以后随时能换。"),
    Privilege("授权访问", "装模组要先拿到读写游戏目录的权限。跟着提示做一次就行。"),
    Install("安装加载器", "会装好加载器和官方模组，已有的配置都保留。"),
}

/** 完成瞬间到移进「已完成」区之间的时长（原版 560ms）。 */
private const val SettleMillis = 560L

/** 最后一项落定后，再过多久环变对勾、弹出「进入应用」（原版 340ms）。 */
private const val AllSetDelayMillis = 340L

/**
 * 首次使用引导：没装过加载器时，用一张清单把人带到"选好目标游戏 + 装好加载器"。
 *
 * 当前待办项以浅色卡片展开操作区；做完一项，从按钮里抛出一颗粒子沿弧线飞进右上角的分段进度环，
 * 落下那一刻填满一段，随后这一项收起、移进底部「已完成」，下一项自动展开。三项都完成后环弹成对勾，
 * 弹出「进入应用」。已完成的项点一下能重新展开修改。
 *
 * 这一步只允许选**一个**目标（安卓版一次只管理一个游戏），之后随时能在概览页换。
 * 未在安装时可随时退出，退出会把 [AppSettings.onboardingCompleted] 标上，不反复弹。
 */
@Composable
fun LoaderOnboarding(
    settings: AppSettings,
    onModeChanged: (String) -> Unit,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { InstalledAppRepository(context.applicationContext) }
    val permissionVersion = ShizukuShell.permissionVersion
    val reducedMotion = rememberReducedMotion()

    var gamePackage by remember { mutableStateOf(settings.gamePackage) }
    val targetLabel = remember(gamePackage) { InstalledAppRepository.appLabel(context, gamePackage) }
    var targetConfirmed by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(settings.privilegeMode) }
    var showWirelessSetup by remember { mutableStateOf(false) }
    var granted by remember { mutableStateOf(false) }
    var grantChecked by remember { mutableStateOf(false) }
    var rootRecheck by remember { mutableIntStateOf(0) }
    var installed by remember { mutableStateOf(false) }
    var installChecked by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }

    fun finish() {
        if (installing) return
        // 默认选中的方式没人点过，也要存下来：引导走完后，没存过的会被当成老用户的 Shizuku。
        settings.privilegeMode = mode
        settings.onboardingCompleted = true
        onFinished()
    }

    fun select(next: String) {
        if (installing) return
        if (next == gamePackage) {
            settings.gamePackage = next
            return
        }
        installed = false
        targetConfirmed = false
        checking = true
        settings.gamePackage = next
        gamePackage = next
    }

    fun changeMode(next: String) {
        if (installing || next == mode) return
        grantChecked = false
        granted = false
        mode = next
        onModeChanged(next)
    }

    LaunchedEffect(permissionVersion, mode, rootRecheck) {
        grantChecked = false
        granted = withContext(Dispatchers.IO) {
            runCatching {
                when (mode) {
                    AppSettings.PrivilegeRoot -> RootShell.isAvailable()
                    AppSettings.PrivilegeWireless -> WirelessShellManager.isAlive()
                    else -> ShizukuShell.isServiceAlive() && ShizukuShell.hasPermission()
                }
            }.getOrDefault(false)
        }
        grantChecked = true
    }

    // 看一眼目标包名下是不是已经有加载器：装过就直接算完成，不用重装一遍。
    // 等提权检查先出结果——有的设备没提权读不到状态，先查会把"已安装"误判成"未安装"再跳回来。
    LaunchedEffect(gamePackage, permissionVersion, granted, grantChecked, installing) {
        if (!grantChecked || installing) return@LaunchedEffect
        checking = true
        installed = withContext(Dispatchers.IO) {
            runCatching { LoaderInstaller(context.applicationContext, gamePackage).status().loaderPayload }
                .getOrDefault(false)
        }
        checking = false
        installChecked = true
    }

    fun install() {
        if (installing || checking || !grantChecked || !targetConfirmed || !granted) return
        val targetPackage = gamePackage
        val operation = Operations.start("安装内置加载器 → $targetLabel") ?: return
        installing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    LoaderInstaller(context.applicationContext, targetPackage).install { line -> operation.log(line) }
                }
                installed = result.loaderPayload
                settings.privilegeMode = mode
                settings.onboardingCompleted = true
                operation.succeed("已安装到 $targetLabel。完全重启游戏后生效。")
            } catch (error: Throwable) {
                operation.fail("没有完成：" + (error.message ?: error.toString()))
            } finally {
                installing = false
            }
        }
    }

    fun isDone(item: ChecklistItem) = when (item) {
        ChecklistItem.Target -> targetConfirmed
        ChecklistItem.Privilege -> granted
        ChecklistItem.Install -> installed
    }

    // ———— 清单的展示状态（和真实状态分开：真实状态一变，展示按动效节奏慢半拍跟上）————
    /** 已移进「已完成」区的项，按完成先后排。null 表示首轮检查还没出结果。 */
    var settled by remember { mutableStateOf<List<ChecklistItem>?>(null) }
    /** 刚完成、还留在原位亮着对勾的项（粒子在飞）。 */
    var landing by remember { mutableStateOf(emptySet<ChecklistItem>()) }
    /** 进度环上已填的项（粒子落下才填）。 */
    var filled by remember { mutableStateOf(emptySet<ChecklistItem>()) }
    /** 用户点开的项；null 时展开第一个待办。 */
    var focus by remember { mutableStateOf<ChecklistItem?>(null) }
    var allSet by remember { mutableStateOf(false) }
    var completedOpen by remember { mutableStateOf(true) }

    val particles = rememberParticleArcState()
    LaunchedEffect(reducedMotion) { if (reducedMotion) particles.particles.clear() }
    val anchors = remember { mutableMapOf<ChecklistItem, LayoutCoordinates>() }
    val iconAnchors = remember { mutableMapOf<ChecklistItem, LayoutCoordinates>() }
    var ringCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val jobs = remember { mutableMapOf<ChecklistItem, Job>() }

    fun launchParticle(item: ChecklistItem) {
        val ring = ringCoordinates?.takeIf { it.isAttached } ?: return
        // 优先从这一项的操作按钮里抛；按钮不在（项是收起状态时异步完成的）就从行首的状态圆点抛。
        val source = anchors[item]?.takeIf { it.isAttached } ?: iconAnchors[item]?.takeIf { it.isAttached } ?: return
        particles.launch(source.centerInRoot(), ring.centerInRoot())
    }

    val initialResolved = installChecked
    LaunchedEffect(initialResolved, reducedMotion) {
        landing = emptySet()
        jobs.clear()
        if (!initialResolved) return@LaunchedEffect
        snapshotFlow { ChecklistItem.entries.filter { isDone(it) }.toSet() }.collect { current ->
            val shown = settled
            if (shown == null) {
                // 首轮：进来时就已满足的项（之前授权过、装过）直接摆进已完成，不放粒子。
                settled = ChecklistItem.entries.filter { it in current }
                filled = current
                return@collect
            }
            // 状态倒退（换了目标后没装过、授权被收回）：直接退回待办，不做庆祝。
            val gone = (shown.toSet() + landing + filled) - current
            gone.forEach { jobs.remove(it)?.cancel() }
            if (gone.isNotEmpty()) {
                settled = shown - gone
                landing = landing - gone
                filled = filled - gone
            }
            val added = current - settled.orEmpty().toSet() - landing
            if (reducedMotion) filled = current
            added.forEach { item ->
                jobs[item] = launch {
                    landing = landing + item
                    if (!reducedMotion) {
                        launchParticle(item)
                        delay(ParticleArcState.LandMillis)
                    }
                    filled = filled + item
                    if (!reducedMotion) delay(SettleMillis - ParticleArcState.LandMillis)
                    settled = settled.orEmpty() + item
                    landing = landing - item
                    if (focus == item) focus = null
                    jobs.remove(item)
                }
            }
        }
    }

    val settledList = settled.orEmpty()
    val pending = ChecklistItem.entries.filter { it !in settledList }
    val visuallyComplete = settledList.size == ChecklistItem.entries.size && ChecklistItem.entries.all(::isDone)
    LaunchedEffect(visuallyComplete, reducedMotion) {
        if (visuallyComplete) {
            if (!reducedMotion) delay(AllSetDelayMillis)
            allSet = true
        } else {
            allSet = false
        }
    }
    val expanded = focus ?: pending.firstOrNull()

    @Composable
    fun ItemBody(item: ChecklistItem, reopened: Boolean) {
        when (item) {
            ChecklistItem.Target -> TargetAction(
                repository = repository,
                targetLabel = targetLabel,
                gamePackage = gamePackage,
                reopened = reopened,
                onSelect = { select(it) },
                onConfirm = {
                    if (targetConfirmed) {
                        focus = null
                    } else {
                        settings.gamePackage = gamePackage
                        targetConfirmed = true
                    }
                },
                anchor = Modifier.onGloballyPositioned { anchors[item] = it },
            )

            ChecklistItem.Privilege -> PrivilegeAction(
                mode = mode,
                granted = granted,
                onModeChanged = ::changeMode,
                onOpenWireless = { showWirelessSetup = true },
                onGrantShizuku = {
                    // 服务没起来时 requestPermission() 什么都不做，要给个提示。
                    if (ShizukuShell.isServiceAlive()) ShizukuShell.requestPermission()
                    else Snackbars.show("Shizuku 没在运行。先打开 Shizuku 启动服务，再回来授权。")
                },
                onRecheckRoot = {
                    if (!installing) {
                        RootShell.reset()
                        rootRecheck++
                    }
                },
                anchor = Modifier.onGloballyPositioned { anchors[item] = it },
            )

            ChecklistItem.Install -> InstallAction(
                targetLabel = targetLabel,
                granted = granted,
                checking = checking || !grantChecked,
                targetConfirmed = targetConfirmed,
                installed = installed,
                installing = installing,
                onInstall = { install() },
                anchor = Modifier.onGloballyPositioned { anchors[item] = it },
            )
        }
    }

    fun summary(item: ChecklistItem): String = when (item) {
        ChecklistItem.Target -> targetLabel
        ChecklistItem.Privilege -> when (mode) {
            AppSettings.PrivilegeRoot -> "Root"
            AppSettings.PrivilegeWireless -> "内置授权"
            else -> "Shizuku"
        } + if (granted) " 已就绪" else " 还没就绪"
        ChecklistItem.Install -> if (installed) "已安装到 $targetLabel" else "还没安装"
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                // 横屏和平板上不拉成长条。
                .widthIn(max = 680.dp)
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // —— 标题 + 进度环 ——
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwapText(
                        text = if (allSet) "全部就绪" else "开始之前",
                        reducedMotion = reducedMotion,
                    ) {
                        Text(it, style = MaterialTheme.typography.headlineMedium)
                    }
                    Text(
                        if (settled == null) "正在检查这台设备…" else "三步里完成了 ${filled.size} 步",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SegmentedProgressRing(
                    segments = ChecklistItem.entries.size,
                    filled = filled.size,
                    complete = allSet,
                    reducedMotion = reducedMotion,
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(44.dp)
                        .onGloballyPositioned { ringCoordinates = it },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                item(key = "intro") {
                    Text(
                        "做完这三步就能装模组。一次只管理一个游戏，不同渠道服的模组互不影响。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = itemMotion(reducedMotion).padding(bottom = 6.dp),
                    )
                }

                item(key = "all-set") {
                    AnimatedVisibility(
                        visible = allSet && visuallyComplete,
                        modifier = itemMotion(reducedMotion),
                        enter = if (reducedMotion) EnterTransition.None else
                            fadeIn(tween(220)) +
                                expandVertically(MotionSprings.Smooth.spec()) +
                                slideInVertically(MotionSprings.Smooth.spec()) { -it / 8 } +
                                scaleIn(MotionSprings.Bouncy.spec(), initialScale = 0.92f),
                        exit = if (reducedMotion) ExitTransition.None else
                            fadeOut(tween(150)) + shrinkVertically() + scaleOut(targetScale = 0.96f),
                    ) {
                        AllSetCard(targetLabel = targetLabel, onEnter = { if (ChecklistItem.entries.all(::isDone)) finish() })
                    }
                }

                pending.forEach { item ->
                    item(key = item.name) {
                        ChecklistRow(
                            item = item,
                            summary = summary(item),
                            done = item in landing,
                            busy = item == ChecklistItem.Install && (installing || checking),
                            expanded = item == expanded,
                            settledStyle = false,
                            reducedMotion = reducedMotion,
                            onToggle = { focus = if (item == expanded && focus == item) null else item },
                            iconAnchor = Modifier.onGloballyPositioned { iconAnchors[item] = it },
                            modifier = itemMotion(reducedMotion),
                        ) { ItemBody(item, reopened = false) }
                    }
                }

                if (settledList.isNotEmpty()) {
                    item(key = "completed-header") {
                        CompletedHeader(
                            count = settledList.size,
                            open = completedOpen,
                            reducedMotion = reducedMotion,
                            onToggle = { completedOpen = !completedOpen },
                            modifier = itemMotion(reducedMotion).padding(top = 8.dp),
                        )
                    }
                    if (completedOpen) {
                        settledList.forEach { item ->
                            item(key = item.name) {
                                ChecklistRow(
                                    item = item,
                                    summary = summary(item),
                                    done = true,
                                    busy = item == ChecklistItem.Install && installing,
                                    expanded = item == focus,
                                    settledStyle = true,
                                    reducedMotion = reducedMotion,
                                    onToggle = { focus = if (focus == item) null else item },
                                    iconAnchor = Modifier.onGloballyPositioned { iconAnchors[item] = it },
                                    modifier = itemMotion(reducedMotion),
                                ) { ItemBody(item, reopened = true) }
                            }
                        }
                    }
                }
            }

            TextButton(onClick = { finish() }, enabled = !installing, modifier = Modifier.align(Alignment.Start)) {
                RollingReel(
                    targetState = allSet,
                    direction = { _, to -> if (to) 1 else -1 },
                    contentAlignment = Alignment.Center,
                    label = "onboarding-skip",
                ) { done ->
                    Text(if (done) "先不重启游戏" else "以后再说", maxLines = 1)
                }
            }
        }

        ParticleArcOverlay(state = particles)
    }

    if (showWirelessSetup) {
        WirelessSetupSheet(
            autoStart = true,
            onReady = {
                showWirelessSetup = false
                rootRecheck++
            },
            onSwitchMode = {
                showWirelessSetup = false
                WirelessPairingService.stop(context)
                WirelessShellManager.abandonSetup()
                changeMode(it)
            },
            onDismiss = { showWirelessSetup = false },
        )
    }
}

/** 列表项的进出场与重排（项从待办移到「已完成」就是靠这个滑过去的）；减少动画时全部直接切换。 */
private fun LazyItemScope.itemMotion(reducedMotion: Boolean): Modifier =
    if (reducedMotion) {
        Modifier.animateItem(fadeInSpec = null, placementSpec = null, fadeOutSpec = null)
    } else {
        Modifier.animateItem(
            fadeInSpec = tween(200),
            placementSpec = MotionSprings.Smooth.spec(),
            fadeOutSpec = tween(160),
        )
    }

@Composable
private fun ChecklistRow(
    item: ChecklistItem,
    summary: String,
    done: Boolean,
    busy: Boolean,
    expanded: Boolean,
    settledStyle: Boolean,
    reducedMotion: Boolean,
    onToggle: () -> Unit,
    iconAnchor: Modifier,
    modifier: Modifier = Modifier,
    body: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val highlighted = expanded || (done && !settledStyle)
    val container by animateColorAsState(
        targetValue = if (highlighted) scheme.surfaceContainerLow else Color.Transparent,
        animationSpec = tween(200),
        label = "row-container",
    )
    val shape = ToysShape.Large
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape),
        shape = shape,
        color = container,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = if (highlighted) 14.dp else 10.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ToysShape.Small)
                    .clickable(onClick = onToggle),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                StatusDot(
                    done = done,
                    busy = busy,
                    reducedMotion = reducedMotion,
                    small = settledStyle && !expanded,
                    modifier = Modifier.padding(top = 1.dp).then(iconAnchor),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (settledStyle && !expanded) FontWeight.Normal else FontWeight.SemiBold,
                        color = if (settledStyle && !expanded) scheme.onSurfaceVariant else scheme.onSurface,
                    )
                    val detail = if (highlighted && !settledStyle) item.description else summary
                    if (highlighted || settledStyle) {
                        SwapText(text = detail, reducedMotion = reducedMotion) {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = if (highlighted) 4 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Text(
                    when {
                        settledStyle && expanded -> "收起"
                        done -> "已完成"
                        expanded -> ""
                        else -> "去处理"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (done) scheme.primary else scheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (reducedMotion) EnterTransition.None else
                    fadeIn(tween(200)) + expandVertically(MotionSprings.Smooth.spec()),
                exit = if (reducedMotion) ExitTransition.None else
                    fadeOut(tween(150)) + shrinkVertically(MotionSprings.Smooth.spec()),
            ) {
                Column(modifier = Modifier.padding(top = 14.dp)) { body() }
            }
        }
    }
}

/** 行首状态：虚线空圈 → 转圈（安装/检查中）→ 实心对勾（弹出）。 */
@Composable
private fun StatusDot(
    done: Boolean,
    busy: Boolean,
    reducedMotion: Boolean,
    small: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val active = scheme.primary
    val onActive = scheme.onPrimary
    val track = scheme.outline.copy(alpha = 0.55f)
    val doneScale by animateFloatAsState(
        targetValue = if (done) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else MotionSprings.Bouncy.spec(),
        label = "dot-done",
    )
    val rotation = if (busy && !done && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "dot-spin")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
            label = "dot-rotation",
        ).value
    } else {
        0f
    }
    val sizeDp = if (small) 18.dp else 20.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val busyDash = remember(density) { with(density) { PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx())) } }
    val idleDash = remember(density) { with(density) { PathEffect.dashPathEffect(floatArrayOf(2.5f.dp.toPx(), 2.5f.dp.toPx())) } }
    val checkPath = remember { androidx.compose.ui.graphics.Path() }
    Canvas(modifier = modifier.size(sizeDp)) {
        val r = size.minDimension / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        if (doneScale < 0.999f) {
            val idleAlpha = (1f - doneScale).coerceIn(0f, 1f)
            if (busy) {
                drawCircle(
                    color = track,
                    radius = r - 1.5f.dp.toPx(),
                    center = c,
                    alpha = idleAlpha,
                    style = Stroke(1.6f.dp.toPx(), pathEffect = busyDash),
                )
                drawArc(
                    color = active,
                    startAngle = -90f + rotation,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(c.x - r + 1.5f.dp.toPx(), c.y - r + 1.5f.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size((r - 1.5f.dp.toPx()) * 2, (r - 1.5f.dp.toPx()) * 2),
                    alpha = idleAlpha,
                    style = Stroke(1.8f.dp.toPx(), cap = StrokeCap.Round),
                )
            } else {
                drawCircle(
                    color = track,
                    radius = r - 1.5f.dp.toPx(),
                    center = c,
                    alpha = idleAlpha,
                    style = Stroke(1.5f.dp.toPx(), pathEffect = idleDash),
                )
            }
        }
        if (doneScale > 0.001f) {
            val s = 0.5f + 0.5f * doneScale
            val alpha = doneScale.coerceIn(0f, 1f)
            drawCircle(color = active, radius = r * s, center = c, alpha = alpha)
            val u = r / 9f * s
            checkPath.reset()
            checkPath.moveTo(c.x - 3.6f * u, c.y + 0.2f * u)
            checkPath.lineTo(c.x - 1f * u, c.y + 2.8f * u)
            checkPath.lineTo(c.x + 3.8f * u, c.y - 2.4f * u)
            drawPath(
                path = checkPath,
                color = onActive,
                alpha = alpha,
                style = Stroke(width = 1.9f * u, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
private fun CompletedHeader(
    count: Int,
    open: Boolean,
    reducedMotion: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val rotation by animateFloatAsState(
        targetValue = if (open) 0f else 180f,
        animationSpec = if (reducedMotion) snap() else MotionSprings.Snappy.spec(),
        label = "completed-chevron",
    )
    Row(
        modifier = modifier
            .clip(ToysShape.Small)
            .clickable(onClick = onToggle)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "已完成（$count）",
            style = MaterialTheme.typography.labelLarge,
            color = scheme.onSurfaceVariant,
        )
        val chevron = scheme.onSurfaceVariant
        val chevronPath = remember { androidx.compose.ui.graphics.Path() }
        Canvas(modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = rotation }) {
            val w = size.width
            val h = size.height
            chevronPath.reset()
            chevronPath.moveTo(w * 0.25f, h * 0.38f)
            chevronPath.lineTo(w * 0.5f, h * 0.62f)
            chevronPath.lineTo(w * 0.75f, h * 0.38f)
            drawPath(chevronPath, chevron, style = Stroke(1.6f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** 三步都做完：头像踩在按钮上，和概览页一样。 */
@Composable
private fun AllSetCard(targetLabel: String, onEnter: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                "$targetLabel 的加载器装好了。完全重启游戏后，会看到游戏内的悬浮窗。",
                Modifier.weight(1f).padding(bottom = 18.dp),
                style = MaterialTheme.typography.bodyLarge,
            )
            Image(
                bitmap = ImageBitmap.imageResource(R.drawable.toys_mascot),
                contentDescription = null,
                // 原图 16×16，按整数倍放大并保持像素边缘。
                filterQuality = FilterQuality.None,
                modifier = Modifier.padding(end = 10.dp).size(80.dp),
            )
        }
        ToysPrimaryButton("进入应用", onEnter)
    }
}

@Composable
private fun TargetAction(
    repository: InstalledAppRepository,
    targetLabel: String,
    gamePackage: String,
    reopened: Boolean,
    onSelect: (String) -> Unit,
    onConfirm: () -> Unit,
    anchor: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // 清单本身在滚动，应用列表给个固定高度，在里面单独滚；首次安装引导缺少应用列表权限时主动申请。
        TargetAppList(
            repository = repository,
            currentPackage = gamePackage,
            onSelect = onSelect,
            modifier = Modifier.fillMaxWidth().height(340.dp),
            autoRequestPermission = true,
        )
        if (!AndroidPaths.isGamePackage(gamePackage)) Text(
            "这个应用不在已知的渠道服里，确认它真的是吉星派对再继续。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        ToysPrimaryButton(if (reopened) "改好了" else "就用「$targetLabel」", onConfirm, anchor)
    }
}

@Composable
private fun PrivilegeAction(
    mode: String,
    granted: Boolean,
    onModeChanged: (String) -> Unit,
    onOpenWireless: () -> Unit,
    onGrantShizuku: () -> Unit,
    onRecheckRoot: () -> Unit,
    anchor: Modifier,
) {
    val options = remember {
        if (WirelessShellManager.isSupported()) {
            listOf(AppSettings.PrivilegeWireless, AppSettings.PrivilegeShizuku, AppSettings.PrivilegeRoot)
        } else {
            listOf(AppSettings.PrivilegeShizuku, AppSettings.PrivilegeRoot)
        }
    }
    val effectiveMode = if (mode in options) mode else AppSettings.PrivilegeShizuku
    val wireless = effectiveMode == AppSettings.PrivilegeWireless
    val root = effectiveMode == AppSettings.PrivilegeRoot
    val paired = WirelessShellManager.isPaired()
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SlidingPillSegmentedRow(
            options = options,
            selected = effectiveMode,
            onSelect = onModeChanged,
            modifier = Modifier.fillMaxWidth(),
        ) { option, _ ->
            Text(
                when (option) {
                    AppSettings.PrivilegeWireless -> "内置"
                    AppSettings.PrivilegeRoot -> "Root"
                    else -> "Shizuku"
                },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
        RollingReel(
            targetState = effectiveMode to granted,
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopStart,
            label = "onboarding-priv-desc",
        ) { (current, ready) ->
            Text(
                when {
                    ready -> "已就绪。"
                    current == AppSettings.PrivilegeWireless ->
                        "推荐。不用另外装应用，全程有提示，大约两分钟。"
                    current == AppSettings.PrivilegeRoot ->
                        "手机已经 Root 时用这个，不需要 Shizuku。"
                    else ->
                        "先安装并启动 Shizuku，再回到这里授权。" +
                            if (WirelessShellManager.isSupported()) "" else "（内置授权要 Android 11 以上，这台手机用不了。）"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!granted) {
            val primaryLabel = when {
                wireless -> if (paired) "启动内置授权" else "开始授权"
                root -> "检测 Root"
                else -> "授权 Shizuku"
            }
            ToysPrimaryButton(
                primaryLabel,
                {
                    when {
                        wireless -> onOpenWireless()
                        root -> onRecheckRoot()
                        else -> onGrantShizuku()
                    }
                },
                anchor,
            )
        }
        if (!root && !wireless && !granted) ToysPillButton("下载 Shizuku", {
            try {
                uriHandler.openUri(ShizukuDownload)
            } catch (_: Exception) {
                Snackbars.show("没能打开浏览器，请自己访问 $ShizukuDownload")
            }
        }, tonal = false)
    }
}

private const val ShizukuDownload = "https://shizuku.rikka.app/zh-hans/download/"

@Composable
private fun InstallAction(
    targetLabel: String,
    granted: Boolean,
    checking: Boolean,
    targetConfirmed: Boolean,
    installed: Boolean,
    installing: Boolean,
    onInstall: () -> Unit,
    anchor: Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            when {
                checking -> "正在检查「$targetLabel」里有没有加载器…"
                !targetConfirmed -> "先完成「选择目标游戏」。"
                !granted -> "先完成「授权访问」。"
                installed -> "「$targetLabel」里已经有加载器了，也可以重装一遍。"
                else -> "会装到「$targetLabel」。安装时会先自动关闭游戏。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ToysPrimaryButton(
            if (installed) "重新安装" else "安装加载器",
            onInstall,
            anchor,
            enabled = targetConfirmed && granted && !installing && !checking,
        )
    }
}

/** 文字换内容时上下轻轻交叉淡入（原版的 contentKey 过渡）；减少动画时直接换。 */
@Composable
private fun SwapText(text: String, reducedMotion: Boolean, content: @Composable (String) -> Unit) {
    if (reducedMotion) {
        content(text)
        return
    }
    RollingReel(
        targetState = text,
        contentAlignment = Alignment.TopStart,
        label = "swap-text",
    ) { content(it) }
}
