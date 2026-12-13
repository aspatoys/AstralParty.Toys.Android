package com.hiynet.aspatoys.ui.mods

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.mods.ModIssue
import com.hiynet.aspatoys.data.mods.ModListFilter
import com.hiynet.aspatoys.data.mods.ModSort
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.FastScroller
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.PackageReportContent
import com.hiynet.aspatoys.ui.components.Pill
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
    onOpenAccount: (() -> Unit)? = null,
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
            val listState = rememberLazyListState()
            val scanned = controller.scanMode.isNotBlank()
            val authorized = scanned && !controller.scanMode.startsWith("直读")
            val loaderInstalled = controller.installedSdkVersion != null
            val ready = authorized && loaderInstalled
            val showReadiness = scanned && !ready
            val showScanError = controller.scanError != null && authorized
            val canGrantDirectAccess = StorageAccess.usesLegacyPermissions ||
                !controller.loaderRootPath.contains("/Android/data/")
            val showStorageAccess = scanned && !authorized && !controller.storageAccessGranted && canGrantDirectAccess
            val issues = controller.issues
            val visible = controller.visibleInstalled

            // 精确计算模组列表第一项在 LazyColumn 里的下标，供右侧快滑把手定位。
            val firstModIndex = 2 + // 标题 + 已装计数卡
                (if (showReadiness) 1 else 0) +
                (if (showScanError) 1 else 0) +
                (if (showStorageAccess) 1 else 0) +
                2 + // 消息横幅 + 本地安装按钮
                (if (issues.isNotEmpty()) 1 + issues.size else 0) +
                1 // 搜索与排序栏

            PullToRefreshBox(
                isRefreshing = controller.scanning && controller.installed.isNotEmpty(),
                onRefresh = controller::refresh,
                modifier = Modifier.fillMaxSize(),
            ) {
            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ToysPageHeading(
                            title = "模组管理",
                            subtitle = "管理已装模组，或从本地导入模组包。",
                            modifier = Modifier.weight(1f),
                            target = {
                                TargetChip(
                                    label = targetLabel,
                                    packageName = controller.gamePackage,
                                    knownChannel = AndroidPaths.isGamePackage(controller.gamePackage),
                                    onClick = onOpenLoader,
                                )
                            },
                        )
                        if (onOpenAccount != null) {
                            OutlinedButton(
                                onClick = onOpenAccount,
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.padding(top = 8.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_account_box),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("我的账号", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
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
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                Text(if (controller.scanning) "刷新中…" else "刷新", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // 准备清单：每一步只看最近一次扫描的真实结果。还没扫过（scanMode 为空）时先不显示，免得闪一下。
                if (showReadiness) {
                    item {
                        ReadinessCard(
                            authorized = authorized,
                            loaderInstalled = loaderInstalled,
                            // 没授权时，扫描失败的原因就是「为什么没授权」，写进第一步里，不再单独弹一条红色横幅。
                            authorizeDetail = if (!authorized) controller.scanError else null,
                            onOpenLoader = onOpenLoader,
                            modifier = Modifier.animateContentSize(),
                        )
                    }
                }

                if (showScanError) {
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
                if (showStorageAccess) {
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
                } else if (controller.installed.isEmpty()) {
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
                    if (visible.isEmpty()) {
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
                        items(visible, key = { it.name.lowercase() }) { entry ->
                            InstalledModCard(
                                entry = entry,
                                busy = controller.busyModId == entry.name,
                                onToggle = { enabled -> controller.setEnabled(entry, enabled) },
                                onConfig = { controller.openConfig(entry) },
                                modifier = Modifier.animateItem(),
                            )
                        }
                    }
                }
            }
            if (!showSkeleton && visible.isNotEmpty()) {
                FastScroller(
                    listState = listState,
                    itemCount = visible.size,
                    firstItemIndex = firstModIndex,
                    labelForIndex = { idx -> ModListFilter.indexLabel(visible[idx], controller.sortBy) },
                    subtitleForIndex = { idx -> visible[idx].shownName },
                )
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
    onOpenLoader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)), RoundedCornerShape(18.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("开始前还差几步", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
    onToggle: (Boolean) -> Unit,
    onConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }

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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    Switch(
                        checked = entry.enabled,
                        onCheckedChange = onToggle,
                    )
                }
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
                if (entry.enabled) {
                    Pill(
                        text = "已启用",
                        container = scheme.primaryContainer.copy(alpha = 0.6f),
                        content = scheme.onPrimaryContainer,
                    )
                } else {
                    Pill(
                        text = "已停用",
                        container = scheme.surfaceVariant,
                        content = scheme.onSurfaceVariant,
                    )
                }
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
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
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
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
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                keyboardController?.hide()
            }),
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



