package com.hiynet.aspatoys.ui.loader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.theme.ToysMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.ToysSection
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.hiynet.aspatoys.ui.theme.toysPanel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.settings.LoaderUpdateCard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.FolderPackageResolver
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.RootShell
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.DiagnosticExportButton
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.SkeletonLine
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.TargetChip
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 「导入发布包」也先走确认弹窗，确认后才打开文件选择。 */
private const val ImportReleaseAction = "导入加载器发布包"
private const val ForceUninstallAction = "强制卸载加载器"

/**
 * 加载器页：加载器目录的状态（原来在模组页顶部的「模组工作区」）+ 装 / 还原。
 *
 * 所有设备操作都经 Shizuku（`shell` 身份）完成，所以第一步是授权，第二步才是安装。
 */
@Composable
fun LoaderScreen(
    mods: ModsController,
    settings: AppSettings,
    onModeChanged: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onLoaderChanged: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val targetApps = remember { InstalledAppRepository(context.applicationContext) }
    var gamePackage by remember { mutableStateOf(settings.gamePackage) }
    val installer = remember(gamePackage) { LoaderInstaller(context.applicationContext, gamePackage) }
    /** 标题上的目标标记要显示应用名，读不到就回退包名。 */
    val targetLabel = remember(gamePackage) { InstalledAppRepository.appLabel(context, gamePackage) }
    var gamePackages by remember { mutableStateOf(emptyList<String>()) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var showPackagePicker by remember { mutableStateOf(false) }
    var folderPickerError by remember { mutableStateOf<String?>(null) }
    var forceChannelCompatibility by remember { mutableStateOf(settings.forceChannelCompatibility) }
    var pendingAction by remember { mutableStateOf<String?>(null) }
    val permissionVersion = ShizukuShell.permissionVersion

    var status by remember(gamePackage) { mutableStateOf<LoaderInstaller.Status?>(null) }
    var busy by remember { mutableStateOf(false) }
    var mode by remember { mutableStateOf(settings.privilegeMode) }
    val operationBusy = busy || updates.loaderBusy

    /** [announce]：用户手动选的才提示一句；刷新时自动选中的不打扰。 */
    fun selectGame(next: String, announce: Boolean = false) {
        settings.gamePackage = next
        gamePackage = next
        folderPickerError = null
        onLoaderChanged()
        mods.reloadWorkspace()
        updates.refreshInstalled()
        if (announce) Snackbars.show("已切换到 $next")
    }

    fun refresh() {
        val persisted = settings.gamePackage
        if (persisted != gamePackage) {
            gamePackage = persisted
            return
        }
        scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching { installer.status() }.getOrDefault(LoaderInstaller.Status(note = "状态读取失败"))
            }
            status = snapshot
            if (snapshot.shizukuGranted) {
                gamePackages = withContext(Dispatchers.IO) {
                    runCatching { LoaderInstaller.installedGamePackages() }.getOrDefault(emptyList())
                }
                val auto = LoaderInstaller.autoSelectPackage(gamePackages, gamePackage, settings.selectedGamePackage)
                if (auto != null && !operationBusy) {
                    selectGame(auto)
                }
            }
        }
    }

    val pickReleaseZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            Operations.runUpdateTask("导入加载器发布包") { listener ->
                updates.importLoader(uri, listener) {
                    refresh()
                    onLoaderChanged()
                    mods.reloadWorkspace()
                }
            }
        }
    }

    val pickPackageFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val selected = FolderPackageResolver.fromTreeUri(uri)
            showPackagePicker = false
            if (selected != null) {
                selectGame(selected, announce = true)
            } else {
                folderPickerError = "所选文件夹不是 com. 开头的包名目录"
            }
        }
    }

    fun run(action: String, block: ((String) -> Unit) -> LoaderInstaller.Status) {
        if (busy || updates.loaderBusy) return
        // 进度和日志画在全局进度面板里，结束后面板留着，用户点「完成」才关。
        // 标题带上目标应用：面板留在屏幕上时也能看出改的是哪个包。
        val operation = Operations.start("$action → $targetLabel") ?: return
        busy = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    block { line -> operation.log(line) }
                }
                status = result
                operation.succeed("已完成。完全退出并重新启动游戏后生效。")
                // 装/还原都会改动加载器目录，模组页下次进入要重扫。
                onLoaderChanged()
            } catch (error: Throwable) {
                operation.fail("没有完成：" + (error.message ?: error.toString()))
            } finally {
                busy = false
                refresh()
                updates.refreshInstalled()
            }
        }
    }

    LaunchedEffect(permissionVersion, gamePackage) { refresh() }
    LaunchedEffect(Unit) { mods.onEnter() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 装/卸会直接改游戏缓存，标题下面常驻标明现在动的是哪个包。
        ToysPageHeading(
            title = "加载器",
            subtitle = "授权访问后，安装或管理游戏加载器。",
            target = {
                TargetChip(
                    label = targetLabel,
                    packageName = gamePackage,
                    knownChannel = AndroidPaths.isGamePackage(gamePackage),
                    onClick = { if (!operationBusy) showTargetPicker = true },
                )
            },
        )

        ToysSection("访问权限") {
            PrivilegeModeCard(
                mode = mode,
                enabled = !operationBusy,
                onModeChanged = { next ->
                    mode = next
                    onModeChanged(next)
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                // 每页一个主按钮：还没授权时，授权就是这一页最该点的。
                val needsGrant = status != null && status?.shizukuGranted != true
                if (ShizukuShell.selectedMode() == AppSettings.PrivilegeRoot) {
                    EmphasisButton(
                        primary = needsGrant,
                        onClick = {
                            RootShell.reset()
                            refresh()
                        },
                        enabled = !operationBusy,
                    ) { Text("重新检测 Root") }
                } else {
                    EmphasisButton(primary = needsGrant, onClick = {
                        // 服务没运行时 requestPermission() 什么都不做，用户会以为按钮坏了。
                        if (ShizukuShell.isServiceAlive()) ShizukuShell.requestPermission()
                        else Snackbars.show("Shizuku 没在运行：先打开 Shizuku App 启动服务，再回来点「授权 Shizuku」。")
                    }, enabled = !operationBusy) {
                        Text("授权 Shizuku")
                    }
                }
                OutlinedButton(onClick = { refresh() }, enabled = !operationBusy) { Text("刷新") }
            }
        }

        ToysSection("游戏资源") {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { showTargetPicker = true },
                    enabled = !operationBusy,
                ) { Text("当前管理：$targetLabel") }
                OutlinedButton(
                    onClick = {
                        folderPickerError = null
                        showPackagePicker = true
                    },
                    enabled = !operationBusy,
                ) { Text("选择包体") }
            }
            folderPickerError?.let { error ->
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("实验性强制兼容渠道资源", style = MaterialTheme.typography.titleSmall)
                    Text("允许安装未收录的渠道缓存。必要时使用 3.3.0 基准，可能影响登录或运行。",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = forceChannelCompatibility, enabled = !operationBusy, onCheckedChange = {
                    settings.forceChannelCompatibility = it
                    forceChannelCompatibility = it
                })
            }
        }

        LoaderUpdateCard(
            enabled = !busy,
            onUpdated = { refresh(); onLoaderChanged(); mods.reloadWorkspace() },
        ) {
            Text("操作前请完全退出游戏。禁用会保留文件；强制卸载会把游戏恢复成官方原样，并删除模组、配置和预设。",
                style = MaterialTheme.typography.bodySmall)
            EmphasisButton(
                primary = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !operationBusy && status?.shizukuGranted == true,
                onClick = { pendingAction = "安装内置加载器" },
            ) { Text("安装内置加载器") }
            EmphasisButton(
                primary = true,
                modifier = Modifier.fillMaxWidth(),
                enabled = !operationBusy && status?.shizukuGranted == true,
                onClick = { pendingAction = "注入游戏" },
            ) { Text("注入游戏") }
            Text(
                "提示：如果游戏发生热更新导致加载器失效，点一下「注入游戏」即可重新注入最新缓存（保留现有加载器版本、模组与配置）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                modifier = Modifier.fillMaxWidth(),
                enabled = !operationBusy && status?.shizukuGranted == true,
                // 会覆盖 SDK 和官方模组，先确认再选文件。
                onClick = { pendingAction = ImportReleaseAction },
            ) { Text("导入发布包") }
            val canToggle = status?.let { it.supportedVersion && it.loaderPayload } == true
            val toggleLabel = if (status?.injected == true) "禁用加载器" else "启用加载器"
            OutlinedButton(modifier = Modifier.fillMaxWidth(),
                enabled = !operationBusy && canToggle,
                onClick = { pendingAction = toggleLabel }) { Text(toggleLabel) }
            // 强制卸载常亮：不看状态、不要求备份，任何情况下都能把游戏恢复成官方原样（进行中的操作结束后才会执行）。
            OutlinedButton(modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                onClick = { pendingAction = ForceUninstallAction }) { Text(ForceUninstallAction) }
        }

        Column(Modifier.fillMaxWidth().toysPanel().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("内置悬浮窗", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                "游戏内头像入口，提供模组操作与变速控制。每次启动为 1 倍，仅通过悬浮窗变速。窗口跟随设置中的主题；无需系统悬浮窗权限。更新后请完全重启游戏。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (status?.overlayState) {
                BuiltinOverlay.State.DISABLED -> Text(
                    "当前状态：已停用（位于 disabled_mods），游戏内不会显示悬浮窗。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                BuiltinOverlay.State.MISSING -> if (status?.loaderPayload == true) {
                    Text(
                        "当前状态：未安装（缺失 CesiumOverlayMod），请点击下方按钮安装。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BuiltinOverlay.State.ENABLED -> Text(
                    "当前状态：已启用",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                null -> Unit
            }
            if (status?.legacyBootstrapFound == true) {
                Text(
                    "检测到旧版引导残留（CesiumLoader.Android.Bootstrap.dll），如悬浮窗或模组未生效，请先点一次「安装内置加载器」更新缓存入口。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (status?.overlayState == BuiltinOverlay.State.DISABLED) {
                    EmphasisButton(
                        primary = true,
                        onClick = { run("启用悬浮窗") { log -> installer.enableOverlay(log) } },
                        enabled = !operationBusy && (status?.shizukuGranted == true),
                    ) { Text("启用悬浮窗") }
                }
                OutlinedButton(
                    onClick = { run("安装 / 更新悬浮窗") { log -> installer.installOverlay(log) } },
                    enabled = !operationBusy && (status?.shizukuGranted == true),
                ) { Text("安装 / 更新悬浮窗") }
            }
        }

        ToysSection("运行状态") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(0.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val current = status
                if (current == null) {
                    // 第一次读状态要跑几条 shell 命令，先铺骨架，别让这一块空着。
                    repeat(4) { SkeletonLine(widthFraction = if (it % 2 == 0) 0.85f else 0.6f, height = 11.dp) }
                } else {
                    val rootMode = ShizukuShell.isRootMode()
                    val rootSelected = ShizukuShell.selectedMode() == AppSettings.PrivilegeRoot
                    StatusLine("提权方式", if (rootSelected) "Root" else "Shizuku")
                    StatusLine(
                        "提权状态",
                        when {
                            current.shizukuGranted -> "已就绪"
                            rootSelected -> "Root 不可用"
                            else -> "未授权"
                        },
                        if (current.shizukuGranted) StatusTone.Good else StatusTone.Bad,
                    )
                    StatusLine("缓存包", current.bundlePath ?: "未找到")
                    StatusLine("缓存包指纹", current.bundleSha256?.take(16) ?: "—")
                    StatusLine("缓存状态", current.cacheState)
                    StatusLine("载荷", if (current.loaderPayload) "已就位" else "缺失", if (current.loaderPayload) StatusTone.Good else StatusTone.Bad)
                    StatusLine(
                        "加载器",
                        when {
                            current.injected -> "已启用"
                            current.supportedVersion && current.loaderPayload -> "已禁用（保留本地文件）"
                            else -> "未安装或状态未知"
                        },
                        if (current.injected) StatusTone.Good else StatusTone.Neutral,
                    )
                    StatusLine("原包恢复", if (current.hasBackup) "已校验原包可用" else "无可用恢复来源", if (current.hasBackup) StatusTone.Good else StatusTone.Neutral)
                    StatusLine(
                        "启动日志",
                        current.latestBootLog ?: if (current.injected) "暂无（重启游戏后生成）" else "—",
                    )
                    current.ownershipWarning?.let { warning ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (current.injected && current.latestBootLog == null && !rootMode && current.ownershipWarning == null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "非 Root Shizuku 模式下如重启游戏后仍无悬浮窗且启动日志为空，可能是系统限制了游戏目录属主或权限，可导出诊断日志排查，或改用 Root 启动 Shizuku / Root 模式。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (current.note.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            current.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (!rootMode) {
                        RootShell.lastError?.let { reason ->
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Root 检测：$reason",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    DiagnosticExportButton(
                        settings = settings,
                        modifier = Modifier.fillMaxWidth(),
                        label = "导出诊断日志并分享",
                        enabled = !operationBusy,
                    )
                }
            }
        }

        WorkspaceCard(mods = mods, onOpenSettings = onOpenSettings)
    }
    pendingAction?.let { action ->
        // 每条分别写：会做什么 / 什么会保留 / 能不能找回（照 Win 版确认弹窗的写法）。
        val lines = when (action) {
            ForceUninstallAction -> listOf(
                "不论加载器当前是什么状态，都会先强制停止游戏，把每一个热更缓存恢复成官方原样：有校验过的原包就写回；找不到对应原包的已注入或损坏缓存会被清除，下次启动游戏时重新下载官方资源（需要联网）。",
                "然后永久删除整个 CesiumLoader 文件夹：加载器、全部模组、配置、皮肤、预设和日志。",
                "游戏本体保留，卸载后按原版运行。删除的内容找不回来；只想暂时不用，可以改用「禁用加载器」。",
            )
            "禁用加载器" -> listOf(
                "暂停游戏内加载，下次启动游戏生效。",
                "保留所有模组、配置和预设，随时可以重新启用。",
            )
            "启用加载器" -> listOf(
                "恢复游戏内加载，继续使用现有加载器版本、模组和配置。",
            )
            "注入游戏" -> listOf(
                "仅向当前最新的游戏热更缓存重新注入加载器入口，适用于游戏热更新后恢复加载器。",
                "保留现有加载器版本、全部模组、配置和预设，不会覆盖已有文件。",
            )
            ImportReleaseAction -> listOf(
                "从手机里选一个 CesiumLoader 发布的 cesium-loader-*.zip，校验清单和 SHA-256 后安装。",
                "会覆盖托管 SDK 和官方模组。",
                "保留安卓悬浮窗、变速、自由相机和已有配置。",
            )
            else -> listOf(
                "安装 APK 内置的加载器版本，会覆盖 SDK 和内置模组。",
                "已有的用户配置保留。",
            )
        } + "请先完全退出游戏。"
        ConfirmDialog(
            title = "$action？",
            // 唯一会直接改游戏缓存的操作：目标写在最前面，免得切了渠道还照旧点下去。
            lines = listOf("目标游戏：$targetLabel（$gamePackage）") + lines,
            confirmLabel = when (action) {
                ForceUninstallAction -> "强制卸载"
                ImportReleaseAction -> "已退出游戏，选择发布包"
                else -> "已退出游戏，继续"
            },
            danger = action == ForceUninstallAction,
            onConfirm = {
                pendingAction = null
                if (operationBusy) return@ConfirmDialog
                if (action == ImportReleaseAction) {
                    pickReleaseZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    return@ConfirmDialog
                }
                run(action) { log -> when (action) {
                    ForceUninstallAction -> installer.forceUninstall(log)
                    "禁用加载器" -> installer.setEnabled(false, log)
                    "启用加载器" -> installer.setEnabled(true, log)
                    "注入游戏" -> installer.injectGame(log)
                    else -> installer.install(log)
                } }
            },
            onDismiss = { pendingAction = null },
        )
    }
    if (showTargetPicker) {
        TargetAppPicker(
            visible = true,
            currentPackage = gamePackage,
            repository = targetApps,
            onSelect = { selected ->
                showTargetPicker = false
                selectGame(selected, announce = true)
            },
            onPickFolder = {
                // 列表里找不到时的第三条路：走系统文件夹选择器（原来的「选择包体」）。
                showTargetPicker = false
                folderPickerError = null
                showPackagePicker = true
            },
            onDismiss = { showTargetPicker = false },
        )
    }
    if (showPackagePicker) {
        FolderPackagePickerDialog(
            currentPackage = gamePackage,
            canBrowseFolders = status?.shizukuGranted == true,
            recognizedPackages = gamePackages.toSet(),
            onSelect = { selected ->
                showPackagePicker = false
                selectGame(selected, announce = true)
            },
            onOpenSystemFolder = { pickPackageFolder.launch(null) },
            onDismiss = { showPackagePicker = false },
        )
    }

}

/** 一次目录读取的结果；列表交叉过渡按 [path] 区分新旧两页，旧页在新结果到来前保持原样。 */
private data class FolderListing(val path: String, val folders: List<String>, val error: String?)

@Composable
private fun FolderPackagePickerDialog(
    currentPackage: String,
    canBrowseFolders: Boolean,
    recognizedPackages: Set<String>,
    onSelect: (String) -> Unit,
    onOpenSystemFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    var currentPath by remember { mutableStateOf(FolderPackageResolver.DefaultDataRoot) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(canBrowseFolders) }
    var listing by remember { mutableStateOf<FolderListing?>(null) }

    LaunchedEffect(currentPath, canBrowseFolders, recognizedPackages) {
        if (!canBrowseFolders) {
            listing = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val path = currentPath
        val (listed, err) = withContext(Dispatchers.IO) {
            val fs = ShizukuLoaderFs()
            val dirs = runCatching { fs.listDirectories(path) }.getOrElse { error ->
                return@withContext emptyList<String>() to (error.message ?: "读取文件夹失败")
            }
            val names = dirs.map { it.trimEnd('/').substringAfterLast('/') }
            FolderPackageResolver.sortFolders(names, recognizedPackages) to fs.lastError
        }
        listing = FolderListing(path, listed, err)
        loading = false
    }

    val trimmed = query.trim()
    val parent = remember(currentPath) { FolderPackageResolver.parentPath(currentPath) }
    val pathPackage = remember(currentPath) { FolderPackageResolver.fromPath(currentPath) }
    fun navigate(path: String) {
        currentPath = path
        query = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择包体文件夹") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FolderBreadcrumb(
                    path = currentPath,
                    enabled = canBrowseFolders && !loading,
                    reducedMotion = reducedMotion,
                    onNavigate = ::navigate,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { parent?.let(::navigate) },
                        enabled = canBrowseFolders && parent != null && !loading,
                    ) { Text("上一级") }
                    OutlinedButton(
                        onClick = onOpenSystemFolder,
                    ) { Text("系统文件夹") }
                }
                if (canBrowseFolders) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("筛选当前目录文件夹") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!canBrowseFolders) {
                    Text(
                        "未连接 Shizuku / Root，无法直接浏览 /sdcard/Android/data，请先授权或点击上方「系统文件夹」选择 com. 开头的包名目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (loading) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("正在读取文件夹…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    // 目录列表交叉过渡（demo-12）：往下钻新页从右滑入，往上走从左滑入；新结果到之前旧页淡着留在原地。
                    AnimatedContent(
                        targetState = listing,
                        contentKey = { it?.path },
                        transitionSpec = {
                            if (reducedMotion || initialState == null) {
                                // 第一页（或系统关闭动画）只淡入，不从侧面滑进来。
                                fadeIn(tween(ToysMotion.Fast)).togetherWith(fadeOut(tween(ToysMotion.Fast)))
                            } else {
                                val deeper = (targetState?.path?.length ?: 0) >= (initialState?.path?.length ?: 0)
                                val sign = if (deeper) 1 else -1
                                (slideInHorizontally(FolderSpring) { sign * it / 4 } + fadeIn(tween(ToysMotion.Enter)))
                                    .togetherWith(slideOutHorizontally(FolderSpring) { -sign * it / 5 } + fadeOut(tween(ToysMotion.Fast)))
                            }.using(SizeTransform(clip = true))
                        },
                        label = "folder-listing",
                        modifier = Modifier.graphicsLayer { alpha = if (loading) 0.55f else 1f },
                    ) { page ->
                        if (page != null) {
                            FolderListPage(
                                page = page,
                                query = trimmed,
                                currentPackage = currentPackage,
                                recognizedPackages = recognizedPackages,
                                enabled = !loading && page.path == currentPath,
                                onSelect = onSelect,
                                onOpen = { folder ->
                                    navigate(if (page.path == "/") "/$folder" else "${page.path.trimEnd('/')}/$folder")
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = pathPackage != null,
                onClick = { pathPackage?.let(onSelect) },
            ) { Text("选择当前文件夹") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 一页目录内容：筛选后的文件夹行，或空 / 出错提示。 */
@Composable
private fun FolderListPage(
    page: FolderListing,
    query: String,
    currentPackage: String,
    recognizedPackages: Set<String>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val filtered = remember(page, query) {
        if (query.isEmpty()) page.folders
        else page.folders.filter { it.contains(query, ignoreCase = true) }
    }
    val errorText = page.error
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (errorText != null && filtered.isEmpty()) {
            Text(
                "读取目录失败：$errorText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (filtered.isEmpty()) {
            Text(
                if (query.isEmpty()) "当前目录下没有子文件夹，可点「上一级」或「系统文件夹」。"
                else "没有匹配 \"$query\" 的文件夹。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (errorText != null) {
                Text(
                    errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                filtered.forEach { folder ->
                    val selectable = FolderPackageResolver.isSelectableComFolder(folder)
                    val recognized = folder in recognizedPackages || AndroidPaths.isGamePackage(folder)
                    val selected = selectable && folder == currentPackage
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            .clickable(enabled = enabled) {
                                if (selectable) onSelect(folder) else onOpen(folder)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            folder,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (selected || selectable) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text(
                            when {
                                recognized -> "已识别 · 选择"
                                selectable -> "选择"
                                else -> "打开"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                recognized || selectable -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 面包屑的一段：显示名与它对应的完整路径。 */
private data class PathCrumb(val name: String, val path: String)

private fun pathCrumbs(path: String): List<PathCrumb> {
    val parts = path.trim().split('/', '\\').filter { it.isNotEmpty() }
    val crumbs = mutableListOf(PathCrumb("/", "/"))
    var acc = ""
    parts.forEach { part ->
        acc += "/$part"
        crumbs += PathCrumb(part, acc)
    }
    return crumbs
}

/**
 * 目录面包屑（demo-12）：每一段都能点回去；超过 3 段时把中间的祖先收进「···」，
 * 点开后从按钮左上角以锚定弹簧（0.92 → 1，stiffness 520 / damping 36）弹出浮层，选中即跳转并轻缩消失。
 */
@Composable
private fun FolderBreadcrumb(
    path: String,
    enabled: Boolean,
    reducedMotion: Boolean,
    onNavigate: (String) -> Unit,
) {
    val crumbs = remember(path) { pathCrumbs(path) }
    val collapsed = crumbs.size > 3
    val hidden = if (collapsed) crumbs.subList(1, crumbs.size - 2) else emptyList()
    val shown = if (collapsed) listOf(crumbs.first()) + crumbs.takeLast(2) else crumbs
    var popoverOpen by remember { mutableStateOf(false) }
    LaunchedEffect(path) { popoverOpen = false }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        shown.forEachIndexed { index, crumb ->
            if (index > 0) CrumbSeparator()
            if (collapsed && index == 1) {
                Box {
                    CrumbChip(text = "···", enabled = enabled, emphasized = popoverOpen) { popoverOpen = !popoverOpen }
                    AnchoredPopover(
                        open = popoverOpen && enabled,
                        reducedMotion = reducedMotion,
                        onDismiss = { popoverOpen = false },
                    ) {
                        hidden.forEach { entry ->
                            Text(
                                entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        popoverOpen = false
                                        onNavigate(entry.path)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
                CrumbSeparator()
            }
            val last = index == shown.lastIndex
            if (last) {
                Text(
                    crumb.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp, vertical = 3.dp),
                )
            } else {
                CrumbChip(text = crumb.name, enabled = enabled) { onNavigate(crumb.path) }
            }
        }
    }
}

@Composable
private fun CrumbSeparator() {
    Icon(
        painter = painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        modifier = Modifier.size(12.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
    )
}

@Composable
private fun CrumbChip(text: String, enabled: Boolean, emphasized: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = if (enabled) scheme.primary else scheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (emphasized) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
    )
}

/**
 * 挂在锚点（所在 Box）左下方的弹簧浮层。关闭时等退场动画播完才移除弹窗。
 * 系统关闭动画时只淡入淡出，不缩放不位移。
 */
@Composable
private fun AnchoredPopover(
    open: Boolean,
    reducedMotion: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = open
    if (!state.currentState && !state.targetState) return
    val gap = with(LocalDensity.current) { 4.dp.roundToPx() }
    Popup(
        popupPositionProvider = remember(gap) { BelowAnchorStart(gap) },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = state,
            enter = if (reducedMotion) fadeIn(tween(ToysMotion.Fast))
            else fadeIn(tween(ToysMotion.Fast)) +
                scaleIn(PopoverSpring, initialScale = 0.92f, transformOrigin = TransformOrigin(0f, 0f)) +
                slideInVertically(PopoverOffsetSpring) { -it / 12 },
            exit = if (reducedMotion) fadeOut(tween(ToysMotion.Fast))
            else fadeOut(tween(ToysMotion.Fast)) +
                scaleOut(tween(ToysMotion.Exit), targetScale = 0.94f, transformOrigin = TransformOrigin(0f, 0f)),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                tonalElevation = 3.dp,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier.widthIn(min = 140.dp, max = 260.dp),
            ) {
                Column(Modifier.padding(6.dp), content = content)
            }
        }
    }
}

/** 把弹窗放在锚点正下方、左边对齐（放不下时贴住窗口边缘）。 */
private class BelowAnchorStart(private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val below = anchorBounds.bottom + gap
        val y = if (below + popupContentSize.height <= windowSize.height) below
        else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
        return IntOffset(x, y)
    }
}

/**
 * 提权方式选择：Shizuku 模式 / Root 模式。
 *
 * 有 Root 的设备切到 Root 模式后，安装与读写不再依赖 Shizuku 服务。
 */
@Composable
private fun PrivilegeModeCard(
    mode: String,
    enabled: Boolean,
    onModeChanged: (String) -> Unit,
) {
    val rootMode = mode == AppSettings.PrivilegeRoot
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(0.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("提权方式", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // 二选一改成滑动胶囊分段器（demo-05）：选中胶囊在两项间弹簧滑移。
        SlidingPillSegmentedRow(
            options = listOf(AppSettings.PrivilegeShizuku, AppSettings.PrivilegeRoot),
            selected = if (rootMode) AppSettings.PrivilegeRoot else AppSettings.PrivilegeShizuku,
            onSelect = { next -> if (next != mode) onModeChanged(next) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) { option, _ ->
            Text(
                if (option == AppSettings.PrivilegeRoot) "Root 模式" else "Shizuku 模式",
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
        Text(
            if (rootMode) {
                "通过 su 直接读写游戏私有目录，不需要 Shizuku 服务和授权。"
            } else {
                "需要启动并授权 Shizuku。若系统限制游戏目录属主，请以 Root 启动 Shizuku，或切换 Root 模式。"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 加载器目录的状态卡：路径、已装数量、SDK 版本、读取方式。
 *
 * 这些是加载器的属性，原来挤在模组页顶部，把模组列表推得太靠下。
 */
@Composable
private fun WorkspaceCard(mods: ModsController, onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .toysPanel(20)
            .padding(14.dp),
    ) {
        Text("加载器目录", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        Text(
            mods.loaderRootPath,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            "模组目录：${mods.loaderRootPath.trimEnd('/')}/mods",
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            buildString {
                append("已装 ${mods.installed.size} 个模组 · SDK ")
                append(mods.installedSdkVersion ?: "未知")
                if (mods.scanMode.isNotBlank() && !mods.scanMode.startsWith("直读")) {
                    append(" · 经 ").append(mods.scanMode).append(" 读取")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onOpenSettings) { Text("修改目录") }
            OutlinedButton(onClick = mods::refreshAccess) { Text("重新检测") }
        }
    }
}

/** 状态值的语气：决定值的颜色（就绪 / 缺失 / 中性）。 */
private enum class StatusTone { Neutral, Good, Bad }

/**
 * 运行状态的一行。值变化时做颜色 + 文字交叉过渡（demo-10 态变徽章）：
 * 新值从下方带弹簧滚入、旧值向上淡出；系统关闭动画时只淡入淡出。
 */
@Composable
private fun StatusLine(label: String, value: String, tone: StatusTone = StatusTone.Neutral) {
    val reducedMotion = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    val color by animateColorAsState(
        targetValue = when (tone) {
            StatusTone.Neutral -> scheme.onSurfaceVariant
            StatusTone.Good -> scheme.primary
            StatusTone.Bad -> scheme.error
        },
        animationSpec = tween(ToysMotion.Enter),
        label = "status-tone",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 8.dp))
        AnimatedContent(
            targetState = value,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(ToysMotion.Fast)).togetherWith(fadeOut(tween(ToysMotion.Fast)))
                } else {
                    (slideInVertically(StatusSpring) { it / 2 } + fadeIn(tween(ToysMotion.Enter)))
                        .togetherWith(slideOutVertically(StatusSpring) { -it / 2 } + fadeOut(tween(ToysMotion.Fast)))
                }.using(SizeTransform(clip = false))
            },
            label = "status-value",
        ) { shown ->
            Text(
                shown,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = color,
            )
        }
    }
}

/** 状态值滚动（demo-10 月份滚轮：500 / 36 / m.72）。 */
private val StatusSpring = MotionSprings.Digit.spec(IntOffset.VisibilityThreshold)

/** 目录列表交叉滑移（demo-12：520 / 36）。 */
private val FolderSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)

/** 锚定浮层弹簧（demo-12：520 / 36）。 */
private val PopoverSpring = MotionSprings.Spec520x36.spec<Float>()
private val PopoverOffsetSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)
