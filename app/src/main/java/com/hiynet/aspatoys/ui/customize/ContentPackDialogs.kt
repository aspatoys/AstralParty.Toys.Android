package com.hiynet.aspatoys.ui.customize

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManager
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManifest
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.ValidatedField
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 新建内容包弹窗：支持按卡面皮肤 / 音效皮肤 / 通用内容包快速起手，创建后直接进入编辑页。 */
@Composable
internal fun CreateContentPackDialog(
    existingIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onCreate: (
        id: String,
        name: String,
        author: String,
        version: String,
        license: String,
        description: String,
        initialTab: ContentPatcherController.EditorTab,
    ) -> Unit,
) {
    val stamp = remember { SimpleDateFormat("MMddHHmm", Locale.US).format(Date()) }
    var template by rememberSaveable { mutableStateOf("cards") } // "cards" | "audio" | "general"
    var id by rememberSaveable { mutableStateOf("Cards.my-$stamp") }
    var idTouched by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var author by rememberSaveable { mutableStateOf("") }
    var version by rememberSaveable { mutableStateOf("1.0.0") }
    var license by rememberSaveable { mutableStateOf("CC-BY-NC-4.0") }
    var description by rememberSaveable { mutableStateOf("") }

    fun applyTemplate(next: String) {
        template = next
        if (!idTouched) {
            id = when (next) {
                "audio" -> "Audio.my-$stamp"
                "general" -> "MyPack.$stamp"
                else -> "Cards.my-$stamp"
            }
        }
    }

    val trimmedId = id.trim()
    val idFormatValid = ContentPackManager.isValidPackId(trimmedId)
    val idDuplicate = trimmedId.isNotEmpty() && trimmedId.lowercase() in existingIds
    val idValid = idFormatValid && !idDuplicate
    val idError = when {
        trimmedId.isEmpty() -> "不能为空"
        !idFormatValid -> "仅限英文、数字、点、下划线和短横线"
        idDuplicate -> "该 ID 已被已有内容包占用"
        else -> null
    }
    val initialTab = if (template == "audio") ContentPatcherController.EditorTab.AUDIO else ContentPatcherController.EditorTab.CARDS
    val namePlaceholder = when (template) {
        "audio" -> "我的音效皮肤"
        "general" -> "自定义内容包"
        else -> "我的卡面皮肤"
    }

    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建内容包") },
        text = {
            DialogColumn {
                HintText("先选一个起点，之后卡面和音效可以放在一起。")
                SlidingPillSegmentedRow(
                    options = listOf("cards", "audio", "general"),
                    selected = template,
                    onSelect = ::applyTemplate,
                ) { opt, _ ->
                    Text(
                        when (opt) {
                            "audio" -> "音效"
                            "general" -> "通用"
                            else -> "卡面"
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                ValidatedField(idError) { field ->
                    OutlinedTextField(
                        value = id,
                        onValueChange = { id = it; idTouched = true },
                        label = { Text("内容包 ID（目录名）") },
                        singleLine = true,
                        isError = !idValid,
                        modifier = field.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("显示名称") },
                    placeholder = { Text(namePlaceholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = { Text("作者") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                    OutlinedTextField(
                        value = version,
                        onValueChange = { version = it },
                        label = { Text("版本") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                PickerField(
                    label = "许可证",
                    options = ContentPackManager.LicensePresets,
                    selected = license,
                    onSelect = { license = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("简介") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onCreate(
                        trimmedId,
                        name.trim().ifBlank { namePlaceholder },
                        author.trim(),
                        version.trim().ifBlank { "1.0.0" },
                        license.trim(),
                        description.trim(),
                        initialTab,
                    )
                },
                enabled = idValid,
            ) { Text("创建并编辑") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 编辑已有内容包的 manifest 元数据。 */
@Composable
internal fun EditManifestDialog(
    manifest: ContentPackManifest,
    onDismiss: () -> Unit,
    onSave: (name: String, author: String, version: String, description: String, license: String) -> Unit,
) {
    var name by rememberSaveable(manifest.id) { mutableStateOf(manifest.name) }
    var author by rememberSaveable(manifest.id) { mutableStateOf(manifest.author) }
    var version by rememberSaveable(manifest.id) { mutableStateOf(manifest.version.ifBlank { "1.0.0" }) }
    var license by rememberSaveable(manifest.id) { mutableStateOf(manifest.license) }
    var description by rememberSaveable(manifest.id) { mutableStateOf(manifest.description) }

    val licenseOptions = remember(manifest.license) {
        if (manifest.license.isBlank() || ContentPackManager.LicensePresets.any { it.first == manifest.license }) {
            ContentPackManager.LicensePresets
        } else {
            listOf(manifest.license to manifest.license) + ContentPackManager.LicensePresets
        }
    }

    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("内容包信息") },
        text = {
            DialogColumn {
                HintText("ID：${manifest.id}")
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("显示名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = { Text("作者") },
                        singleLine = true,
                        modifier = Modifier.weight(1.4f),
                    )
                    OutlinedTextField(
                        value = version,
                        onValueChange = { version = it },
                        label = { Text("版本") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                PickerField(
                    label = "许可证",
                    options = licenseOptions,
                    selected = license,
                    onSelect = { license = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("简介") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), author.trim(), version.trim(), description.trim(), license.trim()) },
                enabled = name.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun AddCustomAudioDialog(
    onDismiss: () -> Unit,
    onPickAudio: (target: String, channel: String) -> Unit,
    onMute: (target: String, channel: String) -> Unit,
) {
    var target by rememberSaveable { mutableStateOf("") }
    var channel by rememberSaveable { mutableStateOf("Sfx") }
    var channelTouched by rememberSaveable { mutableStateOf(false) }

    val cleanTarget = target.trim().removePrefix("Audio:").removePrefix("audio:").trim()
    val valid = ContentPackManager.isValidAssetKey(cleanTarget)

    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加目录外的音效") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HintText("列表里找不到的音效，填它的编号（例如 10101）或事件名（例如 BGM_Lobby）。")
                OutlinedTextField(
                    value = target,
                    onValueChange = { next ->
                        target = next
                        if (!channelTouched) {
                            val t = next.trim().removePrefix("Audio:").removePrefix("audio:").trim()
                            channel = when {
                                t.startsWith("BGM_", ignoreCase = true) -> "Bgm"
                                t.startsWith("VO_", ignoreCase = true) -> "Voice"
                                else -> "Sfx"
                            }
                        }
                    },
                    label = { Text("音效编号 / 事件名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ChannelPicker(channel) { channel = it; channelTouched = true }
                if (cleanTarget.isNotEmpty() && valid) {
                    HintText("会替换 Audio:$cleanTarget")
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onMute(cleanTarget, channel) },
                    enabled = valid,
                ) { Text("设为静音") }
                Button(
                    onClick = { onPickAudio(cleanTarget, channel) },
                    enabled = valid,
                ) { Text("选择音频") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun AudioMetaDialog(
    row: ContentPatcherController.AudioWorkspaceItem,
    onDismiss: () -> Unit,
    onSave: (channel: String, volume: Float, loop: Boolean) -> Unit,
) {
    var channel by remember(row.key) { mutableStateOf(ContentPackManager.normalizeAudioChannel(row.channel)) }
    var volume by remember(row.key) {
        mutableFloatStateOf(row.volume.coerceIn(ContentPackManager.MinAudioVolume, ContentPackManager.MaxAudioVolume))
    }
    var loop by remember(row.key) { mutableStateOf(row.loop) }

    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("通道和音量") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(row.item.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChannelPicker(channel) { channel = it }
                Column {
                    Text("音量倍率：%.2f×".format(volume), style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = volume,
                        onValueChange = {
                            volume = (Math.round(it * 20) / 20f).coerceIn(
                                ContentPackManager.MinAudioVolume,
                                ContentPackManager.MaxAudioVolume,
                            )
                        },
                        valueRange = ContentPackManager.MinAudioVolume..ContentPackManager.MaxAudioVolume,
                    )
                    HintText("想完全没有声音，用菜单里的「静音」。")
                }
                if (channel.equals("Bgm", true)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("循环播放", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = loop, onCheckedChange = { loop = it })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(channel, volume, loop) }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun ChannelPicker(channel: String, onChange: (String) -> Unit) {
    val options = ContentPackManager.AudioChannels.map { it.first }
    SlidingPillSegmentedRow(
        options = options,
        selected = options.firstOrNull { it.equals(channel, ignoreCase = true) } ?: options.first(),
        onSelect = onChange,
    ) { value, _ ->
        Text(
            ContentPackManager.AudioChannels.first { it.first == value }.second.substringBefore(' '),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
    }
}
