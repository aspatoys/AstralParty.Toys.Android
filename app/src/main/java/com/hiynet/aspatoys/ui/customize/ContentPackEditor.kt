package com.hiynet.aspatoys.ui.customize

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.audio.AudioCatalog
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManager
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManifest
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchDocument
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchEntry
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysFilterButton
import com.hiynet.aspatoys.ui.components.ToysFilterToggle
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysLazyList
import com.hiynet.aspatoys.ui.components.ToysLazyRow
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysRowText
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberPageInsets
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysPanel
import java.io.File
import kotlinx.coroutines.launch

private val CpAudioMimeTypes = arrayOf("audio/*", "application/ogg", "video/mp4", "application/octet-stream")
private val CpUsmMimeTypes = arrayOf("application/octet-stream", "*/*")
private val CpBatchCardMimeTypes = arrayOf("image/*", "application/octet-stream", "*/*")

/** 内容包编辑器：换卡面、换音效，以及直接看全部规则。顶栏和分类固定，下面各自滚动。 */
@Composable
internal fun ContentPackEditorScreen(
    controller: ContentPatcherController,
    folderName: String,
    manifest: ContentPackManifest,
    doc: ContentPatchDocument,
    onExport: () -> Unit,
    bottomInset: Dp,
) {
    var editingInfo by remember { mutableStateOf(false) }
    /** 正在按编号添加目录里没有的卡面或音效。 */
    var adding by rememberSaveable(folderName) { mutableStateOf(false) }
    val enabled = !controller.busy
    val summary = controller.packs.firstOrNull { it.folderName == folderName }

    val batchCards = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.batchReplaceCards(uris)
    }
    val batchAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.batchReplaceAudio(uris)
    }

    CustomizeFrame(controller.busy, controller.progress, controller.notice, controller::clearNotice, bottomInset) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // 横屏高度紧张，分类放进顶栏里。
            val wide = maxWidth >= 640.dp
            Column(Modifier.fillMaxSize()) {
                ToysTopBar(
                    manifest.name.ifBlank { folderName },
                    Modifier.padding(horizontal = 20.dp).padding(top = 12.dp),
                    onBack = controller::closeEditor,
                ) {
                    if (wide) EditorTabs(controller, Modifier.width(300.dp))
                    if (controller.editorTab != ContentPatcherController.EditorTab.RULES) MoreMenu(
                        if (controller.editorTab == ContentPatcherController.EditorTab.CARDS) listOf(
                            ToysMenuItem("一次换多张卡面", enabled = enabled) { batchCards.launch(CpBatchCardMimeTypes) },
                            ToysMenuItem("按编号添加卡面", enabled = enabled) { adding = true },
                        ) else listOf(
                            ToysMenuItem("一次换多个音效", enabled = enabled) { batchAudio.launch(CpAudioMimeTypes) },
                            ToysMenuItem("添加目录外的音效", enabled = enabled) { adding = true },
                        ),
                        icon = R.drawable.ic_add,
                        label = "批量替换或添加",
                    )
                    MoreMenu(
                        listOfNotNull(
                            ToysMenuItem("内容包信息", enabled = enabled) { editingInfo = true },
                            summary?.let { pack ->
                                ToysMenuItem(if (pack.enabled) "停用这个内容包" else "启用这个内容包", enabled = enabled) { controller.togglePack(pack, !pack.enabled) }
                            },
                            ToysMenuItem("导出 ZIP", enabled = enabled, onClick = onExport),
                            ToysMenuItem("重新读取", enabled = enabled) { controller.refresh() },
                        ),
                        modifier = Modifier.offset(x = 12.dp),
                    )
                }
                if (!wide) EditorTabs(controller, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp))
                when (controller.editorTab) {
                    ContentPatcherController.EditorTab.CARDS -> CardsTab(controller, folderName, bottomInset, adding) { adding = false }
                    ContentPatcherController.EditorTab.AUDIO -> AudioTab(controller, folderName, bottomInset, adding) { adding = false }
                    ContentPatcherController.EditorTab.RULES -> RulesTab(controller, folderName, doc, bottomInset)
                }
            }
        }
    }

    if (editingInfo) EditManifestDialog(
        manifest = manifest,
        onDismiss = { editingInfo = false },
        onSave = { name, author, version, description, license ->
            editingInfo = false
            controller.updateManifest(name, author, version, description, license)
        },
    )
}

@Composable
private fun EditorTabs(controller: ContentPatcherController, modifier: Modifier) {
    SlidingPillSegmentedRow(
        options = ContentPatcherController.EditorTab.entries,
        selected = controller.editorTab,
        onSelect = controller::selectEditorTab,
        modifier = modifier,
    ) { tab, _ -> Text(tab.label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
}

// ============================== 卡面 ==============================

@Composable
private fun CardsTab(controller: ContentPatcherController, folderName: String, bottomInset: Dp, adding: Boolean, onAdded: () -> Unit) {
    var search by rememberSaveable(folderName) { mutableStateOf("") }
    var category by rememberSaveable(folderName) { mutableStateOf(All) }
    var onlyCustom by rememberSaveable(folderName) { mutableStateOf(false) }
    var pendingImageKey by rememberSaveable(folderName) { mutableStateOf<String?>(null) }
    var pendingVideoCardId by rememberSaveable(folderName) { mutableStateOf<Int?>(null) }
    var pendingVideoFullCard by rememberSaveable(folderName) { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<ContentPatcherController.CardWorkspaceItem?>(null) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = pendingImageKey
        pendingImageKey = null
        if (uri != null && key != null) controller.replaceCardImage(key, uri)
    }
    val usmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cardId = pendingVideoCardId
        pendingVideoCardId = null
        if (uri != null && cardId != null) controller.replaceCardVideo(cardId, uri, pendingVideoFullCard)
    }
    fun pickImage(key: String) {
        pendingImageKey = key
        imagePicker.launch(arrayOf("image/*"))
    }

    val categories = remember(controller.cardItems) { listOf(All) + controller.cardItems.map { it.category }.distinct() }
    val customized = remember(controller.cardItems) { controller.cardItems.count { it.isCustomized } }
    val filtered = remember(controller.cardItems, category, onlyCustom, search) {
        val query = search.trim()
        controller.cardItems.filter { card ->
            (!onlyCustom || card.isCustomized) &&
                (category == All || card.category == category) &&
                (query.isEmpty() || card.cardName.contains(query, true) || card.assetKey.contains(query, true) ||
                    (card.cardId > 0 && card.cardId.toString().contains(query)))
        }
    }
    val insets = rememberPageInsets(bottomInset)

    LazyVerticalGrid(
        columns = GridCells.Adaptive(146.dp),
        modifier = Modifier.fillMaxSize().padding(bottom = insets.viewport),
        contentPadding = insets.listPadding(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToysSearchField(search, { search = it }, "搜索卡牌名称或编号")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToysFilterButton(
                        label = if (category == All) "全部分类" else category,
                        description = "分类",
                        active = category != All,
                        items = categories.map { name -> ToysMenuItem(name, selected = name == category) { category = name } },
                    )
                    ToysFilterToggle(if (customized > 0) "改过的 $customized" else "改过的", onlyCustom) { onlyCustom = it }
                }
                if (filtered.isEmpty() && !controller.busy) HintText(
                    if (onlyCustom) "还没有改过卡面。关掉「改过的」，挑一张换图。" else "没有找到。右上角的加号里可以按编号添加。",
                    Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        items(filtered, key = { it.assetKey }) { card ->
            CardTile(
                card = card,
                enabled = !controller.busy,
                loadPreview = {
                    val key = card.previewCacheKey
                    if (key != null && card.customFromFile.isNotBlank()) controller.loadCardPreview(folderName, card.customFromFile, key) else null
                },
                onPickImage = { pickImage(card.assetKey) },
                onPickVideo = {
                    pendingVideoCardId = card.cardId
                    pendingVideoFullCard = card.fullCard
                    usmPicker.launch(CpUsmMimeTypes)
                },
                onToggleVideoMode = { controller.setCardVideoMode(card.cardId, !card.fullCard) },
                onRestore = { restoreTarget = card },
            )
        }
    }

    if (adding) AddCardDialog(onDismiss = onAdded) { key ->
        onAdded()
        pickImage(key)
    }
    restoreTarget?.let { card ->
        ConfirmDialog(
            title = "恢复「${card.cardName}」的原图？",
            lines = listOf("会从这个内容包里删掉换上的图或视频，其他卡不受影响。"),
            confirmLabel = "恢复原图",
            danger = true,
            onConfirm = {
                restoreTarget = null
                controller.removeCardRule(card.assetKey, card.cardId)
            },
            onDismiss = { restoreTarget = null },
        )
    }
}

/** 一张卡：点图换静态图，动态卡面和恢复在菜单里。 */
@Composable
private fun CardTile(
    card: ContentPatcherController.CardWorkspaceItem,
    enabled: Boolean,
    loadPreview: suspend () -> File?,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onRestore: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.toysPanel(ToysShape.Medium).padding(8.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(124.dp)
                .clip(ToysShape.Small)
                .clickable(enabled = enabled, onClickLabel = "换图", onClick = onPickImage),
        ) {
            if (card.isVideo) Column(
                Modifier.fillMaxSize().background(scheme.tertiaryContainer).padding(8.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(if (card.fullCard) "全图动态" else "动态卡面", style = MaterialTheme.typography.titleSmall, color = scheme.onTertiaryContainer)
                Text(
                    card.customFromFile.substringAfterLast('/'),
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onTertiaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else AsyncPreview(card.previewCacheKey, Modifier.fillMaxSize(), "原图", reveal = true, load = loadPreview)
            if (card.isCustomized && !card.isVideo) Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { Badge("已换图") }
            if (card.isSfw) Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                Badge("SFW", scheme.secondaryContainer, scheme.onSecondaryContainer)
            }
        }
        Row(Modifier.padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(card.cardName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                HintText(if (card.cardId > 0) "#${card.cardId}" else card.assetKey)
            }
            MoreMenu(
                listOfNotNull(
                    ToysMenuItem("换静态图", enabled = enabled, onClick = onPickImage),
                    if (card.cardId > 0) ToysMenuItem("换动态卡面（.usm）", enabled = enabled, onClick = onPickVideo) else null,
                    if (card.isVideo && card.cardId > 0) ToysMenuItem(if (card.fullCard) "改成普通动态" else "改成全图动态", enabled = enabled, onClick = onToggleVideoMode) else null,
                    if (card.isCustomized) ToysMenuItem("恢复原图", danger = true, enabled = enabled, onClick = onRestore) else null,
                ),
                label = "修改${card.cardName}",
            )
        }
    }
}

@Composable
private fun AddCardDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val key = ContentPackManager.normalizeCardTextureKey(input)
    val valid = ContentPackManager.isValidAssetKey(key)
    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("按编号添加卡面") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HintText("填卡牌的数字编号，或者完整的素材名，例如 UT_Event_30001。")
                OutlinedTextField(input, { input = it }, label = { Text("编号或素材名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (input.isNotBlank() && valid) HintText("会替换 $key")
            }
        },
        confirmButton = { TextButton(onClick = { onPick(key) }, enabled = input.isNotBlank() && valid) { Text("选图片") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

// ============================== 音效 ==============================

private enum class AudioFilter(val label: String) { ALL("全部状态"), CHANGED("改过的"), MUTED("静音的") }

@Composable
private fun AudioTab(controller: ContentPatcherController, folderName: String, bottomInset: Dp, adding: Boolean, onAdded: () -> Unit) {
    var category by rememberSaveable(folderName) { mutableStateOf(All) }
    var status by rememberSaveable(folderName) { mutableStateOf(AudioFilter.ALL) }
    var character by rememberSaveable(folderName) { mutableStateOf("") }
    var search by rememberSaveable(folderName) { mutableStateOf("") }
    var pendingAudioKey by rememberSaveable(folderName) { mutableStateOf<String?>(null) }
    var metaRow by remember { mutableStateOf<ContentPatcherController.AudioWorkspaceItem?>(null) }
    var pendingTarget by rememberSaveable(folderName) { mutableStateOf<String?>(null) }
    var pendingChannel by rememberSaveable(folderName) { mutableStateOf("Sfx") }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = pendingAudioKey
        pendingAudioKey = null
        val row = if (key != null) controller.audioItems.firstOrNull { it.key == key } else null
        if (uri != null && row != null) controller.replaceAudio(row, uri)
    }
    val customPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingTarget
        pendingTarget = null
        if (uri != null && !target.isNullOrBlank()) {
            controller.addCustomAudio(targetInput = target, uri = uri, channel = pendingChannel, muteOnly = false)
        }
    }

    val filtered = remember(controller.audioItems, category, status, character, search) {
        val query = search.trim()
        controller.audioItems.filter { row ->
            (category == All || row.item.categoryLabel == category) &&
                (status == AudioFilter.ALL || (status == AudioFilter.CHANGED && row.isCustomized) || (status == AudioFilter.MUTED && row.action == "mute")) &&
                (character.isEmpty() || row.item.characterName == character) &&
                (query.isEmpty() || row.item.label.contains(query, true) || row.item.name.contains(query, true) ||
                    "#${row.item.id}".contains(query) || row.item.characterName.contains(query, true))
        }
    }
    val headers = listOf<@Composable () -> Unit>({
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
                    label = status.label,
                    description = "状态",
                    active = status != AudioFilter.ALL,
                    items = AudioFilter.entries.map { item -> ToysMenuItem(item.label, selected = item == status) { status = item } },
                )
            }
            if (filtered.isEmpty() && !controller.busy) HintText("没有找到，换个条件试试。", Modifier.padding(horizontal = 4.dp))
        }
    })

    ToysLazyList(filtered, { it.key }, bottomInset, headers = headers) { row, rowModifier, onActive ->
        AudioPatchRow(
            row, rowModifier, onActive,
            playing = controller.playingAudioKey == row.key,
            enabled = !controller.busy,
            onPreview = { controller.previewAudio(row) },
            onReplace = { pendingAudioKey = row.key; audioPicker.launch(CpAudioMimeTypes) },
            onToggleMute = { controller.setAudioMute(row, row.action != "mute") },
            onEditMeta = { metaRow = row },
            onRevert = { controller.removeAudioRule(row) },
        )
    }

    if (adding) AddCustomAudioDialog(
        onDismiss = onAdded,
        onPickAudio = { target, channel ->
            onAdded()
            pendingTarget = target
            pendingChannel = channel
            customPicker.launch(CpAudioMimeTypes)
        },
        onMute = { target, channel ->
            onAdded()
            controller.addCustomAudio(targetInput = target, uri = null, channel = channel, muteOnly = true)
        },
    )
    metaRow?.let { row ->
        AudioMetaDialog(
            row = row,
            onDismiss = { metaRow = null },
            onSave = { channel, volume, loop ->
                metaRow = null
                controller.updateAudioMeta(row, channel, volume, loop)
            },
        )
    }
}

@Composable
private fun AudioPatchRow(
    row: ContentPatcherController.AudioWorkspaceItem,
    modifier: Modifier,
    onActive: (Boolean) -> Unit,
    playing: Boolean,
    enabled: Boolean,
    onPreview: () -> Unit,
    onReplace: () -> Unit,
    onToggleMute: () -> Unit,
    onEditMeta: () -> Unit,
    onRevert: () -> Unit,
) {
    ToysLazyRow(modifier, onActive) {
        ToysRowText(row.item.label, audioRowState(row), titleMaxLines = 2)
        if (row.action == "replace") ToysPillButton(if (playing) "停止" else "试听", onPreview, enabled = enabled || playing, tonal = false)
        MoreMenu(
            listOfNotNull(
                ToysMenuItem("换成自己的音频", enabled = enabled, onClick = onReplace),
                ToysMenuItem(if (row.action == "mute") "取消静音" else "静音", enabled = enabled, onClick = onToggleMute),
                if (row.action == "replace") ToysMenuItem("通道和音量", enabled = enabled, onClick = onEditMeta) else null,
                if (row.isCustomized) ToysMenuItem("恢复原声", danger = true, enabled = enabled, onClick = onRevert) else null,
            ),
            label = "修改${row.item.label}",
        )
    }
}

/** 音效行的说明：改过就说改成了什么，没改过说它是哪一类。 */
internal fun audioRowState(row: ContentPatcherController.AudioWorkspaceItem): String = when (row.action) {
    "mute" -> "已静音"
    "replace" -> listOfNotNull(
        "已替换",
        if (row.volume != 1f) "音量 %.2f×".format(row.volume) else null,
        if (row.loop && row.channel.equals("Bgm", ignoreCase = true)) "循环" else null,
    ).joinToString("，")
    else -> listOfNotNull(
        if (row.item.id > 0) "#${row.item.id}" else null,
        row.item.categoryLabel,
        row.item.characterName.takeIf { it.isNotBlank() },
    ).joinToString("，")
}

// ============================== 规则 ==============================

@Composable
private fun RulesTab(controller: ContentPatcherController, folderName: String, doc: ContentPatchDocument, bottomInset: Dp) {
    var deleting by remember { mutableStateOf<Int?>(null) }
    val headers = listOf<@Composable () -> Unit>({
        if (doc.changes.isEmpty()) ToysGroup { ToysRow("还没有规则", subtitle = "去「卡面」或「音效」换一张图、一段声音，这里就会出现。") }
        else HintText("共 ${doc.changes.size} 条，存在 content-packs/$folderName/content.json", Modifier.padding(horizontal = 4.dp))
    })
    ToysLazyList(doc.changes.withIndex().toList(), { "${it.index}" }, bottomInset, headers = headers) { (index, rule), rowModifier, onActive ->
        ToysLazyRow(rowModifier, onActive) {
            ToysRowText(ruleTitle(rule, index), ruleDetail(rule))
            Switch(
                checked = rule.enabled,
                onCheckedChange = { controller.toggleRule(folderName, index, it) },
                enabled = !controller.busy,
                modifier = Modifier.semantics { contentDescription = "启用${ruleTitle(rule, index)}" },
            )
            MoreMenu(listOf(ToysMenuItem("删除规则", danger = true, enabled = !controller.busy) { deleting = index }), label = "修改${ruleTitle(rule, index)}")
        }
    }
    deleting?.let { index ->
        val rule = doc.changes.getOrNull(index)
        if (rule == null) deleting = null
        else ConfirmDialog(
            title = "删除「${ruleTitle(rule, index)}」？",
            lines = listOf("这一条替换会从内容包里去掉。只想暂时不用，可以关掉它的开关。"),
            confirmLabel = "删除",
            danger = true,
            onConfirm = { deleting = null; controller.deleteRule(folderName, index) },
            onDismiss = { deleting = null },
        )
    }
}

private fun ruleTitle(rule: ContentPatchEntry, index: Int): String = rule.target.ifBlank { rule.logName.ifBlank { "规则 ${index + 1}" } }

/** 一条规则做了什么，例如「换成 assets/a.usm，全图」。 */
internal fun ruleDetail(rule: ContentPatchEntry): String {
    val file = rule.fromFile.ifBlank { rule.atlasFile }
    return listOfNotNull(
        when {
            file.isNotBlank() -> "换成 $file"
            rule.target.startsWith("Audio:", ignoreCase = true) -> "静音"
            else -> rule.action
        },
        if (rule.fullCard) "全图" else null,
        rule.volume?.takeIf { it != 1f }?.let { "音量 %.2f×".format(it) },
    ).joinToString("，")
}

private const val All = "全部"
private const val VoiceCategory = "角色语音"
