package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import com.hiynet.aspatoys.ui.motion.GlidingSurfaceColumn
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.specOrSnap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.market.CheckIssue
import com.hiynet.aspatoys.data.market.PackageCheckReport
import com.hiynet.aspatoys.data.mods.InspectedMod
import com.hiynet.aspatoys.ui.format.Formats

/** 模组包检查报告：结论、问题清单、每个模组的版本/覆盖情况。 */
@Composable
fun PackageReportContent(report: PackageCheckReport, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val headlineColor = when {
        report.inspection == null -> scheme.error
        !report.success -> scheme.error
        report.inspection.mods.any { it.isDowngrade } -> scheme.tertiary
        else -> scheme.primary
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            report.headline,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = headlineColor,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            report.fileName,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        InfoLine("文件大小", Formats.bytes(report.sizeBytes))
        InfoLine("包内模组数", report.inspection?.mods?.size?.toString() ?: "—")
        InfoLine("包内文件数", report.inspection?.let { "${it.fileCount} 个 / 解压 ${Formats.bytes(it.totalBytes)}" } ?: "—")
        InfoLine("加载器 SDK", report.installedSdkVersion ?: "未读到（跳过 SDK 检查）")
        if (report.sha256.isNotEmpty()) {
            InfoLine("SHA-256", report.sha256)
        }
        if (report.expectedSha256.isNotEmpty()) {
            InfoLine(
                "市场登记哈希",
                if (report.sha256.equals(report.expectedSha256, ignoreCase = true)) "一致" else "不一致",
            )
        }
        report.inspection?.windowsOnlyMods?.takeIf { it.isNotEmpty() }?.let { windowsOnly ->
            InfoLine(
                "平台提示",
                "以下模组声明只支持 Windows，安卓上装了也会加载，但功能不一定可用：" +
                    windowsOnly.joinToString("、") { it.name },
            )
        }

        val issues = report.issues
        if (issues.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("检查结论", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            IssueAccordion(issues)
        }

        val mods = report.inspection?.mods.orEmpty()
        if (mods.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text("包内模组", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                mods.forEach { mod -> ModEntryCard(mod) }
            }
        }

        val skipped = report.inspection?.skipped.orEmpty()
        if (skipped.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text(
                "不属于任何模组的条目（安装时忽略）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            skipped.take(20).forEach { path ->
                Text(
                    path,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (skipped.size > 20) {
                Text("…等 ${skipped.size} 个", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }

        if (report.inspection != null) {
            Spacer(Modifier.height(16.dp))
            Text(
                if (report.success) {
                    "包已保存在下载目录，可以直接写进加载器；写入后模组页会显示它，并可在那里启用或停用。"
                } else {
                    "包已保存在下载目录，但检查没通过，不会写进加载器。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 检查结论手风琴（demo-09）：每条结论前一个级别色点，收起时最多两行；展开的那条身后有一块
 * 级别色的游走底板，点另一条时底板弹簧滑过去、颜色同步过渡，并拉伸到新那条的完整高度。
 *
 * 默认展开最严重的一条（有错误先看错误），让结论第一眼就落在最要紧的地方。
 */
@Composable
private fun IssueAccordion(issues: List<CheckIssue>) {
    var openIndex by remember(issues) {
        mutableStateOf<Int?>(issues.indices.maxByOrNull { issues[it].level.ordinal })
    }
    val reduced = rememberReducedMotion()
    val open = openIndex?.let { issues.getOrNull(it) }
    val plate by animateColorAsState(
        targetValue = open?.let { issueColors(it.level).first } ?: Color.Transparent,
        animationSpec = MotionSprings.Surface.specOrSnap(reduced),
        label = "issue-plate",
    )
    GlidingSurfaceColumn(
        selectedKey = openIndex,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        shape = RoundedCornerShape(12.dp),
        color = plate,
    ) {
        issues.forEachIndexed { index, issue ->
            IssueRow(
                issue = issue,
                open = openIndex == index,
                reduced = reduced,
                onClick = { openIndex = if (openIndex == index) null else index },
                modifier = Modifier.highlightAnchor(index),
            )
        }
    }
}

/** 级别 → (底板色, 底板上的文字色)。 */
@Composable
private fun issueColors(level: CheckIssue.Level): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return when (level) {
        CheckIssue.Level.ERROR -> scheme.errorContainer to scheme.onErrorContainer
        CheckIssue.Level.WARNING -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        CheckIssue.Level.INFO -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
}

@Composable
private fun IssueRow(
    issue: CheckIssue,
    open: Boolean,
    reduced: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val content = issueColors(issue.level).second
    val dot = when (issue.level) {
        CheckIssue.Level.ERROR -> scheme.error
        CheckIssue.Level.WARNING -> scheme.tertiary
        CheckIssue.Level.INFO -> scheme.outline
    }
    val textColor by animateColorAsState(
        targetValue = if (open) content else scheme.onSurface,
        animationSpec = MotionSprings.Surface.specOrSnap(reduced),
        label = "issue-text",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .animateContentSize(MotionSprings.Surface.specOrSnap(reduced, IntSize(1, 1))),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(7.dp)
                .background(dot, CircleShape),
        )
        Text(
            text = issue.message,
            style = MaterialTheme.typography.bodySmall,
            color = textColor,
            maxLines = if (open) Int.MAX_VALUE else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ModEntryCard(mod: InspectedMod) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.surfaceVariant.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                mod.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (mod.sdkBlocked) {
                Pill("SDK 不兼容", scheme.errorContainer, scheme.onErrorContainer)
            } else if (mod.isDowngrade) {
                Pill("降级", scheme.tertiaryContainer, scheme.onTertiaryContainer)
            } else if (mod.isUpgrade) {
                Pill("升级", scheme.primaryContainer, scheme.onPrimaryContainer)
            } else if (mod.installed) {
                Pill("已装", scheme.secondaryContainer, scheme.onSecondaryContainer)
            }
        }
        Spacer(Modifier.height(6.dp))
        InfoLine("模组 ID", mod.modId)
        InfoLine("版本", mod.versionText)
        InfoLine("要求 SDK", mod.sdkVersion.ifBlank { "未声明" })
        val platformText = mod.platformBadge
            ?: if (mod.platforms.isEmpty()) "未声明（按双平台处理）" else "Windows + Android"
        InfoLine("支持平台", platformText)
        InfoLine("DLL 检查", if (mod.dllLooksManaged) "托管程序集" else "不是托管程序集")
        InfoLine("文件", "${mod.files.size} 个 / ${Formats.bytes(mod.totalBytes)}")
        if (mod.preservesConfig) InfoLine("玩家配置", "保留现有 config.json")
        if (mod.preservesDisabled) InfoLine("启用状态", "保持停用")
        if (mod.removedFiles.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "升级会清掉的旧文件（${mod.removedFiles.size}）",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
            )
            mod.removedFiles.take(10).forEach { file ->
                Text(
                    "· $file",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (mod.removedFiles.size > 10) {
                Text("…等 ${mod.removedFiles.size} 个", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}
