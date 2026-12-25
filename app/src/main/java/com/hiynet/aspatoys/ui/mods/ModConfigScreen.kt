package com.hiynet.aspatoys.ui.mods

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.data.market.marketVersion
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.ui.components.InfoLine
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysFloatingBar
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysIconButton
import com.hiynet.aspatoys.ui.components.ToysMenu
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.UnsavedChangesDialog
import com.hiynet.aspatoys.ui.format.Formats
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.SkeletonDetail
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage

/**
 * 模组配置独立页面：表单改值 + 文本兜底。
 *
 * 保存时直接写模组目录里的 `config.json`（4.0.0 起唯一位置，旧版集中目录 `configs/` 已废弃），
 * 并原样保留注释与键顺序；加载器后台线程会重读配置，支持热重载的模组保存后立刻生效。
 */
@Composable
fun ModConfigScreen(
    controller: ModsController,
    state: ConfigEditorState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
    onOpenMarket: (String) -> Unit = {},
) {
    BackHandler(enabled = controller.configEditor?.modId == state.modId) { onDismiss() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    /** 照着教程改配置时要对得上文件里的字段名，平时不显示。 */
    var showKeys by rememberSaveable { mutableStateOf(false) }
    val configRelativePath =
        (if (state.disabled) "disabled_mods" else "mods") + "/${state.modId}/config.json"

    Box(modifier.fillMaxSize()) {
    // 有保存条时多留一段，最后一项不会被它盖住。
    ToysPage(bottomInset, extraBottom = if (state.dirty) 84.dp else 20.dp) {
        ToysTopBar(state.title, onBack = onDismiss, subtitle = state.entry.description) {
            ConfigMenu(controller, state, showKeys, { showKeys = it }, onDelete = { showDeleteConfirm = true })
        }

        if (state.loading) {
            SkeletonDetail()
            return@ToysPage
        }

        state.error?.let { MessageBanner(it) }

        // 详细内容区域
        if (state.rawMode) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = ToysShape.Medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        "JSON 源码编辑",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "直接编辑 $configRelativePath，保存前必须是合法的 JSON 对象。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.text,
                        onValueChange = controller::updateConfigText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 280.dp, max = 500.dp),
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        shape = ToysShape.Small,
                        label = { Text(configRelativePath) },
                    )
                }
            }
        } else {
            if (state.fields.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ToysShape.Medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "该模组暂无可直接编辑的标量配置项，请切换至「原始 JSON」进行编辑。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                ConfigFieldGroup(
                    modId = state.modId,
                    fields = state.fields,
                    showKeys = showKeys,
                    enabled = !state.saving,
                    onChange = controller::updateConfigField,
                )
            }

            if (state.uneditable.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = ToysShape.Small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                ) {
                    Text(
                        "以下配置项包含复杂结构，需切换至「原始 JSON」修改：\n" + state.uneditable.joinToString("、"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        Text(
            "保存后马上写进配置文件。支持热重载的模组立即生效，其余的下一局或下次启动生效。",
            style = MaterialTheme.typography.bodySmall.onPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        ModInfo(state.entry, configRelativePath, onOpenMarket.takeUnless { controller.isBuiltIn(state.entry) })
    }
    ToysFloatingBar(
        visible = state.dirty,
        text = "有未保存的更改",
        actionLabel = if (state.saving) "保存中…" else "保存",
        enabled = !state.saving,
        onAction = controller::saveConfig,
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset),
    )
    }

    // 切走时旧页面还在播离场动画，只让当前这份配置弹确认。
    if (controller.configEditor?.modId == state.modId) {
        when (controller.configPrompt) {
            ConfigPrompt.CLOSE -> UnsavedChangesDialog(
                onSave = controller::saveAndCloseConfig,
                onDiscard = controller::discardConfigChanges,
                onKeepEditing = controller::dismissConfigPrompt,
            )
            ConfigPrompt.RELOAD -> ConfirmDialog(
                title = "放弃刚才的更改？",
                lines = listOf("会重新读取文件里的配置，这次改动会丢掉。"),
                confirmLabel = "重新读取",
                onConfirm = controller::discardConfigChanges,
                onDismiss = controller::dismissConfigPrompt,
            )
            null -> Unit
        }
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "删除模组「${state.title}」？",
            lines = listOf(
                "删除这个模组的文件，包括它目录里的 config.json。",
                "确认后会返回列表并留有短暂撤销时间；超时后永久删除。",
            ),
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                showDeleteConfirm = false
                controller.requestDeleteMod(state.entry)
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

/** 右上角菜单：不常用的操作都在这里，页面底部只留保存。 */
@Composable
private fun ConfigMenu(
    controller: ModsController,
    state: ConfigEditorState,
    showKeys: Boolean,
    onShowKeys: (Boolean) -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToysIconButton(R.drawable.ic_more, "更多操作", { open = true }, Modifier.offset(x = 12.dp))
        ToysMenu(
            open = open,
            onDismiss = { open = false },
            alignEnd = true,
            items = listOf(
                ToysMenuItem(
                    if (state.rawMode) "用表单编辑" else "编辑 JSON",
                    enabled = !state.loading && (!state.rawMode || state.fields.isNotEmpty()),
                    onClick = { controller.setConfigRawMode(!state.rawMode) },
                ),
                ToysMenuItem(
                    if (showKeys) "隐藏字段名" else "显示字段名",
                    enabled = !state.loading && !state.rawMode && state.fields.isNotEmpty(),
                    onClick = { onShowKeys(!showKeys) },
                ),
                ToysMenuItem("重新读取", enabled = !state.saving, onClick = controller::requestReloadConfig),
                ToysMenuItem(
                    "删除模组", danger = true,
                    enabled = !state.saving && controller.deletingModId == null,
                    onClick = onDelete,
                ),
            ),
        )
    }
}

/** 版本、作者、依赖这些平时用不到的信息，默认收起。 */
@Composable
private fun ModInfo(entry: ModEntry, configPath: String, onOpenMarket: ((String) -> Unit)?) {
    var open by rememberSaveable(entry.name) { mutableStateOf(false) }
    ToysGroup {
        ToysExpandableRow("模组信息", open, { open = it }, value = entry.version.takeIf { it.isNotBlank() }?.let(::marketVersion)) {
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InfoLine("ID", entry.id.ifBlank { entry.name })
                if (entry.author.isNotBlank()) InfoLine("作者", entry.author)
                InfoLine("大小", Formats.bytes(entry.sizeBytes))
                if (entry.modifiedEpochMs > 0L) InfoLine("安装时间", Formats.dateTime(entry.modifiedEpochMs))
                if (entry.sdkVersion.isNotBlank()) InfoLine("需要 SDK", entry.sdkVersion)
                entry.platformBadge?.let { InfoLine("平台", it) }
                if (entry.dependencies.isNotEmpty()) InfoLine(
                    "依赖",
                    entry.dependencies.joinToString("、") { if (it.minVersion.isBlank()) it.id else "${it.id} ${it.minVersion} 以上" },
                )
                InfoLine("配置文件", configPath)
            }
        }
        if (onOpenMarket != null) ToysRow("在市场查看", onClick = { onOpenMarket(entry.id.ifBlank { entry.name }) })
    }
}
