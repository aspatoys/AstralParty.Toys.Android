package com.hiynet.aspatoys.ui.market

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
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.core.AspatoysProtocol
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.MarketModDetail
import com.hiynet.aspatoys.data.market.MarketModVersion
import com.hiynet.aspatoys.data.market.ResourceDetail
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.ResourceVersion
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.mods.ModPlatforms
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
import com.hiynet.aspatoys.ui.components.lazyRowsPanel
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.MotionDurations
import com.hiynet.aspatoys.ui.motion.MotionEasing
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.motion.shimmerSweep
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysInset
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 市场页：搜索 / 排序 / 标签筛选 → 列表里直接安装，或点进详情挑版本。
 *
 * 下载边下边算 SHA-256，检查通过就直接经 Shizuku 写进加载器；检查没过则停在报告里，
 * 把「为什么没装」说清楚（哈希不符、包结构不对、SDK 门槛、降级）。
 *
 * 动效（系统关掉动画时全部退化为直接切换，颜色与文字照常）：
 * - 模组 / 资源用滑动胶囊分段器，计数、下载百分比按位滚动（demo-05），筛选菜单从按钮弹出（demo-12）；
 * - 点卡片时封面和标题以共享元素「长」进详情卡片头，关闭时飞回原位；下载或安装失败时卡片横向告警抖动（demo-06）；
 * - 安装成功后封面沿弧线飞进底部导航的「模组」（资源是「自定义」）图标，图标弹一下接住（demo-15，见 [com.hiynet.aspatoys.ui.DockFlights]）。
 *
 * @param bottomInset 底栏或键盘占掉的高度，列表从它们下面滚过去。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketScreen(
    controller: MarketController,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    var showReport by remember { mutableStateOf(false) }
    LaunchedEffect(controller.report) { showReport = controller.report != null }

    val modRows = controller.displayedMods
    val resourceRows = controller.displayedResources

    // 进入市场页：已同意就先拉当前分栏的目录，不必再点刷新。
    LaunchedEffect(Unit) {
        controller.ensureLoaded()
        controller.syncInstalled()
    }

    val reducedMotion = rememberReducedMotion()
    // 点开列表卡片时记下的卡片头：详情还在加载时就有封面和名字可以变形过去。
    var pendingModHeader by remember { mutableStateOf<CardHeader?>(null) }
    var pendingResHeader by remember { mutableStateOf<CardHeader?>(null) }

    // 安装成功 → 封面飞进底部导航（demo-15）。只存 LayoutCoordinates 引用，真正起飞时再算 boundsInRoot，避免滚动每帧算坐标。
    val coverAnchors = remember { mutableMapOf<String, LayoutCoordinates>() }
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
        val from = resolveCoverBounds(coverAnchors, signal.cardKey)
        val cover = if (from == null) null else controller.covers[signal.coverKey]?.let { path ->
            withContext(Dispatchers.IO) { runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull() }
        }
        val source = resolveCoverBounds(coverAnchors, signal.cardKey)
        if (source == null || !dockFlights.launch(source, cover, signal.title, target)) dockFlights.bump(target)
        controller.consumeLanding()
    }

    val sharedStickerMeasure = rememberSharedStickerCountMeasure()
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

        CompositionLocalProvider(
            LocalCoverAnchors provides coverAnchors,
            LocalShownFailure provides shownFailure,
            LocalStickerCountMeasure provides sharedStickerMeasure,
        ) {

        val modal = detailOpen || resDetailOpen
        val resources = controller.mode == MarketController.Mode.RESOURCES
        val rowKeys = remember(resources, resourceRows, modRows) {
            if (resources) resourceRows.map { "res:${it.summary.id}" } else modRows.map { "mod:${it.summary.id}" }
        }
        val rowKeySet = remember(rowKeys) { rowKeys.toHashSet() }
        val listState = rememberLazyListState()
        val rowWidth = minOf(maxWidth, 980.dp) - 48.dp
        val grid = cardGrid(minOf(maxWidth, 980.dp) - 40.dp, LocalDensity.current.fontScale)

        // 列表 / 卡片：旧的淡出后再换，新的淡入。减少动画时直接换。
        var layout by remember { mutableStateOf(controller.layout) }
        val reveal = remember { Animatable(1f) }
        LaunchedEffect(controller.layout, reducedMotion) {
            if (reducedMotion) reveal.snapTo(1f)
            else if (layout != controller.layout) reveal.animateTo(0f, tween(ToysMotion.Fast))
            layout = controller.layout
            if (!reducedMotion) reveal.animateTo(1f, tween(MotionDurations.Enter, easing = MotionEasing.Standard))
        }
        val cards = layout == MarketController.Layout.CARDS
        /** 列表里一个条目放几项。 */
        val perRow = if (cards) grid.columns else 1
        val itemCount = (rowKeys.size + perRow - 1) / perRow
        // 离底部还有几行时就去拿下一页；失败后停下，等用户点重试。
        val loadAhead by rememberUpdatedState((LoadAheadRows / perRow).coerceAtLeast(2))
        LaunchedEffect(listState, controller) {
            snapshotFlow {
                val info = listState.layoutInfo
                val nearEnd = (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - loadAhead
                Triple(controller.mode, controller.listPage, nearEnd && controller.canLoadMore)
            }.collect { (_, _, wanted) -> if (wanted) controller.loadMore() }
        }

        // 列表上方的条目。数量会变，面板要靠它算出第一行的下标。
        val headers = buildList<@Composable () -> Unit> {
            if (!controller.consentGranted) {
                add { ConsentGateBox(onReview = controller::reviewConsent) }
                return@buildList
            }
            add { MarketHeader(controller) }
            controller.message?.let { text -> add { MarketNotice(text, "知道了", controller::clearMessage) } }
            controller.error?.takeIf { controller.errorAtTop }?.let { text -> add { MarketNotice(text, "重试", controller::retry) } }
            if (controller.listEmpty) {
                if (controller.loading) add { if (cards) SkeletonCards(grid) else SkeletonList(count = 5, market = true) }
                else if (controller.error == null && controller.listPage > 0) add {
                    EmptyBox(if (resources) "没有找到符合条件的资源。" else "没有找到符合条件的模组。")
                }
            }
        }

        KeepPlaceOnRelayout(listState, headers.size, if (cards) grid.columns else 0)
        val openMod = remember(controller) {
            { item: MarketListItem ->
                pendingModHeader = CardHeader("mod:${item.summary.id}", item.summary.name.ifBlank { item.summary.id }, item.summary.id)
                controller.openDetail(item.summary.id)
            }
        }
        val openResource = remember(controller) {
            { item: ResourceListItem ->
                val key = "res:${item.summary.id}"
                pendingResHeader = CardHeader(key, item.summary.name.ifBlank { item.summary.id }, key)
                controller.openResourceDetail(item.summary.id)
            }
        }
        val fadingLayout = reveal.isRunning || reveal.value < 1f || (layout == MarketController.Layout.CARDS) != cards

        PullToRefreshBox(
            isRefreshing = controller.loading && !controller.listEmpty,
            onRefresh = {
                if (controller.consentGranted && !modal) {
                    if (!resources) controller.checkModUpdates(force = true)
                    controller.refresh()
                }
            },
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter,
        ) {
            /** 按住的行。 */
            var active by remember { mutableStateOf<String?>(null) }
            SlidingHighlightBox(
                selectedKey = active?.takeIf { !cards && it in rowKeySet },
                modifier = Modifier
                    .widthIn(max = 980.dp)
                    .fillMaxSize()
                    .clipToBounds()
                    .lazyRowsPanel(listState, headers.size, if (controller.consentGranted && !cards) rowKeys.size else 0) { reveal.value },
                highlight = { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.rowHighlight, ToysShape.Medium)) },
                spring = MotionSprings.Surface,
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().then(
                        if (modal) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false } else Modifier,
                    ),
                    userScrollEnabled = !modal,
                    contentPadding = PaddingValues(top = 12.dp, bottom = bottomInset + 20.dp),
                ) {
                    headers.forEachIndexed { index, header ->
                        item(key = "header:$index", contentType = "header") {
                            Box(Modifier.padding(horizontal = 20.dp).padding(bottom = if (index == headers.lastIndex) 16.dp else 12.dp)) { header() }
                        }
                    }
                    if (!controller.consentGranted || rowKeys.isEmpty()) return@LazyColumn
                    items(
                        count = itemCount,
                        // 卡片行按里面的第一张认，和列表行的 key 区分开。
                        key = { if (cards) "cards:${rowKeys[it * perRow]}" else rowKeys[it] },
                        contentType = { if (cards) "cards" else "row" },
                    ) { index ->
                        val itemModifier = Modifier
                            .then(
                                if (reducedMotion) Modifier else Modifier.animateItem(
                                    placementSpec = MotionSprings.Spec360x30.spec(IntOffset.VisibilityThreshold),
                                ),
                            )
                            // 只在切换列表/卡片淡入淡出期间挂 graphicsLayer，日常滚动省掉每行一层离屏层。
                            .then(
                                if (fadingLayout) Modifier.graphicsLayer {
                                    alpha = if ((layout == MarketController.Layout.CARDS) == cards) reveal.value else 0f
                                } else Modifier,
                            )
                        if (cards) {
                            val range = index * perRow until minOf((index + 1) * perRow, rowKeys.size)
                            MarketCardRow(
                                controller = controller,
                                grid = grid,
                                cards = range.map { at ->
                                    if (resources) resourceRows[at].let { marketCard(controller, it) { openResource(it) } }
                                    else modRows[at].let { marketCard(controller, it) { openMod(it) } }
                                },
                                modifier = itemModifier.padding(horizontal = 20.dp).padding(bottom = 10.dp),
                            )
                            return@items
                        }
                        val key = rowKeys[index]
                        val rowModifier = itemModifier.padding(horizontal = 24.dp).highlightAnchor(key)
                        val onActive = remember(key) {
                            { pressed: Boolean -> if (pressed) active = key else if (active == key) active = null }
                        }
                        if (resources) {
                            val item = resourceRows[index]
                            ResourceMarketRow(
                                controller = controller,
                                item = item,
                                onOpen = { openResource(item) },
                                onActive = onActive,
                                width = rowWidth,
                                modifier = rowModifier,
                            )
                        } else {
                            val item = modRows[index]
                            ModMarketRow(
                                controller = controller,
                                item = item,
                                onOpen = { openMod(item) },
                                onActive = onActive,
                                width = rowWidth,
                                modifier = rowModifier,
                            )
                        }
                    }
                    item(key = "footer") { Box(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) { MarketFooter(controller) } }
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
        // 竖屏时面板和列表一样从底栏下面滚过去；横屏是居中的卡片，整张让开底部。
        val sheetInset = if (wide) 0.dp else bottomInset
        Box(Modifier.fillMaxSize().padding(bottom = bottomInset - sheetInset)) {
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
            MarketDetailSheet(controller, shown, header, requestedVersion, sheetInset)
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
            ResourceDetailSheet(controller, shown, header, requestedVersion, sheetInset)
        }
        }

        controller.stickers.picking?.let { target -> StickerPicker(controller.stickers, target) }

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

/** 剩下这么多行时开始加载下一页。 */
private const val LoadAheadRows = 8

/**
 * 每行放几项变了（切换列表和卡片、转屏）时，让原来最上面的那一项留在最上面。
 * [columns] 是卡片的列数，0 表示列表。换完没滚动又换回去，回到原来那一项，不会越换越偏。
 */
@Composable
private fun KeepPlaceOnRelayout(state: LazyListState, headers: Int, columns: Int) {
    var last by rememberSaveable { mutableIntStateOf(columns) }
    /** 上次换排布：第几项被放到了哪个条目上。 */
    val kept = remember { intArrayOf(-1, -1) }
    // 在这次布局之前改位置，中间不会闪一帧别的内容。
    SideEffect {
        if (last == columns) return@SideEffect
        val from = last.coerceAtLeast(1)
        last = columns
        val first = state.firstVisibleItemIndex
        // 还看得见搜索和筛选时，位置本来就接得上。
        if (first < headers) return@SideEffect
        val size = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == first }?.size ?: 0
        val item = if (first == kept[1] && state.firstVisibleItemScrollOffset == 0) kept[0]
        else (first - headers + if (state.firstVisibleItemScrollOffset * 2 > size) 1 else 0) * from
        val target = headers + item / columns.coerceAtLeast(1)
        kept[0] = item
        kept[1] = target
        state.requestScrollToItem(target)
    }
}

@Composable
private fun MarketDetailSheet(
    controller: MarketController,
    detail: MarketModDetail?,
    header: CardHeader?,
    requestedVersion: String? = null,
    bottomInset: Dp = 0.dp,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = bottomInset + 28.dp),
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
                    modifier = Modifier.coverAnchor(header.key).size(84.dp),
                    fallback = header.title,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        header.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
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
                StickerSection(controller.stickers, StickerTarget(StickerKind.MOD, detail.id), Modifier.padding(top = 16.dp))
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
    val windowsOnly = ModPlatforms.windowsOnly(version.platforms)
    VersionRowFrame(
        version = version.version,
        isLatest = isLatest,
        isRequested = isRequested,
        facts = buildString {
            if (version.sizeBytes > 0) append(Formats.bytes(version.sizeBytes)).append(" · ")
            append("SDK ").append(version.sdkVersion.ifBlank { "未声明" })
            // 仅 Windows 写在按钮左边，这里不重复。
            version.platformBadge?.takeIf { !windowsOnly }?.let { append(" · ").append(it) }
            if (!version.hosted) append(" · 作者直链")
            if (version.publishedAt.isNotBlank()) append(" · ").append(Formats.dateTime(version.publishedAt))
        },
        changelog = version.changelog,
        windowsOnly = windowsOnly,
        emphasize = emphasize,
        downloading = downloading,
        progress = progress,
        onDownload = onDownload,
    )
}

/**
 * 一个版本：顶部是版本号、几项数据和安装按钮，下面整行展示更新说明（超出两行支持点击展开/收起）。模组和资源共用。
 * 只支持 Windows 的版本，按钮左边多一块标签；窄屏或大字体下标签和按钮挪到下面一行，不去挤左边的文字。
 */
@Composable
private fun VersionRowFrame(
    version: String,
    isLatest: Boolean,
    isRequested: Boolean,
    facts: String,
    changelog: String,
    windowsOnly: Boolean,
    emphasize: Boolean,
    downloading: Boolean,
    progress: DownloadState?,
    onDownload: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    val trimmedChangelog = remember(changelog) { changelog.trim() }
    var expanded by rememberSaveable(version) { mutableStateOf(false) }
    var hasOverflow by remember(trimmedChangelog) { mutableStateOf(false) }
    val multiLine = remember(trimmedChangelog) { trimmedChangelog.lineSequence().count() > 2 }
    val canExpand = hasOverflow || expanded || multiLine

    val info: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("v$version", style = MaterialTheme.typography.titleSmall)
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
            Text(facts, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // 详情里只有主推版本（链接指定版本或最新版）是主按钮；其余退成线框，一屏不再并排一串实心按钮。
    val button: @Composable () -> Unit = {
        EmphasisButton(primary = emphasize, onClick = onDownload, enabled = !downloading) {
            DownloadButtonLabel(progress, if (windowsOnly) RowAction.WINDOWS_ONLY.label else if (emphasize) "下载并安装" else "安装此版本")
        }
    }
    val cardModifier = Modifier
        .fillMaxWidth()
        .toysInset(ToysShape.Medium)
        .then(if (reducedMotion) Modifier else Modifier.animateContentSize())
        .padding(12.dp)
    Column(cardModifier) {
        if (!windowsOnly) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                info(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                button()
            }
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val beside = maxWidth.value / LocalDensity.current.fontScale >= 420
                if (beside) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        info(Modifier.weight(1f))
                        WindowsOnlyTag()
                        button()
                    }
                } else {
                    Column {
                        info(Modifier.fillMaxWidth())
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            WindowsOnlyTag()
                            button()
                        }
                    }
                }
            }
        }
        if (trimmedChangelog.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ToysShape.Small)
                    .then(
                        if (canExpand) {
                            Modifier.clickable(
                                role = Role.Button,
                                onClickLabel = if (expanded) "收起更新说明" else "展开更新说明",
                            ) { expanded = !expanded }
                        } else {
                            Modifier
                        },
                    )
                    .padding(vertical = 2.dp),
            ) {
                Text(
                    text = trimmedChangelog,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                    onTextLayout = { result ->
                        if (!expanded && result.hasVisualOverflow) hasOverflow = true
                    },
                )
                if (canExpand) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = if (expanded) "收起更新说明" else "展开更新说明",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_expand_more),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp).rotateOnExpand(expanded),
                        )
                    }
                }
            }
        }
    }
}

private const val ForgeTermsUrl = "https://forge.hiynet.com/terms"
private const val ForgePrivacyUrl = "https://forge.hiynet.com/privacy"

@Composable
internal fun MarketConsentDialog(
    baseUrl: String,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
    /** 已经同意过，只是回来再看一遍。 */
    accepted: Boolean = false,
) {
    val context = LocalContext.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val agreementText = remember(primaryColor, context) {
        val linkStyle = TextLinkStyles(
            style = SpanStyle(
                color = primaryColor,
                fontWeight = FontWeight.Medium,
                textDecoration = TextDecoration.Underline,
            ),
        )
        buildAnnotatedString {
            append("继续使用市场服务，即表示您已完整阅读并同意")
            withLink(LinkAnnotation.Clickable("terms", styles = linkStyle) { openExternalLink(context, ForgeTermsUrl) }) {
                append("《用户协议》")
            }
            append("与")
            withLink(LinkAnnotation.Clickable("privacy", styles = linkStyle) { openExternalLink(context, ForgePrivacyUrl) }) {
                append("《隐私协议》")
            }
            append("。")
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("市场服务协议与免责声明") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "下载或安装市场内容前，请仔细阅读以下条款；继续使用即视为您已知晓并自愿承担相关风险。",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "· 市场中提供的模组与资源包均由第三方作者独立开发、上传或托管，并非 AstralParty.Toys 或 CesiumLoader 官方提供。本应用仅维护 CesiumLoader 官方内置模组，不对市场内其余模组与资源包的内容、更新、兼容性及可用性提供任何担保或技术支持。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "· 安装或使用第三方模组与资源包可能导致游戏崩溃、数据或存档异常、版本不兼容、账号异常乃至封禁等风险。由此产生的一切直接或间接损失均由使用者自行承担，AstralParty.Toys 与 CesiumLoader 开发者不承担任何法律及赔偿责任。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "· 下载阶段执行的 SHA-256 校验仅用于验证文件传输完整性，不代表对应模组或资源包经过安全审计，亦不保证其合法性、安全性或可正常运行。",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    "· 默认市场地址由 CesiumLoader 与 AstralParty.Toys 官方提供；若您在设置中更改为自定义地址，该服务及其分发的模组与资源包均由对应运营方自行负责。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "当前市场地址：$baseUrl",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = agreementText,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(onClick = onAccept) { Text(if (accepted) "我知道了" else "同意并继续") }
        },
        dismissButton = if (accepted) null else ({
            TextButton(onClick = onDismiss) { Text("不同意") }
        }),
    )
}

@Composable
private fun EmptyBox(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().toysPanel().padding(16.dp),
    )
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
            "未同意服务协议与免责声明，市场已关闭",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "未同意前 App 不会连接市场服务。如需使用，请重新阅读并确认相关条款。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        Button(onClick = onReview) { Text("查看条款") }
    }
}

internal fun resourceTypeLabel(type: String): String = when (type.lowercase()) {
    "content_pack" -> "内容包"
    "card_skin" -> "卡面"
    "character_skin" -> "角色"
    "audio_skin" -> "音效"
    "home_background" -> "主页背景"
    "rml_bundle" -> "资源 MOD"
    else -> type.ifBlank { "资源" }
}

@Composable
private fun ResourceDetailSheet(
    controller: MarketController,
    detail: ResourceDetail?,
    header: CardHeader?,
    requestedVersion: String? = null,
    bottomInset: Dp = 0.dp,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = bottomInset + 28.dp),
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
                    modifier = Modifier.coverAnchor(header.key).size(84.dp),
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
                StickerSection(controller.stickers, StickerTarget(StickerKind.RESOURCE, detail.id), Modifier.padding(top = 16.dp))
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
    val windowsOnly = ModPlatforms.windowsOnly(version.platforms)
    VersionRowFrame(
        version = version.version,
        isLatest = isLatest,
        isRequested = isRequested,
        facts = buildString {
            if (version.sizeBytes > 0) append(Formats.bytes(version.sizeBytes))
            if (version.fileCount > 0) append(" · ").append(version.fileCount).append(" 文件")
            version.platformBadge?.takeIf { !windowsOnly }?.let { append(" · ").append(it) }
            if (version.publishedAt.isNotBlank()) append(" · ").append(Formats.dateTime(version.publishedAt))
        },
        changelog = version.changelog,
        windowsOnly = windowsOnly,
        emphasize = emphasize,
        downloading = downloading,
        progress = progress,
        onDownload = onDownload,
    )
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

// ============================== 详情卡片头与过渡 ==============================

/**
 * 详情卡片头：列表里点开时就已知的封面与名字，详情正文加载前先展示头部，避免闪现骨架。
 *
 * [key] 是卡片身份（`mod:<id>` / `res:<id>`）；[coverKey] 是 [MarketController.covers] 里的键。
 */
internal data class CardHeader(val key: String, val title: String, val coverKey: String)

/** 详情层的显隐作用域；只在详情层里面有值，用来区分「列表封面」和「详情封面」起飞锚点。 */
private val LocalDetailVisibility = compositionLocalOf<AnimatedVisibilityScope?> { null }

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
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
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

/** 各卡片封面的布局坐标引用；滚动期间只更新引用，真正起飞时再按需计算 boundsInRoot。 */
private val LocalCoverAnchors = staticCompositionLocalOf<MutableMap<String, LayoutCoordinates>?> { null }

/** 详情卡片头的封面登记时加的前缀：同一张卡在详情和列表里各有一个位置，详情优先。 */
private const val DetailAnchorPrefix = "detail:"

private fun resolveCoverBounds(anchors: Map<String, LayoutCoordinates>, cardKey: String): Rect? {
    val coords = anchors[DetailAnchorPrefix + cardKey]?.takeIf { it.isAttached }
        ?: anchors[cardKey]?.takeIf { it.isAttached }
        ?: return null
    return runCatching { coords.boundsInRoot() }.getOrNull()?.takeUnless { it.isEmpty }
}

/** 登记封面坐标引用；离开组合时注销，免得从已经滚走的卡片起飞。 */
@Composable
internal fun Modifier.coverAnchor(key: String): Modifier {
    val anchors = LocalCoverAnchors.current ?: return this
    val anchorKey = if (LocalDetailVisibility.current != null) DetailAnchorPrefix + key else key
    DisposableEffect(anchors, anchorKey) { onDispose { anchors.remove(anchorKey) } }
    return onGloballyPositioned { anchors[anchorKey] = it }
}

// ============================== 失败告警抖动（demo-06）与按钮进度（demo-05） ==============================

/** 最近一次（已经可以给用户看的）下载 / 安装失败。 */
private val LocalShownFailure = compositionLocalOf<InstallFailure?> { null }

/** 卡片 [cardKey] 的抖动触发值：它失败一次就换一个值，[shake] 据此抖一下；别的卡失败不影响它。 */
@Composable
internal fun failureTrigger(cardKey: String): Long? =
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
 * 下载按钮的文字：没在下这个版本时直接渲染静态 Text（省掉列表每行一个 AnimatedContent）；
 * 一旦开始下载再切到滚轮与里程表数字动画。
 */
@Composable
internal fun DownloadButtonLabel(progress: DownloadState?, idle: String, compact: Boolean = false) {
    var everDownloading by remember { mutableStateOf(progress != null) }
    if (progress != null && !everDownloading) everDownloading = true
    if (!everDownloading && progress == null) {
        Text(idle, maxLines = 1)
        return
    }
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
                if (!compact) Text("下载中 ", maxLines = 1)
                RollingNumber("$lastPercent%")
            }
        } else {
            Text(label, maxLines = 1)
        }
    }
}
