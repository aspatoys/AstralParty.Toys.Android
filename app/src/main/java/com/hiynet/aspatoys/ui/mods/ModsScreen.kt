package com.hiynet.aspatoys.ui.mods

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.mods.ModIssue
import com.hiynet.aspatoys.data.mods.ModSort
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.PackageReportContent
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SegmentedProgressRing
import com.hiynet.aspatoys.ui.components.SkeletonList
import com.hiynet.aspatoys.ui.components.TargetChip
import com.hiynet.aspatoys.ui.components.rememberStoragePermissionRequest
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.cesiumloader.core.AndroidPaths
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/**
 * 模组页：已装模组（启用/停用、配置）、下载目录里的模组包、本地包检查与安装。
 *
 * 加载器目录的信息（路径、SDK、读取方式）挪到「加载器」页：那些是加载器的状态，
 * 放在模组列表上面只是挡路。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModsScreen(
    controller: ModsController,
    modifier: Modifier = Modifier,
    onOpenLoader: () -> Unit = {},
) {
    var showReport by remember { mutableStateOf(false) }
    LaunchedEffect(controller.report) { showReport = controller.report != null }
    val context = LocalContext.current
    // 标题上的目标标记：当前在改哪个包的游戏，包名换了要跟着换应用名。
    val targetLabel = remember(controller.gamePackage) {
        InstalledAppRepository.appLabel(context, controller.gamePackage)
    }

    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.checkContentUri(uri)
    }
    val requestStoragePermission = rememberStoragePermissionRequest(controller::refreshAccess)

    // 进页面时按需扫一次：数据没变（比如只是切了个 tab）就不重扫，
    // 市场刚装完模组则因为数据版本变了而自动重扫。
    LaunchedEffect(Unit) { controller.onEnter() }

    // 首次加载（还没有任何数据）用骨架屏，避免一片空白让人以为没有模组。
    val showSkeleton = controller.scanning && controller.installed.isEmpty()
    val configEditor = controller.configEditor
    val reducedMotion = rememberReducedMotion()

    AnimatedContent(
        targetState = configEditor,
        // 编辑器的全部状态都在 targetState 里（text / fields / dirty…），不指定 contentKey 时
        // 每敲一个字都会被当成一次页面切换：播放转场、重建内容、丢掉焦点与滚动位置。
        // 这里只把「切换模组」算作导航，编辑内容的变化原地更新。
        contentKey = { it?.modId },
        transitionSpec = {
            if (targetState != null) {
                (slideInHorizontally(tween(ToysMotion.Enter)) { it / 5 } + fadeIn(tween(ToysMotion.Enter)))
                    .togetherWith(slideOutHorizontally(tween(ToysMotion.Exit)) { -it / 6 } + fadeOut(tween(ToysMotion.Fast)))
            } else {
                (slideInHorizontally(tween(ToysMotion.Enter)) { -it / 6 } + fadeIn(tween(ToysMotion.Enter)))
                    .togetherWith(slideOutHorizontally(tween(ToysMotion.Exit)) { it / 5 } + fadeOut(tween(ToysMotion.Fast)))
            }
        },
        label = "mods-navigation",
        modifier = modifier.fillMaxSize(),
    ) { currentConfig ->
        if (currentConfig != null) {
            ModConfigScreen(
                controller = controller,
                state = currentConfig,
                onDismiss = controller::closeConfig,
            )
        } else {
            // 从列表里消失的卡片先留一会儿，播完向上收敛再真正移走；同一个模组回来时原位弹回。
            val departing = rememberDepartingMods()
            val rows = departing.merge(controller.visibleInstalled)

            // 准备清单走完时不立刻消失：先让环填满、换成对勾，停一下再收起（demo-01 完成项收起）。
            val readinessScanned = controller.scanMode.isNotBlank()
            val readinessReady = readinessScanned && !controller.scanMode.startsWith("直读") &&
                controller.installedSdkVersion != null
            val readinessVisibility = remember { MutableTransitionState(readinessScanned && !readinessReady) }
            var readinessLingering by remember { mutableStateOf(false) }
            LaunchedEffect(readinessScanned, readinessReady) {
                when {
                    readinessScanned && !readinessReady -> {
                        readinessLingering = false
                        readinessVisibility.targetState = true
                    }
                    readinessReady && readinessVisibility.currentState -> {
                        readinessLingering = true
                        delay(READINESS_LINGER_MS)
                        readinessVisibility.targetState = false
                    }
                    else -> readinessVisibility.targetState = false
                }
            }
            LaunchedEffect(readinessVisibility.isIdle, readinessVisibility.currentState) {
                if (readinessVisibility.isIdle && !readinessVisibility.currentState) readinessLingering = false
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    ToysPageHeading(
                        title = "模组管理",
                        subtitle = "管理已装模组，或从本地导入模组包。",
                        target = {
                            TargetChip(
                                label = targetLabel,
                                packageName = controller.gamePackage,
                                knownChannel = AndroidPaths.isGamePackage(controller.gamePackage),
                                onClick = onOpenLoader,
                            )
                        },
                    )
                }
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val visibleCount = controller.visibleInstalled.size
                                val filtered = controller.query.isNotBlank()
                                Text(
                                    if (filtered) "已装模组（匹配 $visibleCount / ${controller.installed.size}）"
                                    else "已装模组（${controller.installed.size}）",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    buildString {
                                        append("经 ${controller.scanMode.ifBlank { "…" }} 读取")
                                        controller.installedSdkVersion?.let { append(" · SDK ").append(it) }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedButton(
                                onClick = controller::refresh,
                                enabled = !controller.scanning,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text(if (controller.scanning) "刷新中…" else "刷新", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // 准备清单：每一步只看最近一次扫描的真实结果。还没扫过（scanMode 为空）时先不显示，免得闪一下。
                val scanned = controller.scanMode.isNotBlank()
                val authorized = scanned && !controller.scanMode.startsWith("直读")
                val loaderInstalled = controller.installedSdkVersion != null
                val ready = authorized && loaderInstalled
                if (scanned && !ready || readinessLingering) {
                    item(key = "readiness") {
                        AnimatedVisibility(
                            visibleState = readinessVisibility,
                            enter = if (reducedMotion) EnterTransition.None
                            else expandVertically(badgeSpring(IntSize.VisibilityThreshold), expandFrom = Alignment.Top) + fadeIn(badgeSpring()),
                            exit = if (reducedMotion) ExitTransition.None
                            else shrinkVertically(badgeSpring(IntSize.VisibilityThreshold), shrinkTowards = Alignment.Top) + fadeOut(badgeSpring()),
                        ) {
                            ReadinessCard(
                                authorized = authorized,
                                loaderInstalled = loaderInstalled,
                                // 没授权时，扫描失败的原因就是「为什么没授权」，写进第一步里，不再单独弹一条红色横幅。
                                authorizeDetail = if (!authorized) controller.scanError else null,
                                reducedMotion = reducedMotion,
                                onOpenLoader = onOpenLoader,
                                modifier = Modifier.animateContentSize(),
                            )
                        }
                    }
                }

                if (controller.scanError != null && authorized) {
                    item {
                        MessageBanner(
                            text = controller.scanError!!,
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.animateContentSize(),
                        )
                    }
                }

                // Android 11+ 的所有文件访问权限仍受 Android/data 的目录限制。
                val canGrantDirectAccess = StorageAccess.usesLegacyPermissions ||
                    !controller.loaderRootPath.contains("/Android/data/")
                if (scanned && !authorized && !controller.storageAccessGranted && canGrantDirectAccess) {
                    item { StorageAccessCard(requestStoragePermission, controller::refreshAccess) }
                }

                item {
                    AnimatedVisibility(
                        visible = controller.message != null,
                        enter = fadeIn() + slideInVertically { -it / 2 },
                        exit = fadeOut() + slideOutVertically { -it / 2 },
                    ) {
                        Column {
                            MessageBanner(
                                text = controller.message.orEmpty(),
                                container = MaterialTheme.colorScheme.secondaryContainer,
                                content = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(onClick = controller::clearMessage) { Text("知道了") }
                            }
                        }
                    }
                }

                item {
                    // 每页只有一个主按钮：准备清单没走完时，清单里那一步才是主按钮，这里退成线框。
                    EmphasisButton(
                        primary = ready,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        onClick = { pickZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_extension),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("从本地文件安装模组包", style = MaterialTheme.typography.titleSmall)
                    }
                }

                val issues = controller.issues
                if (issues.isNotEmpty()) {
                    item {
                        Text(
                            "发现 ${issues.size} 个问题",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    items(issues.size) { index -> IssueCard(issues[index]) }
                }

                if (showSkeleton) {
                    item { SkeletonList(count = 5) }
                } else if (controller.installed.isEmpty() && rows.isEmpty()) {
                    item { EmptyHint("还没有模组。去市场装一个，或用上面的「从文件安装模组包」。") }
                } else {
                    item {
                        ModsSearchAndSortBar(
                            query = controller.query,
                            sortBy = controller.sortBy,
                            sortAscending = controller.sortAscending,
                            onQueryChange = controller::updateQuery,
                            onClearQuery = controller::clearQuery,
                            onSelectSort = controller::selectSort,
                        )
                    }
                    if (rows.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                EmptyHint("没有匹配「${controller.query.trim()}」的模组。")
                                OutlinedButton(onClick = controller::clearQuery) {
                                    Text("清空搜索")
                                }
                            }
                        }
                    } else {
                        items(rows, key = { it.key }) { row ->
                            ModListRow(
                                row = row,
                                reducedMotion = reducedMotion,
                                onGone = { departing.forget(row.key) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = null,
                                    fadeOutSpec = null,
                                    placementSpec = if (reducedMotion) null else listSpring(),
                                ),
                            ) {
                                InstalledModCard(
                                    entry = row.entry,
                                    busy = controller.busyModId == row.entry.name,
                                    reducedMotion = reducedMotion,
                                    // 正在离场的卡片对应的模组已经没了，点了也没东西可开。
                                    onToggle = { enabled -> if (row.present) controller.setEnabled(row.entry, enabled) },
                                    onConfig = { if (row.present) controller.openConfig(row.entry) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (controller.checking) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("正在检查") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.height(20.dp).width(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(controller.checkingName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            },
            confirmButton = { },
        )
    }

    // 安装进度画在全局进度面板（Operations）里；检查报告等面板关掉再弹出，免得两层叠在一起。
    val report = controller.report
    if (showReport && report != null && Operations.current == null) {
        ModalBottomSheet(
            onDismissRequest = {
                showReport = false
                controller.dismissReport()
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            ) {
                PackageReportContent(report)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { controller.installCheckedPackage() },
                    enabled = controller.checkedPackage != null && !controller.installing,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (controller.installing) "安装中…" else "安装到加载器") }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        showReport = false
                        controller.dismissReport()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("完成") }
            }
        }
    }
}

/**
 * 开始前的准备清单，照 Win 版概览页的首次引导：按顺序列出还差哪一步，只有当前这一步带按钮（也是这一页的主按钮）。
 * 两步的位置都在加载器页，按钮直接带过去。
 */
@Composable
private fun ReadinessCard(
    authorized: Boolean,
    loaderInstalled: Boolean,
    authorizeDetail: String?,
    reducedMotion: Boolean,
    onOpenLoader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val done = (if (authorized) 1 else 0) + (if (loaderInstalled) 1 else 0)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (done == 2) "都准备好了" else "开始前还差几步",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            // 两步各占一段：哪一步做完就填一段，两段都满时换成实心对勾（复用新手引导的分段进度环）。
            SegmentedProgressRing(
                segments = 2,
                filled = done,
                complete = done == 2,
                reducedMotion = reducedMotion,
                modifier = Modifier.size(36.dp),
            )
        }
        ReadinessStep(
            number = 1,
            title = "授权 Shizuku 或 Root",
            detail = authorizeDetail ?: "读写游戏里的加载器目录需要提权。",
            done = authorized,
            current = !authorized,
            actionLabel = "去加载器页授权",
            onAction = onOpenLoader,
        )
        ReadinessStep(
            number = 2,
            title = "安装加载器",
            detail = if (authorized) "在加载器页安装内置加载器，或导入发布包。" else "授权之后才能检测和安装。",
            done = loaderInstalled,
            current = authorized && !loaderInstalled,
            actionLabel = "去加载器页安装",
            onAction = onOpenLoader,
        )
    }
}

@Composable
private fun ReadinessStep(
    number: Int,
    title: String,
    detail: String,
    done: Boolean,
    current: Boolean,
    actionLabel: String,
    onAction: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(
                    when {
                        done -> scheme.primary
                        current -> scheme.primaryContainer
                        else -> scheme.surfaceVariant
                    }
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (done) "✓" else number.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = when {
                    done -> scheme.onPrimary
                    current -> scheme.onPrimaryContainer
                    else -> scheme.onSurfaceVariant
                },
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (done || current) scheme.onSurface else scheme.onSurfaceVariant,
            )
            if (!done) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (current) {
                Button(onClick = onAction, modifier = Modifier.padding(top = 4.dp)) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun StorageAccessCard(requestAccess: () -> Unit, refreshAccess: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(14.dp),
    ) {
        Text(
            "需要「${StorageAccess.permissionLabel}」",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "授权后可直接读写共享存储中的加载器目录。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = requestAccess) { Text("去授权") }
            OutlinedButton(onClick = refreshAccess) { Text("已授权，重新检测") }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(12.dp),
    )
}

@Composable
private fun IssueCard(issue: ModIssue) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (issue.level) {
        ModIssue.Level.ERROR -> scheme.errorContainer to scheme.onErrorContainer
        ModIssue.Level.WARNING -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        ModIssue.Level.INFO -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .padding(12.dp),
    ) {
        Text(issue.modName, style = MaterialTheme.typography.labelLarge, color = content)
        Spacer(Modifier.height(2.dp))
        Text(issue.message, style = MaterialTheme.typography.bodySmall, color = content)
    }
}

@Composable
private fun InstalledModCard(
    entry: ModEntry,
    busy: Boolean,
    reducedMotion: Boolean,
    onToggle: (Boolean) -> Unit,
    onConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    // 开关是先就地翻过去再搬目录的，忙碌时 entry.enabled 已经是目标状态。
    val runState = when {
        busy && entry.enabled -> ModRunState.Enabling
        busy -> ModRunState.Disabling
        entry.enabled -> ModRunState.Enabled
        else -> ModRunState.Disabled
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .toysPressFeedback(interactions)
            .clickable(
                interactionSource = interactions,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = onConfig,
            )
            .animateContentSize(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 顶栏：模组主标题与副信息 + 启用开关
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.shownName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(entry.id.ifBlank { entry.name })
                            if (entry.author.isNotBlank()) append(" · ").append(entry.author)
                            append(" · ").append(Formats.bytes(entry.sizeBytes))
                            if (entry.modifiedEpochMs > 0L) append(" · ").append(Formats.dateTime(entry.modifiedEpochMs))
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 忙碌转圈挪进了下面的状态徽章里，开关旁边不再单独放一个。
                Switch(
                    checked = entry.enabled,
                    onCheckedChange = onToggle,
                )
            }

            // 标签栏：版本、状态（启用/停用）、平台（仅 Android / 仅 Windows）、要求 SDK
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Pill(
                    text = "v${entry.version.ifBlank { "?" }}",
                    container = scheme.secondaryContainer.copy(alpha = 0.8f),
                    content = scheme.onSecondaryContainer,
                )
                ModStateBadge(state = runState, reducedMotion = reducedMotion)
                entry.platformBadge?.let { badge ->
                    Pill(
                        text = badge,
                        container = scheme.tertiaryContainer.copy(alpha = 0.8f),
                        content = scheme.onTertiaryContainer,
                    )
                }
                if (entry.sdkVersion.isNotBlank()) {
                    Pill(
                        text = "SDK ${entry.sdkVersion}",
                        container = scheme.surfaceVariant.copy(alpha = 0.7f),
                        content = scheme.onSurfaceVariant,
                    )
                }
            }

            // 停用后补一句后果；重新启用时折叠收起（照 demo-10 暂停后控件折叠）。
            AnimatedVisibility(
                visible = runState == ModRunState.Disabled,
                enter = if (reducedMotion) EnterTransition.None
                else expandVertically(badgeSpring(), expandFrom = Alignment.Top) + fadeIn(badgeSpring()),
                exit = if (reducedMotion) ExitTransition.None
                else shrinkVertically(badgeSpring(), shrinkTowards = Alignment.Top) + fadeOut(badgeSpring()),
            ) {
                Text(
                    text = "游戏启动时不会加载这个模组，文件和配置都还在。",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
            }

            // 说明文案（若有）
            if (entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurface.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(scheme.surfaceVariant.copy(alpha = 0.35f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            // 底部辅助信息与操作区
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (entry.dependencies.isNotEmpty()) {
                    Text(
                        text = "依赖：" + entry.dependencies.joinToString("、") {
                            if (it.minVersion.isBlank()) it.id else "${it.id} ≥ ${it.minVersion}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }

                Spacer(Modifier.width(8.dp))

                OutlinedButton(
                    onClick = onConfig,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_nav_settings),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = scheme.primary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "配置",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun ModsSearchAndSortBar(
    query: String,
    sortBy: ModSort,
    sortAscending: Boolean,
    onQueryChange: (String) -> Unit,
    onClearQuery: () -> Unit,
    onSelectSort: (ModSort) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            placeholder = { Text("搜索模组名称、ID、作者或说明") },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    TextButton(onClick = onClearQuery) {
                        Text("清除")
                    }
                }
            } else {
                null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModSort.entries.forEach { sort ->
                val selected = sortBy == sort
                val arrow = when {
                    !selected -> ""
                    sortAscending -> " ↑"
                    else -> " ↓"
                }
                FilterChip(
                    selected = selected,
                    onClick = { onSelectSort(sort) },
                    label = { Text("${sort.label}$arrow") },
                )
            }
        }
    }
}

// ============================== 动效：列表离场 / 回弹（demo-04） ==============================

/** demo-04 的 spring(360, 30)：换算成阻尼比约 0.79。 */
private fun <T> listSpring(visibilityThreshold: T? = null) =
    spring(dampingRatio = 0.79f, stiffness = 360f, visibilityThreshold = visibilityThreshold)

/**
 * 列表里的一行。
 *
 * [present] 为 false：这个模组已经不在列表里了（删掉、被搜索滤掉），卡片正在播离场动画；
 * [appearing] 为 true：这一行是列表建好之后才新出现的，要播进场动画。
 */
@Immutable
private class ModRow(val key: String, val entry: ModEntry, val present: Boolean, val appearing: Boolean)

/**
 * 把「刚从列表里消失的模组」多留一会儿，等离场动画播完再移走。
 *
 * LazyColumn 自己的 `animateItem` 只会淡出，做不了 demo-04 那种轻缩上收；所以先把消失的那一行
 * 按原来的位置插回去，标成 [ModRow.present] = false 让卡片自己收起，收完调 [forget] 才真正去掉。
 * 同一个模组在收起途中又回来了（撤销、重新安装、清空搜索），就是同一个 key，原位弹回。
 *
 * 账本是普通字段，不是快照状态：[merge] 在组合里跑，写快照状态会触发多余的重组；
 * 只有 [forget] 需要通知界面，用 [version] 计个数。
 */
@Stable
private class DepartingMods {
    private var version by mutableIntStateOf(0)
    private var previous: List<ModEntry>? = null
    private val leaving = LinkedHashMap<String, Pair<ModEntry, Int>>()
    private val known = HashSet<String>()

    fun merge(current: List<ModEntry>): List<ModRow> {
        version // 读一下：forget 之后重新合并
        val currentKeys = current.mapTo(HashSet()) { keyOf(it) }
        val before = previous
        if (before != null) {
            before.forEachIndexed { index, entry ->
                val key = keyOf(entry)
                if (key !in currentKeys && key !in leaving) leaving[key] = entry to index
            }
        }
        leaving.keys.removeAll(currentKeys)
        val firstPass = before == null
        previous = current

        val rows = current.mapTo(ArrayList(current.size + leaving.size)) { entry ->
            val key = keyOf(entry)
            val firstSeen = known.add(key)
            ModRow(key, entry, present = true, appearing = !firstPass && firstSeen)
        }
        leaving.entries.sortedBy { it.value.second }.forEach { (key, value) ->
            val row = ModRow(key, value.first, present = false, appearing = false)
            rows.add(value.second.coerceIn(0, rows.size), row)
        }
        return rows
    }

    fun forget(key: String) {
        if (leaving.remove(key) != null) {
            known.remove(key)
            version++
        }
    }

    private fun keyOf(entry: ModEntry) = entry.name.lowercase()
}

@Composable
private fun rememberDepartingMods() = remember { DepartingMods() }

/**
 * 一行卡片的进出场：新出现的从上方轻缩落下，离场的轻缩上收（高度一起收拢，下面的卡片顺势补位），
 * 离场途中又回来的原位弹回。减少动态效果时直接出现/消失。
 */
@Composable
private fun ModListRow(
    row: ModRow,
    reducedMotion: Boolean,
    onGone: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val visibility = remember { MutableTransitionState(!row.appearing) }
    visibility.targetState = row.present
    val latestOnGone by rememberUpdatedState(onGone)
    LaunchedEffect(visibility.isIdle, visibility.currentState) {
        if (visibility.isIdle && !visibility.currentState) latestOnGone()
    }
    val density = LocalDensity.current
    AnimatedVisibility(
        visibleState = visibility,
        modifier = modifier,
        enter = if (reducedMotion) EnterTransition.None else {
            fadeIn(listSpring()) +
                scaleIn(listSpring(), initialScale = 0.94f, transformOrigin = TransformOrigin(0.5f, 0f)) +
                slideInVertically(listSpring(IntOffset.VisibilityThreshold)) { -with(density) { 14.dp.roundToPx() } } +
                expandVertically(listSpring(IntSize.VisibilityThreshold), expandFrom = Alignment.Top)
        },
        exit = if (reducedMotion) ExitTransition.None else {
            fadeOut(listSpring()) +
                scaleOut(listSpring(), targetScale = 0.92f, transformOrigin = TransformOrigin(0.5f, 0f)) +
                slideOutVertically(listSpring(IntOffset.VisibilityThreshold)) { -with(density) { 18.dp.roundToPx() } } +
                shrinkVertically(listSpring(IntSize.VisibilityThreshold), shrinkTowards = Alignment.Top)
        },
    ) {
        content()
    }
}

// ============================== 动效：态变状态徽章（demo-10） ==============================

/** 卡片上的运行状态：启用 / 停用，以及正在搬目录的两个过渡态。 */
private enum class ModRunState(val label: String) {
    Enabled("已启用"),
    Disabled("已停用"),
    Enabling("启用中…"),
    Disabling("停用中…"),
}

/** demo-10 的 spring(380, 32)：换算成阻尼比约 0.82。 */
private fun <T> badgeSpring(visibilityThreshold: T? = null) =
    spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = visibilityThreshold)

/**
 * 态变状态徽章：胶囊底色弹簧过渡，文字上下交叉滚动（启用往上翻、停用往下翻），宽度跟着文字伸缩；
 * 忙碌时胶囊里带一个小转圈。减少动态效果时只换颜色和文字，不滚动。
 */
@Composable
private fun ModStateBadge(state: ModRunState, reducedMotion: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (state) {
        ModRunState.Enabled -> scheme.primaryContainer.copy(alpha = 0.6f) to scheme.onPrimaryContainer
        ModRunState.Disabled -> scheme.surfaceVariant to scheme.onSurfaceVariant
        ModRunState.Enabling, ModRunState.Disabling -> scheme.tertiaryContainer.copy(alpha = 0.8f) to scheme.onTertiaryContainer
    }
    val containerColor by animateColorAsState(container, badgeSpring(), label = "mod-badge-container")
    val contentColor by animateColorAsState(content, badgeSpring(), label = "mod-badge-content")

    AnimatedContent(
        targetState = state,
        transitionSpec = {
            if (reducedMotion) {
                EnterTransition.None togetherWith ExitTransition.None
            } else {
                // 往「更启用」的方向走时新文字从下面升上来，反之从上面落下。
                val up = targetState == ModRunState.Enabled || targetState == ModRunState.Enabling
                val enter = fadeIn(badgeSpring()) +
                    slideInVertically(badgeSpring(IntOffset.VisibilityThreshold)) { if (up) it else -it }
                val exit = fadeOut(badgeSpring()) +
                    slideOutVertically(badgeSpring(IntOffset.VisibilityThreshold)) { if (up) -it else it }
                (enter togetherWith exit).using(
                    SizeTransform(clip = true) { _, _ -> badgeSpring(IntSize.VisibilityThreshold) }
                )
            }
        },
        contentAlignment = Alignment.CenterStart,
        label = "mod-badge",
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(containerColor),
    ) { shown ->
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (shown == ModRunState.Enabling || shown == ModRunState.Disabling) {
                CircularProgressIndicator(
                    modifier = Modifier.size(10.dp),
                    strokeWidth = 1.5.dp,
                    color = contentColor,
                    trackColor = Color.Transparent,
                )
            }
            Text(
                text = shown.label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

/** 准备清单两步都完成后，带着满环对勾再停留多久才收起。 */
private const val READINESS_LINGER_MS = 1_200L
