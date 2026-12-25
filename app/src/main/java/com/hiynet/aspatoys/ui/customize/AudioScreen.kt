package com.hiynet.aspatoys.ui.customize

import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.round
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.BlockedRow
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.RefreshAction
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysFilterButton
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysLazyList
import com.hiynet.aspatoys.ui.components.ToysLazyRow
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysRowText
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.components.ToysSliderRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.audio.AudioCatalog
import com.hiynet.aspatoys.data.audio.AudioSchemes
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.hiynet.aspatoys.ui.motion.ValidatedField
import kotlinx.coroutines.launch

private val AudioTypes = arrayOf("audio/*", "application/ogg", "video/mp4", "application/octet-stream")

/** 旧版音效：上面选方案和总开关，下面按分类列出音效，逐条替换或静音。 */
@Composable
internal fun AudioScreen(controller: AudioController, onBack: () -> Unit, bottomInset: Dp) {
    LaunchedEffect(Unit) { controller.enter() }
    DisposableEffect(Unit) { onDispose { controller.stopPreview() } }
    var category by rememberSaveable { mutableStateOf(All) }
    var status by rememberSaveable { mutableStateOf(All) }
    var character by rememberSaveable { mutableStateOf("") }
    var search by rememberSaveable { mutableStateOf("") }
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var duplicateOpen by rememberSaveable { mutableStateOf(false) }
    var metaOpen by rememberSaveable { mutableStateOf(false) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    var volumeRow by remember { mutableStateOf<AudioController.Row?>(null) }
    var pendingRow by remember { mutableStateOf<AudioController.Row?>(null) }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) controller.importZip(it) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { if (it != null) controller.exportZip(it) }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val row = pendingRow
        if (uri != null && row != null) controller.replace(row, uri)
        pendingRow = null
    }
    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { if (it.isNotEmpty()) controller.batchReplace(it) }

    val settings = controller.settings
    val rows = controller.rows.filter { row ->
        (category == All || row.item.categoryLabel == category) &&
            (status == All || (status == "已改动" && row.rule != null) || (status == "已静音" && row.action == "mute")) &&
            (character.isEmpty() || row.item.characterName == character) &&
            (search.isBlank() || search.trim().let { q ->
                row.item.label.contains(q, true) || row.item.name.contains(q, true) || "#${row.item.id}".contains(q) || row.item.characterName.contains(q, true)
            })
    }
    val changed = controller.rows.count { it.rule != null }

    val usable = !controller.busy && settings?.mod?.installed == true
    val selected = controller.selected
    val headers = buildList<@Composable () -> Unit> {
        add {
            ToysTopBar("旧版音效", onBack = onBack) {
                RefreshAction(controller.busy, controller::refresh)
                MoreMenu(
                    listOf(
                        ToysMenuItem("新建空白方案", enabled = usable) { createOpen = true },
                        ToysMenuItem("导入方案 ZIP", enabled = usable) { importPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                    ),
                    icon = R.drawable.ic_add,
                    label = "新建或导入方案",
                    modifier = Modifier.offset(x = 12.dp),
                )
            }
        }
        controller.problem?.let { add { ToysGroup { ToysRow("现在改不了", subtitle = it, subtitleMaxLines = 4) } } }
        if (settings != null) {
            add { AudioModGroup(controller, settings) }
            if (selected != null) add {
                SchemeGroup(
                    controller, selected, changed,
                    onMeta = { metaOpen = true }, onDuplicate = { duplicateOpen = true },
                    onExport = { exportPicker.launch("${selected.id}.zip") }, onDelete = { deleteOpen = true },
                    onBatch = { batchPicker.launch(AudioTypes) },
                )
            }
            add {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToysSearchField(search, { search = it }, "搜索音效名、编号或角色")
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToysFilterButton(
                            label = if (category == All) "全部分类" else category,
                            description = "分类",
                            active = category != All,
                            items = (listOf(All) + AudioCatalog.Categories.map { it.second }).map { label ->
                                ToysMenuItem(label, selected = label == category) { category = label; if (label != VoiceCategory) character = "" }
                            },
                        )
                        if (category == VoiceCategory) ToysFilterButton(
                            label = character.ifEmpty { "全部角色" },
                            description = "角色",
                            active = character.isNotEmpty(),
                            items = listOf(ToysMenuItem("全部角色", character.isEmpty()) { character = "" }) +
                                controller.voiceCharacters.map { name -> ToysMenuItem(name, selected = name == character) { character = name } },
                        )
                        ToysFilterButton(
                            label = if (status == All) "全部状态" else status,
                            description = "状态",
                            active = status != All,
                            items = listOf(All, "已改动", "已静音").map { label -> ToysMenuItem(label, selected = label == status) { status = label } },
                        )
                    }
                    if (rows.isEmpty() && !controller.busy) HintText("没有找到，换个条件试试。", Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }
    CustomizeFrame(controller, bottomInset) {
        ToysLazyList(if (settings == null) emptyList() else rows, { it.key }, bottomInset, headers = headers) { row, rowModifier, onActive ->
            AudioRow(controller, row, rowModifier, onActive,
                onReplace = { pendingRow = row; audioPicker.launch(AudioTypes) },
                onVolume = { volumeRow = row })
        }
    }

    if (createOpen) SchemeMetaDialog("新建音效方案", "创建", askId = true, onDismiss = { createOpen = false }) { id, name, author, desc ->
        createOpen = false; controller.create(id, name, author, desc)
    }
    if (duplicateOpen) controller.selected?.let { source ->
        SchemeMetaDialog("复制为新方案", "复制", askId = true, initialName = source.name + " 副本", showDetails = false, onDismiss = { duplicateOpen = false }) { id, name, _, _ ->
            duplicateOpen = false; controller.duplicate(id, name)
        }
    }
    if (metaOpen) controller.selected?.let { p ->
        SchemeMetaDialog("编辑方案信息", "保存", askId = false, initialName = p.name, initialAuthor = p.author, initialDescription = p.description, onDismiss = { metaOpen = false }) { _, name, author, desc ->
            metaOpen = false; controller.updateMeta(name, author, desc)
        }
    }
    if (deleteOpen) controller.selected?.let { p ->
        ConfirmDialog(
            title = "删除音效方案「${p.name}」？",
            lines = listOf("方案目录和其中的替换音频会从游戏目录里删除。", "删除后找不回来，想留一份就先导出 ZIP。"),
            footnote = if (p.active) "这是正在使用的方案，删除后切回官方原版。" else null,
            confirmLabel = "删除", danger = true,
            onConfirm = { deleteOpen = false; controller.delete(p.id) }, onDismiss = { deleteOpen = false },
        )
    }
    volumeRow?.let { row ->
        var value by remember(row.key) { mutableFloatStateOf(row.rule?.volume ?: 1f) }
        ToysAlertDialog(onDismissRequest = { volumeRow = null }, title = { Text("音量倍率") }, text = {
            Column {
                Text(row.item.label, style = MaterialTheme.typography.bodySmall)
                Text("%.2f×".format(value), style = MaterialTheme.typography.titleMedium)
                Slider(value, { value = (Math.round(it * 20) / 20f).coerceIn(0.05f, 4f) }, valueRange = 0.05f..4f)
            }
        }, confirmButton = { TextButton(onClick = { volumeRow = null; controller.setVolume(row, value) }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { volumeRow = null }) { Text("取消") } })
    }
}

/** 音效模组的开关；三条音量收在「音量」里。 */
@Composable
private fun AudioModGroup(controller: AudioController, settings: AudioSchemes.Settings) {
    val mod = settings.mod
    val enabled = !controller.busy
    var volumesOpen by rememberSaveable { mutableStateOf(false) }
    ToysGroup {
        if (!mod.installed) {
            BlockedRow("还没装音效模组", "应用里自带一份，装上就能用。", "安装", controller::installMod, enabled)
            return@ToysGroup
        }
        if (!mod.enabled) {
            BlockedRow("音效模组已停用", "启用后，选中的方案才会生效。", "启用", controller::enableMod, enabled)
            return@ToysGroup
        }
        ToysSwitchRow("替换音效", settings.enabled, controller::setEnabled, subtitle = "关掉后播放游戏原声。", enabled = enabled)
        ToysExpandableRow("音量", volumesOpen, { volumesOpen = it }) {
            var sfx by remember(settings) { mutableFloatStateOf(settings.sfxVolume.toFloat()) }
            var bgm by remember(settings) { mutableFloatStateOf(settings.bgmVolume.toFloat()) }
            var voice by remember(settings) { mutableFloatStateOf(settings.voiceVolume.toFloat()) }
            var loop by remember(settings) { mutableStateOf(settings.bgmLoop) }
            fun step(value: Float) = (Math.round(value * 20) / 20f).coerceIn(0f, 2f)
            ToysSliderRow("音效", sfx, times(sfx), 0f..2f, { sfx = step(it) }, enabled = enabled)
            ToysSliderRow("背景音乐", bgm, times(bgm), 0f..2f, { bgm = step(it) }, enabled = enabled)
            ToysSliderRow("角色语音", voice, times(voice), 0f..2f, { voice = step(it) }, enabled = enabled)
            ToysSwitchRow("背景音乐循环播放", loop, { loop = it }, enabled = enabled)
            val dirty = sfx.toDouble() != settings.sfxVolume || bgm.toDouble() != settings.bgmVolume || voice.toDouble() != settings.voiceVolume || loop != settings.bgmLoop
            if (dirty) ToysPillButton(
                "保存",
                { controller.saveChannels(sfx.toDouble(), bgm.toDouble(), voice.toDouble(), loop) },
                Modifier.padding(start = 12.dp, bottom = 12.dp),
                enabled = enabled,
            )
        }
    }
}

private fun times(value: Float): String = "%.2f×".format(value)

/** 当前打开的方案：切换、使用、批量替换。 */
@Composable
private fun SchemeGroup(
    controller: AudioController, profile: AudioSchemes.Profile, changed: Int,
    onMeta: () -> Unit, onDuplicate: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit, onBatch: () -> Unit,
) {
    val enabled = !controller.busy
    ToysGroup(title = "方案") {
        ToysMenuRow(
            title = profile.name,
            key = "scheme",
            subtitle = when {
                profile.isDefault -> "游戏原声，只能试听。要改就新建一个方案。"
                profile.active -> "正在使用，改动 $changed 条，重启游戏后生效。"
                else -> "改动 $changed 条，还没有使用。"
            },
            enabled = enabled,
            items = controller.profiles.map { item ->
                ToysMenuItem(item.name, selected = item.id == profile.id, note = "使用中".takeIf { item.active }) { controller.select(item.id) }
            },
        )
        if (!profile.active) ToysRow("使用这个方案", enabled = enabled, trailing = {}, onClick = { controller.setActive(profile.id) })
        if (controller.editable) ToysRow(
            "批量替换", subtitle = "一次选多个音频，按文件名对应：以编号开头，或者和音效同名。",
            enabled = enabled, onClick = onBatch,
        )
        ToysMenuRow(
            "管理这个方案",
            enabled = enabled,
            items = listOfNotNull(
                if (profile.isDefault) null else ToysMenuItem("改名称和简介", onClick = onMeta),
                ToysMenuItem("复制成新方案", onClick = onDuplicate),
                ToysMenuItem("导出 ZIP", onClick = onExport),
                if (profile.isDefault) null else ToysMenuItem("删除方案", danger = true, onClick = onDelete),
            ),
        )
    }
}

@Composable
private fun AudioRow(
    controller: AudioController, row: AudioController.Row, modifier: Modifier, onActive: (Boolean) -> Unit,
    onReplace: () -> Unit, onVolume: () -> Unit,
) {
    val rule = row.rule
    val enabled = !controller.busy
    ToysLazyRow(modifier, onActive) {
        ToysRowText(
            row.item.label,
            when (row.action) {
                "replace" -> "已替换" + if ((rule?.volume ?: 1f) != 1f) "，音量 ${times(rule!!.volume)}" else ""
                "mute" -> "已静音"
                "redirect" -> "改播 #${rule?.redirectId}"
                else -> "#${row.item.id}，${row.item.categoryLabel}"
            },
            titleMaxLines = 2,
        )
        if (row.action == "replace") ToysPillButton(
            if (controller.playing == row.key) "停止" else "试听", { controller.preview(row) },
            enabled = enabled || controller.playing == row.key, tonal = false,
        )
        if (controller.editable) MoreMenu(
            listOfNotNull(
                ToysMenuItem("换成自己的音频", enabled = enabled, onClick = onReplace),
                ToysMenuItem(if (row.action == "mute") "取消静音" else "静音", enabled = enabled) { controller.setMute(row, row.action != "mute") },
                if (row.action == "replace") ToysMenuItem("调音量", enabled = enabled, onClick = onVolume) else null,
                if (rule != null) ToysMenuItem("恢复原声", enabled = enabled) { controller.revert(row) } else null,
            ),
            label = "修改${row.item.label}",
        )
    }
}

private const val All = "全部"
private const val VoiceCategory = "角色语音"

/** 新建 / 复制 / 编辑方案信息共用的表单。 */
@Composable
private fun SchemeMetaDialog(
    title: String, confirm: String, askId: Boolean, onDismiss: () -> Unit,
    initialName: String = "", initialAuthor: String = "", initialDescription: String = "", showDetails: Boolean = true,
    onConfirm: (id: String, name: String, author: String, description: String) -> Unit,
) {
    val suggested = remember { "my-audio-" + SimpleDateFormat("MMddHHmm", Locale.US).format(Date()) }
    var id by rememberSaveable { mutableStateOf(if (askId) suggested else "") }
    var name by rememberSaveable { mutableStateOf(initialName) }
    var author by rememberSaveable { mutableStateOf(initialAuthor) }
    var description by rememberSaveable { mutableStateOf(initialDescription) }
    val idValid = !askId || AudioSchemes.validId(id.trim())
    ToysAlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        DialogColumn {
            if (askId) ValidatedField(if (idValid) null else if (id.isBlank()) "不能为空" else "ID 格式不对") { field ->
                OutlinedTextField(id, { id = it }, label = { Text("方案 ID（目录名）") }, singleLine = true, isError = !idValid,
                    supportingText = { Text("文字、数字、下划线或短横线") }, modifier = field)
            }
            OutlinedTextField(name, { name = it }, label = { Text("显示名称") }, placeholder = { Text("我的音效") }, singleLine = true)
            if (showDetails) {
                OutlinedTextField(author, { author = it }, label = { Text("作者") }, singleLine = true)
                OutlinedTextField(description, { description = it }, label = { Text("简介") }, minLines = 2)
            }
        }
    }, confirmButton = { TextButton(onClick = { onConfirm(id.trim(), name.trim(), author.trim(), description.trim()) }, enabled = idValid && (askId || name.isNotBlank())) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
