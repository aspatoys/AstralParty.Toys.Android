package com.hiynet.aspatoys.ui.loader

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.wireless.DeveloperOptionsGuides
import com.hiynet.aspatoys.installer.wireless.LocalNetworkPermission
import com.hiynet.aspatoys.installer.wireless.PairRoute
import com.hiynet.aspatoys.installer.wireless.PairingCodeLength
import com.hiynet.aspatoys.installer.wireless.SystemPages
import com.hiynet.aspatoys.installer.wireless.WirelessDiscovery
import com.hiynet.aspatoys.installer.wireless.WirelessPairingService
import com.hiynet.aspatoys.installer.wireless.WirelessRecovery
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import com.hiynet.aspatoys.installer.wireless.WirelessStep
import com.hiynet.aspatoys.installer.wireless.inspectWireless
import com.hiynet.aspatoys.installer.wireless.missingWirelessPermissions
import com.hiynet.aspatoys.installer.wireless.pairProgress
import com.hiynet.aspatoys.installer.wireless.pairRoute
import com.hiynet.aspatoys.installer.wireless.parsePort
import com.hiynet.aspatoys.installer.wireless.wirelessPageHint
import com.hiynet.aspatoys.installer.wireless.wirelessStep
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.Toasts
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysBottomSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** 启动成功后，让人看清「已经授权好了」再收起。 */
private const val ReadyMillis = 1100L

/** 手机状态多久看一眼。用户在分屏的另一边操作时，这边也要跟着变。 */
private const val EnvironmentPollMillis = 1200L

/**
 * 内置授权向导：一次只摆出现在要做的那一步，做完自己往下走。
 *
 * 现在是哪一步由 [wirelessStep] 按手机的真实状态决定，这里只负责收集输入、跳系统页面和展示。
 * 打开期间一直在找无线调试的端口；已经配对过的手机，端口一出现就自动接上。
 *
 * @param autoStart 已经配对过时，打开就直接启动。
 * @param onSwitchMode 用户要改用 Shizuku 或 Root，参数是 [AppSettings] 里的模式名。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WirelessSetupSheet(
    autoStart: Boolean,
    onReady: () -> Unit,
    onSwitchMode: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val currentOnReady by rememberUpdatedState(onReady)
    val manager = WirelessShellManager
    @Suppress("UNUSED_VARIABLE")
    val version = manager.stateVersion

    val environment by produceState(inspectWireless(context), context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = withContext(Dispatchers.IO) { inspectWireless(context) }
                manager.refresh()
                delay(EnvironmentPollMillis)
            }
        }
    }
    val paired = manager.isPaired()
    val alive = manager.alive
    val busy = manager.busy
    val failure = manager.failure
    val pairingPort = manager.pairingPort
    val connectPort = manager.connectPort

    var skipped by remember { mutableStateOf(emptySet<WirelessStep>()) }
    var chosenRoute by rememberSaveable { mutableStateOf<PairRoute?>(null) }
    var notificationsRefused by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var pairPort by remember { mutableStateOf("") }
    var debugPort by remember { mutableStateOf("") }
    var askDebugPort by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    // 换成分屏会触发配置变化，读一下 LocalConfiguration 才会跟着重算。
    val splitScreen = LocalConfiguration.current.let { (context as? Activity)?.isInMultiWindowMode == true }
    val step = wirelessStep(
        env = environment,
        paired = paired,
        alive = alive,
        // 有的系统关着开关也会广播连接端口，读得到开关时以开关为准。
        discovered = pairingPort != null || (connectPort != null && environment.wirelessDebugging != false),
        skipped = skipped,
    )
    val route = pairRoute(chosenRoute, environment.notifications, notificationsRefused, splitScreen)

    DisposableEffect(context, alive) {
        val owner = Any()
        if (!alive) WirelessDiscovery.acquire(context, owner)
        onDispose { WirelessDiscovery.release(owner) }
    }
    LaunchedEffect(environment.localNetwork, alive) {
        if (!alive && environment.localNetwork && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && manager.connectPort == null) {
            WirelessDiscovery.restart(context)
        }
    }
    LaunchedEffect(pairingPort) { if (pairingPort != null) pairPort = pairingPort.toString() }
    LaunchedEffect(connectPort) { if (connectPort != null) debugPort = connectPort.toString() }

    // 打开时就已经授权好了，说明是进来看看或改选项的，不要自己收起。
    val aliveAtOpen = remember { manager.isAlive() }
    LaunchedEffect(alive, busy) {
        if (alive && !busy && !aliveAtOpen) {
            WirelessPairingService.stop(context)
            if (manager.needsOfflineAdvice || manager.restoreFailed) return@LaunchedEffect
            delay(ReadyMillis)
            currentOnReady()
        }
    }

    var afterPermissions by remember { mutableStateOf<(() -> Unit)?>(null) }
    val requestPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.POST_NOTIFICATIONS] == false) notificationsRefused = true
        if (result[LocalNetworkPermission] == true) WirelessDiscovery.restart(context)
        val next = afterPermissions
        afterPermissions = null
        next?.invoke()
    }

    /** 缺什么权限先申请；给不给都会继续，没给就走不需要它的那条路。 */
    fun withPermissions(notifications: Boolean, next: () -> Unit) {
        val missing = missingWirelessPermissions(context, notifications)
        if (missing.isEmpty()) {
            next()
        } else {
            afterPermissions = next
            requestPermissions.launch(missing.toTypedArray())
        }
    }

    fun start() = withPermissions(notifications = false) { manager.start() }

    fun openDebuggingPage() {
        manager.expectManualDebugging()
        // 没有通知权限也要启动：应用退到后台后靠它继续找端口。
        WirelessPairingService.start(context)
        val page = SystemPages.openWirelessDebugging(context, keepWindow = pairingPort != null)
        wirelessPageHint(page)?.let { Toasts.show(context, it) }
    }

    fun openDebugging() {
        val viaNotification = step == WirelessStep.PAIR && route == PairRoute.NOTIFICATION
        withPermissions(notifications = viaNotification) {
            // 刚被拒绝，或者在系统里关掉了通知：留在这里，换成应用里直接填的做法。
            if (viaNotification && !inspectWireless(context).notifications) notificationsRefused = true
            else openDebuggingPage()
        }
    }

    fun pair() {
        manager.pair(parsePort(pairPort), code)
    }

    fun recover(action: WirelessRecovery) {
        when (action) {
            WirelessRecovery.RETRY -> when {
                paired -> start()
                code.length == PairingCodeLength && parsePort(pairPort) != null -> pair()
                else -> manager.clearFailure()
            }
            WirelessRecovery.REENTER_CODE -> {
                code = ""
                if (route == PairRoute.NOTIFICATION) openDebugging() else manager.clearFailure()
            }
            WirelessRecovery.ENTER_PORT -> {
                askDebugPort = true
                manager.clearFailure()
            }
            WirelessRecovery.OPEN_WIRELESS_DEBUGGING -> openDebugging()
            WirelessRecovery.RESET_PAIRING -> {
                code = ""
                manager.resetPairing()
            }
            WirelessRecovery.CONNECT_WIFI -> SystemPages.openWifi(context)
            WirelessRecovery.SWITCH_CHANNEL -> onSwitchMode(AppSettings.PrivilegeShizuku)
        }
    }

    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(step) {
        if (step == WirelessStep.START && autoStart && manager.automaticStartAllowed && !autoStarted && !manager.busy) {
            autoStarted = true
            start()
        }
    }

    fun close() {
        WirelessPairingService.stop(context)
        manager.abandonSetup()
        onDismiss()
    }

    val scroll = rememberScrollState()
    // 错误写在最上面；半屏里用户多半正停在下面的输入框，滚回去才看得到。
    LaunchedEffect(failure) { if (failure != null) scroll.animateScrollTo(0) }

    ToysBottomSheet(
        onDismissRequest = ::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        // 整页一起滚动：横屏、分屏或键盘弹出时高度很小，固定住任何一块都会把别的挤没。
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(scroll)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            WirelessSetupHeader(step)
            WirelessFailureCard(failure.takeIf { !busy && step != WirelessStep.READY }, onRecover = ::recover)
            when (step) {
                WirelessStep.UNSUPPORTED -> UnsupportedStep(onSwitchMode)
                WirelessStep.WIFI -> WifiStep(
                    onConnect = { if (!SystemPages.openWifi(context)) Toasts.show(context, "打不开系统设置，请自己去连接 Wi-Fi。") },
                    onSkip = { skipped = skipped + WirelessStep.WIFI },
                )
                WirelessStep.DEVELOPER_OPTIONS -> DeveloperOptionsStep(
                    guide = remember { DeveloperOptionsGuides.of(Build.MANUFACTURER.orEmpty(), Build.BRAND.orEmpty()) },
                    onOpen = { wirelessPageHintForAbout(SystemPages.openAboutPhone(context))?.let { Toasts.show(context, it) } },
                    onSkip = { skipped = skipped + WirelessStep.DEVELOPER_OPTIONS },
                )
                WirelessStep.PAIR -> PairStep(
                    route = route,
                    onRoute = {
                        // 之前拒绝过也允许重新选通知栏，点按钮时会再申请一次。
                        if (it == PairRoute.NOTIFICATION) notificationsRefused = false
                        chosenRoute = it
                    },
                    progress = pairProgress(environment.wirelessDebugging, connectPort, pairingPort),
                    busyText = manager.statusText.takeIf { busy },
                    notificationsRefused = notificationsRefused && !environment.notifications,
                    onNotificationSettings = { SystemPages.openNotificationSettings(context) },
                    splitScreen = splitScreen,
                    code = code,
                    onCode = {
                        code = it
                        if (failure != null) manager.clearFailure()
                    },
                    port = pairPort,
                    onPort = { pairPort = it },
                    portFound = pairingPort != null && parsePort(pairPort) == pairingPort,
                    onOpenDebugging = ::openDebugging,
                    onPair = ::pair,
                )
                WirelessStep.START -> StartStep(
                    busyText = manager.statusText.takeIf { busy },
                    automatic = environment.canToggleDebugging && manager.autoEnableWirelessDebugging,
                    debuggingOn = connectPort != null || environment.wirelessDebugging == true,
                    askPort = askDebugPort,
                    onAskPort = { askDebugPort = it },
                    port = debugPort,
                    onPort = { debugPort = it },
                    onStart = ::start,
                    onOpenDebugging = ::openDebugging,
                    onConnect = { manager.connect(parsePort(debugPort)) },
                )
                WirelessStep.READY -> ReadyStep(
                    offlineAdvice = manager.needsOfflineAdvice,
                    restoreFailed = manager.restoreFailed,
                    onDeveloperOptions = {
                        if (!SystemPages.openDeveloperOptions(context)) Toasts.show(context, "请在设置里搜索「开发者选项」。")
                    },
                    onDone = { if (aliveAtOpen) close() else currentOnReady() },
                )
            }
            WirelessSetupFooter(
                manageable = paired || alive,
                running = alive,
                enabled = !busy,
                showAlternatives = step != WirelessStep.READY && step != WirelessStep.UNSUPPORTED,
                onStop = { manager.stopDaemon() },
                onReset = { confirmReset = true },
                onSwitchMode = onSwitchMode,
            )
        }
    }

    if (manager.choosingDebugging) {
        ToysAlertDialog(
            onDismissRequest = { manager.resolveDebugging(false) },
            title = { Text("现在关闭无线调试？") },
            text = {
                Text("应用刚临时打开了无线调试。未确认 USB 调试已开启，关闭无线调试或断开 Wi-Fi 可能中断授权。仅在可信网络上保留无线调试。取消或 60 秒未选择会关闭并复查。")
            },
            confirmButton = { TextButton(onClick = { manager.resolveDebugging(false) }) { Text("关闭并复查") } },
            dismissButton = { TextButton(onClick = { manager.resolveDebugging(true) }) { Text("这次保留") } },
        )
    }

    if (confirmReset) {
        ConfirmDialog(
            title = "重新配对？",
            lines = listOf("会停掉内置授权，并忘记这次的配对。", "之后要再填一次配对码。模组和配置都不受影响。"),
            confirmLabel = "重新配对",
            onConfirm = {
                confirmReset = false
                code = ""
                manager.resetPairing()
                Snackbars.show("已清除配对，按提示重新做一次就好")
            },
            onDismiss = { confirmReset = false },
        )
    }
}
