package com.hiynet.aspatoys.ui.market

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.MarketModDetail
import com.hiynet.aspatoys.data.market.MarketModVersion
import com.hiynet.aspatoys.data.market.ResourceDetail
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.ResourceVersion
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.CoverThumb
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.PackageReportContent
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonDetail
import com.hiynet.aspatoys.ui.components.SkeletonList
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/**
 * 市场页：搜索 / 排序 / 标签筛选 → 目录 → 详情 → 下载并安装。
 *
 * 下载边下边算 SHA-256，检查通过就直接经 Shizuku 写进加载器；检查没过则停在报告里，
 * 把「为什么没装」说清楚（哈希不符、包结构不对、SDK 门槛、降级）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MarketScreen(
    controller: MarketController,
    modifier: Modifier = Modifier,
) {
    var showReport by remember { mutableStateOf(false) }
    LaunchedEffect(controller.report) { showReport = controller.report != null }

    // 首次进入市场页：已同意就先拉一份目录，不必再点刷新。
    LaunchedEffect(Unit) {
        if (controller.consentGranted && controller.items.isEmpty() && !controller.loading) controller.refresh()
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val wide = maxWidth >= 840.dp
        val detail = controller.detail
        val detailOpen = detail != null || controller.detailLoading || controller.detailError != null
        val resDetail = controller.resourceDetail
        val resDetailOpen = resDetail != null || controller.resourceDetailLoading || controller.resourceDetailError != null

        val currentEmpty = if (controller.mode == MarketController.Mode.RESOURCES) controller.resourceItems.isEmpty() else controller.items.isEmpty()

        PullToRefreshBox(
            isRefreshing = controller.loading && !currentEmpty,
            onRefresh = { if (controller.consentGranted) controller.refreshCurrent() },
            modifier = Modifier.fillMaxSize(),
        ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "market-heading") {
                ToysPageHeading(
                    if (controller.mode == MarketController.Mode.RESOURCES) "资源市场" else "模组市场",
                    if (controller.mode == MarketController.Mode.RESOURCES)
                        "发现内容包、卡面、角色皮肤、音效与主页背景，多线程断点续传并自动导入 Content Patcher。"
                    else
                        "发现模组，查看详情并多线程下载安装。",
                    Modifier.padding(horizontal = 20.dp),
                )
            }
            item(key = "market-mode") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MarketController.Mode.entries.forEach { m ->
                        FilterChip(
                            selected = controller.mode == m,
                            onClick = { controller.switchMode(m) },
                            label = { Text(m.label) },
                        )
                    }
                }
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
                            onOpen = { controller.openResourceDetail(item.summary.id) },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .animateItem(),
                        )
                    }
                    item(key = "market-resource-pager") { ResourcePager(controller) }
                }

                else -> {
                    items(controller.items, key = { "mod:${it.summary.id}" }) { item ->
                        MarketRow(
                            item = item,
                            coverPath = controller.covers[item.summary.id],
                            onOpen = { controller.openDetail(item.summary.id) },
                            modifier = Modifier
                                .padding(horizontal = 12.dp)
                                .animateItem(),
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

        if (detailOpen) {
            if (wide) {
                Dialog(
                    onDismissRequest = controller::closeDetail,
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .fillMaxHeight(0.9f)
                            .widthIn(max = 760.dp),
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 6.dp,
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "模组详情",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = controller::closeDetail) { Text("关闭") }
                            }
                            MarketDetailSheet(controller, detail)
                        }
                    }
                }
            } else {
                ModalBottomSheet(
                    onDismissRequest = controller::closeDetail,
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    MarketDetailSheet(controller, detail)
                }
            }
        }

        if (resDetailOpen) {
            if (wide) {
                Dialog(
                    onDismissRequest = controller::closeResourceDetail,
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .fillMaxHeight(0.9f)
                            .widthIn(max = 760.dp),
                        shape = RoundedCornerShape(20.dp),
                        tonalElevation = 6.dp,
                    ) {
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("资源详情", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.weight(1f))
                                TextButton(onClick = controller::closeResourceDetail) { Text("关闭") }
                            }
                            ResourceDetailSheet(controller, resDetail)
                        }
                    }
                }
            } else {
                ModalBottomSheet(
                    onDismissRequest = controller::closeResourceDetail,
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                ) {
                    ResourceDetailSheet(controller, resDetail)
                }
            }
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
                    shape = RoundedCornerShape(20.dp),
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
        Text(
            "  第 ${controller.page} / ${controller.pageCount} 页 · 共 ${controller.total} 个  ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
                Text(
                    if (controller.mode == MarketController.Mode.RESOURCES) "搜索资源名称或作者"
                    else "搜索模组名称或作者",
                )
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
        if (isResources) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = controller.resourceType.isEmpty(),
                    onClick = { controller.updateResourceType("") },
                    label = { Text("全部类型") },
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
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SortChip("下载量", MarketController.SortDownloads, controller)
            SortChip("最近更新", MarketController.SortUpdated, controller)
            SortChip("名称", MarketController.SortName, controller)
        }
        if (activeTags.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = controller.tag.isEmpty(),
                    onClick = { controller.updateTag("") },
                    label = { Text("全部标签") },
                )
                activeTags.forEach { tag ->
                    FilterChip(
                        selected = controller.tag == tag,
                        onClick = { controller.updateTag(tag) },
                        label = { Text(tag) },
                    )
                }
            }
        }
        val count = if (isResources) controller.resourceTotal else controller.total
        val nonEmpty = if (isResources) controller.resourceItems.isNotEmpty() else controller.items.isNotEmpty()
        if (nonEmpty) {
            Text(
                if (isResources) "共 $count 个资源" else "共 $count 个模组",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun SortChip(label: String, value: String, controller: MarketController) {
    FilterChip(
        selected = controller.sort == value,
        onClick = { controller.updateSort(value) },
        label = { Text(label) },
    )
}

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
            .fillMaxWidth()
            .toysPressFeedback(interactions)
            .toysPanel(14)
            .clickable(interactionSource = interactions, indication = LocalIndication.current, onClick = onOpen)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverThumb(
            path = coverPath,
            modifier = Modifier.size(64.dp),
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
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.installed) {
                    Spacer(Modifier.width(6.dp))
                    Pill(
                        if (item.updatable) "可更新 v${summary.latestVersion}" else if (!item.enabled) "已停用" else "已装",
                        MaterialTheme.colorScheme.secondaryContainer,
                        MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                buildString {
                    if (summary.author.isNotBlank()) append(summary.author).append(" · ")
                    append("v").append(summary.latestVersion.ifBlank { "?" })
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
private fun MarketDetailSheet(controller: MarketController, detail: MarketModDetail?) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        val loading = controller.detailLoading
        val error = controller.detailError

        if (loading && detail == null) {
            SkeletonDetail()
        } else if (error != null) {
            MessageBanner(error)
        } else if (detail != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CoverThumb(
                    path = controller.covers[detail.id],
                    modifier = Modifier.size(84.dp),
                    fallback = detail.name,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        detail.name.ifBlank { detail.id },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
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
                    OutlinedButton(onClick = { openExternalLink(context, webUrl) }) {
                        Text("在浏览器查看模组详情 ↗")
                    }
                    if (isHttpUrl(detail.repositoryUrl)) {
                        TextButton(onClick = { openExternalLink(context, detail.repositoryUrl) }) {
                            Text("源码仓库 ↗")
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text("版本", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (detail.versions.isEmpty()) {
                    Text(
                        "市场没有登记版本信息，无法下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                detail.versions.forEach { version ->
                    VersionRow(
                        version = version,
                        isLatest = version.version.equals(detail.latestVersion, ignoreCase = true),
                        downloading = controller.download != null,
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
    downloading: Boolean,
    onDownload: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toysPanel(10)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("v${version.version}", style = MaterialTheme.typography.titleSmall)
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
        // 详情里只有最新版是主按钮；旧版本退成线框，一屏不再并排一串实心按钮。
        EmphasisButton(primary = isLatest, onClick = onDownload, enabled = !downloading) {
            Text(if (isLatest) "下载并安装" else "安装此版本")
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
        Text(
            "  第 ${controller.resourcePage} / ${controller.resourcePageCount} 页 · 共 ${controller.resourceTotal} 个  ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = { controller.refreshResources(controller.resourcePage + 1) },
            enabled = controller.resourcePage < controller.resourcePageCount && !controller.loading,
        ) { Text("下一页") }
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
            .fillMaxWidth()
            .toysPressFeedback(interactions)
            .toysPanel(14)
            .clickable(interactionSource = interactions, indication = LocalIndication.current, onClick = onOpen)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverThumb(path = coverPath, modifier = Modifier.size(64.dp), fallback = s.name)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(s.typeName.ifBlank { resourceTypeLabel(s.type) })
                Text(
                    s.name.ifBlank { s.id },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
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
private fun ResourceDetailSheet(controller: MarketController, detail: ResourceDetail?) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        if (controller.resourceDetailLoading && detail == null) {
            SkeletonDetail()
        } else if (controller.resourceDetailError != null) {
            MessageBanner(controller.resourceDetailError!!)
        } else if (detail != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CoverThumb(path = controller.covers["res:${detail.id}"], modifier = Modifier.size(84.dp), fallback = detail.name)
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Pill(detail.typeName.ifBlank { resourceTypeLabel(detail.type) })
                        if (detail.contentRating != "general" && detail.contentRating.isNotBlank()) {
                            Pill(detail.contentRating)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(detail.name.ifBlank { detail.id }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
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
                    OutlinedButton(onClick = { openExternalLink(context, webUrl) }) {
                        Text("在浏览器查看资源详情 ↗")
                    }
                    if (isHttpUrl(detail.repositoryUrl)) {
                        TextButton(onClick = { openExternalLink(context, detail.repositoryUrl) }) {
                            Text("源码仓库 ↗")
                        }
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
            Text("版本", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                detail.versions.forEach { version ->
                    ResourceVersionRow(
                        version = version,
                        isLatest = version.version.equals(detail.latestVersion, ignoreCase = true),
                        downloading = controller.download != null,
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
    downloading: Boolean,
    onDownload: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toysPanel(10).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("v${version.version}", style = MaterialTheme.typography.titleSmall)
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
        EmphasisButton(primary = isLatest, onClick = onDownload, enabled = !downloading) {
            Text(if (isLatest) "下载并安装" else "安装此版本")
        }
    }
}

private fun isHttpUrl(url: String): Boolean =
    url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

private fun openExternalLink(context: Context, url: String) {
    val trimmed = url.trim()
    if (!isHttpUrl(trimmed)) return
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(trimmed)).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("URL", trimmed))
        Snackbars.show("无法打开浏览器，已复制链接到剪贴板")
    }
}
