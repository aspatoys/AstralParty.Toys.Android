package com.hiynet.aspatoys.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.data.updates.GitHubUpdates
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.shake

@Composable
fun UpdateAutomation() {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updates.foreground(true)
            if (event == Lifecycle.Event.ON_PAUSE) updates.foreground(false)
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) updates.foreground(true)
        onDispose { lifecycle.removeObserver(observer); updates.foreground(false) }
    }
}

@Composable
fun UpdateSettings() {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val uri = LocalUriHandler.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var custom by remember { mutableStateOf(updates.customMirror) }
    var error by remember { mutableStateOf("") }
    var errorCount by remember { mutableIntStateOf(0) }
    Text("软件更新", style = MaterialTheme.typography.titleLarge)
    Text("当前 ${BuildConfig.VERSION_NAME} · ${updates.appRelease?.version?.let { "GitHub 最新 $it" } ?: "尚未检查"}")
    StatusCrossfade(updates.appStatus, LocalTextStyle.current)
    if (updates.appBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !updates.appBusy, onClick = { updates.checkApp() }) { Text("检查更新") }
        OutlinedButton(enabled = !updates.appBusy && updates.appRelease?.let { GitHubUpdates.newer(it.version, BuildConfig.VERSION_NAME) } == true,
            onClick = {
                val version = updates.appRelease?.version.orEmpty()
                Operations.runUpdateTask(
                    "下载软件更新 $version",
                    onCancel = updates::cancelApp,
                    notStarted = "没有开始：已经是最新版本，或者正在检查 / 下载。",
                ) { listener -> updates.downloadApp(listener) }
            }) { Text("下载更新") }
        Button(enabled = updates.ready && !updates.appBusy, onClick = { updates.installApp() }) { Text("安装更新") }
        if (updates.appBusy) TextButton(onClick = { updates.cancelApp() }) { Text("取消下载 / 检查") }
    }
    Text("安装会交给 Android 系统确认。首次安装更新需允许本应用安装未知来源应用；不会卸载旧版或清空数据。")
    UpdateToggle("自动检查更新", "每次打开应用时后台检查", updates.autoCheck) { updates.preference("autoCheck", it) }
    UpdateToggle("自动下载更新", "发现新版本后下载并校验 APK", updates.autoDownload) { updates.preference("autoDownload", it) }
    UpdateToggle("自动打开安装", "下载完成且应用在前台时打开系统安装界面", updates.autoInstall) { updates.preference("autoInstall", it) }
    TextButton(onClick = {
        val url = if (updates.mirrorType == "cnb")
            "https://cnb.cool/${GitHubUpdates.CNB_ORG}/${GitHubUpdates.APP_REPO.substringAfter('/')}/-/releases/latest"
        else
            "https://github.com/${GitHubUpdates.APP_REPO}/releases/latest"
        uri.openUri(url)
    }) { Text(if (updates.mirrorType == "cnb") "CNB / 更新日志" else "GitHub / 更新日志") }
    updates.appRelease?.notes?.takeIf(String::isNotBlank)?.let { Text(it.take(12_000), style = MaterialTheme.typography.bodySmall) }
    HorizontalDivider()
    Text("更新下载源", style = MaterialTheme.typography.titleMedium)
    Text("与 Win 版相同的下载源选项，供软件和加载器更新共用。国内推荐 CNB 镜像。")
    // 四个预设源改成滑动胶囊分段器（demo-05）；用自定义镜像时四项都不选中，胶囊淡出。
    val mirrors = listOf("cnb" to "CNB 镜像", "direct" to "GitHub 直连", "gh-proxy" to "gh-proxy.com", "ghfast" to "ghfast.top")
    SlidingPillSegmentedRow(
        options = mirrors.map { it.first },
        selected = updates.mirrorType,
        onSelect = { type -> updates.mirror(type, updates.customMirror); error = "" },
        enabled = !updates.appBusy && !updates.loaderBusy,
        equalWidth = false,
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) { type, _ ->
        Text(mirrors.first { it.first == type }.second, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
    val applyCustomMirror: () -> Unit = {
        runCatching {
            require(validServerPrefix(custom, mirror = true)) { "请输入 HTTPS 镜像前缀，不含账号、查询参数或片段。" }
            updates.mirror("custom", custom)
        }.onSuccess { error = "" }.onFailure {
            error = it.message.orEmpty().ifEmpty { "镜像地址无效。" }
            errorCount++
        }
    }
    OutlinedTextField(
        custom,
        { custom = it; error = "" },
        label = { Text("自定义 HTTPS 镜像前缀") },
        modifier = Modifier.fillMaxWidth().shake(errorCount),
        singleLine = true,
        isError = error.isNotEmpty(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            applyCustomMirror()
            focusManager.clearFocus()
            keyboardController?.hide()
        }),
        enabled = !updates.appBusy && !updates.loaderBusy,
    )
    ErrorCapsule(error.ifEmpty { null })
    OutlinedButton(enabled = !updates.appBusy && !updates.loaderBusy, onClick = applyCustomMirror) {
        Text("使用自定义镜像")
    }
}

@Composable
private fun UpdateToggle(title: String, detail: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .toggleable(value = value, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) { Text(title); Text(detail, style = MaterialTheme.typography.bodySmall) }
        Switch(checked = value, onCheckedChange = null)
    }
}

@Composable
fun LoaderUpdateCard(onUpdated: () -> Unit, enabled: Boolean = true, actions: @Composable ColumnScope.() -> Unit = {}) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val uri = LocalUriHandler.current
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { updates.refreshInstalled() }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("CesiumLoader", style = MaterialTheme.typography.titleMedium)
            Text("已装 ${updates.installedLoader.ifBlank { "版本未知" }} · ${updates.loaderRelease?.let { "GitHub 最新 ${it.version}" } ?: "尚未检查"}")
            StatusCrossfade(updates.loaderStatus, MaterialTheme.typography.bodySmall)
            if (updates.loaderBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = enabled && !updates.loaderBusy, onClick = { updates.checkLoader() }) { Text("检查 GitHub 最新版") }
                // 每页一个主按钮：GitHub 上确实有比已装版本新的才算主按钮，否则和别的按钮一样是线框。
                val newer = updates.loaderRelease?.let { release ->
                    updates.installedLoader.isNotBlank() && GitHubUpdates.newer(release.version, updates.installedLoader)
                } == true
                EmphasisButton(primary = newer, enabled = enabled && !updates.loaderBusy && updates.loaderRelease != null, onClick = { confirm = true }) {
                    Text(updates.loaderRelease?.let { "更新到 ${it.version}" } ?: "从 GitHub 更新")
                }
                TextButton(onClick = {
                    val url = if (updates.mirrorType == "cnb")
                        "https://cnb.cool/${GitHubUpdates.CNB_ORG}/${GitHubUpdates.LOADER_REPO.substringAfter('/')}/-/releases/latest"
                    else
                        "https://github.com/${GitHubUpdates.LOADER_REPO}/releases/latest"
                    uri.openUri(url)
                }) { Text(if (updates.mirrorType == "cnb") "CNB" else "GitHub") }
                if (updates.loaderBusy) TextButton(onClick = { updates.cancelLoader() }) { Text("取消下载") }
            }
            Text("更新时自动同步安卓悬浮窗、变速和自由相机；官方包中的同名模组不会覆盖它们。", style = MaterialTheme.typography.bodySmall)
            actions()
        }
    }
    if (confirm) {
        val version = updates.loaderRelease?.version.orEmpty()
        ConfirmDialog(
            title = "更新加载器到 $version？",
            lines = listOf(
                "从 GitHub 下载并更新官方 SDK 和模组。",
                "保留 Android 引导、游戏注入和现有配置。",
                "请先完全退出游戏，完成后重启游戏生效。",
            ),
            confirmLabel = "已退出游戏，开始更新",
            onConfirm = {
                confirm = false
                if (enabled) {
                    Operations.runUpdateTask("更新加载器到 $version", onCancel = updates::cancelLoader) { listener ->
                        updates.updateLoader(listener, onUpdated)
                    }
                }
            },
            onDismiss = { confirm = false },
        )
    }
}

/**
 * 更新状态文字的态变过渡（demo-10）：换了一个阶段（检查中 → 最新 / 失败…）时新文字从下方滚入、旧文字上移淡出，
 * 失败类状态同时渐变成错误色。只有数字在变的进度（下载 37% → 38%）按同一阶段原地更新，不反复滚动。
 */
@Composable
private fun StatusCrossfade(text: String, style: TextStyle) {
    val reducedMotion = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val color by animateColorAsState(
        targetValue = if ("失败" in text) scheme.error else scheme.onSurface,
        animationSpec = tween(ToysMotion.Enter),
        label = "update-status-tone",
    )
    AnimatedContent(
        targetState = text,
        contentKey = { it.filterNot(Char::isDigit) },
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(ToysMotion.Fast)).togetherWith(fadeOut(tween(ToysMotion.Fast)))
            } else {
                (slideInVertically(StatusSpring) { it / 2 } + fadeIn(tween(ToysMotion.Enter)))
                    .togetherWith(slideOutVertically(StatusSpring) { -it / 2 } + fadeOut(tween(ToysMotion.Fast)))
            }.using(SizeTransform(clip = false))
        },
        label = "update-status",
    ) { shown ->
        Text(shown, style = style, color = color)
    }
}

/** 状态文字滚动（demo-10 月份滚轮：500 / 36 / m.72）。 */
private val StatusSpring = MotionSprings.Digit.spec(IntOffset.VisibilityThreshold)
