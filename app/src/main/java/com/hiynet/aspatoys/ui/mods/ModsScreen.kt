package com.hiynet.aspatoys.ui.mods

import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.data.market.MarketListItem
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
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
import com.hiynet.aspatoys.ui.components.SegmentedProgressRing
import com.hiynet.aspatoys.ui.components.SkeletonList
import com.hiynet.aspatoys.ui.components.TargetChip
import com.hiynet.aspatoys.ui.components.rememberStoragePermissionRequest
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.loader.CesiumLoaderSection
import com.hiynet.cesiumloader.core.AndroidPaths
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/**
 * 模组页：已装模组（启用/停用、配置）、下载目录里的模组包、本地包检查与安装。
 *
 * 管理栏显示安装与启停状态，概览显示包体、权限和目录。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModsScreen(
    controller: ModsController,
    modifier: Modifier = Modifier,
    onOpenOverview: () -> Unit = {},
    onOpenAccount: (() -> Unit)? = null,
    updates: Map<String, MarketListItem> = emptyMap(),
    onOpenUpdate: (String) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
) {
    var showReport by remember { mutableStateOf(false) }
    LaunchedEffect(controller.report) { showReport = controller.report != null }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    fun refreshAll() {
        controller.refresh()
        onCheckUpdates()
    }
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
            if (reducedMotion) {
                fadeIn(snap()) togetherWith fadeOut(snap())
            } else if (targetState != null) {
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
            // 离场只保留绘制层，离屏项目无需等回调清理，也不会再接收点击。
            val rows = remember(
                controller.installed,
                controller.pendingDeleteIds,
                controller.query,
                controller.sortBy,
                controller.sortAscending,
                updates,
            ) {
                controller.visibleInstalled.sortedByDescending { it.name in updates }
            }
            val updateCount = rows.takeWhile { it.name in updates }.size

            // 准备清单走完时不立刻消失：先让环填满、换成对勾，停一下再收起（demo-01 完成项收起）。
            val scanned = controller.scanMode.isNotBlank()
            val authorized = scanned && !controller.scanMode.startsWith("直读")
            val loaderInstalled = controller.installedSdkVersion != null
            val ready = authorized && loaderInstalled
            val readinessVisibility = remember { MutableTransitionState(scanned && !ready) }
            var readinessLingering by remember { mutableStateOf(false) }
            LaunchedEffect(scanned, ready, reducedMotion) {
                when {
                    scanned && !ready -> {
                        readinessLingering = false
                        readinessVisibility.targetState = true
                    }
                    ready && readinessVisibility.currentState -> {
                        readinessLingering = true
                        if (!reducedMotion) delay(READINESS_LINGER_MS)
                        readinessVisibility.targetState = false
                    }
                    else -> readinessVisibility.targetState = false
                }
            }
            LaunchedEffect(readinessVisibility.isIdle, readinessVisibility.currentState) {
                if (readinessVisibility.isIdle && !readinessVisibility.currentState) readinessLingering = false
            }

            val showReadiness = (scanned && !ready) || readinessLingering
            val showScanError = controller.scanError != null && authorized
            val canGrantDirectAccess = StorageAccess.usesLegacyPermissions ||
                !controller.loaderRootPath.contains("/Android/data/")
            val showStorageAccess = scanned && !authorized && !controller.storageAccessGranted && canGrantDirectAccess
            val issues = controller.issues

            // 精确计算模组列表第一项在 LazyColumn 里的下标，供右侧快滑把手定位。
            val firstModIndex = 3 + // 标题 + CesiumLoader 栏 + 已装计数卡
                (if (showReadiness) 1 else 0) +
                (if (showScanError) 1 else 0) +
                (if (showStorageAccess) 1 else 0) +
                2 + // 消息横幅 + 本地安装按钮
                (if (issues.isNotEmpty()) 1 + issues.size else 0) +
                1 // 搜索与排序栏

            LaunchedEffect(controller.focusUpdates, firstModIndex, updateCount) {
                if (!controller.focusUpdates) return@LaunchedEffect
                if (updateCount > 0) {
                    // 标题与搜索框共用一个条目，快滑定位仍以第一张模组卡片为起点。
                    listState.scrollToItem(firstModIndex - 1)
                }
                controller.consumeUpdatesFocus()
            }

            LaunchedEffect(controller.recentlyRestoredModId, rows) {
                val restored = controller.recentlyRestoredModId ?: return@LaunchedEffect
                val index = rows.indexOfFirst { it.name == restored }
                if (index < 0 || listState.layoutInfo.visibleItemsInfo.any { it.key == "mod:$restored" }) return@LaunchedEffect
                if (reducedMotion) listState.scrollToItem(firstModIndex + index)
                else listState.animateScrollToItem(firstModIndex + index)
            }

            PullToRefreshBox(
                isRefreshing = controller.scanning && controller.installed.isNotEmpty(),
                onRefresh = ::refreshAll,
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
                            title = "模组",
                            subtitle = "管理 CesiumLoader 加载器与已装模组。",
                            modifier = Modifier.weight(1f),
                            target = {
                                TargetChip(
                                    label = targetLabel,
                                    packageName = controller.gamePackage,
                                    knownChannel = AndroidPaths.isGamePackage(controller.gamePackage),
                                    onClick = onOpenOverview,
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
                item(key = "cesium-loader") {
                    CesiumLoaderSection(mods = controller)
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
                                val visibleCount = rows.size
                                val totalCount = controller.installed.count { it.name !in controller.pendingDeleteIds }
                                val filtered = controller.query.isNotBlank()
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val boldHeading = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                    Text(
                                        if (filtered) "已装模组（匹配 " else "已装模组（",
                                        style = boldHeading,
                                    )
                                    if (filtered) {
                                        RollingNumber(
                                            text = "$visibleCount",
                                            style = boldHeading,
                                        )
                                        Text(
                                            " / ",
                                            style = boldHeading,
                                        )
                                    }
                                    RollingNumber(
                                        text = "$totalCount",
                                        style = boldHeading,
                                    )
                                    Text(
                                        "）",
                                        style = boldHeading,
                                    )
                                }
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
                                onClick = ::refreshAll,
                                enabled = !controller.scanning,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            ) {
                                RollingReel(controller.scanning, modifier = Modifier.width(56.dp), contentAlignment = Alignment.Center) { scanning ->
                                    Text(if (scanning) "刷新中…" else "刷新", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }

                // 准备清单：每一步只看最近一次扫描的真实结果。还没扫过（scanMode 为空）时先不显示，免得闪一下。
                if (showReadiness) {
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
                                onOpenOverview = onOpenOverview,
                                onFocusLoader = {
                                    controller.loaderExpanded = true
                                    scope.launch {
                                            if (reducedMotion) listState.scrollToItem(1)
                                            else listState.animateScrollToItem(1)
                                        }
                                },
                                modifier = if (reducedMotion) Modifier else Modifier.animateContentSize(listSpring(IntSize.VisibilityThreshold)),
                            )
                        }
                    }
                }

                if (showScanError) {
                    item {
                        MessageBanner(
                            text = controller.scanError!!,
                            container = MaterialTheme.colorScheme.errorContainer,
                            content = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = if (reducedMotion) Modifier else Modifier.animateContentSize(listSpring(IntSize.VisibilityThreshold)),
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
                        enter = if (reducedMotion) EnterTransition.None else fadeIn() + slideInVertically { -it / 2 },
                        exit = if (reducedMotion) ExitTransition.None else fadeOut() + slideOutVertically { -it / 2 },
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
                } else if (controller.installed.isEmpty() && rows.isEmpty()) {
                    item { EmptyHint("还没有模组。去市场装一个，或用上面的「从文件安装模组包」。") }
                } else {
                    item(key = "mod-search") {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            ModsSearchAndSortBar(
                                query = controller.query,
                                sortBy = controller.sortBy,
                                sortAscending = controller.sortAscending,
                                onQueryChange = controller::updateQuery,
                                onClearQuery = controller::clearQuery,
                                onSelectSort = controller::selectSort,
                            )
                            if (updateCount > 0) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                    Text("可更新", style = style, color = MaterialTheme.colorScheme.primary)
                                    RollingNumber(updateCount.toLong(), style = style, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    if (rows.isEmpty()) {
                        item {
                            if (controller.query.isBlank()) {
                                EmptyHint("还没有模组。去市场装一个，或用上面的「从文件安装模组包」。")
                            } else {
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
                        }
                    } else {
                        items(rows, key = { "mod:${it.name}" }) { entry ->
                            InstalledModCard(
                                entry = entry,
                                update = updates[entry.name],
                                onOpenUpdate = onOpenUpdate,
                                busy = entry.name in controller.busyModIds,
                                interactive = !controller.loaderBusy && !Operations.busy,
                                restoredHighlight = controller.recentlyRestoredModId == entry.name,
                                reducedMotion = reducedMotion,
                                onToggle = { enabled -> controller.setEnabled(entry, enabled) },
                                onConfig = { controller.openConfig(entry) },
                                modifier = if (reducedMotion) Modifier else Modifier.animateItem(
                                    fadeInSpec = listSpring(),
                                    placementSpec = listSpring(IntOffset.VisibilityThreshold),
                                    fadeOutSpec = listSpring(),
                                ),
                            )
                        }
                    }
                }
            }
            if (!showSkeleton && rows.isNotEmpty()) {
                FastScroller(
                    listState = listState,
                    itemCount = rows.size,
                    firstItemIndex = firstModIndex,
                    labelForIndex = { idx -> if (idx < updateCount) "可更新" else ModListFilter.indexLabel(rows[idx], controller.sortBy) },
                    subtitleForIndex = { idx -> rows[idx].shownName },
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
 * 第一步前往概览授权，第二步定位当前页的加载器栏。
 */
@Composable
private fun ReadinessCard(
    authorized: Boolean,
    loaderInstalled: Boolean,
    authorizeDetail: String?,
    reducedMotion: Boolean,
    onOpenOverview: () -> Unit,
    onFocusLoader: () -> Unit,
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
            actionLabel = "去概览页授权",
            onAction = onOpenOverview,
        )
        ReadinessStep(
            number = 2,
            title = "安装加载器",
            detail = if (authorized) "在上方 CesiumLoader 栏安装内置加载器，或导入发布包。" else "授权之后才能检测和安装。",
            done = loaderInstalled,
            current = authorized && !loaderInstalled,
            actionLabel = "定位到加载器",
            onAction = onFocusLoader,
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
    update: MarketListItem?,
    onOpenUpdate: (String) -> Unit,
    busy: Boolean,
    interactive: Boolean,
    restoredHighlight: Boolean,
    reducedMotion: Boolean,
    onToggle: (Boolean) -> Unit,
    onConfig: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = when {
            restoredHighlight -> scheme.primary
            update != null -> scheme.primary.copy(alpha = 0.42f)
            else -> scheme.outlineVariant.copy(alpha = 0.5f)
        },
        animationSpec = if (reducedMotion) snap() else tween(ToysMotion.Enter),
        label = "mod-card-border",
    )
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
                enabled = interactive && !busy,
                onClick = onConfig,
            ),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(if (restoredHighlight) 1.5.dp else 1.dp, borderColor),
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
                    enabled = interactive,
                )
            }

            // 标签栏：版本、状态（启用/停用）、平台（仅 Android / 仅 Windows）、要求 SDK
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Pill(
                    text = "v${marketVersion(entry.version).ifBlank { "?" }}",
                    container = scheme.secondaryContainer.copy(alpha = 0.8f),
                    content = scheme.onSecondaryContainer,
                )
                if (update != null) {
                Surface(
                    onClick = { onOpenUpdate(update.summary.id) },
                    enabled = interactive && !busy,
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                ) {
                    Text(
                        "↑ 可更新至 v${marketVersion(update.summary.latestVersion)}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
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
                    enabled = interactive && !busy,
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
                FilterChip(
                    selected = selected,
                    onClick = { onSelectSort(sort) },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(sort.label, maxLines = 1)
                            if (selected) {
                                RollingReel(
                                    targetState = sortAscending,
                                    direction = { _, asc -> if (asc) 1 else -1 },
                                    contentAlignment = Alignment.Center,
                                    label = "mods-sort-arrow",
                                ) { asc ->
                                    Text(if (asc) " ↑" else " ↓", maxLines = 1)
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

// ============================== 动效：列表离场 / 回弹（demo-04） ==============================

/** demo-04 的 spring(360, 30)。 */
private fun <T> listSpring(visibilityThreshold: T? = null) = MotionSprings.Spec360x30.spec(visibilityThreshold)

// ============================== 动效：态变状态徽章（demo-10） ==============================

/** 卡片上的运行状态：启用 / 停用，以及正在搬目录的两个过渡态。 */
private enum class ModRunState(val label: String) {
    Enabled("已启用"),
    Disabled("已停用"),
    Enabling("启用中…"),
    Disabling("停用中…"),
}

/** demo-10 的 spring(380, 32)。 */
private fun <T> badgeSpring(visibilityThreshold: T? = null) = MotionSprings.Spec380x32.spec(visibilityThreshold)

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
