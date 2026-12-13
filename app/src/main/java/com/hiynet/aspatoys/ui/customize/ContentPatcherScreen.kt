package com.hiynet.aspatoys.ui.customize

import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.size
import com.hiynet.aspatoys.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.FlowRow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hiynet.aspatoys.data.contentpatcher.ContentPackSummary
import com.hiynet.aspatoys.data.contentpatcher.LegacyMigrationCandidate
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.theme.toysPanel

/**
 * Content Patcher 统一资源包工作台：
 * 管理 `content-packs/` 下的内容包（贴图 / 动态卡面 .usm / 角色 / 音效 / 视频），
 * 支持直接导入标准内容包或旧皮肤 ZIP 自动转换，以及一键迁移设备内旧方案。
 */
@Composable
fun ContentPatcherScreen(
    controller: ContentPatcherController,
    onOpenLoader: () -> Unit,
    onBack: (() -> Unit)? = null,
    loaderVersion: Int = 0,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(loaderVersion) { controller.enter() }

    var deleteTarget by remember { mutableStateOf<ContentPackSummary?>(null) }
    var exportTarget by remember { mutableStateOf<ContentPackSummary?>(null) }
    var showSettings by remember { mutableStateOf(false) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.importZip(uri)
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val pack = exportTarget
        exportTarget = null
        if (uri != null && pack != null) controller.exportZip(pack, uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            CustomizeSubHeader(
                title = "Content Patcher",
                subtitle = "统一管理卡面（含动态 .usm）、角色、音效与视频内容包；旧版皮肤包仍可在旧版分类继续操作。",
                onBack = onBack,
                busy = controller.busy,
                onRefresh = { controller.refresh() },
            )
        }

        if (controller.busy && controller.progress.isNotBlank()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(controller.progress, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (controller.notice != null) {
            item {
                MessageBanner(
                    text = controller.notice!!,
                    container = if (controller.failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    content = if (controller.failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = controller::clearNotice) { Text("知道了") }
                }
            }
        }

        val problem = controller.connectionProblem
        if (problem != null) {
            item {
                MessageBanner(problem)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onOpenLoader) { Text("前往模组页") }
                    OutlinedButton(onClick = { controller.refresh() }) { Text("重试") }
                }
            }
            return@LazyColumn
        }

        if (controller.assetHooksInstalled == false) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().toysPanel(14).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill(
                            "缺少资源钩子",
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            "当前游戏热更包未织入 __CesiumAssetHooks",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "贴图、动态卡面 (.usm)、音效与视频替换依赖加载器资源钩子。请前往「模组」页点击「安装内置加载器」原地补织钩子。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onOpenLoader, enabled = !controller.busy) {
                        Text("前往模组页补织钩子")
                    }
                }
            }
        }

        if (!controller.settings.mod.installed) {
            item {
                MessageBanner("当前游戏目录尚未部署 ContentPatcherMod（需要 CesiumLoader 4.1.15+）。请前往模组页更新或重新安装内置加载器。")
                Spacer(Modifier.height(8.dp))
                Button(onClick = onOpenLoader) { Text("前往模组页更新") }
            }
        }

        if (controller.activeLegacyMods.isNotEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().toysPanel(14).padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "检测到旧版皮肤模组仍在启用",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "以下旧模组可能与 ContentPatcherMod 争抢资源钩子：${controller.activeLegacyMods.joinToString("、")}。停用后不会删除旧配置和皮肤文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = controller::disableLegacyModsNow, enabled = !controller.busy) {
                        Text("一键停用旧模组并启用 ContentPatcherMod")
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { importPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    enabled = !controller.busy,
                    modifier = Modifier.weight(1f),
                ) { Text("导入 ZIP / 旧皮肤包", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                OutlinedButton(
                    onClick = { controller.refresh() },
                    enabled = !controller.busy,
                ) { Text("刷新", maxLines = 1) }
            }
        }

        item {
            val cfg = controller.settings
            Column(
                modifier = Modifier.fillMaxWidth().toysPanel(14),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showSettings = !showSettings }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("引擎设置", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (controller.assetHooksInstalled == true) {
                                Pill(
                                    "资源钩子已就绪",
                                    MaterialTheme.colorScheme.secondaryContainer,
                                    MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                        Text(
                            buildString {
                                append(if (cfg.enabled) "总开关开" else "总开关关")
                                append(" · ").append(if (cfg.enableUsmCardVideos) "动态卡面开" else "动态卡面关")
                                append(" · ").append(if (cfg.fixCharacterFlicker) "防闪烁开" else "防闪烁关")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        if (showSettings) "收起" else "展开",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (showSettings) {
                    HorizontalDivider()
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SettingToggleRow("启用 Content Patcher", "总开关，关闭后所有内容包暂不生效", cfg.enabled, !controller.busy) {
                            controller.updateGlobalSettings(enabled = it)
                        }
                        SettingToggleRow("启用动态卡面 (.usm)", "允许 CardVideo 规则播放原生 CRIWARE 动态卡面", cfg.enableUsmCardVideos, !controller.busy) {
                            controller.updateGlobalSettings(enableUsmCardVideos = it)
                        }
                        SettingToggleRow("修复角色动作闪烁", "启用动作图集渲染防闪烁兜底", cfg.fixCharacterFlicker, !controller.busy) {
                            controller.updateGlobalSettings(fixCharacterFlicker = it)
                        }
                        SettingToggleRow("详细调试日志", "在 activity-mod 日志输出每条规则规划详情", cfg.debugLogging, !controller.busy) {
                            controller.updateGlobalSettings(debugLogging = it)
                        }
                    }
                }
            }
        }

        item {
            Text(
                "已安装内容包（${controller.packs.size}）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (controller.packs.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().toysPanel(14).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("还没有安装任何 Content Patcher 内容包。", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "你可以点击上方「导入 ZIP / 旧皮肤包」直接导入（自动兼容旧卡面、旧音效与旧角色包），或前往「市场 → 资源市场」下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(controller.packs, key = { it.folderName }) { pack ->
                ContentPackCard(
                    pack = pack,
                    busy = controller.busy,
                    onToggle = { controller.togglePack(pack, it) },
                    onInspect = { controller.openInspector(pack.folderName) },
                    onExport = {
                        exportTarget = pack
                        exportPicker.launch("${pack.folderName}.zip")
                    },
                    onDelete = { deleteTarget = pack },
                    onSetOption = { k, v -> controller.setPackOption(pack.id, k, v) },
                )
            }
        }

        if (controller.legacyCandidates.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    "旧版方案一键转换（${controller.legacyCandidates.size}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "转换后会生成独立的内容包，原有旧版皮肤方案保持不变，仍可在旧版页签中继续编辑。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(controller.legacyCandidates, key = { "${it.kind.name}:${it.id}:${it.fromLocalCardStore}" }) { item ->
                LegacyCandidateRow(
                    candidate = item,
                    busy = controller.busy,
                    onConvert = { controller.migrateCandidate(item) },
                )
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("删除内容包") },
            text = { Text("确认删除内容包「${target.name}」（content-packs/${target.folderName}）？该操作不可撤销。") },
            confirmButton = {
                Button(onClick = { deleteTarget = null; controller.deletePack(target) }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }

    val folder = controller.inspectingFolder
    val doc = controller.inspectingDocument
    val manifest = controller.inspectingManifest
    if (folder != null && doc != null && manifest != null) {
        PackRulesDialog(
            folderName = folder,
            title = manifest.name.ifBlank { folder },
            doc = doc,
            busy = controller.busy,
            onToggleRule = { idx, en -> controller.toggleRule(folder, idx, en) },
            onDeleteRule = { idx -> controller.deleteRule(folder, idx) },
            onDismiss = controller::closeInspector,
        )
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun ContentPackCard(
    pack: ContentPackSummary,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onInspect: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
    onSetOption: (String, String) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().toysPanel(14).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(
                    pack.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    buildString {
                        append(pack.id)
                        append(" · v").append(pack.version)
                        if (pack.author.isNotBlank()) append(" · ").append(pack.author)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Switch(checked = pack.enabled, onCheckedChange = onToggle, enabled = !busy && pack.error == null)
        }

        if (pack.error != null) {
            Text(pack.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        } else {
            if (pack.description.isNotBlank()) {
                Text(pack.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("共 ${pack.totalRules} 条规则")
                if (pack.cardRules > 0) Pill("卡面 ${pack.cardRules}")
                if (pack.characterRules > 0) Pill("角色 ${pack.characterRules}")
                if (pack.audioRules > 0) Pill("音效 ${pack.audioRules}")
                if (pack.videoRules > 0) Pill("视频 ${pack.videoRules}")
            }
            if (pack.configSchema.isNotEmpty()) {
                HorizontalDivider()
                var expanded by rememberSaveable(pack.folderName) { mutableStateOf(pack.configSchema.size <= 2) }
                val changed = pack.configSchema.count { (key, entry) ->
                    !entry.defaultValue.equals(pack.packOptions[key] ?: entry.defaultValue, ignoreCase = true)
                }
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                    Text("内容包选项", modifier = Modifier.weight(1f))
                    RollingNumber("$changed", style = MaterialTheme.typography.labelMedium)
                    Text(" 项已修改", style = MaterialTheme.typography.labelMedium)
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = if (expanded) "收起" else "展开",
                        modifier = Modifier.size(20.dp).rotate(90f).rotateOnExpand(expanded),
                    )
                }
                MotionExpandable(expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pack.configSchema.forEach { (key, entry) ->
                            val current = pack.packOptions[key] ?: entry.defaultValue
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    if (entry.description.isNotBlank()) "$key（${entry.description}）" else key,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (entry.allowValues.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        entry.allowValues.take(6).forEach { value ->
                                            FilterChip(
                                                selected = current.equals(value, ignoreCase = true),
                                                onClick = { onSetOption(key, value) },
                                                label = { Text(value) },
                                                enabled = !busy,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = onInspect, enabled = !busy && pack.error == null) { Text("查看规则") }
            OutlinedButton(onClick = onExport, enabled = !busy && pack.error == null) { Text("导出 ZIP") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDelete, enabled = !busy) { Text("删除") }
        }
    }
}

@Composable
private fun LegacyCandidateRow(
    candidate: LegacyMigrationCandidate,
    busy: Boolean,
    onConvert: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().toysPanel(12).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(candidate.kind.label)
                Text(candidate.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(2.dp))
            Text(candidate.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        FilledTonalButton(onClick = onConvert, enabled = !busy) { Text("一键转换") }
    }
}

@Composable
private fun PackRulesDialog(
    folderName: String,
    title: String,
    doc: com.hiynet.aspatoys.data.contentpatcher.ContentPatchDocument,
    busy: Boolean,
    onToggleRule: (Int, Boolean) -> Unit,
    onDeleteRule: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.85f).widthIn(max = 720.dp),
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 6.dp,
        ) {
            Column(Modifier.fillMaxSize().padding(18.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "content-packs/$folderName · 共 ${doc.changes.size} 条规则",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                if (doc.changes.isEmpty()) {
                    Text("当前内容包还没有规则。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(doc.changes) { index, rule ->
                            Row(
                                modifier = Modifier.fillMaxWidth().toysPanel(10).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        rule.target.ifBlank { rule.logName.ifBlank { "规则 #${index + 1}" } },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        buildString {
                                            append(rule.action)
                                            if (rule.fromFile.isNotBlank()) append(" ← ").append(rule.fromFile)
                                            else if (rule.atlasFile.isNotBlank()) append(" ← ").append(rule.atlasFile)
                                            if (rule.fullCard) append(" · 全图")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = rule.enabled,
                                    onCheckedChange = { onToggleRule(index, it) },
                                    enabled = !busy,
                                )
                                TextButton(onClick = { onDeleteRule(index) }, enabled = !busy) { Text("删") }
                            }
                        }
                    }
                }
            }
        }
    }
}
