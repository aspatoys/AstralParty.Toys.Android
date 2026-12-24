package com.hiynet.aspatoys.ui.loader

import androidx.compose.runtime.SideEffect
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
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
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import com.hiynet.aspatoys.ui.theme.toysPanel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import com.hiynet.aspatoys.data.updates.Updates
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.FolderPackageResolver
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.RootShell
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.components.DiagnosticExportButton
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonLine
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 概览页：展示正在管理的游戏包体（点击直达包体文件夹选择）、访问权限、运行状态与加载器目录。
 */
@Composable
fun OverviewScreen(
    mods: ModsController,
    settings: AppSettings,
    onModeChanged: (String) -> Unit,
    onOpenSettings: () -> Unit,
    updateCount: Int = 0,
    onOpenUpdates: () -> Unit = {},
) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val targetApps = remember { InstalledAppRepository(context.applicationContext) }
    val gamePackage = mods.gamePackage
    /** 卡片上展示当前包体应用名，读不到就回退包名。 */
    val targetLabel = remember(gamePackage) { InstalledAppRepository.appLabel(context, gamePackage) }
    var gamePackages by remember { mutableStateOf(emptyList<String>()) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var showPackagePicker by remember { mutableStateOf(false) }
    var folderPickerError by remember { mutableStateOf<String?>(null) }
    val permissionVersion = ShizukuShell.permissionVersion

    val status = mods.loaderStatus
    var mode by remember { mutableStateOf(settings.privilegeMode) }
    val operationBusy = updates.loaderBusy || Operations.busy
    val badge = loaderBadge(status)

    fun selectGame(next: String) {
        if (updates.loaderBusy || Operations.busy) return
        settings.gamePackage = next
        folderPickerError = null
        Snackbars.show("已切换到 $next")
    }

    val pickPackageFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            val selected = FolderPackageResolver.fromTreeUri(uri)
            showPackagePicker = false
            if (selected != null) {
                selectGame(selected)
            } else {
                folderPickerError = "所选文件夹不是 com. 开头的包名目录"
            }
        }
    }

    LaunchedEffect(permissionVersion, status?.shizukuGranted) {
        gamePackages = if (status?.shizukuGranted == true) withContext(Dispatchers.IO) {
            runCatching { LoaderInstaller.installedGamePackages() }.getOrDefault(emptyList())
        } else emptyList()
    }
    LaunchedEffect(Unit) { mods.onEnter() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ToysPageHeading(
            title = "概览",
            subtitle = "管理目标游戏包体、访问权限、运行状态与加载器目录。",
        )

        ManagedPackageCard(
            targetLabel = targetLabel,
            icon = rememberAppIcon(targetApps, gamePackage),
            gamePackage = gamePackage,
            knownChannel = AndroidPaths.isGamePackage(gamePackage),
            status = status,
            loaderVersion = updates.installedVersionFor(mods.loaderRootPath),
            enabledModCount = mods.installed.count { it.enabled && it.name !in mods.pendingDeleteIds },
            totalModCount = mods.installed.count { it.name !in mods.pendingDeleteIds },
            enabled = !operationBusy,
            updateCount = updateCount,
            onOpenUpdates = onOpenUpdates,
            onPickFolder = {
                folderPickerError = null
                showPackagePicker = true
            },
            onPickInstalledApp = { showTargetPicker = true },
        )
        folderPickerError?.let { error ->
            Text(
                error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        GameActions(
            badge = badge,
            enabled = !operationBusy && !mods.loaderBusy && mods.busyModIds.isEmpty() && mods.pendingDeleteIds.isEmpty(),
            onInject = { mods.injectGame(targetLabel) },
            onLaunch = { launchGame(context, gamePackage, targetLabel)?.let { Snackbars.show(it) } },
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
                val rootMode = ShizukuShell.selectedMode() == AppSettings.PrivilegeRoot
                EmphasisButton(
                    primary = needsGrant,
                    onClick = {
                        if (rootMode) {
                            RootShell.reset()
                            mods.reloadWorkspace()
                        } else {
                            // 服务没运行时 requestPermission() 什么都不做，用户会以为按钮坏了。
                            if (ShizukuShell.isServiceAlive()) ShizukuShell.requestPermission()
                            else Snackbars.show("Shizuku 没在运行：先打开 Shizuku App 启动服务，再回来点「授权 Shizuku」。")
                        }
                    },
                    enabled = !operationBusy,
                ) {
                    RollingReel(
                        targetState = rootMode,
                        direction = { _, to -> if (to) 1 else -1 },
                        contentAlignment = Alignment.Center,
                        label = "loader-privilege-action",
                    ) { isRoot ->
                        Text(if (isRoot) "重新检测 Root" else "授权 Shizuku", maxLines = 1)
                    }
                }
                OutlinedButton(onClick = { mods.reloadWorkspace() }, enabled = !operationBusy) { Text("刷新") }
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
                            current.injected && !current.loaderPayload -> "注入入口存在，载荷缺失"
                            current.entryPresent -> "已启用"
                            current.needsReinject -> "需要重新注入（文件都在）"
                            current.supportedVersion && current.loaderPayload -> "已禁用（保留本地文件）"
                            else -> "未安装或状态未知"
                        },
                        if (current.entryPresent && current.loaderPayload) StatusTone.Good else StatusTone.Neutral,
                    )
                    StatusLine("原包恢复", if (current.hasBackup) "已校验原包可用" else "无可用恢复来源", if (current.hasBackup) StatusTone.Good else StatusTone.Neutral)
                    StatusLine(
                        "启动日志",
                        current.latestBootLog ?: if (current.entryPresent) "暂无（重启游戏后生成）" else "—",
                    )
                    current.ownershipWarning?.let { warning ->
                        Spacer(Modifier.height(2.dp))
                        Text(
                            warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (current.entryPresent && current.latestBootLog == null && !rootMode && current.ownershipWarning == null) {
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
    if (showTargetPicker) {
        TargetAppPicker(
            visible = true,
            currentPackage = gamePackage,
            repository = targetApps,
            onSelect = { selected ->
                showTargetPicker = false
                selectGame(selected)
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
                selectGame(selected)
            },
            onOpenSystemFolder = { pickPackageFolder.launch(null) },
            onDismiss = { showPackagePicker = false },
        )
    }

}

internal enum class LoaderBadge(val label: String, val good: Boolean = false, val bad: Boolean = false) {
    READY("就绪", good = true),
    CHECKING("检测中"),
    DISABLED("已禁用"),
    REINJECT("需要重新注入", bad = true),
    UNAUTHORIZED("未授权", bad = true),
    MISSING("载荷缺失", bad = true),
    UNKNOWN("状态未知"),
    UNINSTALLED("未安装"),
}

internal fun loaderBadge(status: LoaderInstaller.Status?): LoaderBadge = when {
    status == null -> LoaderBadge.CHECKING
    status.note == "状态读取失败" -> LoaderBadge.UNKNOWN
    !status.shizukuGranted -> LoaderBadge.UNAUTHORIZED
    status.injected && !status.loaderPayload -> LoaderBadge.MISSING
    // 缓存带入口但本机没有恢复记录：游戏照常加载，重新注入也不会改变什么。
    status.entryPresent -> LoaderBadge.READY
    status.needsReinject -> LoaderBadge.REINJECT
    !status.supportedVersion -> LoaderBadge.UNKNOWN
    status.loaderPayload -> LoaderBadge.DISABLED
    else -> LoaderBadge.UNINSTALLED
}

/** 启动游戏；游戏热更新冲掉加载器入口时，先提示并给出「注入游戏」。每个状态只有一个主按钮。 */
@Composable
private fun GameActions(
    badge: LoaderBadge,
    enabled: Boolean,
    onInject: () -> Unit,
    onLaunch: () -> Unit,
) {
    val needsReinject = badge == LoaderBadge.REINJECT
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (needsReinject) {
            MessageBanner(
                "当前游戏缓存里没有加载器，多半是游戏刚热更新过。重新注入即可，模组和配置都会保留。注入时会先自动关闭游戏。",
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            if (needsReinject) {
                EmphasisButton(primary = true, onClick = onInject, enabled = enabled) { Text("注入游戏", maxLines = 1) }
            }
            EmphasisButton(
                primary = badge == LoaderBadge.READY,
                onClick = onLaunch,
                enabled = enabled && (badge == LoaderBadge.READY || badge == LoaderBadge.DISABLED),
            ) { Text("启动游戏", maxLines = 1) }
        }
    }
}

/**
 * 概览页顶部「正在管理的包体」主卡片（参照 Win 版概览大卡片）：
 * 展示目标游戏图标、状态徽章、加载器版本与已启用模组计数，点击直接打开包体文件夹选择器。
 */
@Composable
private fun ManagedPackageCard(
    targetLabel: String,
    icon: ImageBitmap?,
    gamePackage: String,
    knownChannel: Boolean,
    status: LoaderInstaller.Status?,
    loaderVersion: String,
    enabledModCount: Int,
    totalModCount: Int,
    updateCount: Int,
    onOpenUpdates: () -> Unit,
    enabled: Boolean,
    onPickFolder: () -> Unit,
    onPickInstalledApp: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val readyBadge = loaderBadge(status)
    Surface(
        onClick = onPickFolder,
        enabled = enabled,
        interactionSource = interactions,
        modifier = Modifier
            .fillMaxWidth()
            .toysPressFeedback(interactions),
        shape = RoundedCornerShape(20.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(
            1.dp,
            if (knownChannel) scheme.outlineVariant.copy(alpha = 0.55f) else scheme.error.copy(alpha = 0.5f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painter = icon?.let { BitmapPainter(it) } ?: painterResource(R.drawable.toys_brand_mark),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = targetLabel.ifBlank { gamePackage },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!knownChannel) {
                            Pill(
                                text = "未收录渠道",
                                container = scheme.errorContainer,
                                content = scheme.onErrorContainer,
                            )
                        }
                        RollingReel(
                            targetState = readyBadge,
                            direction = { _, to -> if (to == LoaderBadge.READY) 1 else -1 },
                            label = "overview-ready-badge",
                        ) { badge ->
                            Pill(
                                text = badge.label,
                                container = when {
                                    badge.good -> scheme.primaryContainer
                                    badge.bad -> scheme.errorContainer
                                    else -> scheme.surfaceVariant
                                },
                                content = when {
                                    badge.good -> scheme.onPrimaryContainer
                                    badge.bad -> scheme.onErrorContainer
                                    else -> scheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val verText = if (loaderVersion.isNotBlank()) "CesiumLoader $loaderVersion" else "CesiumLoader"
                        Text(
                            verText,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RollingNumber(
                                enabledModCount.toLong(),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                " / ",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            RollingNumber(
                                totalModCount.toLong(),
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                            )
                            Text(
                                " 个模组已启用",
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
                )
            }

            var lastUpdateCount by remember { mutableStateOf(updateCount) }
            SideEffect { if (updateCount > 0) lastUpdateCount = updateCount }
            MotionExpandable(updateCount > 0) {
                Surface(
                    onClick = onOpenUpdates,
                    enabled = enabled && updateCount > 0,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = scheme.primaryContainer.copy(alpha = 0.65f),
                    contentColor = scheme.onPrimaryContainer,
                    border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.32f)),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("↑  有 ", color = scheme.primary, fontWeight = FontWeight.Bold)
                        RollingNumber((if (updateCount > 0) updateCount else lastUpdateCount).toLong(), color = scheme.primary)
                        Text(" 个模组可更新至最新版本", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = "查看更新", modifier = Modifier.size(18.dp))
                    }
                }
            }

            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.4f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "包体目录 · 点击选择包体文件夹",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                    )
                    Text(
                        gamePackage,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = onPickInstalledApp,
                    enabled = enabled,
                ) {
                    Text("已装应用")
                }
            }
        }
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
                                val deeper = folderDepth(targetState?.path) >= folderDepth(initialState?.path)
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

private fun folderDepth(path: String?): Int =
    path?.trim()?.split('/', '\\')?.count { it.isNotEmpty() } ?: 0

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
    var placedAbove by remember { mutableStateOf(false) }
    val origin = if (placedAbove) TransformOrigin(0f, 1f) else TransformOrigin(0f, 0f)
    Popup(
        popupPositionProvider = remember(gap) { BelowAnchorStart(gap) { placedAbove = it } },
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        AnimatedVisibility(
            visibleState = state,
            enter = if (reducedMotion) fadeIn(tween(ToysMotion.Fast))
            else fadeIn(tween(ToysMotion.Fast)) +
                scaleIn(PopoverSpring, initialScale = 0.92f, transformOrigin = origin) +
                slideInVertically(PopoverOffsetSpring) { if (placedAbove) it / 12 else -it / 12 },
            exit = if (reducedMotion) fadeOut(tween(ToysMotion.Fast))
            else fadeOut(tween(ToysMotion.Fast)) +
                scaleOut(tween(ToysMotion.Exit), targetScale = 0.94f, transformOrigin = origin),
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

/** 把弹窗放在锚点正下方、左边对齐（放不下时翻转到上方并贴住窗口边缘）。 */
private class BelowAnchorStart(
    private val gap: Int,
    private val onPlacedAbove: (Boolean) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val x = anchorBounds.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val below = anchorBounds.bottom + gap
        val flipAbove = below + popupContentSize.height > windowSize.height
        onPlacedAbove(flipAbove)
        val y = if (!flipAbove) below else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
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
        RollingReel(
            targetState = rootMode,
            direction = { _, to -> if (to) 1 else -1 },
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopStart,
            label = "loader-privilege-desc",
        ) { isRoot ->
            Text(
                if (isRoot) {
                    "通过 su 直接读写游戏私有目录，不需要 Shizuku 服务和授权。"
                } else {
                    "需要启动并授权 Shizuku。若系统限制游戏目录属主，请以 Root 启动 Shizuku，或切换 Root 模式。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
