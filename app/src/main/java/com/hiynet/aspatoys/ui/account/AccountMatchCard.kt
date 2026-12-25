package com.hiynet.aspatoys.ui.account

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.account.AccountGameCatalog
import com.hiynet.aspatoys.data.account.AccountMatchPlayer
import com.hiynet.aspatoys.data.account.AccountMatchSummary
import com.hiynet.aspatoys.data.account.AccountModeNames
import com.hiynet.aspatoys.data.account.ReplayAnalysisStage
import com.hiynet.aspatoys.data.account.ReplayAnalysisState
import com.hiynet.aspatoys.data.account.ReplayMatchOutcome
import com.hiynet.aspatoys.data.account.ReplayMatchPlayerSummary
import com.hiynet.aspatoys.data.account.ReplayMatchSummary
import com.hiynet.aspatoys.data.account.ReplaySummaryAnalyzer
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRowText
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.theme.Gold
import com.hiynet.aspatoys.ui.theme.GoldLight
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysInset
import com.hiynet.aspatoys.ui.theme.toysPanel

private val WinGreen = Color(0xFF16A34A)
private val WinGreenLight = Color(0xFF4ADE80)
private val LossRose = Color(0xFFE11D48)
private val LossRoseLight = Color(0xFFFB7185)
private val CrazyAmber = Color(0xFFD97706)
private val CrazyAmberLight = Color(0xFFFBBF24)
private val RelicBlue = Color(0xFF3B82F6)
private val RelicPurple = Color(0xFFA855F7)
private val RelicOrange = Color(0xFFF59E0B)

/** 战绩与查玩家列表顶部的并发解析进度条。 */
@Composable
internal fun MatchAnalysisProgressBar(
    matches: List<AccountMatchSummary>,
    analyses: Map<String, ReplayAnalysisState>,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val validIds = remember(matches) {
        matches.map { it.replayId.trim() }.filter { ReplaySummaryAnalyzer.isValidReplayId(it) }.distinct()
    }
    if (validIds.isEmpty()) return

    var done = 0
    var active = 0
    for (id in validIds) {
        when (analyses[id]) {
            is ReplayAnalysisState.Done, is ReplayAnalysisState.Error -> done++
            is ReplayAnalysisState.Running -> active++
            else -> Unit
        }
    }
    if (done == 0 && active == 0) return

    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (active > 0) {
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
            )
        }
        Text(
            if (active > 0) "并发解析回放中：$done / ${validIds.size} 局"
            else "已解析 $done / ${validIds.size} 局回放",
            style = MaterialTheme.typography.bodySmall.onPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (active > 0) {
            ToysPillButton("停止解析", onCancel, tonal = false)
        }
    }
}

/**
 * 仿 Windows Toys 风格的统一回放预览卡片（「战绩」与「查玩家」共用）：
 * - 地图缩略图、难度/模式徽章、时间·回合·时长·首领与胜负徽章
 * - 核心指标栏：使用角色、总造成伤害（+有效伤害）、共赚星币（+剩余星币）
 * - 选用筹码品质边框图标行（点击显示筹码名与品质）
 * - 同局其他角色芯片（点击直接查该玩家）
 * - 底部 `replay.astralparty.org` 超链接与「在线复盘」按钮，失败/404 时保留 RPC 5155 明细展开兜底
 */
@Composable
internal fun ReplayMatchCard(
    match: AccountMatchSummary,
    region: String,
    mapId: Int?,
    ownerUid: Long,
    analysisState: ReplayAnalysisState?,
    detailExpanded: Boolean,
    detailLoading: Boolean,
    detailError: String?,
    detailPlayers: List<AccountMatchPlayer>?,
    catalog: AccountGameCatalog,
    language: String,
    onRetryAnalysis: () -> Unit,
    onToggleDetail: () -> Unit,
    onLookupPlayer: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val uriHandler = LocalUriHandler.current

    val summary: ReplayMatchSummary? = (analysisState as? ReplayAnalysisState.Done)?.summary
    val isRunning = analysisState is ReplayAnalysisState.Running
    val errorText = (analysisState as? ReplayAnalysisState.Error)?.message

    val resolvedMapId = summary?.mapId?.takeIf { it > 0 } ?: mapId
    val mapName = resolvedMapId?.let { catalog.mapName(it, language) } ?: AccountModeNames.mapTypeName(match.mapType)
    val isPve = summary?.isPve ?: ReplaySummaryAnalyzer.isPveMapType(match.mapType)
    val difficultyLabel = if (summary != null && summary.isPve) {
        ReplaySummaryAnalyzer.formatDifficulty(summary.difficulty, isPve = true, language = language)
    } else ""
    val modeLabel = AccountModeNames.mapTypeName(summary?.mapType?.takeIf { it > 0 } ?: match.mapType)

    val outcome = when {
        summary != null -> summary.resolveOutcome(ownerUid, match.rank.takeIf { it > 0 })
        !isPve && match.rank == 1 -> ReplayMatchOutcome.WIN
        else -> ReplayMatchOutcome.UNKNOWN
    }
    val outcomeText = when {
        outcome != ReplayMatchOutcome.UNKNOWN -> {
            val base = ReplaySummaryAnalyzer.outcomeLabel(outcome, language)
            if (!isPve && match.rank > 0) "$base · #${match.rank}" else base
        }
        match.rank > 0 -> "第 ${match.rank} 名"
        else -> ""
    }

    val winColor = if (dark) WinGreenLight else WinGreen
    val lossColor = if (dark) LossRoseLight else LossRose
    val crazyColor = if (dark) CrazyAmberLight else CrazyAmber
    val goldColor = if (dark) GoldLight else Gold

    val borderColor = when (outcome) {
        ReplayMatchOutcome.WIN -> winColor.copy(alpha = 0.42f)
        ReplayMatchOutcome.LOSS -> lossColor.copy(alpha = 0.38f)
        ReplayMatchOutcome.UNKNOWN -> scheme.outlineVariant.copy(alpha = 0.5f)
    }

    val targetPlayer = summary?.targetPlayer(ownerUid)
    val otherPlayers = summary?.otherPlayers(ownerUid).orEmpty()
    val displayHeroId = targetPlayer?.heroId?.takeIf { it > 0 } ?: match.heroId
    val displayHeroName = if (displayHeroId > 0) catalog.heroName(displayHeroId, language) else "—"
    val targetRelics = targetPlayer?.relicIds.orEmpty()

    val durationText = summary?.durationSec?.let { ReplaySummaryAnalyzer.formatDuration(it) }.orEmpty()
    val bossName = summary?.bossMonsterId?.takeIf { it > 0 }?.let { catalog.monsterName(it, language) }.orEmpty()
    val metaLine = listOfNotNull(
        accountTime(match.timeSec, short = true).takeIf { it.isNotEmpty() },
        summary?.roundCount?.takeIf { it > 0 }?.let { "$it 回合" },
        durationText.takeIf { it.isNotEmpty() },
        bossName.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")

    val replayUrl = ReplaySummaryAnalyzer.replayWebUrl(match.replayId, region)
    val displayVersion = match.version.ifBlank { summary?.version.orEmpty() }
    var selectedRelicIndex by remember(match.stableKey) { mutableStateOf<Int?>(null) }

    fun openReplayWeb() {
        val url = replayUrl ?: return
        runCatching { uriHandler.openUri(url) }
            .onFailure { Snackbars.show("无法打开浏览器：${it.message ?: it::class.java.simpleName}") }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .toysPanel(ToysShape.Medium)
            .border(1.dp, borderColor, ToysShape.Medium)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 头部：地图缩略图 + 地图名/难度徽章/时间回合Boss + 胜负徽章
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (resolvedMapId != null) {
                MapThumbBox(mapId = resolvedMapId, catalog = catalog, width = 56.dp, height = 42.dp)
            } else {
                HeroAvatarBox(heroId = displayHeroId, catalog = catalog, size = 42.dp)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        mapName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (difficultyLabel.isNotEmpty()) {
                        val (bg, fg) = when {
                            summary != null && summary.difficulty >= 4 -> lossColor.copy(alpha = 0.16f) to lossColor
                            summary != null && summary.difficulty == 3 -> crazyColor.copy(alpha = 0.16f) to crazyColor
                            else -> scheme.secondaryContainer to scheme.onSecondaryContainer
                        }
                        Pill(difficultyLabel, bg, fg)
                    } else {
                        Pill(modeLabel, scheme.surfaceVariant, scheme.onSurfaceVariant)
                    }
                }
                if (metaLine.isNotEmpty()) {
                    Text(
                        metaLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (outcomeText.isNotEmpty()) {
                val (bg, fg) = when (outcome) {
                    ReplayMatchOutcome.WIN -> winColor.copy(alpha = 0.16f) to winColor
                    ReplayMatchOutcome.LOSS -> lossColor.copy(alpha = 0.16f) to lossColor
                    ReplayMatchOutcome.UNKNOWN -> scheme.surfaceVariant to scheme.onSurfaceVariant
                }
                Pill(outcomeText, bg, fg)
            }
        }

        // 2. 核心指标栏：使用角色 / 总造成伤害（+有效）/ 共赚星币（+剩余）
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .toysInset(ToysShape.Medium)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            val wideCard = maxWidth >= 420.dp
            if (wideCard) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    HeroMetricCell(displayHeroId, displayHeroName, catalog, Modifier.weight(1.25f))
                    DamageMetricCell(targetPlayer, Modifier.weight(1f))
                    GoldMetricCell(targetPlayer, goldColor, Modifier.weight(1f))
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeroMetricCell(displayHeroId, displayHeroName, catalog, Modifier.fillMaxWidth())
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        DamageMetricCell(targetPlayer, Modifier.weight(1f))
                        GoldMetricCell(targetPlayer, goldColor, Modifier.weight(1f))
                    }
                }
            }
        }

        // 3. 解析中状态条（不遮挡底部复盘链接）
        if (isRunning) {
            val stageText = when ((analysisState as ReplayAnalysisState.Running).stage) {
                ReplayAnalysisStage.QUEUED -> "排队等待解析…"
                ReplayAnalysisStage.DOWNLOADING -> "正在下载回放…"
                ReplayAnalysisStage.ANALYZING -> "正在解析回放数据…"
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toysInset(ToysShape.Small)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Text(stageText, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }

        // 4. 选用筹码图标行（带品质边框，点按切换展示名称与品质）
        if (targetRelics.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "选用筹码 (${targetRelics.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    targetRelics.forEachIndexed { idx, relicId ->
                        val quality = catalog.relicQuality(relicId)
                        val name = catalog.relicName(relicId, language)
                        val (qBorder, qBg) = when (quality) {
                            AccountGameCatalog.RelicQuality.ORANGE -> RelicOrange.copy(alpha = 0.7f) to RelicOrange.copy(alpha = 0.14f)
                            AccountGameCatalog.RelicQuality.PURPLE -> RelicPurple.copy(alpha = 0.6f) to RelicPurple.copy(alpha = 0.13f)
                            AccountGameCatalog.RelicQuality.BLUE -> RelicBlue.copy(alpha = 0.55f) to RelicBlue.copy(alpha = 0.12f)
                            AccountGameCatalog.RelicQuality.NONE -> scheme.outlineVariant to scheme.surfaceVariant
                        }
                        val selected = selectedRelicIndex == idx
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(ToysShape.Small)
                                .background(qBg)
                                .border(if (selected) 2.dp else 1.25.dp, if (selected) scheme.primary else qBorder, ToysShape.Small)
                                .clickable(role = Role.Button, onClickLabel = name) {
                                    selectedRelicIndex = if (selected) null else idx
                                }
                                .padding(3.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            RelicIconBox(relicId = relicId, fallback = name, catalog = catalog, size = 28.dp)
                        }
                    }
                }
                selectedRelicIndex?.let { idx ->
                    targetRelics.getOrNull(idx)?.let { relicId ->
                        val qLabel = catalog.relicQualityLabel(relicId, language)
                        val name = catalog.relicName(relicId, language)
                        Text(
                            if (qLabel.isNotEmpty()) "$name · $qLabel" else name,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.primary,
                        )
                    }
                }
            }
        }

        // 5. 同局其他角色（点击直达该玩家档案）
        if (otherPlayers.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "同局其他角色 (${otherPlayers.size})",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    otherPlayers.forEach { op ->
                        OtherPlayerChip(op, catalog, language) { onLookupPlayer(op.playerId) }
                    }
                }
            }
        }

        // 6. 解析失败提示 + 重试
        if (errorText != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ToysShape.Small)
                    .background(lossColor.copy(alpha = 0.10f))
                    .border(1.dp, lossColor.copy(alpha = 0.30f), ToysShape.Small)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = lossColor,
                    modifier = Modifier.weight(1f),
                )
                if (replayUrl != null) {
                    ToysPillButton("重试", onRetryAnalysis, tonal = false)
                }
            }
        }

        // 7. 未拿到完整回放（或展开查看服务器明细）时的 RPC 5155 兜底折叠区
        if (summary == null) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ToysShape.Small)
                        .clickable(role = Role.Button, onClickLabel = "查看服务器同局明细", onClick = onToggleDetail)
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        if (detailExpanded) "收起服务器同局明细" else "查看服务器同局明细",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        painterResource(R.drawable.ic_expand_more),
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp).rotateOnExpand(detailExpanded),
                    )
                }
                MotionExpandable(detailExpanded) {
                    Column(
                        Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when {
                            detailLoading -> Text("正在读取同局玩家…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            detailError != null -> MessageBanner(detailError)
                            detailPlayers.isNullOrEmpty() -> Text("服务器没有给出这一局的明细。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                            else -> detailPlayers.forEach { p ->
                                ServerPlayerRow(p, p.uid == ownerUid, catalog, language) { onLookupPlayer(p.uid) }
                            }
                        }
                    }
                }
            }
        }

        // 8. 底部：可点击回放 ID 超链接 + 版本号 + 「在线复盘」胶囊按钮
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (replayUrl != null) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(ToysShape.Small)
                            .clickable(role = Role.Button, onClickLabel = "在浏览器打开在线复盘", onClick = ::openReplayWeb)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "回放 #${match.replayId} ↗",
                            style = MaterialTheme.typography.labelMedium.copy(textDecoration = TextDecoration.Underline),
                            color = scheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                    }
                    if (displayVersion.isNotEmpty()) {
                        Text(
                            "版本 $displayVersion",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ToysPillButton("在线复盘", ::openReplayWeb)
            } else {
                Text(
                    listOfNotNull(
                        "无在线回放",
                        displayVersion.takeIf { it.isNotEmpty() }?.let { "版本 $it" },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HeroMetricCell(heroId: Int, heroName: String, catalog: AccountGameCatalog, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("使用角色", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroAvatarBox(heroId = heroId, catalog = catalog, size = 28.dp)
            Text(
                heroName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DamageMetricCell(target: ReplayMatchPlayerSummary?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("总造成伤害", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            target?.let { formatCount(it.damage) } ?: "—",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        if (target != null && target.effectiveDamage > 0 && target.effectiveDamage != target.damage) {
            Text(
                "有效 ${formatCount(target.effectiveDamage)}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GoldMetricCell(target: ReplayMatchPlayerSummary?, goldColor: Color, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("共赚星币", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            target?.let { formatCount(it.earnedGold) } ?: "—",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = if (target != null) goldColor else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        if (target != null && target.finalGold != target.earnedGold) {
            Text(
                "剩余 ${formatCount(target.finalGold)}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OtherPlayerChip(
    player: ReplayMatchPlayerSummary,
    catalog: AccountGameCatalog,
    language: String,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(ToysShape.Full)
            .background(scheme.rowHighlight)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), ToysShape.Full)
            .clickable(role = Role.Button, onClickLabel = "查询玩家 ${player.nickname}", onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(20.dp).clip(CircleShape)) {
            HeroAvatarBox(heroId = player.heroId, catalog = catalog, size = 20.dp)
        }
        Text(
            catalog.heroName(player.heroId, language),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
        Text(
            player.nickname,
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 104.dp),
        )
    }
}

@Composable
private fun ServerPlayerRow(
    player: AccountMatchPlayer,
    owner: Boolean,
    catalog: AccountGameCatalog,
    language: String,
    onOpen: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ToysShape.Small)
            .background(if (owner) scheme.primaryContainer else scheme.rowHighlight)
            .clickable(role = Role.Button, onClickLabel = "看玩家档案", onClick = onOpen)
            .heightIn(min = 52.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (player.rank > 0) "${player.rank}" else "", Modifier.width(18.dp), style = MaterialTheme.typography.titleSmall)
        HeroAvatarBox(heroId = player.heroId, catalog = catalog, size = 36.dp)
        ToysRowText(
            player.name + if (player.gaveUp) "（中途退出）" else "",
            "${catalog.heroName(player.heroId, language)}，${player.inMatchLevel} 星，星币 ${player.gold}",
            subtitleMaxLines = 1,
        )
        PlayerAvatarBox(headIcon = player.headIcon, fallback = player.name, catalog = catalog, size = 28.dp)
    }
}
