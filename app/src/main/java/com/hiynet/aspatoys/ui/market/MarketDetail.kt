package com.hiynet.aspatoys.ui.market

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.market.MarketModDetail
import com.hiynet.aspatoys.data.market.ResourceDetail
import com.hiynet.aspatoys.data.market.ResourcePreview
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.data.mods.ModPlatforms
import com.hiynet.aspatoys.ui.components.CoverThumb
import com.hiynet.aspatoys.ui.components.MarkdownText
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonDetail
import com.hiynet.aspatoys.ui.components.SkeletonLine
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.customize.RemoteImageCache
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 详情里的一个版本。[facts] 是体积、SDK、日期这些，一行写完。 */
internal class DetailVersion(
    val version: String,
    val facts: String,
    val changelog: String,
    val windowsOnly: Boolean,
    val install: () -> Unit,
)

/** 模组和资源的详情用同一套版面，这里是两边都有的内容。 */
internal class DetailPage(
    val target: StickerTarget,
    val author: String,
    val latestVersion: String,
    val downloads: Long,
    val pills: List<String>,
    val summary: String,
    val description: String,
    val readme: String,
    val versions: List<DetailVersion>,
    val webUrl: String,
    val repositoryUrl: String,
    /** 许可证、制作人员，一行一条。 */
    val credits: List<String>,
    val previews: List<ResourcePreview> = emptyList(),
    val notice: String? = null,
)

internal fun detailPage(controller: MarketController, detail: MarketModDetail) = DetailPage(
    target = StickerTarget(StickerKind.MOD, detail.id),
    author = detail.author,
    latestVersion = detail.latestVersion,
    downloads = detail.downloads,
    pills = detail.tags,
    summary = detail.summary,
    description = detail.description,
    readme = detail.readme,
    versions = detail.versions.map { version ->
        val windowsOnly = ModPlatforms.windowsOnly(version.platforms)
        DetailVersion(
            version = version.version,
            facts = facts(
                version.sizeBytes.takeIf { it > 0 }?.let(Formats::bytes),
                "SDK ${version.sdkVersion.ifBlank { "未声明" }}",
                version.platformBadge.takeIf { !windowsOnly },
                "作者直链".takeIf { !version.hosted },
                version.publishedAt,
            ),
            changelog = version.changelog,
            windowsOnly = windowsOnly,
            install = { controller.downloadVersion(version) },
        )
    },
    webUrl = MarketClient.modWebUrl(controller.baseUrl, detail.id),
    repositoryUrl = detail.repositoryUrl,
    credits = listOfNotNull(detail.license.takeIf { it.isNotBlank() }?.let { "许可证：$it" }),
)

internal fun detailPage(controller: MarketController, detail: ResourceDetail) = DetailPage(
    target = StickerTarget(StickerKind.RESOURCE, detail.id),
    author = detail.author,
    latestVersion = detail.latestVersion,
    downloads = detail.downloads,
    pills = listOf(detail.typeName.ifBlank { resourceTypeLabel(detail.type) }) +
        listOfNotNull(detail.contentRating.takeIf { it.isNotBlank() && it != "general" }) + detail.tags,
    summary = detail.summary,
    description = detail.description,
    readme = detail.readme,
    versions = detail.versions.map { version ->
        val windowsOnly = ModPlatforms.windowsOnly(version.platforms)
        DetailVersion(
            version = version.version,
            facts = facts(
                version.sizeBytes.takeIf { it > 0 }?.let(Formats::bytes),
                version.fileCount.takeIf { it > 0 }?.let { "$it 个文件" },
                version.platformBadge.takeIf { !windowsOnly },
                version.publishedAt,
            ),
            changelog = version.changelog,
            windowsOnly = windowsOnly,
            install = { controller.downloadResourceVersion(version) },
        )
    },
    webUrl = MarketClient.resourceWebUrl(controller.baseUrl, detail.id),
    repositoryUrl = detail.repositoryUrl,
    credits = listOfNotNull(detail.license.takeIf { it.isNotBlank() }?.let { "许可证：$it" }) + detail.credits.map {
        "${it.role.ifBlank { "致谢" }}：${it.name}" + if (it.note.isBlank()) "" else "（${it.note}）"
    },
    previews = detail.previews.filter { it.url.isNotBlank() },
    notice = "这是旧版皮肤包。下载后会自动转成内容包，并停用有冲突的旧版皮肤模组。"
        .takeIf { detail.type.lowercase() in setOf("card_skin", "character_skin", "audio_skin") },
)

private fun facts(vararg parts: String?): String = parts.filterNot { it.isNullOrBlank() }
    .joinToString("，") { if (it!!.length > 10 && it[4] == '-') Formats.dateTime(it).substringBefore(' ') else it }

/** 主按钮要做的事：装哪一个版本，按钮上写什么。 */
internal data class DetailAction(val label: String, val enabled: Boolean, val primary: Boolean) {
    companion object {
        /**
         * @param installed 已装的版本号；空 = 没装。
         * @param newer 市场的比较规则认为 [version] 比已装的新。
         */
        fun of(version: String, windowsOnly: Boolean, installed: String, newer: Boolean, builtIn: Boolean): DetailAction {
            val name = marketVersion(version)
            return when {
                builtIn -> DetailAction("随加载器附带，不用单独安装", enabled = false, primary = false)
                installed.isEmpty() -> DetailAction(if (windowsOnly) RowAction.WINDOWS_ONLY.label else "安装 $name", enabled = true, primary = true)
                marketVersion(installed) == name -> DetailAction("已安装 $name，重新安装", enabled = true, primary = false)
                newer -> DetailAction("更新到 $name", enabled = true, primary = true)
                else -> DetailAction("换成 $name", enabled = true, primary = false)
            }
        }
    }
}

/**
 * 模组 / 资源详情。先回答「这是什么、现在能不能装」，再往下是图、说明、更新内容和旧版本。
 *
 * [header] 在详情还没加载完时就有（列表里点开时已知的封面和名字）；[page] 加载好才有。
 */
@Composable
internal fun MarketDetailContent(
    controller: MarketController,
    page: DetailPage?,
    header: CardHeader?,
    error: String?,
    requestedVersion: String?,
    bottomInset: Dp,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = bottomInset + 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when {
            error != null -> MessageBanner(error)
            header == null -> SkeletonDetail()
            else -> {
                DetailHeader(controller, header, page)
                if (page == null) DetailBodySkeleton() else DetailBody(controller, page, requestedVersion)
            }
        }
    }
}

@Composable
private fun DetailHeader(controller: MarketController, header: CardHeader, page: DetailPage?) {
    val scheme = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.shake(failureTrigger(header.key))) {
        CoverThumb(
            path = controller.covers[header.coverKey],
            modifier = Modifier.coverAnchor(header.key).cardMorph(header.key, MorphPart.Cover).size(84.dp),
            fallback = header.title,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                header.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.cardMorph(header.key, MorphPart.Title),
            )
            // 卡片头已经到位，其余部分还在路上。
            if (page == null) SkeletonLine(0.45f, 11.dp)
            else {
                Text(
                    listOfNotNull(page.latestVersion.ifBlank { null }?.let(::marketVersion), "${Formats.count(page.downloads)} 次下载").joinToString("，"),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
                if (page.author.isNotBlank()) Row(
                    Modifier
                        .clip(ToysShape.Small)
                        .clickable(role = Role.Button, onClickLabel = "看这位作者的全部作品") { controller.showAuthor(page.author) }
                        .heightIn(min = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(page.author, style = MaterialTheme.typography.labelLarge, color = scheme.primary, maxLines = 1)
                    Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun DetailBody(controller: MarketController, page: DetailPage, requestedVersion: String?) {
    val context = LocalContext.current
    val requested = page.versions.firstOrNull { it.version.equals(requestedVersion, ignoreCase = true) }
    val latest = page.versions.firstOrNull { it.version.equals(page.latestVersion, ignoreCase = true) } ?: page.versions.firstOrNull()
    val main = requested ?: latest

    if (page.pills.isNotEmpty()) FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        page.pills.distinct().take(8).forEach { Pill(it) }
    }
    if (!requestedVersion.isNullOrBlank() && requested == null && page.versions.isNotEmpty()) MessageBanner(
        "链接里写的 $requestedVersion 找不到，下面是最新版。",
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer,
    )
    if (main == null) MessageBanner("市场没有登记版本信息，无法下载。")
    else MainAction(controller, page, main)
    page.notice?.let {
        MessageBanner(it, container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer)
    }

    if (page.previews.isNotEmpty()) PreviewStrip(controller, page)

    // 简介常常就是说明的第一句，重复的不写两遍。
    val about = page.description.ifBlank { page.summary }
    if (page.summary.isNotBlank() && !about.startsWith(page.summary.trim().trimEnd('。', '.', '…'))) {
        MarkdownText(page.summary, { openExternalLink(context, it) })
    }
    if (about.isNotBlank()) MarkdownText(about, { openExternalLink(context, it) })

    StickerSection(controller.stickers, page.target)

    Column {
        if (page.readme.isNotBlank() && page.readme.trim() != about.trim()) {
            Section("使用说明", key = "readme:${page.target.id}") { MarkdownText(page.readme, { openExternalLink(context, it) }) }
        }
        main?.takeIf { it.changelog.isNotBlank() }?.let { version ->
            Section("${marketVersion(version.version)} 更新了什么", key = "changelog:${page.target.id}") { MarkdownText(version.changelog, { openExternalLink(context, it) }) }
        }
        val others = page.versions.filterNot { it === main }
        if (others.isNotEmpty()) Section("其他版本", value = "${others.size} 个", key = "versions:${page.target.id}") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { others.forEach { OtherVersion(controller, page, it) } }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ExternalLinkButton(page.webUrl, "网页版详情")
            if (isHttpUrl(page.repositoryUrl)) ExternalLinkButton(page.repositoryUrl, "源码仓库", outlined = false)
        }
        page.credits.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun progressOf(controller: MarketController, page: DetailPage, version: DetailVersion): DownloadState? =
    controller.download?.takeIf { it.modId == page.target.id && it.version == version.version }

/** 通栏主按钮，下面一行小字写这个版本的体积、SDK 和日期。 */
@Composable
private fun MainAction(controller: MarketController, page: DetailPage, version: DetailVersion) {
    val action = controller.detailAction(page.target, version.version, version.windowsOnly)
    val progress = progressOf(controller, page, version)
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (version.windowsOnly) WindowsOnlyTag()
            Button(
                onClick = version.install,
                enabled = action.enabled && controller.download == null,
                shape = ToysShape.Medium,
                colors = if (action.primary || progress != null) ButtonDefaults.buttonColors(
                    // 下载时按钮不可点，但进度要看得清。
                    disabledContainerColor = if (progress != null) scheme.primaryContainer else scheme.rowHighlight,
                    disabledContentColor = if (progress != null) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                ) else ButtonDefaults.buttonColors(
                    containerColor = scheme.primaryContainer,
                    contentColor = scheme.onPrimaryContainer,
                    disabledContainerColor = scheme.rowHighlight,
                    disabledContentColor = scheme.onSurfaceVariant,
                ),
                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
            ) { DownloadButtonLabel(progress, action.label) }
        }
        Text(version.facts, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun OtherVersion(controller: MarketController, page: DetailPage, version: DetailVersion) {
    val context = LocalContext.current
    val action = controller.detailAction(page.target, version.version, version.windowsOnly)
    val progress = progressOf(controller, page, version)
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(ToysShape.Medium).background(scheme.rowHighlight).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(marketVersion(version.version), style = MaterialTheme.typography.titleSmall)
                    if (version.windowsOnly) WindowsOnlyTag()
                }
                Text(version.facts, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
            if (progress != null) DownloadButtonLabel(progress, "", compact = true)
            else if (action.enabled) ToysPillButton("安装", version.install, enabled = controller.download == null)
        }
        if (version.changelog.isNotBlank()) MarkdownText(version.changelog, { openExternalLink(context, it) })
    }
}

/** 一段默认收起的内容：标题整行可点。 */
@Composable
private fun Section(title: String, key: String, value: String? = null, content: @Composable () -> Unit) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ToysShape.Small)
            .clickable(role = Role.Button) { open = !open }
            .semantics { stateDescription = if (open) "已展开" else "已收起" }
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp).rotateOnExpand(open))
    }
    MotionExpandable(open) { Box(Modifier.padding(bottom = 12.dp)) { content() } }
}

// ============================== 预览图 ==============================

/** 资源的预览图，左右滑动，点开看大图。 */
@Composable
private fun PreviewStrip(controller: MarketController, page: DetailPage) {
    var opened by remember(page.target) { mutableStateOf<ResourcePreview?>(null) }
    LaunchedEffect(page.target) { controller.loadPreviews(page.target.id, page.previews) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        page.previews.forEachIndexed { index, preview ->
            val ratio = if (preview.width > 0 && preview.height > 0) (preview.width.toFloat() / preview.height).coerceIn(0.6f, 1.8f) else 1f
            CoverThumb(
                path = controller.covers[previewKey(page.target.id, preview)],
                fallback = "…",
                modifier = Modifier
                    .height(148.dp)
                    .width((148 * ratio).dp)
                    .clip(ToysShape.Small)
                    .clickable(role = Role.Button, onClickLabel = "看大图") { opened = preview }
                    .semantics { contentDescription = "预览图 ${index + 1}" + if (preview.caption.isBlank()) "" else "：${preview.caption}" },
            )
        }
    }
    opened?.let { preview ->
        Dialog(onDismissRequest = { opened = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.8f)).clickable(onClickLabel = "关闭大图") { opened = null }.padding(16.dp),
                contentAlignment = Alignment.Center,
            ) { FullPreview(controller.covers[previewKey(page.target.id, preview)], preview.caption) }
        }
    }
}

@Composable
private fun FullPreview(path: String?, caption: String) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = path?.let { withContext(Dispatchers.IO) { RemoteImageCache.decode(File(it), maxEdge = 1600) } }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        image?.let { Image(it, contentDescription = caption.ifBlank { "预览大图" }, contentScale = ContentScale.Fit, modifier = Modifier.weight(1f, fill = false).fillMaxWidth()) }
        if (caption.isNotBlank()) Text(caption, style = MaterialTheme.typography.bodySmall, color = Color.White)
    }
}

/** 卡片头已经就位、正文还在加载时的占位。 */
@Composable
private fun DetailBodySkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SkeletonLine(1f, 52.dp)
        SkeletonLine(1f, 11.dp)
        SkeletonLine(0.92f, 11.dp)
        SkeletonLine(0.6f, 11.dp)
        Spacer(Modifier.height(8.dp))
    }
}
