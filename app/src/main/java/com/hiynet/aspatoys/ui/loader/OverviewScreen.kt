package com.hiynet.aspatoys.ui.loader

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.updates.GitHubUpdates
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.installer.FolderPackageResolver
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.RootShell
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.installer.wireless.WirelessFailureKind
import com.hiynet.aspatoys.installer.wireless.WirelessPairingService
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import com.hiynet.aspatoys.ui.components.DevelopersSection
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.rememberDiagnosticExport
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.profiles.ModProfilesController
import com.hiynet.aspatoys.ui.profiles.ProfileStrip
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 概览：一句话说清现在的状态，一个主按钮做下一步（见 [overviewStep]）。
 *
 * 细节都收在下面的分组里：有更新的模组、加载器、访问权限、我的账号、分享诊断日志。
 *
 * @param bottomInset 底栏或键盘占掉的高度，列表从它们下面滚过去。
 */
@Composable
fun OverviewScreen(
    mods: ModsController,
    settings: AppSettings,
    onModeChanged: (String) -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    updateCount: Int = 0,
    onOpenUpdates: () -> Unit = {},
    onUpdateAll: () -> Unit = {},
    onOpenLoader: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    profiles: ModProfilesController? = null,
) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val diagnosticExport = rememberDiagnosticExport(settings)
    val installer = remember(mods.gamePackage) { LoaderInstaller(context.applicationContext, mods.gamePackage) }
    val gamePackage = mods.gamePackage
    val targetLabel = remember(gamePackage) { InstalledAppRepository.appLabel(context, gamePackage) }
    val status = mods.loaderStatus
    // 换模式、授权好了或服务断开都会让它变，读一下才会跟着重组。
    @Suppress("UNUSED_VARIABLE")
    val permissionVersion = ShizukuShell.permissionVersion
    val selectedMode = ShizukuShell.selectedMode()
    val rootMode = selectedMode == AppSettings.PrivilegeRoot
    val wirelessMode = selectedMode == AppSettings.PrivilegeWireless
    @Suppress("UNUSED_VARIABLE")
    val wirelessVersion = WirelessShellManager.stateVersion
    val wirelessPaired = WirelessShellManager.isPaired()
    var showWirelessSetup by remember { mutableStateOf(false) }
    var wirelessAutoStart by remember { mutableStateOf(false) }
    val busy = updates.loaderBusy || Operations.busy || mods.loaderBusy ||
        mods.busyModIds.isNotEmpty() || mods.pendingDeleteIds.isNotEmpty()
    val step = overviewStep(
        status = status,
        rootMode = rootMode,
        enabledMods = mods.installed.count { it.enabled && it.name !in mods.pendingDeleteIds },
        rootError = RootShell.lastError,
        wirelessMode = wirelessMode,
        wirelessPaired = wirelessPaired,
        // 「断开了」标题里已经说过，用默认的说明就好。
        wirelessError = WirelessShellManager.failure?.takeIf { it.kind != WirelessFailureKind.SERVICE_LOST }?.summary,
    )
    LaunchedEffect(Unit) { mods.onEnter() }
    // 内置授权可能随时被系统清掉：停在这一页时隔一会儿看一眼，断了马上换成「启动」。
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(wirelessMode, lifecycle) {
        if (wirelessMode) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                WirelessShellManager.refresh()
                delay(WirelessCheckMillis)
            }
        }
    }

    fun launch() = launchGame(context, gamePackage, targetLabel)?.let { Snackbars.show(it) } ?: Unit
    fun act() {
        when (step.kind) {
            OverviewStep.Kind.READY, OverviewStep.Kind.OPEN_GAME_ONCE -> launch()
            OverviewStep.Kind.START_WIRELESS -> {
                wirelessAutoStart = wirelessPaired
                showWirelessSetup = true
            }
            OverviewStep.Kind.START_SHIZUKU -> openShizuku(context)
            OverviewStep.Kind.AUTHORIZE ->
                if (rootMode) {
                    RootShell.reset()
                    mods.reloadWorkspace()
                } else ShizukuShell.requestPermission()
            OverviewStep.Kind.INSTALL -> mods.runLoader("安装内置加载器 → $targetLabel") { log -> installer.install(log) }
            OverviewStep.Kind.REINJECT -> mods.injectGame(targetLabel)
            OverviewStep.Kind.ENABLE -> mods.runLoader("启用加载器 → $targetLabel") { log -> installer.setEnabled(true, log) }
            OverviewStep.Kind.RECHECK -> mods.reloadWorkspace()
            OverviewStep.Kind.CHECKING -> Unit
        }
    }

    ToysPage(bottomInset, modifier) {
        TargetGame(mods = mods, label = targetLabel, granted = status?.shizukuGranted == true, enabled = !busy, settings = settings)
        Column {
            Hero(
                step = step,
                enabled = !busy && step.kind != OverviewStep.Kind.CHECKING,
                onAction = ::act,
            )
            MotionExpandable(step.canPlayAnyway) {
                Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = ::launch, enabled = !busy) { Text("直接启动游戏") }
                }
            }
            status?.ownershipWarning?.let { MessageBanner(it, modifier = Modifier.padding(top = 16.dp)) }
        }
        ToysGroup {
            OverlayRepairRow(
                // 停用着的悬浮窗不会加载，旧不旧没有影响，不打扰。
                outdated = mods.outdatedOverlay?.takeIf { it.enabled && status?.shizukuGranted == true && status.loaderPayload },
                bundled = mods.bundledOverlayVersion,
                enabled = !busy,
                onRepair = { mods.installOverlay(targetLabel) },
            )
            UpdatesRow(updateCount, enabled = !busy, onOpen = onOpenUpdates, onUpdateAll = onUpdateAll)
            val installed = updates.installedVersionFor(mods.loaderRootPath)
            val newer = updates.loaderRelease?.version?.takeIf { installed.isNotBlank() && GitHubUpdates.newer(it, installed) }
            ToysRow(
                title = "加载器",
                subtitle = newer?.let { "可更新到 $it" },
                icon = R.drawable.ic_customize_patcher,
                value = when {
                    status?.shizukuGranted != true -> null
                    status.loaderPayload -> installed.ifBlank { "版本未知" }
                    else -> "未安装"
                },
                onClick = onOpenLoader,
            )
            AccessRow(
                mode = settings.privilegeMode,
                granted = status?.shizukuGranted,
                enabled = !busy,
                needsAttention = step.kind == OverviewStep.Kind.AUTHORIZE ||
                    step.kind == OverviewStep.Kind.START_SHIZUKU ||
                    step.kind == OverviewStep.Kind.START_WIRELESS,
                onModeChanged = onModeChanged,
                onOpenWireless = {
                    wirelessAutoStart = wirelessPaired && status?.shizukuGranted != true
                    showWirelessSetup = true
                },
                onRecheck = {
                    RootShell.reset()
                    mods.reloadWorkspace()
                },
            )
            ToysRow(title = "我的账号", icon = R.drawable.ic_account_box, onClick = onOpenAccount)
            ToysRow(
                title = "分享诊断日志",
                subtitle = if (diagnosticExport.running) "正在打包…" else null,
                rollingSubtitle = true,
                icon = R.drawable.ic_share,
                enabled = !busy && !diagnosticExport.running,
                onClick = diagnosticExport::start,
            )
        }
        if (profiles != null) ProfileStrip(profiles, enabled = !busy)
        DevelopersSection()
    }

    if (showWirelessSetup) {
        WirelessSetupSheet(
            autoStart = wirelessAutoStart,
            onReady = {
                showWirelessSetup = false
                mods.reloadWorkspace()
            },
            onSwitchMode = {
                showWirelessSetup = false
                WirelessPairingService.stop(context)
                WirelessShellManager.abandonSetup()
                onModeChanged(it)
            },
            onDismiss = { showWirelessSetup = false },
        )
    }
}

/** 状态、头像和主按钮。头像踩在按钮上沿；点「启动游戏」时跳一下。 */
@Composable
private fun Hero(step: OverviewStep, enabled: Boolean, onAction: () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val hop = remember { Animatable(0f) }
    // 往「更就绪」走时文字从下往上滚，出问题时反过来（demo-10）。
    val direction = if (step.needsAttention) -1 else 1
    Box(Modifier.fillMaxWidth().heightIn(min = 150.dp)) {
        Column(
            Modifier.align(Alignment.BottomStart).padding(end = 122.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RollingReel(targetState = step.title, direction = { _, _ -> direction }, label = "overview-title") {
                Text(it, style = MaterialTheme.typography.headlineLarge.onPage())
            }
            RollingReel(targetState = step.detail, direction = { _, _ -> direction }, label = "overview-detail") {
                Text(it, style = MaterialTheme.typography.bodyMedium.onPage(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AnimatedVisibility(
                visible = step.needsAttention,
                enter = if (reducedMotion) fadeIn() else scaleIn(MotionSprings.Bouncy.spec()) + fadeIn(),
                exit = if (reducedMotion) fadeOut() else scaleOut(tween(140)) + fadeOut(tween(140)),
            ) {
                Box(
                    Modifier.size(26.dp).clip(ToysShape.Small).background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("!", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
            Image(
                bitmap = ImageBitmap.imageResource(R.drawable.toys_mascot),
                contentDescription = null,
                // 原图 16×16，放大时保持像素边缘；尺寸取 16 的倍数，每格一样大。
                filterQuality = FilterQuality.None,
                modifier = Modifier.size(96.dp).graphicsLayer { translationY = hop.value * density },
            )
        }
    }
    ToysPrimaryButton(
        text = step.action,
        enabled = enabled,
        onClick = {
            if (step.kind == OverviewStep.Kind.READY && !reducedMotion) scope.launch {
                hop.animateTo(-16f, tween(140))
                hop.animateTo(0f, MotionSprings.Bouncy.spec())
            }
            onAction()
        },
    )
}

/** 升级应用后，游戏里装着的悬浮窗还是旧的：提示重装，换好后自己收起。 */
@Composable
private fun ToysGroupScope.OverlayRepairRow(outdated: ModEntry?, bundled: String, enabled: Boolean, onRepair: () -> Unit) {
    // 收起的过程中仍显示原来的版本。
    var version by remember { mutableStateOf("") }
    if (outdated != null) version = outdated.version
    val group = this
    MotionExpandable(outdated != null) {
        group.ToysRow(
            title = "悬浮窗需要重装",
            key = "overlay",
            subtitle = overlayUpgrade(version, bundled) + "。会先关闭游戏，设置都保留。",
            icon = R.drawable.ic_settings_info,
            trailing = { ToysPillButton("重装", onRepair, enabled = enabled && outdated != null) },
        )
    }
}

@Composable
private fun ToysGroupScope.UpdatesRow(
    count: Int,
    enabled: Boolean,
    onOpen: () -> Unit,
    onUpdateAll: () -> Unit,
) {
    // 更新完数字归零、这一行收起时，仍显示最后那个数字，不闪成 0。
    var shown by remember { mutableStateOf(count) }
    if (count > 0) shown = count
    val group = this
    MotionExpandable(count > 0) {
        group.ToysRow(
            title = "个模组可更新",
            key = "updates",
            leadingTitle = { RollingNumber(shown.toLong(), style = MaterialTheme.typography.titleSmall) },
            icon = R.drawable.ic_nav_mods,
            onClick = onOpen,
            trailing = { ToysPillButton(if (shown > 1) "全部更新" else "更新", onUpdateAll, enabled = enabled && count > 0) },
        )
    }
}

@Composable
private fun ToysGroupScope.AccessRow(
    mode: String,
    granted: Boolean?,
    enabled: Boolean,
    needsAttention: Boolean,
    onModeChanged: (String) -> Unit,
    onOpenWireless: () -> Unit,
    onRecheck: () -> Unit,
) {
    var selected by remember(mode) { mutableStateOf(mode) }
    /** 用户没动过时，只在需要处理权限时自动展开。 */
    var opened by rememberSaveable { mutableStateOf<Boolean?>(null) }
    // 刚授权好就收起来，不用再点一下。
    var wasBlocked by remember { mutableStateOf(granted == false) }
    LaunchedEffect(granted) {
        if (granted == true && wasBlocked) opened = null
        if (granted != null) wasBlocked = !granted
    }
    val options = remember {
        if (WirelessShellManager.isSupported()) {
            listOf(AppSettings.PrivilegeWireless, AppSettings.PrivilegeShizuku, AppSettings.PrivilegeRoot)
        } else {
            listOf(AppSettings.PrivilegeShizuku, AppSettings.PrivilegeRoot)
        }
    }
    val effectiveSelected = if (selected in options) selected else AppSettings.PrivilegeShizuku
    ToysExpandableRow(
        title = "访问权限",
        icon = R.drawable.ic_settings_storage,
        value = when (granted) {
            null -> null
            true -> when (effectiveSelected) {
                AppSettings.PrivilegeRoot -> "Root"
                AppSettings.PrivilegeWireless -> "内置"
                else -> "Shizuku"
            }
            false -> "未就绪"
        },
        expanded = opened ?: needsAttention,
        onExpandedChange = { opened = it },
    ) {
        Column(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SlidingPillSegmentedRow(
                options = options,
                selected = effectiveSelected,
                onPanel = true,
                onSelect = { next ->
                    if (next != selected) {
                        selected = next
                        onModeChanged(next)
                    }
                },
                enabled = enabled,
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
            RollingReel(effectiveSelected, modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopStart, label = "access-mode") { current ->
                Text(
                    when (current) {
                        AppSettings.PrivilegeWireless ->
                            "不用另外装应用，跟着提示配对一次就行。手机重启后点一下启动。"
                        AppSettings.PrivilegeRoot ->
                            "通过 su 直接读写游戏目录，不需要 Shizuku。"
                        else ->
                            "需要先启动 Shizuku 并授权。模组不生效时，可以改用 Root，或用 Root 启动 Shizuku。" +
                                if (WirelessShellManager.isSupported()) "" else "内置授权要 Android 11 以上，这台手机用不了。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (effectiveSelected == AppSettings.PrivilegeWireless) {
                    ToysPillButton(
                        when {
                            granted == true -> "管理"
                            WirelessShellManager.isPaired() -> "启动"
                            else -> "开始授权"
                        },
                        onOpenWireless,
                        enabled = enabled,
                    )
                }
                ToysPillButton("重新检测", onRecheck, enabled = enabled, tonal = effectiveSelected != AppSettings.PrivilegeWireless)
            }
        }
    }
}

/** 顶部：当前目标游戏，点开切换。 */
@Composable
private fun TargetGame(mods: ModsController, label: String, granted: Boolean, enabled: Boolean, settings: AppSettings) {
    val context = LocalContext.current
    val apps = remember { InstalledAppRepository(context.applicationContext) }
    val gamePackage = mods.gamePackage
    val icon = rememberAppIcon(apps, gamePackage)
    var recognized by remember { mutableStateOf(emptySet<String>()) }
    var showApps by remember { mutableStateOf(false) }
    var showFolders by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun select(next: String) {
        if (Updates.get(context).loaderBusy || Operations.busy) return
        settings.gamePackage = next
        error = null
        Snackbars.show("已切换到 $next")
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        showFolders = false
        val selected = FolderPackageResolver.fromTreeUri(uri)
        if (selected != null) select(selected) else error = "选的文件夹不是 com. 开头的包名目录。"
    }
    LaunchedEffect(ShizukuShell.permissionVersion, granted) {
        recognized = if (granted) withContext(Dispatchers.IO) {
            runCatching { LoaderInstaller.installedGamePackages().toSet() }.getOrDefault(emptySet())
        } else emptySet()
    }

    Row(
        modifier = Modifier
            .clip(ToysShape.Medium)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "切换目标游戏") { showApps = true }
            .heightIn(min = 48.dp)
            .padding(end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Image(
            painter = icon?.let { BitmapPainter(it) } ?: painterResource(R.drawable.toys_brand_mark),
            contentDescription = null,
            modifier = Modifier.size(32.dp).clip(ToysShape.Small),
        )
        val showPackageSubtitle = label.isNotBlank() && label != gamePackage
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                if (showPackageSubtitle) label else gamePackage,
                style = MaterialTheme.typography.titleMedium.onPage(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showPackageSubtitle) {
                Text(
                    gamePackage,
                    style = MaterialTheme.typography.bodySmall.onPage(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!AndroidPaths.isGamePackage(gamePackage)) {
            Pill("未收录渠道", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        }
        Icon(
            painterResource(R.drawable.ic_expand_more),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
    error?.let { Text(it, style = MaterialTheme.typography.bodySmall.onPage(), color = MaterialTheme.colorScheme.error) }

    if (showApps) {
        TargetAppPicker(
            visible = true,
            currentPackage = gamePackage,
            repository = apps,
            onSelect = {
                showApps = false
                select(it)
            },
            onPickFolder = {
                // 列表里找不到时的另一条路：直接挑数据目录里的文件夹。
                showApps = false
                error = null
                showFolders = true
            },
            onDismiss = { showApps = false },
        )
    }
    if (showFolders) {
        FolderPackagePickerDialog(
            currentPackage = gamePackage,
            canBrowseFolders = granted,
            recognizedPackages = recognized,
            onSelect = {
                showFolders = false
                select(it)
            },
            onOpenSystemFolder = { pickFolder.launch(null) },
            onDismiss = { showFolders = false },
        )
    }
}

/** 停在概览页时，多久确认一次内置授权还在。 */
private const val WirelessCheckMillis = 5_000L

private const val ShizukuPackage = "moe.shizuku.privileged.api"

/** 服务没启动时申请授权不会有任何反应，所以直接带用户去打开 Shizuku。 */
private fun openShizuku(context: Context) {
    val intent = context.packageManager.getLaunchIntentForPackage(ShizukuPackage)
    if (intent == null) Snackbars.show("没有安装 Shizuku。先装好它，或者在下面的「访问权限」里改用 Root。")
    else runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { Snackbars.show("打不开 Shizuku：${it.message ?: it::class.java.simpleName}") }
}
