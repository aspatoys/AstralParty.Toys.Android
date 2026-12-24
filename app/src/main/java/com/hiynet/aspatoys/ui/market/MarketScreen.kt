package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.ui.motion.shimmerSweep
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animate
import androidx.compose.foundation.focusable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import com.hiynet.aspatoys.ui.theme.ToysShape
import kotlinx.coroutines.Job
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hiynet.aspatoys.core.AspatoysProtocol
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.MarketModDetail
import com.hiynet.aspatoys.data.market.MarketModVersion
import com.hiynet.aspatoys.data.market.ResourceDetail
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.ResourceVersion
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.Destination
import com.hiynet.aspatoys.ui.LocalDockFlights
import com.hiynet.aspatoys.ui.components.CoverThumb
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.PackageReportContent
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonBlock
import com.hiynet.aspatoys.ui.components.SkeletonDetail
import com.hiynet.aspatoys.ui.components.SkeletonLine
import com.hiynet.aspatoys.ui.components.SkeletonList
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.motion.SlidingHighlightDefaults
import com.hiynet.aspatoys.ui.motion.SlidingHighlightScope
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 市场页：搜索 / 排序 / 标签筛选 → 目录 → 详情 → 下载并安装。
 *
 * 下载边下边算 SHA-256，检查通过就直接经 Shizuku 写进加载器；检查没过则停在报告里，
 * 把「为什么没装」说清楚（哈希不符、包结构不对、SDK 门槛、降级）。
 *
 * 动效（系统关掉动画时全部退化为直接切换，颜色与文字照常）：
 * - 市场切换、排序、类型 / 标签筛选用滑动胶囊分段器，计数、页码、下载百分比按位滚动（demo-05）；
 * - 点卡片时封面和标题以共享元素「长」进详情卡片头，关闭时飞回原位；下载或安装失败时卡片横向告警抖动（demo-06）；
 * - 安装成功后封面沿弧线飞进底部导航的「模组」（资源是「自定义」）图标，图标弹一下接住（demo-15，见 [com.hiynet.aspatoys.ui.DockFlights]）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
@Composable
fun MarketScreen(
    controller: MarketController,
    modifier: Modifier = Modifier,
) {
    var showReport by remember { mutableStateOf(false) }
    LaunchedEffect(controller.report) { showReport = controller.report != null }

    val modRows = controller.displayedMods
    LaunchedEffect(modRows, controller.mode, controller.consentGranted) {
        if (controller.consentGranted && controller.mode == MarketController.Mode.MODS) {
            controller.loadPinnedCovers(modRows)
        }
    }

    // 首次进入市场页：已同意就先拉当前分栏的目录，不必再点刷新。
    LaunchedEffect(Unit) {
        if (controller.consentGranted && !controller.loading) {
            if (controller.mode == MarketController.Mode.RESOURCES) {
                if (controller.resourceItems.isEmpty()) controller.refreshResources()
            } else if (controller.items.isEmpty()) {
                controller.refresh()
            }
        }
        controller.syncInstalled()
    }

    val reducedMotion = rememberReducedMotion()
    // 点开列表卡片时记下的卡片头：详情还在加载时就有封面和名字可以变形过去。
    var pendingModHeader by remember { mutableStateOf<CardHeader?>(null) }
    var pendingResHeader by remember { mutableStateOf<CardHeader?>(null) }

    // 安装成功 → 封面飞进底部导航（demo-15）。
    val coverAnchors = remember { mutableMapOf<String, Rect>() }
    val dockFlights = LocalDockFlights.current
    val enteredAt = remember { SystemClock.uptimeMillis() }
    val landing = controller.landing
    // 失败抖动同理：等进度面板让开再抖，否则抖在面板下面白抖了。
    var shownFailure by remember { mutableStateOf<InstallFailure?>(null) }
    LaunchedEffect(controller.failure) {
        val failure = controller.failure ?: return@LaunchedEffect
        snapshotFlow { Operations.current == null || Operations.collapsed }.first { it }
        shownFailure = failure
    }
    LaunchedEffect(landing, dockFlights, reducedMotion) {
        val signal = landing ?: return@LaunchedEffect
        // 页面不在时完成的安装不补放；减少动画时不飞。
        if (signal.at < enteredAt || dockFlights == null || reducedMotion) {
            controller.consumeLanding()
            return@LaunchedEffect
        }
        // 进度面板是独立窗口，飞行画在它下面看不见：等它关掉或收成胶囊再飞。
        snapshotFlow { Operations.current == null || Operations.collapsed }.first { it }
        val target = if (signal.resource) Destination.CUSTOMIZE else Destination.MODS
        // 详情开着就从详情卡片头起飞，否则从列表里那张卡片起飞；都不在屏幕上就只让图标弹一下。
        val from = coverAnchors[DetailAnchorPrefix + signal.cardKey] ?: coverAnchors[signal.cardKey]
        val cover = if (from == null) null else controller.covers[signal.coverKey]?.let { path ->
            withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
        }
        val source = coverAnchors[DetailAnchorPrefix + signal.cardKey] ?: coverAnchors[signal.cardKey]
        if (source == null || !dockFlights.launch(source, cover, signal.title, target)) dockFlights.bump(target)
        controller.consumeLanding()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val detail = controller.detail
        val detailOpen = detail != null || controller.detailLoading || controller.detailError != null
        val resDetail = controller.resourceDetail
        val resDetailOpen = resDetail != null || controller.resourceDetailLoading || controller.resourceDetailError != null

        // 详情加载好之后以详情为准；还在加载时只沿用与当前目标 ID 一致的卡片头，避免外部深链闪现上一张卡。
        val modHeader = detail?.let { CardHeader("mod:${it.id}", it.name.ifBlank { it.id }, it.id) }
            ?: pendingModHeader?.takeIf {
                controller.detailLoading && it.key.equals("mod:${controller.detailTargetId}", ignoreCase = true)
            }
        val resHeader = resDetail?.let { CardHeader("res:${it.id}", it.name.ifBlank { it.id }, "res:${it.id}") }
            ?: pendingResHeader?.takeIf {
                controller.resourceDetailLoading && it.key.equals("res:${controller.resourceDetailTargetId}", ignoreCase = true)
            }
        // 当前「被拿起来」的那张卡：它在列表里的封面和标题让位给详情卡片头。
        val liftedKey = when {
            detailOpen -> modHeader?.key
            resDetailOpen -> resHeader?.key
            else -> null
        }

        SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
        CompositionLocalProvider(
            LocalCardMorph provides if (reducedMotion) null else this,
            LocalLiftedCard provides liftedKey,
            LocalCoverAnchors provides coverAnchors,
            LocalShownFailure provides shownFailure,
        ) {

        val currentEmpty = if (controller.mode == MarketController.Mode.RESOURCES) controller.resourceItems.isEmpty() else controller.items.isEmpty()

        val modal = detailOpen || resDetailOpen
        PullToRefreshBox(
            isRefreshing = controller.loading && !currentEmpty,
            onRefresh = {
                        if (controller.consentGranted && !modal) {
                            if (controller.mode == MarketController.Mode.MODS) controller.checkModUpdates(force = true)
                            controller.refreshCurrent()
                        }
                    },
            modifier = Modifier.fillMaxSize(),
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().then(
                if (modal) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false } else Modifier,
            ),
            userScrollEnabled = !modal,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "market-heading") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.clearAndSetSemantics { contentDescription = controller.mode.label },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RollingReel(
                            targetState = controller.mode,
                            direction = ::marketModeDirection,
                            label = "market-title-reel",
                        ) { mode ->
                            Text(
                                if (mode == MarketController.Mode.RESOURCES) "资源" else "模组",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            "市场",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    RollingReel(
                        targetState = controller.mode,
                        direction = ::marketModeDirection,
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.TopStart,
                        label = "market-subtitle-reel",
                    ) { mode ->
                        Text(
                            if (mode == MarketController.Mode.RESOURCES)
                                "发现内容包、卡面、角色皮肤、音效与主页背景，多线程断点续传并自动导入 Content Patcher。"
                            else
                                "发现模组，查看详情并多线程下载安装。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item(key = "market-mode") {
                // demo-05 滑动胶囊分段器：模组 / 资源两个市场之间，胶囊以弹簧滑过去。
                SlidingPillSegmentedRow(
                    options = MarketController.Mode.entries,
                    selected = controller.mode,
                    onSelect = controller::switchMode,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                ) { m, _ -> Text(m.label, style = MaterialTheme.typography.labelLarge) }
            }
            item(key = "market-search") {
                MarketSearchBar(controller)
            }
            item(key = "market-filters") {
                MarketFilters(controller)
            }

            if (controller.message != null) {
                item(key = "market-message") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        MessageBanner(
                            text = controller.message!!,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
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

            if (controller.error != null && currentEmpty) {
                item(key = "market-error") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        MessageBanner(
                            text = controller.error!!,
                            modifier = Modifier.padding(12.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(onClick = controller::refreshCurrent) { Text("重试") }
                            OutlinedButton(onClick = controller::clearError) { Text("关闭") }
                        }
                    }
                }
            }

            when {
                !controller.consentGranted -> item(key = "market-consent") {
                    ConsentGateBox(onReview = controller::reviewConsent)
                }

                controller.loading && currentEmpty -> item(key = "market-skeleton") {
                    Box(modifier = Modifier.padding(horizontal = 12.dp)) {
                        SkeletonList(count = 5, market = true)
                    }
                }

                currentEmpty && controller.error == null -> item(key = "market-empty") {
                    EmptyBox(if (controller.mode == MarketController.Mode.RESOURCES) "资源市场里没有匹配的资源。" else "市场里没有匹配的模组。")
                }

                controller.mode == MarketController.Mode.RESOURCES -> {
                    items(controller.resourceItems, key = { "res:${it.summary.id}" }) { item ->
                        ResourceRow(
                            item = item,
                            coverPath = controller.covers["res:${item.summary.id}"],
                            onOpen = {
                                pendingResHeader = CardHeader(
                                    "res:${item.summary.id}",
                                    item.summary.name.ifBlank { item.summary.id },
                                    "res:${item.summary.id}",
                                )
                                controller.openResourceDetail(item.summary.id)
                            },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                        )
                    }
                    item(key = "market-resource-pager") { ResourcePager(controller) }
                }

                else -> {
                    items(modRows, key = { "mod:${it.summary.id}" }) { item ->
                        MarketRow(
                            item = item,
                            coverPath = controller.covers[item.summary.id],
                            onOpen = {
                                pendingModHeader = CardHeader(
                                    "mod:${item.summary.id}",
                                    item.summary.name.ifBlank { item.summary.id },
                                    item.summary.id,
                                )
                                controller.openDetail(item.summary.id)
                            },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .then(if (reducedMotion) Modifier else Modifier.animateItem()),
                        )
                    }
                    item(key = "market-mod-pager") { MarketPager(controller) }
                }
            }
        }
        }

        if (controller.showConsent) {
            MarketConsentDialog(
                baseUrl = controller.baseUrl,
                onAccept = controller::acceptConsent,
                onDismiss = controller::dismissConsent,
            )
        }

        // 详情层画在同一棵组合树里（不再用 ModalBottomSheet / Dialog 另开窗口），
        // 列表卡片的封面和标题才能以共享元素的方式「长」进详情卡片头。
        DetailLayer(
            visible = detailOpen,
            wide = wide,
            title = "模组详情",
            onDismiss = controller::closeDetail,
        ) {
            // 退场动画期间 controller.detail 已经清空：用最后一次的内容画完，卡片头才能变形回列表。
            val shown = rememberLatest(detail, keep = detailOpen)
            val header = rememberLatest(modHeader, keep = detailOpen)
            val requestedVersion = rememberLatest(controller.detailRequestedVersion, keep = detailOpen)
            MarketDetailSheet(controller, shown, header, requestedVersion)
        }

        DetailLayer(
            visible = resDetailOpen,
            wide = wide,
            title = "资源详情",
            onDismiss = controller::closeResourceDetail,
        ) {
            val shown = rememberLatest(resDetail, keep = resDetailOpen)
            val header = rememberLatest(resHeader, keep = resDetailOpen)
            val requestedVersion = rememberLatest(controller.resourceDetailRequestedVersion, keep = resDetailOpen)
            ResourceDetailSheet(controller, shown, header, requestedVersion)
        }

        // 下载 / 安装进度画在全局进度面板（Operations）里；检查报告等面板关掉再弹，免得两层叠在一起。
        val report = controller.report
        if (showReport && report != null && Operations.current == null) {
            Dialog(
                onDismissRequest = {
                    showReport = false
                    controller.dismissReport()
                },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .fillMaxHeight(0.85f)
                        .widthIn(max = 720.dp),
                    shape = ToysShape.Large,
                    tonalElevation = 6.dp,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 16.dp),
                    ) {
                        PackageReportContent(report)
                        if (report.success) {
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { controller.installReport() },
                                enabled = controller.download == null,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("写入加载器") }
                        }
                        Spacer(Modifier.height(16.dp))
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
        }
        }
    }
}

@Composable
private fun MarketPager(controller: MarketController) {
    if (controller.items.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = { controller.goToPage(controller.page - 1) },
            enabled = controller.page > 1 && !controller.loading,
        ) { Text("上一页") }
        PagerCounter(page = controller.page, pageCount = controller.pageCount, total = controller.total)
        OutlinedButton(
            onClick = { controller.goToPage(controller.page + 1) },
            enabled = controller.page < controller.pageCount && !controller.loading,
        ) { Text("下一页") }
    }
}

@Composable
private fun MarketSearchBar(controller: MarketController) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val submit: () -> Unit = {
        controller.submitSearch()
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = controller.query,
            onValueChange = controller::updateQuery,
            singleLine = true,
            placeholder = {
                Row(
                    modifier = Modifier.clearAndSetSemantics {
                        contentDescription = if (controller.mode == MarketController.Mode.RESOURCES) {
                            "搜索资源名称或作者"
                        } else {
                            "搜索模组名称或作者"
                        }
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("搜索", maxLines = 1)
                    RollingReel(
                        targetState = controller.mode,
                        direction = ::marketModeDirection,
                        label = "market-placeholder-reel",
                    ) { mode ->
                        Text(
                            if (mode == MarketController.Mode.RESOURCES) "资源" else "模组",
                            maxLines = 1,
                        )
                    }
                    Text("名称或作者", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = submit) { Text("搜索") }
    }
}

@Composable
private fun MarketFilters(controller: MarketController) {
    val isResources = controller.mode == MarketController.Mode.RESOURCES
    val activeTags = if (isResources) controller.resourceTags else controller.tags
    Column(modifier = Modifier.fillMaxWidth()) {
        MotionExpandable(expanded = isResources) {
            Column(modifier = Modifier.fillMaxWidth()) {
                ChipStrip(selectedKey = controller.resourceType) {
                    FilterChip(
                        selected = controller.resourceType.isEmpty(),
                        onClick = { controller.updateResourceType("") },
                        label = { Text("全部类型") },
                        colors = slidingChipColors(),
                        modifier = Modifier.highlightAnchor(""),
                    )
                    val typeOptions = if (controller.resourceTypes.isNotEmpty()) {
                        controller.resourceTypes.map { it.type to it.displayName.ifBlank { resourceTypeLabel(it.type) } }
                    } else {
                        listOf(
                            "content_pack" to "内容包",
                            "card_skin" to "卡面",
                            "character_skin" to "角色",
                            "audio_skin" to "音效",
                            "home_background" to "主页背景",
                            "rml_bundle" to "资源 MOD",
                        )
                    }
                    typeOptions.forEach { (typeKey, label) ->
                        FilterChip(
                            selected = controller.resourceType == typeKey,
                            onClick = { controller.updateResourceType(typeKey) },
                            label = { Text(label) },
                            colors = slidingChipColors(),
                            modifier = Modifier.highlightAnchor(typeKey),
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
        SortSwitch(controller)
        if (activeTags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            ChipStrip(selectedKey = controller.tag) {
                FilterChip(
                    selected = controller.tag.isEmpty(),
                    onClick = { controller.updateTag("") },
                    label = { Text("全部标签") },
                    colors = slidingChipColors(),
                    modifier = Modifier.highlightAnchor(""),
                )
                activeTags.forEach { tag ->
                    FilterChip(
                        selected = controller.tag == tag,
                        onClick = { controller.updateTag(tag) },
                        label = { Text(tag) },
                        colors = slidingChipColors(),
                        modifier = Modifier.highlightAnchor(tag),
                    )
                }
            }
        }
        val count = if (isResources) controller.resourceTotal else controller.total
        val nonEmpty = if (isResources) controller.resourceItems.isNotEmpty() else controller.items.isNotEmpty()
        if (nonEmpty) {
            // demo-05 里程表数字：翻页、换筛选后计数按位滚动，文字和单位不动。
            RollingNumber(
                if (isResources) "共 $count 个资源" else "共 $count 个模组",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

/** 排序：三选一的滑动胶囊分段器（demo-05）。 */
@Composable
private fun SortSwitch(controller: MarketController) {
    SlidingPillSegmentedRow(
        options = SortOptions,
        selected = SortOptions.firstOrNull { it.first == controller.sort } ?: SortOptions.first(),
        onSelect = { controller.updateSort(it.first) },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
    ) { option, _ -> Text(option.second, style = MaterialTheme.typography.labelLarge) }
}

private val SortOptions = listOf(
    MarketController.SortDownloads to "下载量",
    MarketController.SortUpdated to "最近更新",
    MarketController.SortName to "名称",
)

/**
 * 可横向滚动的一排筛选 chip，选中底板在 chip 之间以弹簧滑移（demo-05 layoutId 分段器的多选项版）。
 * 底板容器放在滚动内容里面，滚动时不会慢一帧。
 */
@Composable
private fun ChipStrip(selectedKey: Any?, content: @Composable SlidingHighlightScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp),
    ) {
        SlidingHighlightBox(
            selectedKey = selectedKey,
            highlight = {
                SlidingHighlightDefaults.Pill(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = FilterChipDefaults.shape,
                    shadowElevation = 0.dp,
                    height = FilterChipDefaults.Height,
                )
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

/** 选中背景交给滑动底板画，chip 自己的选中底色设成透明。 */
@Composable
private fun slidingChipColors() = FilterChipDefaults.filterChipColors(selectedContainerColor = Color.Transparent)

@Composable
private fun MarketRow(
    item: MarketListItem,
    coverPath: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = item.summary
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .shake(failureTrigger("mod:${summary.id}"))
            .fillMaxWidth()
            .toysPressFeedback(interactions)
            .toysPanel(ToysShape.Medium)
            .clickable(interactionSource = interactions, indication = LocalIndication.current, onClick = onOpen)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val cardKey = "mod:${summary.id}"
        CoverThumb(
            path = coverPath,
            modifier = Modifier.coverAnchor(cardKey).cardMorph(cardKey, MorphPart.Cover).size(64.dp),
            fallback = summary.name,
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    summary.name.ifBlank { summary.id },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).cardMorph(cardKey, MorphPart.Title),
                )
                if (item.installed) {
                    Spacer(Modifier.width(6.dp))
                    Pill(
                        if (item.updatable) "↑ 可更新 v${marketVersion(summary.latestVersion)}" else if (!item.enabled) "已停用" else "已装",
                        if (item.updatable) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        if (item.updatable) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (summary.author.isNotBlank()) append(summary.author).append(" · ")
                    if (item.updatable) append("已装 v").append(marketVersion(item.installedVersion)).append(" → ")
                    append("v").append(marketVersion(summary.latestVersion).ifBlank { "?" })
                    append(" · ").append(Formats.count(summary.downloads)).append(" 次下载")
                    if (summary.sizeBytes > 0) append(" · ").append(Formats.bytes(summary.sizeBytes))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (summary.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    summary.summary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (summary.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    summary.tags.take(4).forEach { tag -> Pill(tag) }
                }
            }
        }
    }
}

@Composable
private fun MarketDetailSheet(
    controller: MarketController,
    detail: MarketModDetail?,
    header: CardHeader?,
    requestedVersion: String? = null,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        val error = controller.detailError

        if (error != null) {
            MessageBanner(error)
        } else if (header == null) {
            SkeletonDetail()
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.shake(failureTrigger(header.key)),
            ) {
                CoverThumb(
                    path = controller.covers[header.coverKey],
                    modifier = Modifier.coverAnchor(header.key).cardMorph(header.key, MorphPart.Cover).size(84.dp),
                    fallback = header.title,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        header.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.cardMorph(header.key, MorphPart.Title),
                    )
                    Spacer(Modifier.height(4.dp))
                    if (detail == null) {
                        // 卡片头已经到位，其余部分还在路上。
                        SkeletonLine(0.45f, 11.dp)
                        return@Column
                    }
                    Text(
                        buildString {
                            if (detail.author.isNotBlank()) append(detail.author)
                            append(" · v").append(detail.latestVersion.ifBlank { "?" })
                            append(" · ").append(Formats.count(detail.downloads)).append(" 次下载")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (detail.tags.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            detail.tags.take(6).forEach { Pill(it) }
                        }
                    }
                }
            }

            if (detail == null) {
                DetailBodySkeleton()
                return@Column
            }

            if (detail.summary.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(detail.summary, style = MaterialTheme.typography.bodyMedium)
            }

            if (detail.id.isNotBlank()) {
                val webUrl = remember(controller.baseUrl, detail.id) {
                    MarketClient.modWebUrl(controller.baseUrl, detail.id)
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExternalLinkButton(webUrl, "在浏览器查看模组详情 ↗")
                    if (isHttpUrl(detail.repositoryUrl)) {
                        ExternalLinkButton(detail.repositoryUrl, "源码仓库 ↗", outlined = false)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            VersionHeading(detail.versions.size)
            Spacer(Modifier.height(8.dp))
            val matchedRequested = remember(detail.versions, requestedVersion) {
                requestedVersion?.let { wanted ->
                    detail.versions.firstOrNull { it.version.equals(wanted, ignoreCase = true) }
                }
            }
            val orderedVersions = remember(detail.versions, matchedRequested) {
                if (matchedRequested == null) detail.versions
                else listOf(matchedRequested) + detail.versions.filterNot { it === matchedRequested }
            }
            if (!requestedVersion.isNullOrBlank() && matchedRequested == null && detail.versions.isNotEmpty()) {
                MessageBanner(
                    text = "链接指定的版本 v$requestedVersion 未在当前列表找到，可从下方选择其他版本。",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.height(8.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (detail.versions.isEmpty()) {
                    Text(
                        "市场没有登记版本信息，无法下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                orderedVersions.forEach { version ->
                    val isLatest = version.version.equals(detail.latestVersion, ignoreCase = true)
                    val isRequested = matchedRequested != null && version === matchedRequested
                    VersionRow(
                        version = version,
                        isLatest = isLatest,
                        isRequested = isRequested,
                        emphasize = if (matchedRequested != null) isRequested else isLatest,
                        downloading = controller.download != null,
                        progress = controller.download?.takeIf { it.modId == detail.id && it.version == version.version },
                        onDownload = { controller.downloadVersion(version) },
                    )
                }
            }

            val body = detail.description.ifBlank { detail.readme }
            if (body.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text("说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(body, style = MaterialTheme.typography.bodySmall)
            }

            if (detail.repositoryUrl.isNotBlank() || detail.license.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                if (detail.repositoryUrl.isNotBlank()) {
                    val repoClickable = isHttpUrl(detail.repositoryUrl)
                    Text(
                        "仓库：${detail.repositoryUrl}",
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDecoration = if (repoClickable) TextDecoration.Underline else TextDecoration.None,
                        ),
                        color = if (repoClickable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = if (repoClickable) {
                            Modifier.clickable { openExternalLink(context, detail.repositoryUrl) }.padding(vertical = 4.dp)
                        } else {
                            Modifier
                        },
                    )
                }
                if (detail.license.isNotBlank()) {
                    Text(
                        "许可证：${detail.license}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun VersionRow(
    version: MarketModVersion,
    isLatest: Boolean,
    isRequested: Boolean,
    emphasize: Boolean,
    downloading: Boolean,
    progress: DownloadState?,
    onDownload: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toysPanel(ToysShape.Medium)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("v${version.version}", style = MaterialTheme.typography.titleSmall)
                if (isRequested) {
                    Spacer(Modifier.width(6.dp))
                    Pill("链接指定", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                if (isLatest) {
                    Spacer(Modifier.width(6.dp))
                    Pill("最新", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (version.sizeBytes > 0) append(Formats.bytes(version.sizeBytes)).append(" · ")
                    append("SDK ").append(version.sdkVersion.ifBlank { "未声明" })
                    version.platformBadge?.let { append(" · ").append(it) }
                    if (!version.hosted) append(" · 作者直链")
                    if (version.publishedAt.isNotBlank()) append(" · ").append(Formats.dateTime(version.publishedAt))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (version.changelog.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    version.changelog,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // 详情里只有主推版本（链接指定版本或最新版）是主按钮；其余退成线框，一屏不再并排一串实心按钮。
        EmphasisButton(primary = emphasize, onClick = onDownload, enabled = !downloading) {
            DownloadButtonLabel(progress, if (emphasize) "下载并安装" else "安装此版本")
        }
    }
}

@Composable
private fun MarketConsentDialog(
    baseUrl: String,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("【免责声明 / 风险提示】进入市场前请阅读并确认") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "下载即表示你自愿承担由此产生的一切风险",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "市场里的模组不是 AstralParty.Toys / CesiumLoader 官方提供的，全部由第三方作者独立开发和托管。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "· 模组的内容、行为、更新和兼容性均由原作者负责。Toys 只维护 CesiumLoader 官方内置 Mod；" +
                        "市场里的其余 Mod 不在维护范围，不提供任何支持。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "· 安装第三方模组可能导致游戏崩溃、存档损坏、账号异常、封禁、版本不兼容等一切损失，" +
                        "Toys 与加载器作者不承担任何责任。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "· 下载的模组包仅做 SHA-256 完整性校验，不代表安全、合法或可用。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "当前市场提供地址：$baseUrl",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "默认市场链接由 CesiumLoader 与 AstralParty.Toys 官方提供；若你已在设置中改为自定义地址，" +
                        "该地址由其运营者负责。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onAccept) { Text("我已知晓并自愿承担风险") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("不同意，退出市场") }
        },
    )
}

@Composable
private fun LoadingBox(text: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(12.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyBox(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** 没有同意免责声明时市场是关闭的：不给任何联网机会，只提供重新阅读说明的入口。 */
@Composable
private fun ConsentGateBox(onReview: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "未同意免责声明，市场已关闭",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "未同意时 App 不会连接市场服务。如需使用，请重新查看并同意说明。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onReview) { Text("查看说明") }
    }
}

/** 市场语言设置项用到的标签，供设置页展示。 */
fun languageLabel(tag: String): String = when (tag) {
    "zh-Hans" -> "简体中文"
    "zh-Hant" -> "繁體中文"
    "en" -> "English"
    "ja" -> "日本語"
    else -> AppSettings.resolveLanguage(tag)
}

private fun resourceTypeLabel(type: String): String = when (type.lowercase()) {
    "content_pack" -> "内容包"
    "card_skin" -> "卡面"
    "character_skin" -> "角色"
    "audio_skin" -> "音效"
    "home_background" -> "主页背景"
    "rml_bundle" -> "资源 MOD"
    else -> type.ifBlank { "资源" }
}

@Composable
private fun ResourcePager(controller: MarketController) {
    if (controller.resourceItems.isEmpty()) return
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = { controller.refreshResources(controller.resourcePage - 1) },
            enabled = controller.resourcePage > 1 && !controller.loading,
        ) { Text("上一页") }
        PagerCounter(page = controller.resourcePage, pageCount = controller.resourcePageCount, total = controller.resourceTotal)
        OutlinedButton(
            onClick = { controller.refreshResources(controller.resourcePage + 1) },
            enabled = controller.resourcePage < controller.resourcePageCount && !controller.loading,
        ) { Text("下一页") }
    }
}

@Composable
private fun PagerCounter(page: Int, pageCount: Int, total: Int) {
    val style = MaterialTheme.typography.bodySmall
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("  第 ", style = style, color = color)
        RollingNumber("$page", style = style, color = color)
        Text(" / ", style = style, color = color)
        RollingNumber("$pageCount", style = style, color = color)
        Text(" 页 · 共 ", style = style, color = color)
        RollingNumber("$total", style = style, color = color)
        Text(" 个  ", style = style, color = color)
    }
}

@Composable
private fun ResourceRow(
    item: ResourceListItem,
    coverPath: String?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = item.summary
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .shake(failureTrigger("res:${s.id}"))
            .fillMaxWidth()
            .toysPressFeedback(interactions)
            .toysPanel(ToysShape.Medium)
            .clickable(interactionSource = interactions, indication = LocalIndication.current, onClick = onOpen)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val cardKey = "res:${s.id}"
        CoverThumb(path = coverPath, modifier = Modifier.coverAnchor(cardKey).cardMorph(cardKey, MorphPart.Cover).size(64.dp), fallback = s.name)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(s.typeName.ifBlank { resourceTypeLabel(s.type) })
                Text(
                    s.name.ifBlank { s.id },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).cardMorph(cardKey, MorphPart.Title),
                )
                if (item.installed) {
                    Pill(
                        if (item.updatable) "可更新 v${s.latestVersion}" else "已装",
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (s.author.isNotBlank()) append(s.author).append(" · ")
                    append("v").append(s.latestVersion.ifBlank { "?" })
                    append(" · ").append(Formats.count(s.downloads)).append(" 次下载")
                    if (s.sizeBytes > 0) append(" · ").append(Formats.bytes(s.sizeBytes))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (s.summary.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(s.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (s.tags.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    s.tags.take(4).forEach { Pill(it) }
                }
            }
        }
    }
}

@Composable
private fun ResourceDetailSheet(
    controller: MarketController,
    detail: ResourceDetail?,
    header: CardHeader?,
    requestedVersion: String? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        if (controller.resourceDetailError != null) {
            MessageBanner(controller.resourceDetailError!!)
        } else if (header == null) {
            SkeletonDetail()
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.shake(failureTrigger(header.key)),
            ) {
                CoverThumb(
                    path = controller.covers[header.coverKey],
                    modifier = Modifier.coverAnchor(header.key).cardMorph(header.key, MorphPart.Cover).size(84.dp),
                    fallback = header.title,
                )
                Column(modifier = Modifier.weight(1f)) {
                    if (detail != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Pill(detail.typeName.ifBlank { resourceTypeLabel(detail.type) })
                            if (detail.contentRating != "general" && detail.contentRating.isNotBlank()) {
                                Pill(detail.contentRating)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        header.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.cardMorph(header.key, MorphPart.Title),
                    )
                    Spacer(Modifier.height(4.dp))
                    if (detail == null) {
                        SkeletonLine(0.45f, 11.dp)
                        return@Column
                    }
                    Text(
                        buildString {
                            if (detail.author.isNotBlank()) append(detail.author)
                            append(" · v").append(detail.latestVersion.ifBlank { "?" })
                            append(" · ").append(Formats.count(detail.downloads)).append(" 次下载")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (detail == null) {
                DetailBodySkeleton()
                return@Column
            }

            if (detail.summary.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(detail.summary, style = MaterialTheme.typography.bodyMedium)
            }

            if (detail.id.isNotBlank()) {
                val webUrl = remember(controller.baseUrl, detail.id) {
                    MarketClient.resourceWebUrl(controller.baseUrl, detail.id)
                }
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExternalLinkButton(webUrl, "在浏览器查看资源详情 ↗")
                    if (isHttpUrl(detail.repositoryUrl)) {
                        ExternalLinkButton(detail.repositoryUrl, "源码仓库 ↗", outlined = false)
                    }
                }
            }

            if (detail.type.lowercase() in setOf("card_skin", "character_skin", "audio_skin")) {
                Spacer(Modifier.height(10.dp))
                MessageBanner(
                    text = "该旧版皮肤包下载后将自动转换为 Content Patcher 内容包，并停用旧版冲突皮肤模组。",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            VersionHeading(detail.versions.size)
            Spacer(Modifier.height(8.dp))
            val matchedRequested = remember(detail.versions, requestedVersion) {
                requestedVersion?.let { wanted ->
                    detail.versions.firstOrNull { it.version.equals(wanted, ignoreCase = true) }
                }
            }
            val orderedVersions = remember(detail.versions, matchedRequested) {
                if (matchedRequested == null) detail.versions
                else listOf(matchedRequested) + detail.versions.filterNot { it === matchedRequested }
            }
            if (!requestedVersion.isNullOrBlank() && matchedRequested == null && detail.versions.isNotEmpty()) {
                MessageBanner(
                    text = "链接指定的版本 v$requestedVersion 未在当前列表找到，可从下方选择其他版本。",
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Spacer(Modifier.height(8.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                orderedVersions.forEach { version ->
                    val isLatest = version.version.equals(detail.latestVersion, ignoreCase = true)
                    val isRequested = matchedRequested != null && version === matchedRequested
                    ResourceVersionRow(
                        version = version,
                        isLatest = isLatest,
                        isRequested = isRequested,
                        emphasize = if (matchedRequested != null) isRequested else isLatest,
                        downloading = controller.download != null,
                        progress = controller.download?.takeIf { it.modId == detail.id && it.version == version.version },
                        onDownload = { controller.downloadResourceVersion(version) },
                    )
                }
            }

            val body = detail.description.ifBlank { detail.readme }
            if (body.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text("说明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(body, style = MaterialTheme.typography.bodySmall)
            }

            if (detail.credits.isNotEmpty() || detail.license.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                if (detail.license.isNotBlank()) {
                    Text("许可证：${detail.license}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                detail.credits.forEach { c ->
                    Text(
                        "${c.role.ifBlank { "致谢" }}：${c.name}" + if (c.note.isNotBlank()) "（${c.note}）" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResourceVersionRow(
    version: ResourceVersion,
    isLatest: Boolean,
    isRequested: Boolean,
    emphasize: Boolean,
    downloading: Boolean,
    progress: DownloadState?,
    onDownload: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toysPanel(ToysShape.Medium).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("v${version.version}", style = MaterialTheme.typography.titleSmall)
                if (isRequested) {
                    Spacer(Modifier.width(6.dp))
                    Pill("链接指定", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                }
                if (isLatest) {
                    Spacer(Modifier.width(6.dp))
                    Pill("最新", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (version.sizeBytes > 0) append(Formats.bytes(version.sizeBytes))
                    if (version.fileCount > 0) append(" · ").append(version.fileCount).append(" 文件")
                    version.platformBadge?.let { append(" · ").append(it) }
                    if (version.publishedAt.isNotBlank()) append(" · ").append(Formats.dateTime(version.publishedAt))
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (version.changelog.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(version.changelog, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        EmphasisButton(primary = emphasize, onClick = onDownload, enabled = !downloading) {
            DownloadButtonLabel(progress, if (emphasize) "下载并安装" else "安装此版本")
        }
    }
}

private fun isHttpUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

@Composable
private fun ExternalLinkButton(url: String, label: String, outlined: Boolean = true) {
    val context = LocalContext.current
    var copied by remember(url) { mutableIntStateOf(0) }
    val modifier = Modifier.shimmerSweep(copied, shape = ToysShape.Full)
    val open = { openExternalLink(context, url) { copied++ } }
    if (outlined) OutlinedButton(onClick = open, modifier = modifier) { Text(label) }
    else TextButton(onClick = open, modifier = modifier) { Text(label) }
}

private fun openExternalLink(context: Context, url: String, onCopied: () -> Unit = {}) {
    val trimmed = url.trim()
    if (!isHttpUrl(trimmed)) return
    val target = AspatoysProtocol.withInternalOrigin(trimmed) ?: trimmed
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        val copied = runCatching {
            val clipboard = checkNotNull(context.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText("URL", target))
        }.isSuccess
        if (copied) {
            onCopied()
            Snackbars.show("无法打开浏览器，已复制链接到剪贴板")
        } else Snackbars.show("无法打开浏览器或复制链接")
    }
}

// ============================== 卡片 → 详情 共享元素（demo-06） ==============================

/**
 * 详情卡片头：列表里点开时就已知的封面与名字。详情还在加载时先拿它画卡片头，
 * 封面和标题才能在点下去的那一刻就开始从列表「长」进详情。
 *
 * [key] 是共享元素的身份（`mod:<id>` / `res:<id>`）；[coverKey] 是 [MarketController.covers] 里的键。
 */
private data class CardHeader(val key: String, val title: String, val coverKey: String)

/** 一张卡片里参与变形的部件。 */
private enum class MorphPart { Cover, Title }

/** 共享元素的作用域；减少动画时为 null，所有部件原样显示、不做变形。 */
private val LocalCardMorph = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** 详情层的显隐作用域；只在详情层里面有值，借此区分「列表这一头」和「详情那一头」。 */
private val LocalDetailVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** 当前被拿起来、正在详情里显示的卡片 [CardHeader.key]；它在列表里的部件暂时让位。 */
private val LocalLiftedCard = compositionLocalOf<String?> { null }

/** 卡片变形走原版 demo-06 的 `spring('morph')`（440/35/m.78，几乎不过冲）。 */
@OptIn(ExperimentalSharedTransitionApi::class)
private val CardMorphBounds = BoundsTransform { _, _ -> MotionSprings.Morph.spec(Rect.VisibilityThreshold) }

/**
 * 把封面 / 标题标成卡片 [key] 的共享元素。
 *
 * 列表一头的显隐由我们自己管（卡片被拿起时隐藏），详情一头跟着详情层的进出动画走；
 * 两头 key 相同，打开时从列表飞进详情，关闭时飞回原位。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun Modifier.cardMorph(key: String, part: MorphPart): Modifier {
    val scope = LocalCardMorph.current ?: return this
    val detailScope = LocalDetailVisibility.current
    val lifted = LocalLiftedCard.current
    return with(scope) {
        val state = rememberSharedContentState("${part.name}:$key")
        if (detailScope != null) {
            when (part) {
                MorphPart.Cover -> this@cardMorph.sharedElement(
                    state,
                    detailScope,
                    boundsTransform = CardMorphBounds,
                    zIndexInOverlay = 1f,
                )
                MorphPart.Title -> this@cardMorph.sharedBounds(
                    state,
                    detailScope,
                    boundsTransform = CardMorphBounds,
                    resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.FillHeight, Alignment.CenterStart),
                    zIndexInOverlay = 1f,
                )
            }
        } else {
            this@cardMorph.sharedElementWithCallerManagedVisibility(
                state,
                visible = lifted != key,
                boundsTransform = CardMorphBounds,
                zIndexInOverlay = 1f,
            )
        }
    }
}

/** 退场动画期间数据已经清空时，继续用最后一次有效的值画完。 */
@Composable
private fun <T> rememberLatest(value: T, keep: Boolean): T {
    // 普通容器而不是 State：只在组合里同步，不引起额外重组（同 OperationHost 的做法）。
    val holder = remember { LatestHolder(value) }
    if (keep) holder.value = value
    return holder.value
}

private class LatestHolder<T>(var value: T)

/**
 * 自绘的详情层：竖屏是从底部升起的面板，横屏宽屏是居中的卡片。
 *
 * 与原来的 ModalBottomSheet / Dialog 相比，它和列表在同一棵组合树里，封面和标题可以做共享元素变形；
 * 返回键、点遮罩、下拉把手或已滚到顶部的正文都能关闭。导航区遮罩由 ToysApp 绘制。
 */
@Composable
private fun DetailLayer(
    visible: Boolean,
    wide: Boolean,
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val scheme = MaterialTheme.colorScheme
    BackHandler(enabled = visible, onBack = onDismiss)

    AnimatedVisibility(
        visible = visible,
        enter = if (reducedMotion) fadeIn(snap()) else fadeIn(tween(ToysMotion.Enter)),
        exit = if (reducedMotion) fadeOut(snap()) else fadeOut(tween(ToysMotion.Exit)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(scheme.scrim.copy(alpha = 0.32f))
                .clickable(interactionSource = null, indication = null, onClickLabel = "关闭详情", onClick = onDismiss),
        )
    }

    val enter = when {
        reducedMotion -> fadeIn(snap())
        wide -> scaleIn(MotionSprings.Morph.spec(), initialScale = 0.94f) + fadeIn(tween(ToysMotion.Enter))
        else -> slideInVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)) { it } +
            fadeIn(tween(ToysMotion.Enter))
    }
    val exit = when {
        reducedMotion -> fadeOut(snap())
        wide -> scaleOut(tween(ToysMotion.Exit), targetScale = 0.96f) + fadeOut(tween(ToysMotion.Exit))
        else -> slideOutVertically(spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { it } +
            fadeOut(tween(ToysMotion.Exit))
    }
    AnimatedVisibility(visible = visible, enter = enter, exit = exit) {
        CompositionLocalProvider(LocalDetailVisibility provides this) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(visible) { if (visible) focus.requestFocus() }
            Box(
                modifier = Modifier.fillMaxSize()
                    .semantics {
                        paneTitle = title
                        dismiss { onDismiss(); true }
                    }
                    .focusRequester(focus)
                    .focusable(),
                contentAlignment = if (wide) Alignment.Center else Alignment.BottomCenter,
            ) {
                if (wide) {
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 760.dp)
                            .fillMaxWidth()
                            .fillMaxHeight(0.9f),
                        shape = ToysShape.Large,
                        tonalElevation = 6.dp,
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = onDismiss) { Text("关闭") }
                            }
                            content()
                        }
                    }
                } else {
                    DetailSheetSurface(visible = visible, onDismiss = onDismiss, reducedMotion = reducedMotion, content = content)
                }
            }
        }
    }
}

/** 竖屏详情面板：外观照 ModalBottomSheet（顶部大圆角 + 把手），把手可以往下拖关闭。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailSheetSurface(
    visible: Boolean,
    onDismiss: () -> Unit,
    reducedMotion: Boolean,
    content: @Composable () -> Unit,
) {
    val dismissDistance = with(LocalDensity.current) { 96.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var rebound by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(visible) { if (visible) { rebound?.cancel(); drag = 0f } }
    val scope = rememberCoroutineScope()
    fun move(delta: Float): Float {
        rebound?.cancel()
        val previous = drag
        drag = (previous + delta).coerceAtLeast(0f)
        return drag - previous
    }
    fun settle(velocity: Float) {
        rebound?.cancel()
        when {
            drag > dismissDistance || velocity > 1800f -> onDismiss()
            reducedMotion -> drag = 0f
            else -> rebound = scope.launch {
                animate(drag, 0f, animationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)) { y, _ ->
                    drag = y
                }
            }
        }
    }
    val dragState = rememberDraggableState { move(it) }
    val nestedDrag = remember(dismissDistance, reducedMotion, onDismiss) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f || drag == 0f) return Offset.Zero
                return Offset(0f, move(available.y))
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                return Offset(0f, move(available.y))
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drag == 0f) return Velocity.Zero
                settle(available.y)
                return Velocity(0f, available.y)
            }
        }
    }
    Surface(
        modifier = Modifier
            .widthIn(max = BottomSheetDefaults.SheetMaxWidth)
            .fillMaxWidth()
            .padding(top = 24.dp)
            .offset { IntOffset(0, drag.roundToInt()) }
            .nestedScroll(nestedDrag),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = BottomSheetDefaults.ContainerColor,
        tonalElevation = 1.dp,
    ) {
        Column(modifier = if (reducedMotion) Modifier else Modifier.animateContentSize()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStopped = { velocity -> settle(velocity) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                BottomSheetDefaults.DragHandle()
            }
            content()
        }
    }
}

/** 卡片头已经就位、正文还在加载时的占位。 */
@Composable
private fun DetailBodySkeleton() {
    Column(modifier = Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SkeletonLine(1f, 11.dp)
        SkeletonLine(0.92f, 11.dp)
        SkeletonLine(0.6f, 11.dp)
        Spacer(Modifier.height(8.dp))
        repeat(2) { SkeletonBlock(modifier = Modifier.fillMaxWidth(), height = 64.dp, corner = 12.dp) }
    }
}

// ============================== 封面起飞点（demo-15） ==============================

/** 各卡片封面在根坐标里的位置，安装成功时封面从这里起飞；只在布局阶段写、起飞时读。 */
private val LocalCoverAnchors = staticCompositionLocalOf<MutableMap<String, Rect>?> { null }

/** 详情卡片头的封面登记时加的前缀：同一张卡在详情和列表里各有一个位置，详情优先。 */
private const val DetailAnchorPrefix = "detail:"

/** 登记封面位置（不受滚动容器裁剪，取真实位置）；离开组合时注销，免得从已经滚走的卡片起飞。 */
@Composable
private fun Modifier.coverAnchor(key: String): Modifier {
    val anchors = LocalCoverAnchors.current ?: return this
    val anchorKey = if (LocalDetailVisibility.current != null) DetailAnchorPrefix + key else key
    DisposableEffect(anchors, anchorKey) { onDispose { anchors.remove(anchorKey) } }
    return onGloballyPositioned {
        val bounds = it.boundsInRoot()
        if (bounds.isEmpty) anchors.remove(anchorKey) else anchors[anchorKey] = bounds
    }
}

// ============================== 失败告警抖动（demo-06）与按钮进度（demo-05） ==============================

/** 最近一次（已经可以给用户看的）下载 / 安装失败。 */
private val LocalShownFailure = compositionLocalOf<InstallFailure?> { null }

/** 卡片 [cardKey] 的抖动触发值：它失败一次就换一个值，[shake] 据此抖一下；别的卡失败不影响它。 */
@Composable
private fun failureTrigger(cardKey: String): Long? =
    LocalShownFailure.current?.takeIf { it.cardKey == cardKey }?.serial

/** 「版本」小标题，后面跟着版本数（里程表数字）。 */
@Composable
private fun VersionHeading(count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("版本", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        if (count > 0) {
            Spacer(Modifier.width(6.dp))
            RollingNumber(
                count.toString(),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 下载按钮的文字：没在下这个版本时是 [idle]；正在下时显示阶段，下载阶段的百分比用里程表数字按位滚动。
 */
@Composable
private fun DownloadButtonLabel(progress: DownloadState?, idle: String) {
    var lastPercent by remember { mutableIntStateOf(0) }
    val currentPercent = progress?.percent
    if (currentPercent != null) lastPercent = currentPercent.coerceIn(0, 100)
    val stage = when {
        progress == null -> -1 to idle
        progress.phase == DownloadState.Phase.DOWNLOAD && currentPercent != null ->
            progress.phase.ordinal to "__percent__"
        else -> progress.phase.ordinal to progress.buttonText
    }
    RollingReel(
        targetState = stage,
        direction = { from, to -> if (to.first >= from.first) 1 else -1 },
        contentAlignment = Alignment.Center,
        label = "market-download-label",
    ) { (_, label) ->
        if (label == "__percent__") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("下载中 ", maxLines = 1)
                RollingNumber("$lastPercent%")
            }
        } else {
            Text(label, maxLines = 1)
        }
    }
}

private fun marketModeDirection(from: MarketController.Mode, to: MarketController.Mode): Int =
    if (to.ordinal >= from.ordinal) 1 else -1
