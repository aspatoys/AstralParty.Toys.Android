package com.hiynet.aspatoys.ui.mods

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.data.market.MarketListItem
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.SelectionBar
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysBottomSheet
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysIconButton
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.lazyRowsPanel
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.toysShuttle
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalFocusManager
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.mods.ModIssue
import com.hiynet.aspatoys.data.mods.ModListFilter
import com.hiynet.aspatoys.data.mods.ModSort
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.ui.components.FastScroller
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.PackageReportContent
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonList
import com.hiynet.aspatoys.ui.components.rememberStoragePermissionRequest

/** 列表上方的筛选（demo-05 滑动胶囊）。 */
private enum class ModFilter(val label: String) { ALL("全部"), UPDATES("可更新"), DISABLED("已停用") }

/**
 * 模组页：打开就是已装模组的列表，更新和启停都在行里做，点行进入配置。
 *
 * 加载器的安装和管理在 `LoaderPage`；没授权或没装加载器时，这里只给一条去处理的提示。
 *
 * @param bottomInset 底栏或键盘占掉的高度，列表从它们下面滚过去。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModsScreen(
    controller: ModsController,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    updates: Map<String, MarketListItem> = emptyMap(),
    updatingId: String? = null,
    onUpdate: (MarketListItem) -> Unit = {},
    onOpenMarket: (String) -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onOpenOverview: () -> Unit = {},
    onOpenLoader: () -> Unit = {},
    onOpenProfiles: () -> Unit = {},
) {
    var showReport by remember { mutableStateOf(false) }
    LaunchedEffect(controller.report) { showReport = controller.report != null }
    val listState = rememberLazyListState()
    var filter by rememberSaveable { mutableStateOf(ModFilter.ALL) }
    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.checkContentUri(uri)
    }

    // 进页面时按需扫一次：数据没变（比如只是切了个 tab）就不重扫，
    // 市场刚装完模组则因为数据版本变了而自动重扫。
    LaunchedEffect(Unit) { controller.onEnter() }

    // 从概览点「可更新」进来：切到对应筛选并回到顶部。
    LaunchedEffect(controller.focusUpdates) {
        if (!controller.focusUpdates) return@LaunchedEffect
        if (updates.isNotEmpty()) filter = ModFilter.UPDATES
        listState.scrollToItem(0)
        controller.consumeUpdatesFocus()
    }

    val configEditor = controller.configEditor
    val reducedMotion = rememberReducedMotion()
    AnimatedContent(
        targetState = configEditor,
        // 编辑器的全部状态都在 targetState 里（text / fields / dirty…），不指定 contentKey 时
        // 每敲一个字都会被当成一次页面切换：播放转场、重建内容、丢掉焦点与滚动位置。
        // 这里只把「切换模组」算作导航，编辑内容的变化原地更新。
        contentKey = { it?.modId },
        transitionSpec = { toysShuttle(forward = targetState != null, reduced = reducedMotion) },
        label = "mods-navigation",
        modifier = modifier.fillMaxSize(),
    ) { currentConfig ->
        if (currentConfig != null) {
            ModConfigScreen(
                controller = controller,
                state = currentConfig,
                onDismiss = controller::requestCloseConfig,
                bottomInset = bottomInset,
                onOpenMarket = onOpenMarket,
            )
        } else {
            ModList(
                controller = controller,
                listState = listState,
                filter = filter,
                onFilter = { filter = it },
                updates = updates,
                updatingId = updatingId,
                bottomInset = bottomInset,
                onUpdate = onUpdate,
                onRefresh = {
                    controller.refresh()
                    onCheckUpdates()
                },
                onPickPackage = { pickZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                onOpenOverview = onOpenOverview,
                onOpenLoader = onOpenLoader,
                onOpenProfiles = onOpenProfiles,
            )
        }
    }

    if (controller.checking) {
        ToysAlertDialog(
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
        ToysBottomSheet(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModList(
    controller: ModsController,
    listState: LazyListState,
    filter: ModFilter,
    onFilter: (ModFilter) -> Unit,
    updates: Map<String, MarketListItem>,
    updatingId: String?,
    bottomInset: Dp,
    onUpdate: (MarketListItem) -> Unit,
    onRefresh: () -> Unit,
    onPickPackage: () -> Unit,
    onOpenOverview: () -> Unit,
    onOpenLoader: () -> Unit,
    onOpenProfiles: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val installed = remember(controller.installed, controller.pendingDeleteIds) {
        controller.installed.filterNot { it.name in controller.pendingDeleteIds }
    }
    val rows = remember(
        installed, controller.query, controller.sortBy, controller.sortAscending, updates, filter,
    ) {
        val visible = controller.visibleInstalled
        when (filter) {
            // 有更新的排在最前，其余保持所选排序。
            ModFilter.ALL -> visible.sortedByDescending { it.name in updates }
            ModFilter.UPDATES -> visible.filter { it.name in updates }
            ModFilter.DISABLED -> visible.filterNot { it.enabled }
        }
    }
    val pinnedUpdates = if (filter == ModFilter.DISABLED) 0 else rows.count { it.name in updates }
    var searching by rememberSaveable { mutableStateOf(controller.query.isNotEmpty()) }
    /** 多选里勾上的模组名；null = 没在多选。 */
    var picked by rememberSaveable(stateSaver = SelectionSaver) { mutableStateOf<Set<String>?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val chosen = picked?.let { names -> installed.filter { it.name in names } }.orEmpty()
    BackHandler(enabled = picked != null) { picked = null }
    val interactive = !controller.loaderBusy && !Operations.busy

    // 首次加载（还没有任何数据）用骨架屏，避免一片空白让人以为没有模组。
    val scanned = controller.scanMode.isNotBlank()
    val authorized = scanned && !controller.scanMode.startsWith("直读")
    val showSkeleton = controller.scanning && controller.installed.isEmpty()
    val canGrantDirectAccess = StorageAccess.usesLegacyPermissions || !controller.loaderRootPath.contains("/Android/data/")
    val requestStoragePermission = rememberStoragePermissionRequest(controller::refreshAccess)

    // 列表上方的条目。数量会变，快滑条要靠它算出第一个模组的下标。
    val headers = buildList<@Composable () -> Unit> {
        add {
            val selecting = picked
            if (selecting != null) SelectionTopBar(
                count = chosen.size,
                // 全选只管现在列出来的，筛选或搜索之外的不会被悄悄勾上。
                allPicked = rows.isNotEmpty() && rows.all { it.name in selecting },
                onPickAll = { all -> picked = if (all) selecting + rows.map { it.name } else selecting - rows.map { it.name }.toSet() },
                onClose = { picked = null },
            ) else ListTopBar(
                controller = controller,
                searching = searching,
                onSearching = { open ->
                    searching = open
                    if (!open) controller.clearQuery()
                },
                onPickPackage = onPickPackage,
                onSelect = { picked = emptySet() }.takeIf { interactive && installed.isNotEmpty() },
                onOpenProfiles = onOpenProfiles,
            )
        }
        if (scanned && !authorized) add {
            Notice(
                title = "还没有授权",
                detail = controller.scanError ?: "读写游戏里的模组目录需要 Shizuku 或 Root。",
                action = "去概览授权",
                onAction = onOpenOverview,
            )
        } else if (authorized && controller.installedSdkVersion == null) add {
            Notice("还没装加载器", "装好加载器，模组才会生效。", "去安装", onOpenLoader)
        }
        if (authorized) controller.scanError?.let { add { MessageBanner(it) } }
        // Android 11+ 的所有文件访问权限仍受 Android/data 的目录限制。
        if (scanned && !authorized && !controller.storageAccessGranted && canGrantDirectAccess) add {
            Notice(
                title = "需要「${StorageAccess.permissionLabel}」",
                detail = "授权后可以直接读写共享存储里的加载器目录。",
                action = "去授权",
                onAction = requestStoragePermission,
            )
        }
        controller.message?.let { text ->
            add {
                ToysGroup {
                    ToysRow(text, key = "message", titleMaxLines = 4, trailing = { ToysPillButton("知道了", controller::clearMessage, tonal = false) })
                }
            }
        }
        if (controller.issues.isNotEmpty()) add { IssuesGroup(controller.issues) }
        if (installed.isNotEmpty()) add {
            FilterRow(filter, installed.size, updates.size, installed.count { !it.enabled }, onFilter)
        }
        if (showSkeleton) add { SkeletonList(count = 6) }
        else if (rows.isEmpty()) add {
            EmptyHint(
                when {
                    controller.query.isNotBlank() -> "没有匹配「${controller.query.trim()}」的模组。"
                    installed.isNotEmpty() && filter == ModFilter.UPDATES -> "都是最新的，没有要更新的模组。"
                    installed.isNotEmpty() -> "没有停用的模组。"
                    authorized -> "还没有模组。去市场装一个，或点右上角的加号从文件安装。"
                    else -> "授权后会显示已装的模组。"
                },
            )
        }
    }

    PullToRefreshBox(
        isRefreshing = controller.scanning && controller.installed.isNotEmpty(),
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        /** 按住的行；松手后，刚撤销删除的那个模组会亮一会儿。 */
        var active by remember { mutableStateOf<String?>(null) }
        SlidingHighlightBox(
            selectedKey = (active ?: controller.recentlyRestoredModId)?.takeIf { key -> rows.any { it.name == key } },
            modifier = Modifier.fillMaxSize().clipToBounds().lazyRowsPanel(listState, headers.size, rows.size),
            highlight = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.rowHighlight, ToysShape.Medium)) },
            spring = MotionSprings.Surface,
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 12.dp, bottom = bottomInset + if (picked != null) 92.dp else 20.dp),
            ) {
                headers.forEachIndexed { index, header ->
                    item(key = "header:$index", contentType = "header") {
                        Box(Modifier.padding(horizontal = 20.dp).padding(bottom = if (index == headers.lastIndex) 14.dp else 12.dp)) { header() }
                    }
                }
                items(rows, key = { "mod:${it.name}" }, contentType = { "mod" }) { entry ->
                    val update = updates[entry.name]
                    ModRow(
                        entry = entry,
                        update = update,
                        updating = update != null && updatingId.equals(update.summary.id, ignoreCase = true),
                        busy = entry.name in controller.busyModIds,
                        interactive = interactive,
                        picked = picked?.contains(entry.name),
                        onPick = {
                            val now = picked
                            picked = when {
                                now == null -> setOf(entry.name)
                                entry.name in now -> now - entry.name
                                else -> now + entry.name
                            }
                        },
                        onActive = { pressed -> if (pressed) active = entry.name else if (active == entry.name) active = null },
                        onUpdate = { update?.let(onUpdate) },
                        onToggle = { controller.setEnabled(entry, it) },
                        onOpen = { controller.openConfig(entry) },
                        modifier = Modifier
                            .then(
                                if (reducedMotion) Modifier else Modifier.animateItem(
                                    fadeInSpec = listSpring(),
                                    placementSpec = listSpring(IntOffset.VisibilityThreshold),
                                    fadeOutSpec = listSpring(),
                                ),
                            )
                            .padding(horizontal = 24.dp)
                            .highlightAnchor(entry.name),
                    )
                }
            }
        }
        LaunchedEffect(controller.recentlyRestoredModId, rows) {
            val restored = controller.recentlyRestoredModId ?: return@LaunchedEffect
            val index = rows.indexOfFirst { it.name == restored }
            if (index < 0 || listState.layoutInfo.visibleItemsInfo.any { it.key == "mod:$restored" }) return@LaunchedEffect
            if (reducedMotion) listState.scrollToItem(headers.size + index)
            else listState.animateScrollToItem(headers.size + index)
        }
        if (!showSkeleton && rows.isNotEmpty()) {
            Box(Modifier.fillMaxSize().padding(bottom = bottomInset)) {
                FastScroller(
                    listState = listState,
                    itemCount = rows.size,
                    firstItemIndex = headers.size,
                    labelForIndex = { idx -> if (idx < pinnedUpdates) "可更新" else ModListFilter.indexLabel(rows[idx], controller.sortBy) },
                    subtitleForIndex = { idx -> rows[idx].shownName },
                )
            }
        }
        SelectionBar(
            visible = picked != null,
            count = chosen.size,
            enabled = controller.canChangeMany,
            onEnable = {
                controller.setEnabledMany(chosen, true)
                picked = null
            },
            onDisable = {
                controller.setEnabledMany(chosen, false)
                picked = null
            },
            onDelete = { deleting = true },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset),
        )
    }

    if (deleting && chosen.isNotEmpty()) ConfirmDialog(
        title = "删除 ${chosen.size} 个模组？",
        lines = listOfNotNull(
            chosen.joinToString("、") { it.shownName },
            "模组文件和各自的配置都会删掉。",
            "其中有随加载器附带的模组，重新安装加载器可以装回来。".takeIf { chosen.any(controller::isBuiltIn) },
            "确认后有几秒可以撤销，之后找不回来。只是暂时不用，可以改成停用。",
        ),
        confirmLabel = "删除",
        danger = true,
        onConfirm = {
            deleting = false
            if (controller.requestDeleteMods(chosen)) picked = null
        },
        onDismiss = { deleting = false },
    )
}

private val SelectionSaver = Saver<Set<String>?, ArrayList<String>>(save = { it?.let(::ArrayList) }, restore = { it.toSet() })

/** 多选时的顶栏：已选几个，全选和退出。 */
@Composable
private fun SelectionTopBar(count: Int, allPicked: Boolean, onPickAll: (Boolean) -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        ToysIconButton(R.drawable.ic_close, "退出多选", onClose, Modifier.offset(x = (-12).dp))
        Row(Modifier.weight(1f).offset(x = (-8).dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("已选", style = MaterialTheme.typography.titleLarge.onPage())
            RollingNumber(count.toLong(), style = MaterialTheme.typography.titleLarge.onPage())
        }
        ToysPillButton(if (allPicked) "取消全选" else "全选", { onPickAll(!allPicked) }, tonal = false)
    }
}

/** 一个模组：名称、一句说明、更新和开关。版本、作者这些在点进去之后看。长按进入多选。 */
@Composable
private fun ModRow(
    entry: ModEntry,
    update: MarketListItem?,
    updating: Boolean,
    busy: Boolean,
    interactive: Boolean,
    /** 多选时是否勾上；null = 没在多选。 */
    picked: Boolean?,
    onPick: () -> Unit,
    onActive: (Boolean) -> Unit,
    onUpdate: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    LaunchedEffect(pressed || focused) { onActive(pressed || focused) }
    DisposableEffect(Unit) { onDispose { onActive(false) } }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(ToysShape.Medium)
            .then(
                if (picked != null) Modifier.toggleable(picked, interactions, indication = null, role = Role.Checkbox, onValueChange = { onPick() })
                else Modifier.combinedClickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = interactive && !busy,
                    role = Role.Button,
                    onClickLabel = "打开配置",
                    onLongClickLabel = "多选",
                    onLongClick = onPick,
                    onClick = onOpen,
                ),
            )
            .heightIn(min = 60.dp)
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (picked != null) Checkbox(picked, onCheckedChange = null, modifier = Modifier.padding(end = 4.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    entry.shownName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                entry.platformBadge?.let { Pill(it, scheme.tertiaryContainer, scheme.onTertiaryContainer) }
            }
            // 说明会随状态变：正在启停、有更新、平时的一句话介绍（demo-10）。
            RollingReel(
                targetState = when {
                    busy -> if (entry.enabled) "正在启用…" else "正在停用…"
                    updating -> "正在更新…"
                    update != null -> "可更新到 ${marketVersion(update.summary.latestVersion)}"
                    else -> entry.description.ifBlank { entry.author.ifBlank { entry.name } }
                },
                label = "mod-row-detail",
            ) { text ->
                Text(
                    text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (update != null && !busy) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (picked != null) {
            // 勾选时整行都是复选框，开关换成一个词，免得点错。
            Text(if (entry.enabled) "已启用" else "已停用", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            return@Row
        }
        if (update != null) ToysPillButton("更新", onUpdate, enabled = interactive && !busy)
        Switch(
            checked = entry.enabled,
            onCheckedChange = onToggle,
            enabled = interactive,
            modifier = Modifier.semantics { contentDescription = "启用 ${entry.shownName}" },
        )
    }
}

@Composable
private fun ListTopBar(
    controller: ModsController,
    searching: Boolean,
    onSearching: (Boolean) -> Unit,
    onPickPackage: () -> Unit,
    onSelect: (() -> Unit)?,
    onOpenProfiles: () -> Unit,
) {
    Column {
        ToysTopBar("模组") {
            ToysIconButton(if (searching) R.drawable.ic_close else R.drawable.ic_search, if (searching) "关闭搜索" else "搜索", { onSearching(!searching) })
            ToysIconButton(R.drawable.ic_add, "从文件安装模组包", onPickPackage)
            MoreMenu(
                listOf(
                    ToysMenuItem("多选", enabled = onSelect != null) { onSelect?.invoke() },
                    ToysMenuItem("模组方案", onClick = onOpenProfiles),
                ) + ModSort.entries.map { sort ->
                    val current = controller.sortBy == sort
                    ToysMenuItem(
                        label = "按${sort.label}排序",
                        selected = current,
                        note = if (current) (if (controller.sortAscending) "升序" else "降序") else null,
                        onClick = { controller.selectSort(sort) },
                    )
                },
                modifier = Modifier.offset(x = 12.dp),
            )
        }
        MotionExpandable(searching) { SearchField(controller) }
    }
}

@Composable
private fun SearchField(controller: ModsController) {
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    // 刚点开搜索时直接弹键盘；带着旧关键词回到这一页时不抢焦点。
    LaunchedEffect(Unit) { if (controller.query.isEmpty()) focus.requestFocus() }
    OutlinedTextField(
        value = controller.query,
        onValueChange = controller::updateQuery,
        singleLine = true,
        shape = ToysShape.Medium,
        placeholder = { Text("名称、ID、作者或说明") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).focusRequester(focus),
    )
}

@Composable
private fun FilterRow(filter: ModFilter, total: Int, updates: Int, disabled: Int, onFilter: (ModFilter) -> Unit) {
    SlidingPillSegmentedRow(
        options = ModFilter.entries,
        selected = filter,
        onSelect = onFilter,
        modifier = Modifier.fillMaxWidth(),
    ) { option, _ ->
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(option.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            RollingNumber(
                when (option) {
                    ModFilter.ALL -> total
                    ModFilter.UPDATES -> updates
                    ModFilter.DISABLED -> disabled
                }.toLong(),
                style = MaterialTheme.typography.labelLarge,
                color = LocalContentColor.current,
            )
        }
    }
}

/** 还差哪一步：一句话和一个去处理的按钮。 */
@Composable
private fun Notice(title: String, detail: String, action: String, onAction: () -> Unit) {
    ToysGroup {
        ToysRow(title, subtitle = detail, subtitleMaxLines = 4, trailing = { ToysPillButton(action, onAction) })
    }
}

/** 扫描发现的问题，默认收起，点开看每一条。 */
@Composable
private fun IssuesGroup(issues: List<ModIssue>) {
    var open by rememberSaveable { mutableStateOf(false) }
    ToysGroup {
        ToysExpandableRow("发现 ${issues.size} 个问题", open, { open = it }, key = "issues") {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                issues.forEach { issue ->
                    val color = when (issue.level) {
                        ModIssue.Level.ERROR -> MaterialTheme.colorScheme.error
                        ModIssue.Level.WARNING -> MaterialTheme.colorScheme.tertiary
                        ModIssue.Level.INFO -> MaterialTheme.colorScheme.onSurface
                    }
                    Column {
                        Text(issue.modName, style = MaterialTheme.typography.labelLarge, color = color)
                        Text(issue.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().toysPanel().padding(16.dp),
    )
}

/** demo-04 的 spring(360, 30)。 */
private fun <T> listSpring(visibilityThreshold: T? = null) = MotionSprings.Spec360x30.spec(visibilityThreshold)
