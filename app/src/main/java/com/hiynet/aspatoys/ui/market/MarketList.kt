package com.hiynet.aspatoys.ui.market

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.ui.components.CoverThumb
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.ToysFilterButton
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/** 列表上方：搜索框、模组 / 资源分段器、排序和筛选。 */
@Composable
internal fun MarketHeader(controller: MarketController) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        MarketSearchField(controller)
        SlidingPillSegmentedRow(
            options = MarketController.Mode.entries,
            selected = controller.mode,
            onSelect = controller::switchMode,
            modifier = Modifier.fillMaxWidth(),
        ) { mode, _ ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(mode.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                val total = if (mode == MarketController.Mode.RESOURCES) controller.resourceTotal else controller.modTotal
                if (total > 0) RollingNumber(total.toLong(), style = MaterialTheme.typography.labelLarge, color = LocalContentColor.current)
            }
        }
        MarketFilters(controller)
    }
}

@Composable
private fun MarketSearchField(controller: MarketController) {
    ToysSearchField(
        value = controller.query,
        onValueChange = controller::updateQuery,
        placeholder = if (controller.mode == MarketController.Mode.RESOURCES) "搜索资源或作者" else "搜索模组或作者",
        onSearch = controller::submitSearch,
    )
}

private val SortOptions = listOf(
    MarketController.SortDownloads to "下载量",
    MarketController.SortUpdated to "最近更新",
    MarketController.SortName to "名称",
)

/** 市场还没返回类型列表时用这份。 */
private val DefaultResourceTypes = listOf("content_pack", "card_skin", "character_skin", "audio_skin", "home_background", "rml_bundle")

@Composable
private fun MarketFilters(controller: MarketController) {
    val resources = controller.mode == MarketController.Mode.RESOURCES
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { FilterButtons(controller, resources) }
        // 固定在最右边，不跟着筛选按钮滚走。
        SlidingPillSegmentedRow(
            options = MarketController.Layout.entries,
            selected = controller.layout,
            onSelect = controller::switchLayout,
            equalWidth = false,
        ) { layout, _ ->
            Icon(
                painterResource(if (layout == MarketController.Layout.CARDS) R.drawable.ic_view_cards else R.drawable.ic_view_list),
                contentDescription = layout.label,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun FilterButtons(controller: MarketController, resources: Boolean) {
    ToysFilterButton(
        label = SortOptions.firstOrNull { it.first == controller.sort }?.second ?: "排序",
        description = "排序",
        active = false,
        items = SortOptions.map { (key, label) -> ToysMenuItem(label, selected = controller.sort == key) { controller.updateSort(key) } },
    )
    if (resources) {
        val types = controller.resourceTypes.map { it.type to it.displayName.ifBlank { resourceTypeLabel(it.type) } }
            .ifEmpty { DefaultResourceTypes.map { it to resourceTypeLabel(it) } }
        ToysFilterButton(
            label = types.firstOrNull { it.first == controller.resourceType }?.second ?: "全部类型",
            description = "类型",
            active = controller.resourceType.isNotEmpty(),
            items = listOf(ToysMenuItem("全部类型", controller.resourceType.isEmpty()) { controller.updateResourceType("") }) +
                types.map { (key, label) -> ToysMenuItem(label, controller.resourceType == key) { controller.updateResourceType(key) } },
        )
    }
    val tags = if (resources) controller.resourceTags else controller.tags
    if (tags.isNotEmpty() || controller.tag.isNotEmpty()) {
        ToysFilterButton(
            label = controller.tag.ifEmpty { "全部标签" },
            description = "标签",
            active = controller.tag.isNotEmpty(),
            items = listOf(ToysMenuItem("全部标签", controller.tag.isEmpty()) { controller.updateTag("") }) +
                tags.map { tag -> ToysMenuItem(tag, controller.tag == tag) { controller.updateTag(tag) } },
        )
    }
}

/** 行尾按钮的状态。 */
internal enum class RowAction(val label: String, val clickable: Boolean) {
    INSTALL("安装", true),
    UPDATE("更新", true),
    INSTALLED("已安装", false),
    BUILT_IN("已内置", false),

    /** 没装过、最新版只声明支持 Windows：能装，按钮左边另有一块标签。装上以后不再标。 */
    WINDOWS_ONLY("可安装", true),
}

internal fun rowActionOf(item: MarketListItem): RowAction = when {
    item.builtIn -> RowAction.BUILT_IN
    item.updatable -> RowAction.UPDATE
    item.installed -> RowAction.INSTALLED
    item.windowsOnly -> RowAction.WINDOWS_ONLY
    else -> RowAction.INSTALL
}

internal fun rowActionOf(item: ResourceListItem): RowAction = when {
    item.updatable -> RowAction.UPDATE
    item.installed -> RowAction.INSTALLED
    item.windowsOnly -> RowAction.WINDOWS_ONLY
    else -> RowAction.INSTALL
}

@Composable
internal fun ModMarketRow(
    controller: MarketController,
    item: MarketListItem,
    onOpen: () -> Unit,
    onActive: (Boolean) -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val summary = item.summary
    val action = rowActionOf(item)
    MarketRow(
        controller = controller,
        id = summary.id,
        cardKey = "mod:${summary.id}",
        name = summary.name.ifBlank { summary.id },
        badge = null,
        detail = if (action == RowAction.UPDATE) "可更新到 ${marketVersion(summary.latestVersion)}" else summary.summary.ifBlank { summary.author },
        coverPath = controller.covers[summary.id],
        action = action,
        target = StickerTarget(StickerKind.MOD, summary.id),
        onAction = { controller.installMod(item) },
        onOpen = onOpen,
        onActive = onActive,
        width = width,
        modifier = modifier,
    )
}

@Composable
internal fun ResourceMarketRow(
    controller: MarketController,
    item: ResourceListItem,
    onOpen: () -> Unit,
    onActive: (Boolean) -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val summary = item.summary
    val action = rowActionOf(item)
    MarketRow(
        controller = controller,
        id = summary.id,
        cardKey = "res:${summary.id}",
        name = summary.name.ifBlank { summary.id },
        // 已经按类型筛过时，每行再写一遍类型没有意义。
        badge = if (controller.resourceType.isEmpty()) resourceTypeLabel(summary.type) else null,
        detail = if (action == RowAction.UPDATE) "可更新到 ${marketVersion(summary.latestVersion)}" else summary.summary.ifBlank { summary.author },
        coverPath = controller.covers["res:${summary.id}"],
        action = action,
        target = StickerTarget(StickerKind.RESOURCE, summary.id),
        onAction = { controller.installResource(item) },
        onOpen = onOpen,
        onActive = onActive,
        width = width,
        modifier = modifier,
    )
}

/** 市场里的一行：封面、名称、一句说明、行尾一个按钮；有贴纸回应时下面多一排。其余信息在详情里。 */
@Composable
private fun MarketRow(
    controller: MarketController,
    id: String,
    cardKey: String,
    name: String,
    badge: String?,
    detail: String,
    coverPath: String?,
    action: RowAction,
    target: StickerTarget,
    onAction: () -> Unit,
    onOpen: () -> Unit,
    onActive: (Boolean) -> Unit,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val tagPlace = if (action == RowAction.WINDOWS_ONLY) windowsTagPlace(width.value, LocalDensity.current.fontScale) else null
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val focused by interactions.collectIsFocusedAsState()
    LaunchedEffect(pressed || focused) { onActive(pressed || focused) }
    DisposableEffect(Unit) { onDispose { onActive(false) } }
    Column(
        modifier
            .shake(failureTrigger(cardKey))
            .fillMaxWidth()
            .clickable(interactions, indication = null, role = Role.Button, onClickLabel = "打开详情", onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CoverThumb(
                path = coverPath,
                modifier = Modifier.coverAnchor(cardKey).cardMorph(cardKey, MorphPart.Cover).size(50.dp),
                fallback = name,
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).cardMorph(cardKey, MorphPart.Title),
                    )
                    if (badge != null) Pill(badge)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RollingReel(detail, modifier = Modifier.weight(1f), label = "market-row-detail") { text ->
                        Text(
                            text,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (action == RowAction.UPDATE) scheme.primary else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (tagPlace == TagPlace.DETAIL_LINE) WindowsOnlyTag()
                }
                if (tagPlace == TagPlace.OWN_LINE) WindowsOnlyTag(Modifier.padding(top = 4.dp).align(Alignment.End))
            }
            if (tagPlace == TagPlace.BESIDE) WindowsOnlyTag()
            RowActionButton(
                action = action,
                name = name,
                progress = controller.download?.takeIf { it.modId.equals(id, ignoreCase = true) },
                busy = controller.download != null,
                onClick = onAction,
            )
        }
        StickerStrip(controller.stickers, target, onMore = onOpen)
    }
}

/** 「仅 Windows」标签放在哪里：和按钮并排，窄了跟说明同一行，再窄就自己占一行。都在按钮左边。 */
internal enum class TagPlace { BESIDE, DETAIL_LINE, OWN_LINE }

/** [width] 是整行的宽度（dp）。字越大越早让位，名称始终至少留得下六七个字。 */
internal fun windowsTagPlace(width: Float, fontScale: Float): TagPlace = when {
    width / fontScale >= 400 -> TagPlace.BESIDE
    width / fontScale >= 290 -> TagPlace.DETAIL_LINE
    else -> TagPlace.OWN_LINE
}

/** 按钮左边的「仅 Windows」。只是说明，不能点。 */
@Composable
internal fun WindowsOnlyTag(modifier: Modifier = Modifier, sidePadding: Dp = 6.dp) {
    Text(
        "仅 Windows",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        softWrap = false,
        modifier = modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), ToysShape.Full).padding(horizontal = sidePadding, vertical = 2.dp),
    )
}

@Composable
internal fun RowActionButton(
    action: RowAction,
    name: String,
    progress: DownloadState?,
    busy: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sidePadding: Dp = 12.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    if (!action.clickable && progress == null) {
        // 不能点的状态只是一块标签，不做成按钮，读屏也不会让人去点。
        Box(
            modifier.defaultMinSize(minWidth = 64.dp, minHeight = 40.dp).background(scheme.rowHighlight, ToysShape.Small).padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text(action.label, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1) }
        return
    }
    Button(
        onClick = onClick,
        enabled = !busy,
        shape = ToysShape.Small,
        colors = ButtonDefaults.buttonColors(
            containerColor = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
            disabledContainerColor = if (progress != null) scheme.primaryContainer else scheme.rowHighlight,
            disabledContentColor = if (progress != null) scheme.onPrimaryContainer else scheme.onSurfaceVariant.copy(alpha = 0.6f),
        ),
        contentPadding = PaddingValues(horizontal = sidePadding),
        interactionSource = interactions,
        modifier = modifier
            .toysPressFeedback(interactions)
            .defaultMinSize(minWidth = 64.dp)
            .semantics { if (progress == null) contentDescription = "${action.label} $name" },
    ) { DownloadButtonLabel(progress, action.label, compact = true) }
}

/** 出了问题的一句话，和一个重试按钮。 */
@Composable
internal fun MarketNotice(text: String, action: String, onAction: () -> Unit) {
    ToysGroup {
        ToysRow(text, titleMaxLines = 4, trailing = { ToysPillButton(action, onAction) })
    }
}

/** 列表末尾：正在加载、加载失败、已经到底。 */
@Composable
internal fun MarketFooter(controller: MarketController) {
    val error = controller.error
    when {
        error != null && !controller.errorAtTop -> MarketNotice(error, "重试", controller::retry)
        controller.listFinished -> FooterText("已经到底了")
        // 刷新失败时不会接着往下加载，重试按钮在列表最上面。
        error == null -> Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("正在加载更多…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FooterText(text: String) {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
