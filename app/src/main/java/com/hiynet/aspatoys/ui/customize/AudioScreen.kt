package com.hiynet.aspatoys.ui.customize

import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.audio.AudioCatalog
import com.hiynet.aspatoys.data.audio.AudioSchemes
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.theme.toysPanel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.ValidatedField

private val AudioTypes = arrayOf("audio/*", "application/ogg", "video/mp4", "application/octet-stream")

@Composable
fun AudioScreen(controller: AudioController, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { controller.enter() }
    DisposableEffect(Unit) { onDispose { controller.stopPreview() } }
    var category by rememberSaveable { mutableStateOf("全部") }
    var status by rememberSaveable { mutableStateOf("全部") }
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
        (category == "全部" || row.item.categoryLabel == category) &&
            (status == "全部" || (status == "已改动" && row.rule != null) || (status == "已静音" && row.action == "mute")) &&
            (character.isEmpty() || row.item.characterName == character) &&
            (search.isBlank() || search.trim().let { q ->
                row.item.label.contains(q, true) || row.item.name.contains(q, true) || "#${row.item.id}".contains(q) || row.item.characterName.contains(q, true)
            })
    }
    val changed = controller.rows.count { it.rule != null }

    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                CustomizeSubHeader(
                    title = "旧版音效",
                    subtitle = "替换游戏里的音效、语音与背景音乐，方案可与 Win 版互相导入。",
                    onBack = onBack,
                    busy = controller.busy,
                    onRefresh = controller::refresh,
                )
            }
            controller.problem?.let { item { CustomizePanel { HintText(it) } } }
            if (settings != null) {
                item { ModPanel(controller, settings) }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { createOpen = true }, enabled = !controller.busy && settings.mod.installed, modifier = Modifier.weight(1f)) { Text("新建空白方案") }
                        OutlinedButton(onClick = { importPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }, enabled = !controller.busy && settings.mod.installed, modifier = Modifier.weight(1f)) { Text("导入方案 ZIP") }
                    }
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        controller.profiles.forEach { profile -> SchemeChip(profile, profile.id == controller.selectedId, !controller.busy) { controller.select(profile.id) } }
                    }
                }
                controller.selected?.let { profile -> item {
                    SelectedScheme(controller, profile, changed,
                        onMeta = { metaOpen = true }, onDuplicate = { duplicateOpen = true },
                        onExport = { exportPicker.launch("${profile.id}.zip") }, onDelete = { deleteOpen = true },
                        onBatch = { batchPicker.launch(AudioTypes) })
                } }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            (listOf("全部") + AudioCatalog.Categories.map { it.second }).forEach { label ->
                                FilterChip(selected = category == label, onClick = { category = label; if (label != "角色语音") character = "" }, label = { Text(label) })
                            }
                        }
                        SlidingPillSegmentedRow(
                            options = listOf("全部", "已改动", "已静音"),
                            selected = status,
                            onSelect = { status = it },
                        ) { label, _ -> Text(label, style = MaterialTheme.typography.labelLarge) }
                        if (category == "角色语音") {
                            PickerField("角色", listOf("" to "全部角色") + controller.voiceCharacters.map { it to it }, character, { character = it }, Modifier.fillMaxWidth())
                        }
                        val focusManager = LocalFocusManager.current
                        val keyboardController = LocalSoftwareKeyboardController.current
                        OutlinedTextField(
                            search,
                            { search = it },
                            label = { Text("音效名、#编号、角色") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (rows.isEmpty() && !controller.busy) item { HintText("没有符合条件的音效。", Modifier.padding(vertical = 12.dp)) }
                items(rows, key = { it.key }) { row ->
                    AudioRow(controller, row,
                        onReplace = { pendingRow = row; audioPicker.launch(AudioTypes) },
                        onVolume = { volumeRow = row })
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
        CustomizeFooter(controller)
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
            lines = listOf("方案目录和其中的替换音频会从游戏目录里删除。", "删除后找不回来，想留备份请先「导出方案 ZIP」。"),
            footnote = if (p.active) "这是正在使用的方案，删除后切回官方原版。" else null,
            confirmLabel = "删除", danger = true,
            onConfirm = { deleteOpen = false; controller.delete(p.id) }, onDismiss = { deleteOpen = false },
        )
    }
    volumeRow?.let { row ->
        var value by remember(row.key) { mutableFloatStateOf(row.rule?.volume ?: 1f) }
        AlertDialog(onDismissRequest = { volumeRow = null }, title = { Text("音量倍率") }, text = {
            Column {
                Text(row.item.label, style = MaterialTheme.typography.bodySmall)
                Text("%.2f×".format(value), style = MaterialTheme.typography.titleMedium)
                Slider(value, { value = (Math.round(it * 20) / 20f).coerceIn(0.05f, 4f) }, valueRange = 0.05f..4f)
            }
        }, confirmButton = { TextButton(onClick = { volumeRow = null; controller.setVolume(row, value) }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { volumeRow = null }) { Text("取消") } })
    }
}

@Composable
private fun ModPanel(controller: AudioController, settings: AudioSchemes.Settings) {
    CustomizePanel {
        val mod = settings.mod
        PanelTitle("音效模组", when {
            !mod.installed -> "AudioSkinMod 未安装（随加载器内置，可在这里补装）"
            !mod.enabled -> "AudioSkinMod ${mod.version} · 已停用"
            else -> "AudioSkinMod ${mod.version} · 当前方案「${controller.profileName(settings.activeScheme)}」" + if (!settings.enabled) " · 替换已关闭" else ""
        })
        if (!mod.installed) {
            Button(onClick = controller::installMod, enabled = !controller.busy) { Text("安装音效模组") }
            return@CustomizePanel
        }
        if (!mod.enabled) {
            Button(onClick = controller::enableMod, enabled = !controller.busy) { Text("启用音效模组") }
            return@CustomizePanel
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("音效替换总开关", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Switch(settings.enabled, { controller.setEnabled(it) }, enabled = !controller.busy)
        }
        var sfx by remember(settings) { mutableFloatStateOf(settings.sfxVolume.toFloat()) }
        var bgm by remember(settings) { mutableFloatStateOf(settings.bgmVolume.toFloat()) }
        var voice by remember(settings) { mutableFloatStateOf(settings.voiceVolume.toFloat()) }
        var loop by remember(settings) { mutableStateOf(settings.bgmLoop) }
        listOf(Triple("音效", sfx) { v: Float -> sfx = v }, Triple("背景音乐", bgm) { v: Float -> bgm = v }, Triple("角色语音", voice) { v: Float -> voice = v }).forEach { (label, value, set) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(72.dp), style = MaterialTheme.typography.bodySmall)
                Slider(value, { set((Math.round(it * 20) / 20f).coerceIn(0f, 2f)) }, Modifier.weight(1f), valueRange = 0f..2f)
                Text("%.2f×".format(value), Modifier.widthIn(min = 48.dp), style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("替换后的背景音乐循环播放", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
            Switch(loop, { loop = it }, enabled = !controller.busy)
        }
        val dirty = sfx.toDouble() != settings.sfxVolume || bgm.toDouble() != settings.bgmVolume || voice.toDouble() != settings.voiceVolume || loop != settings.bgmLoop
        if (dirty) OutlinedButton(onClick = { controller.saveChannels(sfx.toDouble(), bgm.toDouble(), voice.toDouble(), loop) }, enabled = !controller.busy) { Text("保存通道设置") }
    }
}

@Composable
private fun SchemeChip(profile: AudioSchemes.Profile, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 132.dp, max = 200.dp).toysPanel(16)
        .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        .clickable(enabled = enabled, onClick = onClick).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(profile.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (profile.active) Badge("使用中")
        }
        Text(if (profile.isDefault) "官方原版，只能试听" else "${profile.rules} 条改动" + if (profile.author.isNotBlank()) " · ${profile.author}" else "",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SelectedScheme(controller: AudioController, profile: AudioSchemes.Profile, changed: Int,
                           onMeta: () -> Unit, onDuplicate: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit, onBatch: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    CustomizePanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                HintNumber(profile.author.takeIf { it.isNotBlank() }?.let { "作者 $it · " }.orEmpty(), "$changed", " 条改动 · ${profile.id}")
                if (profile.description.isNotBlank()) HintText(profile.description)
            }
            Spacer(Modifier.width(8.dp))
            Column {
                TextButton(onClick = { menu = true }, enabled = !controller.busy) { Text("更多") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!profile.isDefault) DropdownMenuItem(text = { Text("编辑方案信息…") }, onClick = { menu = false; onMeta() })
                    DropdownMenuItem(text = { Text("复制为新方案…") }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(text = { Text("导出方案 ZIP（分享给别人）") }, onClick = { menu = false; onExport() })
                    if (!profile.isDefault) DropdownMenuItem(text = { Text("删除方案…") }, onClick = { menu = false; onDelete() })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (profile.active) Badge("当前方案 · 重启游戏生效")
            else Button(onClick = { controller.setActive(profile.id) }, enabled = !controller.busy) { Text("使用这个方案") }
            if (controller.editable) OutlinedButton(onClick = onBatch, enabled = !controller.busy) { Text("批量替换…") }
        }
        if (profile.isDefault) HintText("官方原版不能修改。要替换音效，先「新建空白方案」或在「更多」里复制一份。")
        else HintText("替换音频支持 wav / mp3 / ogg / m4a / flac 等格式，会在手机上转换成模组可读的 WAV。批量替换按文件名对应：以编号开头（如 10101_xxx.mp3）或与事件名相同。")
    }
}

@Composable
private fun AudioRow(controller: AudioController, row: AudioController.Row, onReplace: () -> Unit, onVolume: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val rule = row.rule
    Row(Modifier.fillMaxWidth().toysPanel(14).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.item.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                HintText("#${row.item.id} · ${row.item.categoryLabel}")
                when (row.action) {
                    "replace" -> Badge("自定义音频" + if ((rule?.volume ?: 1f) != 1f) " · %.2f×".format(rule?.volume) else "")
                    "mute" -> Badge("已静音", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    "redirect" -> Badge("改播 #${rule?.redirectId}")
                }
            }
        }
        if (row.action == "replace") TextButton(onClick = { controller.preview(row) }, enabled = !controller.busy || controller.playing == row.key) {
            RollingReel(
                targetState = controller.playing == row.key,
                direction = { _, playing -> if (playing) 1 else -1 },
                contentAlignment = Alignment.Center,
                label = "audio-preview-btn",
            ) { playing ->
                Text(if (playing) "停止" else "试听", maxLines = 1)
            }
        }
        if (controller.editable) {
            TextButton(onClick = onReplace, enabled = !controller.busy) { Text("替换") }
            Column {
                TextButton(onClick = { menu = true }, enabled = !controller.busy, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("⋯") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (row.action == "mute") "取消静音" else "静音") }, onClick = { menu = false; controller.setMute(row, row.action != "mute") })
                    if (row.action == "replace") DropdownMenuItem(text = { Text("音量倍率…") }, onClick = { menu = false; onVolume() })
                    if (rule != null) DropdownMenuItem(text = { Text("恢复原版") }, onClick = { menu = false; controller.revert(row) })
                }
            }
        }
    }
}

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
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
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
