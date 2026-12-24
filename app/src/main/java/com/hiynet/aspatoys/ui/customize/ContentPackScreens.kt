package com.hiynet.aspatoys.ui.customize

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.contentpatcher.ConfigSchemaEntry
import com.hiynet.aspatoys.ui.components.BlockedGroup
import com.hiynet.aspatoys.ui.components.BlockedRow
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.InfoLine
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.RefreshAction
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import kotlinx.coroutines.launch

/** 导出内容包：先让用户选保存位置。返回的函数传目录名和显示名。 */
@Composable
internal fun rememberPackExport(controller: ContentPatcherController): (folder: String, name: String) -> Unit {
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val target = folder
        folder = null
        if (uri != null && target != null) controller.exportZipByFolder(target, name.ifBlank { target }, uri)
    }
    return { target, label ->
        folder = target
        name = label
        picker.launch("$target.zip")
    }
}

/** 一个内容包：开关、编辑、它自带的选项；导出和删除在右上角。 */
@Composable
internal fun ContentPackScreen(
    controller: ContentPatcherController,
    folder: String,
    onExport: (folder: String, name: String) -> Unit,
    onBack: () -> Unit,
    bottomInset: Dp,
) {
    val current = controller.packs.firstOrNull { it.folderName == folder }
    // 删掉了，或者换了游戏目录：回首页。离场时继续显示最后的样子。
    LaunchedEffect(current == null, controller.busy) { if (current == null && controller.loaded && !controller.busy) onBack() }
    var latest by remember { mutableStateOf(current) }
    if (current != null) latest = current
    val pack = latest ?: return
    var deleting by rememberSaveable { mutableStateOf(false) }
    var infoOpen by rememberSaveable { mutableStateOf(false) }
    val ready = !controller.busy && pack.error == null

    CustomizeFrame(controller.busy, controller.progress, controller.notice, controller::clearNotice, bottomInset) {
        ToysPage(bottomInset) {
            ToysTopBar(pack.name, onBack = onBack, subtitle = pack.description) {
                MoreMenu(
                    listOf(
                        ToysMenuItem("导出 ZIP", enabled = ready) { onExport(pack.folderName, pack.name) },
                        ToysMenuItem("删除内容包", danger = true, enabled = !controller.busy) { deleting = true },
                    ),
                    modifier = Modifier.offset(x = 12.dp),
                )
            }

            pack.error?.let { MessageBanner(it) }

            ToysGroup {
                ToysSwitchRow(
                    "启用",
                    pack.enabled,
                    { controller.togglePack(pack, it) },
                    subtitle = "有些内容要重启游戏才换。",
                    enabled = ready,
                )
                ToysRow("编辑内容", subtitle = packContents(pack), enabled = ready, onClick = { controller.openEditor(pack.folderName) })
            }

            if (pack.configSchema.isNotEmpty()) ToysGroup(title = "选项") {
                pack.configSchema.forEach { (key, entry) ->
                    PackOption(key, entry, pack.packOptions[key] ?: entry.defaultValue, ready) { controller.setPackOption(pack.id, key, it) }
                }
            }

            ToysGroup {
                ToysExpandableRow("内容包信息", infoOpen, { infoOpen = it }, value = pack.version) {
                    Column(
                        Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InfoLine("ID", pack.id)
                        if (pack.author.isNotBlank()) InfoLine("作者", pack.author)
                        if (pack.license.isNotBlank()) InfoLine("许可", pack.license)
                        InfoLine("规则", "${pack.totalRules} 条")
                        InfoLine("目录", "content-packs/${pack.folderName}")
                    }
                }
            }
        }
    }

    if (deleting) ConfirmDialog(
        title = "删除内容包「${pack.name}」？",
        lines = listOf("删除后找不回来。想留一份的话，先用右上角的「导出 ZIP」备份。"),
        confirmLabel = "删除",
        danger = true,
        onConfirm = { deleting = false; controller.deletePack(pack) },
        onDismiss = { deleting = false },
    )
}

/** 内容包自带的一个选项：是 / 否用开关，其余用菜单；没给可选值的只显示当前值。 */
@Composable
private fun ToysGroupScope.PackOption(name: String, entry: ConfigSchemaEntry, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val note = entry.description.takeIf { it.isNotBlank() }
    val on = entry.allowValues.firstOrNull { it.equals("true", ignoreCase = true) }
    val off = entry.allowValues.firstOrNull { it.equals("false", ignoreCase = true) }
    when {
        on != null && off != null && entry.allowValues.size == 2 ->
            ToysSwitchRow(name, value.equals(on, ignoreCase = true), { onChange(if (it) on else off) }, subtitle = note, enabled = enabled)
        entry.allowValues.isEmpty() -> ToysRow(name, subtitle = note, value = value)
        else -> ToysMenuRow(
            title = name,
            subtitle = note,
            value = value,
            enabled = enabled,
            items = entry.allowValues.map { option ->
                ToysMenuItem(option, selected = option.equals(value, ignoreCase = true), note = "默认".takeIf { option.equals(entry.defaultValue, ignoreCase = true) }) { onChange(option) }
            },
        )
    }
}

/** 所有内容包共用的开关，以及把旧版方案转成内容包。 */
@Composable
internal fun ContentPatcherSettingsScreen(
    controller: ContentPatcherController,
    loaderVersion: Int,
    onOpenLoader: () -> Unit,
    onBack: () -> Unit,
    bottomInset: Dp,
) {
    LaunchedEffect(loaderVersion) { controller.enter() }
    val settings = controller.settings
    val enabled = !controller.busy

    CustomizeFrame(controller.busy, controller.progress, controller.notice, controller::clearNotice, bottomInset) {
        ToysPage(bottomInset) {
            ToysTopBar("内容包设置", onBack = onBack) { RefreshAction(controller.busy) { controller.refresh() } }

            val problem = controller.connectionProblem
            if (problem != null) {
                BlockedGroup("现在改不了", problem, "去加载器", onOpenLoader)
                return@ToysPage
            }
            if (controller.loaded && !settings.mod.installed) {
                BlockedGroup("内容包还不能生效", "加载器里少了 ContentPatcherMod（4.1.15 起自带），更新或重装加载器就会补上。", "去加载器", onOpenLoader)
            } else if (controller.assetHooksInstalled == false) {
                BlockedGroup("内容包还不能生效", "游戏更新后少了资源替换功能，到加载器页点「安装内置加载器」补上。", "去加载器", onOpenLoader)
            }
            if (controller.activeLegacyMods.isNotEmpty()) ToysGroup {
                BlockedRow(
                    "旧版皮肤模组还开着",
                    "${controller.activeLegacyMods.joinToString("、")} 会和内容包互相覆盖。停用后，旧的配置和皮肤都保留。",
                    "停用", controller::disableLegacyModsNow, enabled,
                )
            }

            ToysGroup {
                ToysSwitchRow(
                    "启用内容包", settings.enabled, { controller.updateGlobalSettings(enabled = it) },
                    subtitle = "总开关，关掉后所有内容包都不生效。", enabled = enabled,
                )
                ToysSwitchRow(
                    "动态卡面", settings.enableUsmCardVideos, { controller.updateGlobalSettings(enableUsmCardVideos = it) },
                    subtitle = "播放内容包里的 .usm 视频卡面。", enabled = enabled,
                )
                ToysSwitchRow(
                    "修复角色动作闪烁", settings.fixCharacterFlicker, { controller.updateGlobalSettings(fixCharacterFlicker = it) },
                    enabled = enabled,
                )
                ToysSwitchRow(
                    "详细日志", settings.debugLogging, { controller.updateGlobalSettings(debugLogging = it) },
                    subtitle = "排查问题时再开。", enabled = enabled,
                )
            }

            if (controller.legacyCandidates.isNotEmpty()) ToysGroup(title = "可以转成内容包的旧版方案，转换后原来的还在") {
                controller.legacyCandidates.forEach { item ->
                    ToysRow(
                        title = item.name,
                        key = "${item.kind.name}:${item.id}:${item.fromLocalCardStore}",
                        subtitle = "${item.kind.label}，${item.detail}",
                        trailing = { ToysPillButton("转换", { controller.migrateCandidate(item) }, enabled = enabled) },
                    )
                }
            }
        }
    }
}
