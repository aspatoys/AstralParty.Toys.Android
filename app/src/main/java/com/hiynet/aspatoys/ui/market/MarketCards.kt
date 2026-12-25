package com.hiynet.aspatoys.ui.market

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.ui.components.CoverThumb
import com.hiynet.aspatoys.ui.components.CoverThumbCache
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonBlock
import com.hiynet.aspatoys.ui.components.SkeletonLine
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * 市场的卡片排布。卡片放在和列表同一个 LazyColumn 里，每个条目是一整行卡片，
 * 切换时上面的搜索和筛选不动，滚动位置也能接上。
 *
 * 一行里每张卡片各段占的行数都一样（没有内容也留空），所以高度一致、各段对齐。
 */

private val CardGap = 10.dp
private val CardPadding = 10.dp

/** 卡片怎么排。[narrow] 时版本号和数据各多占一行，贴纸只排一行。 */
internal data class CardGrid(val columns: Int, val cardWidth: Dp, val narrow: Boolean) {
    val innerWidth: Dp get() = cardWidth - CardPadding * 2
    val coverHeight: Dp get() = minOf(cardWidth / 1.45f, 140.dp)
    val stickerLines: Int get() = if (narrow) 1 else 2
}

/** [width] 是去掉左右边距后的宽度。字放大多少，就当屏幕窄了多少。 */
internal fun cardGrid(width: Dp, fontScale: Float): CardGrid {
    val room = width.value / fontScale
    // 两列时按钮那一行最挤：「仅 Windows」和「可安装」的字随字号变宽，间距不变。
    val half = (width - CardGap).value / 2 - CardPadding.value * 2
    val columns = when {
        room >= 820 -> 4
        room >= 610 -> 3
        half >= 105 * fontScale + 13 -> 2
        else -> 1
    }
    val card = (width - CardGap * (columns - 1)) / columns
    return CardGrid(columns, card, narrow = card.value / fontScale < 200)
}

/** 一张卡片的内容，模组和资源共用。 */
internal class MarketCardData(
    val id: String,
    val cardKey: String,
    val coverPath: String?,
    val name: String,
    val version: String,
    val summary: String,
    val type: String?,
    val tags: List<String>,
    val author: String,
    val stats: String,
    val featured: Boolean,
    val action: RowAction,
    val target: StickerTarget,
    val onAction: () -> Unit,
    val onOpen: () -> Unit,
)

internal fun marketCard(controller: MarketController, item: MarketListItem, onOpen: () -> Unit): MarketCardData {
    val summary = item.summary
    val action = rowActionOf(item)
    return MarketCardData(
        id = summary.id,
        cardKey = "mod:${summary.id}",
        coverPath = controller.covers[summary.id],
        name = summary.name.ifBlank { summary.id },
        version = versionText(summary.latestVersion, item.installedVersion, action),
        summary = summary.summary,
        type = null,
        tags = summary.tags,
        author = summary.author,
        stats = statsText(summary.sizeBytes, summary.downloads),
        featured = summary.featured,
        action = action,
        target = StickerTarget(StickerKind.MOD, summary.id),
        onAction = { controller.installMod(item) },
        onOpen = onOpen,
    )
}

internal fun marketCard(controller: MarketController, item: ResourceListItem, onOpen: () -> Unit): MarketCardData {
    val summary = item.summary
    val action = rowActionOf(item)
    return MarketCardData(
        id = summary.id,
        cardKey = "res:${summary.id}",
        coverPath = controller.covers["res:${summary.id}"],
        name = summary.name.ifBlank { summary.id },
        version = versionText(summary.latestVersion, item.installedVersion, action),
        summary = summary.summary,
        type = resourceTypeLabel(summary.type),
        tags = summary.tags,
        author = summary.author,
        stats = statsText(summary.sizeBytes, summary.downloads),
        featured = summary.featured,
        action = action,
        target = StickerTarget(StickerKind.RESOURCE, summary.id),
        onAction = { controller.installResource(item) },
        onOpen = onOpen,
    )
}

private fun versionText(latest: String, installed: String, action: RowAction): String {
    val next = marketVersion(latest).ifBlank { return "" }
    return if (action == RowAction.UPDATE) "v${marketVersion(installed)} → v$next" else "v$next"
}

private fun statsText(sizeBytes: Long, downloads: Long): String =
    listOfNotNull(sizeBytes.takeIf { it > 0 }?.let(Formats::bytes), "${Formats.count(downloads)} 次下载").joinToString(" · ")

/** 一行卡片。[cards] 不满一行时右边留空。 */
@Composable
internal fun MarketCardRow(controller: MarketController, grid: CardGrid, cards: List<MarketCardData>, modifier: Modifier = Modifier) {
    val stickerLayout = rememberCardRowStickers(controller.stickers, cards.map { it.target }, grid.innerWidth, grid.stickerLines)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CardGap)) {
        cards.forEachIndexed { index, card ->
            key(card.cardKey) {
                MarketCard(controller, grid, card, stickerLayout.lines, stickerLayout.fitsPerCard[index], Modifier.weight(1f))
            }
        }
        repeat(grid.columns - cards.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun MarketCard(
    controller: MarketController,
    grid: CardGrid,
    card: MarketCardData,
    stickerLines: Int,
    stickerFits: Int,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val interactions = remember { MutableInteractionSource() }
    Column(
        modifier
            .shake(failureTrigger(card.cardKey))
            .toysPressFeedback(interactions)
            // 只画底色不裁剪，点贴纸时飞出来的粒子不会被切掉。
            .background(scheme.surfaceContainerLow, ToysShape.Medium)
            .clickable(interactions, indication = null, role = Role.Button, onClickLabel = "打开详情", onClick = card.onOpen),
    ) {
        CardCover(card, grid.coverHeight)
        Column(Modifier.padding(horizontal = CardPadding).padding(top = 8.dp, bottom = 4.dp)) {
            CardTitle(card, grid.narrow)
            Text(
                remember(card.summary) { card.summary.trim().replace(Whitespace, " ") },
                style = type.bodySmall,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp).textLines(type.bodySmall, 2),
            )
            CardTags(card.type, card.tags, Modifier.padding(top = 8.dp))
            Column(Modifier.padding(top = 6.dp)) {
                if (grid.narrow) {
                    CardLine(card.author, type.labelSmall)
                    CardLine(card.stats, type.labelSmall)
                } else {
                    CardLine(listOf(card.author, card.stats).filter { it.isNotBlank() }.joinToString(" · "), type.labelSmall)
                }
            }
            val progress = controller.download?.takeIf { it.modId.equals(card.id, ignoreCase = true) }
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp).heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 正在装时把整行让给进度。
                if (card.action == RowAction.WINDOWS_ONLY && progress == null) WindowsOnlyTag(sidePadding = 4.dp)
                RowActionButton(
                    action = card.action,
                    name = card.name,
                    progress = progress,
                    busy = controller.download != null,
                    onClick = card.onAction,
                    modifier = Modifier.weight(1f),
                    sidePadding = 0.dp,
                )
            }
            StickerCardSection(controller.stickers, card.target, stickerLines, stickerFits, grid.innerWidth, Modifier.padding(top = 4.dp))
        }
    }
}

private val Whitespace = Regex("\\s+")

/**
 * 固定占 [lines] 行的高度。汉字、字母和箭头用的字体不同，实际行高会差几个像素，
 * 内容为空时也要留位置，所以高度不由文字决定，并排的卡片才对得齐。
 */
@Composable
private fun Modifier.textLines(style: TextStyle, lines: Int = 1): Modifier =
    height(with(LocalDensity.current) { style.lineHeight.toDp() } * lines).wrapContentHeight(if (lines == 1) Alignment.CenterVertically else Alignment.Top, unbounded = true)

/** 占一行的小字；没有内容时留空。 */
@Composable
private fun CardLine(text: String, style: TextStyle, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.textLines(style))
}

@Composable
private fun CardTitle(card: MarketCardData, narrow: Boolean) {
    val versionColor = if (card.action == RowAction.UPDATE) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val name: @Composable (Modifier) -> Unit = { modifier ->
        Text(
            card.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier.textLines(MaterialTheme.typography.titleSmall),
        )
    }
    val version: @Composable () -> Unit = {
        CardLine(card.version, MaterialTheme.typography.labelMedium, versionColor)
    }
    if (narrow) {
        name(Modifier)
        version()
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { name(Modifier) }
            version()
        }
    }
}

/** 只占一行，放不下的不显示，全部标签在详情里。 */
@Composable
private fun CardTags(type: String?, tags: List<String>, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val height = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() } + 5.dp
    val nonBlankTags = remember(tags) { tags.filter { it.isNotBlank() } }
    if (type == null && nonBlankTags.isEmpty()) {
        Spacer(modifier.fillMaxWidth().height(height))
        return
    }
    FlowRow(modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(4.dp), maxLines = 1) {
        if (type != null) Pill(type)
        nonBlankTags.forEach { Pill(it, scheme.rowHighlight, scheme.onSurfaceVariant) }
    }
}

/**
 * 封面完整显示，两侧露出底色。变形和起飞都认图片本身的范围，不认整个封面区，
 * 这样飞进详情时画面不会先被裁一刀。
 */
@Composable
private fun CardCover(card: MarketCardData, height: Dp) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .clip(ToysShape.Medium.copy(bottomStart = CornerSize(0.dp), bottomEnd = CornerSize(0.dp)))
            .background(scheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        CoverThumb(
            path = card.coverPath,
            modifier = Modifier
                .coverAnchor(card.cardKey)
                .aspectRatio(rememberCoverRatio(card.coverPath), matchHeightConstraintsFirst = true),
            fallback = card.name,
        )
        if (card.featured) Pill("精选", scheme.tertiaryContainer, scheme.onTertiaryContainer, Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

/** 封面的宽高比。优先复用 CoverThumbCache 一次解码得到的比例，避免二次读盘。 */
@Composable
private fun rememberCoverRatio(path: String?): Float {
    val cached = path?.let { CoverThumbCache.cachedRatio(it) }
    val ratio by produceState(cached ?: 1f, path) {
        if (path == null) {
            value = 1f
            return@produceState
        }
        CoverThumbCache.cachedRatio(path)?.let {
            value = it
            return@produceState
        }
        val resolved = withContext(Dispatchers.IO) {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, size)
            CoverThumbCache.putRatio(path, size.outWidth, size.outHeight)
        }
        if (resolved != null) value = resolved
    }
    return ratio
}

/** 卡片排布的骨架：两行，尺寸和真的卡片一样。 */
@Composable
internal fun SkeletonCards(grid: CardGrid) {
    Column(verticalArrangement = Arrangement.spacedBy(CardGap)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(CardGap)) {
                repeat(grid.columns) {
                    Column(Modifier.weight(1f).toysPanel(ToysShape.Medium)) {
                        SkeletonBlock(Modifier.fillMaxWidth(), height = grid.coverHeight, corner = 0.dp)
                        Column(Modifier.padding(CardPadding), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            SkeletonLine(0.7f, 14.dp)
                            if (grid.narrow) SkeletonLine(0.3f, 10.dp)
                            SkeletonLine(1f, 10.dp)
                            SkeletonLine(0.8f, 10.dp)
                            SkeletonLine(0.45f, 16.dp)
                            SkeletonLine(0.6f, 10.dp)
                            SkeletonBlock(Modifier.fillMaxWidth(), height = 40.dp, corner = 12.dp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                repeat(2) { SkeletonBlock(Modifier.width(58.dp), height = 34.dp, corner = 17.dp) }
                            }
                        }
                    }
                }
            }
        }
    }
}
