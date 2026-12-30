package com.hiynet.aspatoys.ui.loader

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.wireless.DeveloperOptionsGuide
import com.hiynet.aspatoys.installer.wireless.DeveloperOptionsGuides
import com.hiynet.aspatoys.installer.wireless.PairProgress
import com.hiynet.aspatoys.installer.wireless.PairRoute
import com.hiynet.aspatoys.installer.wireless.PairingCodeLength
import com.hiynet.aspatoys.installer.wireless.SystemPage
import com.hiynet.aspatoys.installer.wireless.WirelessFailure
import com.hiynet.aspatoys.installer.wireless.WirelessFailureKind
import com.hiynet.aspatoys.installer.wireless.WirelessPhaseCount
import com.hiynet.aspatoys.installer.wireless.WirelessRecovery
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import com.hiynet.aspatoys.installer.wireless.WirelessStep
import com.hiynet.aspatoys.installer.wireless.digitsOf
import com.hiynet.aspatoys.installer.wireless.parsePort
import com.hiynet.aspatoys.installer.wireless.portInputOf
import com.hiynet.aspatoys.installer.wireless.wirelessPhase
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.motion.MotionDurations
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.motionTween
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysInset

/*
 * 内置授权向导每一步的内容。只管画：状态和动作都由 WirelessSetupSheet 传进来。
 * 每一步的结构固定：标题说现在做什么，中间是怎么做，底下一个主按钮。
 */

private val PhaseLabels = listOf("准备手机", "配对一次", "启动")

private fun stepTitle(step: WirelessStep) = when (step) {
    WirelessStep.UNSUPPORTED -> "这台手机要换个方式"
    WirelessStep.WIFI -> "先连上 Wi-Fi"
    WirelessStep.DEVELOPER_OPTIONS -> "打开「开发者选项」"
    WirelessStep.PAIR -> "和手机配对一次"
    WirelessStep.START -> "启动内置授权"
    WirelessStep.READY -> "已经授权好了"
}

private fun stepIntro(step: WirelessStep) = when (step) {
    WirelessStep.UNSUPPORTED -> "内置授权要 Android 11 或更高版本。改用 Shizuku 或 Root，功能完全一样。"
    WirelessStep.WIFI -> "启动内置授权要用到系统的「无线调试」，先连上 Wi-Fi。"
    WirelessStep.DEVELOPER_OPTIONS -> "手机默认把它藏了起来，点几下就会出现，不影响平时使用。"
    WirelessStep.PAIR -> "只用做这一次，不用另外装应用。"
    WirelessStep.START -> "手机每次重启后要启动一次，不用再配对。"
    WirelessStep.READY -> "日常使用通过本机通信。手机重启或系统停止调试服务后，回概览页再启动一次。"
}

/** 三段进度、标题和一句说明。 */
@Composable
internal fun WirelessSetupHeader(step: WirelessStep) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (step != WirelessStep.UNSUPPORTED) PhaseBar(wirelessPhase(step))
        RollingReel(step, contentAlignment = Alignment.TopStart, modifier = Modifier.fillMaxWidth(), label = "wireless-step") { shown ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stepTitle(shown), style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                Text(stepIntro(shown), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PhaseBar(current: Int) {
    val scheme = MaterialTheme.colorScheme
    val spoken = if (current >= WirelessPhaseCount) "全部完成" else "第 ${current + 1} 步，共 $WirelessPhaseCount 步：${PhaseLabels[current]}"
    Row(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PhaseLabels.forEachIndexed { index, label ->
            val bar by animateColorAsState(
                if (index <= current) scheme.primary else scheme.rowHighlight, motionTween(MotionDurations.Enter), label = "phase-bar",
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(4.dp).clip(ToysShape.Full).background(bar))
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (index == current) scheme.primary else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 出错时：发生了什么、怎么办、一个能解决它的按钮。 */
@Composable
internal fun WirelessFailureCard(failure: WirelessFailure?, onRecover: (WirelessRecovery) -> Unit) {
    // 收起的过程中仍显示原来的内容。
    var last by remember { mutableStateOf(failure) }
    if (failure != null) last = failure
    val shown = last ?: return
    val scheme = MaterialTheme.colorScheme
    MotionExpandable(failure != null) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(ToysShape.Medium)
                .background(scheme.errorContainer)
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(shown.title, style = MaterialTheme.typography.titleSmall, color = scheme.onErrorContainer)
            Text(shown.message, style = MaterialTheme.typography.bodySmall, color = scheme.onErrorContainer)
            ToysPillButton(shown.recovery.label, { onRecover(shown.recovery) }, Modifier.padding(top = 4.dp), enabled = failure != null)
        }
    }
}

/** 带编号的做法。 */
@Composable
private fun GuideSteps(steps: List<String>, note: String? = null) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().toysInset().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.size(22.dp).clip(ToysShape.Full).background(scheme.primaryContainer).clearAndSetSemantics { },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${index + 1}", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimaryContainer)
                }
                Text(step, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

/** 实时进度：[done] 为 false 时转圈，表示还在等或正在做。 */
@Composable
private fun LiveStatus(text: String, done: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 24.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (done) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = scheme.primary)
            else CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        }
        RollingReel(text, modifier = Modifier.weight(1f), label = "wireless-status") {
            Text(it, style = MaterialTheme.typography.labelLarge, color = if (done) scheme.primary else scheme.onSurface)
        }
    }
}

@Composable
internal fun UnsupportedStep(onSwitchMode: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ToysPrimaryButton("改用 Shizuku", { onSwitchMode(AppSettings.PrivilegeShizuku) })
        ToysPillButton("手机已经 Root，改用 Root", { onSwitchMode(AppSettings.PrivilegeRoot) }, tonal = false)
    }
}

@Composable
internal fun WifiStep(onConnect: () -> Unit, onSkip: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "身边没有 Wi-Fi 的话，用另一台手机开个热点也可以。连上后会自动进入下一步。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        ToysPrimaryButton("去连接 Wi-Fi", onConnect)
        ToysPillButton("已经连上了，继续", onSkip, tonal = false)
    }
}

@Composable
internal fun DeveloperOptionsStep(guide: DeveloperOptionsGuide, onOpen: () -> Unit, onSkip: () -> Unit) {
    var others by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GuideSteps(guide.steps)
        ToysGroup {
            ToysExpandableRow("步骤和手机对不上？", others, { others = it }, subtitle = "看看其他品牌的位置") {
                Column(
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    DeveloperOptionsGuides.all.filter { it != guide }.forEach {
                        Column {
                            Text(it.brand, style = MaterialTheme.typography.labelMedium)
                            Text(
                                "${it.find}，连续点「${it.tap}」7 次",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        ToysPrimaryButton("打开手机信息页", onOpen)
        ToysPillButton("已经打开了，继续", onSkip, tonal = false)
    }
}

/** 没能直接打开「关于手机」时补的那句话。 */
internal fun wirelessPageHintForAbout(page: SystemPage): String? = when (page) {
    SystemPage.SETTINGS -> "在系统设置里往下找「关于手机」。"
    SystemPage.NONE -> "打不开系统设置，请自己进「设置」，找到「关于手机」。"
    else -> null
}

@Composable
internal fun PairStep(
    route: PairRoute,
    onRoute: (PairRoute) -> Unit,
    progress: PairProgress,
    busyText: String?,
    notificationsRefused: Boolean,
    onNotificationSettings: () -> Unit,
    splitScreen: Boolean,
    code: String,
    onCode: (String) -> Unit,
    port: String,
    onPort: (String) -> Unit,
    portFound: Boolean,
    onOpenDebugging: () -> Unit,
    onPair: () -> Unit,
) {
    val busy = busyText != null
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SlidingPillSegmentedRow(
            options = PairRoute.entries,
            selected = route,
            onSelect = onRoute,
            enabled = !busy,
            onPanel = true,
            modifier = Modifier.fillMaxWidth(),
        ) { option, _ ->
            Text(
                if (option == PairRoute.NOTIFICATION) "在通知里填" else "分屏在这里填",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
        MotionExpandable(notificationsRefused) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "没有通知权限，改成在这里填，一样能完成。",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ToysPillButton("开启通知", onNotificationSettings, tonal = false)
            }
        }
        LiveStatus(
            busyText ?: when (progress) {
                PairProgress.SWITCH_OFF -> "等你打开「无线调试」"
                PairProgress.WINDOW_CLOSED -> "已经打开，再点「使用配对码配对设备」"
                PairProgress.WINDOW_OPEN ->
                    if (route == PairRoute.NOTIFICATION) "找到配对码了，下拉通知栏填 6 位数字" else "找到配对码窗口了，填 6 位数字就行"
            },
            done = !busy && progress == PairProgress.WINDOW_OPEN,
        )
        if (route == PairRoute.NOTIFICATION) {
            GuideSteps(
                listOf(
                    "点下面的按钮，在打开的页面里把「无线调试」开关打开",
                    "点「使用配对码配对设备」，屏幕上会出现 6 位数字，窗口先别关",
                    "记住数字，从屏幕顶部往下拉，在通知里点「输入配对码」，填好发送",
                ),
                note = "如果停在「开发者选项」，顺手把「USB 调试」打开（不用插线，断 Wi-Fi 用流量也能保持授权），再往下点「无线调试」文字进去。",
            )
            ToysPrimaryButton(if (busy) "正在处理…" else "去打开无线调试", onOpenDebugging, enabled = !busy)
        } else {
            InAppPairing(
                splitScreen, code, onCode, port, onPort, portFound, busy,
                windowOpen = progress == PairProgress.WINDOW_OPEN, onOpenDebugging, onPair,
            )
        }
    }
}

@Composable
private fun InAppPairing(
    splitScreen: Boolean,
    code: String,
    onCode: (String) -> Unit,
    port: String,
    onPort: (String) -> Unit,
    portFound: Boolean,
    busy: Boolean,
    windowOpen: Boolean,
    onOpenDebugging: () -> Unit,
    onPair: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    // 窗口一出现就可以直接打字；还没出现时不抢焦点，免得键盘挡住步骤。
    LaunchedEffect(windowOpen) { if (windowOpen && code.isEmpty()) runCatching { focus.requestFocus() } }
    val ready = code.length == PairingCodeLength && parsePort(port) != null
    // 窗口都打开了，前面的步骤就算做完，收起来把地方让给输入框：分屏时只有半屏高。
    MotionExpandable(!windowOpen) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            GuideSteps(
                listOfNotNull(
                    "把这个应用切成分屏或小窗，让它和系统设置同时看得到".takeIf { !splitScreen },
                    "打开「无线调试」，再点「使用配对码配对设备」",
                    "窗口别关，把里面的 6 位数字填到下面",
                ),
                note = "如果停在「开发者选项」，顺手把「USB 调试」打开（不用插线，断 Wi-Fi 用流量也能保持授权），再往下进「无线调试」。",
            )
            ToysPillButton("打开无线调试", onOpenDebugging, enabled = !busy)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("6 位配对码", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PairingCodeField(code, onCode, onDone = { if (ready) onPair() }, enabled = !busy, modifier = Modifier.focusRequester(focus))
    }
    PortField(
        value = port,
        onValueChange = onPort,
        label = "端口",
        help = when {
            portFound -> "已经自动填好，不用改。"
            // 码都填完了端口还空着，说明窗口开着但没找到。
            code.length == PairingCodeLength && parsePort(port) == null -> "没能自动填上。看配对码窗口里的「IP 地址和端口」，把冒号后面的数字填进来。"
            else -> "一般会自动填好。填不上时，看窗口里「IP 地址和端口」冒号后面的数字。"
        },
        enabled = !busy,
        onDone = { if (ready) onPair() },
    )
    ToysPrimaryButton(if (busy) "正在处理…" else "完成配对", onPair, enabled = ready && !busy)
}

@Composable
internal fun StartStep(
    busyText: String?,
    automatic: Boolean,
    debuggingOn: Boolean,
    askPort: Boolean,
    onAskPort: (Boolean) -> Unit,
    port: String,
    onPort: (String) -> Unit,
    onStart: () -> Unit,
    onOpenDebugging: () -> Unit,
    onConnect: () -> Unit,
) {
    val busy = busyText != null
    val oneTap = automatic || debuggingOn
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            busyText != null -> LiveStatus(busyText, done = false)
            oneTap -> Text(
                "点一下就好，几秒钟完成。",
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> {
                LiveStatus("等你打开「无线调试」，打开后会自动接上", done = false)
                GuideSteps(
                    listOf("点下面的按钮，在打开的页面里把「无线调试」开关打开", "回到这里，不用填配对码"),
                    note = "如果停在「开发者选项」，往下找到「无线调试」，打开右边的开关。",
                )
            }
        }
        if (oneTap || busy) ToysPrimaryButton(if (busy) "正在启动…" else "启动", onStart, enabled = !busy)
        else ToysPrimaryButton("打开无线调试", onOpenDebugging)
        if (automatic && !debuggingOn && !busy) ToysPillButton("启动不了？自己打开无线调试", onOpenDebugging, tonal = false)
        ToysGroup {
            ToysExpandableRow("自己填端口", askPort, onAskPort, subtitle = "一直接不上时用") {
                Column(
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PortField(
                        value = port,
                        onValueChange = onPort,
                        label = "无线调试端口",
                        help = "在「无线调试」页里找到「IP 地址和端口」，填冒号后面的数字。",
                        enabled = !busy,
                        onDone = onConnect,
                    )
                    ToysPillButton("用这个端口启动", onConnect, enabled = !busy && parsePort(port) != null)
                }
            }
        }
    }
}

@Composable
internal fun ReadyStep(offlineAdvice: Boolean, restoreFailed: Boolean, onDeveloperOptions: () -> Unit, onDone: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LiveStatus("内置授权正在运行", done = true)
        if (restoreFailed) {
            Text("系统未确认关闭无线调试。请在开发者选项里检查开关。")
        }
        if (offlineAdvice) {
            Text("断开 Wi-Fi 或关闭无线调试时，部分手机会停止授权。要离线使用，可先手动开启 USB 调试并保持开启，无需接线。只允许可信电脑连接。")
        }
        if (restoreFailed || offlineAdvice) ToysPillButton("去开发者选项", onDeveloperOptions)
        ToysPrimaryButton("完成", onDone)
    }
}

/** 主流程之外的东西：运行选项收起来，换方式的出口一直在。 */
@Composable
internal fun WirelessSetupFooter(
    manageable: Boolean,
    running: Boolean,
    enabled: Boolean,
    showAlternatives: Boolean,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onSwitchMode: (String) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    var auto by remember { mutableStateOf(WirelessShellManager.autoEnableWirelessDebugging) }
    if (manageable) {
        ToysGroup {
            ToysExpandableRow("更多选项", open, { open = it }) {
                ToysSwitchRow(
                    title = "启动时自动打开无线调试",
                    checked = auto,
                    onCheckedChange = {
                        auto = it
                        WirelessShellManager.autoEnableWirelessDebugging = it
                    },
                    subtitle = "只恢复应用自己打开的开关。如果关闭可能中断授权，会先询问。",
                    subtitleMaxLines = 3,
                )
                if (running) ToysRow("停止内置授权", subtitle = "停止后暂时不能装模组，随时可以再启动。", enabled = enabled, onClick = onStop, trailing = {})
                ToysRow("重新配对", subtitle = "忘记这次的配对，从头做一遍。", enabled = enabled, onClick = onReset, trailing = {})
            }
        }
    }
    if (showAlternatives) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "弄不好？改用",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 4.dp),
            )
            ToysPillButton("Shizuku", { onSwitchMode(AppSettings.PrivilegeShizuku) }, tonal = false)
            ToysPillButton("Root", { onSwitchMode(AppSettings.PrivilegeRoot) }, tonal = false)
        }
    }
}

/** 六格配对码。实际只有一个输入框，粘贴「123 456」也认得。 */
@Composable
private fun PairingCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    BasicTextField(
        value = TextFieldValue(value, TextRange(value.length)),
        onValueChange = { next ->
            val digits = digitsOf(next.text).take(PairingCodeLength)
            if (digits != value) onValueChange(digits)
        },
        enabled = enabled,
        singleLine = true,
        interactionSource = interactions,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.widthIn(max = 380.dp).fillMaxWidth().semantics { contentDescription = "6 位配对码" },
    ) { field ->
        Box {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(PairingCodeLength) { index ->
                    CodeCell(value.getOrNull(index), active = focused && index == value.length.coerceAtMost(PairingCodeLength - 1), Modifier.weight(1f))
                }
            }
            // 真正的输入框叠在上面但不显示，长按粘贴仍然可用。
            Box(Modifier.matchParentSize().alpha(0f)) { field() }
        }
    }
}

@Composable
private fun CodeCell(digit: Char?, active: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .height(52.dp)
            .toysInset(ToysShape.Small)
            .border(2.dp, if (active) scheme.primary else Color.Transparent, ToysShape.Small)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(digit?.toString().orEmpty(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    }
}

/** 端口输入框，整段「IP:端口」粘进来也只留端口。 */
@Composable
private fun PortField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    help: String,
    enabled: Boolean,
    onDone: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(portInputOf(it)) },
            supportingText = { Text(help) },
            singleLine = true,
            enabled = enabled,
            shape = ToysShape.Medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(
                onDone = {
                    focus.clearFocus()
                    onDone()
                },
            ),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = scheme.rowHighlight,
                unfocusedContainerColor = scheme.rowHighlight,
                disabledContainerColor = scheme.rowHighlight,
                unfocusedBorderColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
}

@Preview(showBackground = true, name = "配对 · 应用内填写", widthDp = 360)
@Composable
private fun PairStepPreview() {
    AstralPartyToysTheme(dynamicColor = false) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            WirelessSetupHeader(WirelessStep.PAIR)
            WirelessFailureCard(WirelessFailure(WirelessFailureKind.CODE_REJECTED), {})
            PairStep(
                PairRoute.IN_APP, {}, PairProgress.WINDOW_OPEN, null, true, {}, false, "1234", {}, "37123", {}, true, {}, {},
            )
        }
    }
}
