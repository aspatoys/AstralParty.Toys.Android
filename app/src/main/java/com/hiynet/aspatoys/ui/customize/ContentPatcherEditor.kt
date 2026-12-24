package com.hiynet.aspatoys.ui.customize

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.audio.AudioCatalog
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManager
import com.hiynet.aspatoys.data.contentpatcher.ContentPackManifest
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchDocument
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.ValidatedField
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysPanel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CpAudioMimeTypes = arrayOf("audio/*", "application/ogg", "video/mp4", "application/octet-stream")
private val CpUsmMimeTypes = arrayOf("application/octet-stream", "*/*")
private val CpBatchCardMimeTypes = arrayOf("image/*", "application/octet-stream", "*/*")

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建内容包") },
        text = {
            DialogColumn {
                Text("快速起点（创建后同一内容包仍可混装卡面与音效）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SlidingPillSegmentedRow(
                    options = listOf("cards", "audio", "general"),
                    selected = template,
                    onSelect = ::applyTemplate,
                ) { opt, _ ->
                    Text(
                        when (opt) {
                            "audio" -> "音效皮肤"
                            "general" -> "通用包"
                            else -> "卡面皮肤"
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
private fun EditManifestDialog(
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑内容包信息") },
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

/** 内容包内编辑器：支持可视化编辑卡面皮肤、音效皮肤以及查看/管理全部原始规则。 */
@Composable
internal fun ContentPackEditorScreen(
    controller: ContentPatcherController,
    folderName: String,
    manifest: ContentPackManifest,
    doc: ContentPatchDocument,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editMetaOpen by remember { mutableStateOf(false) }
    val packSummary = controller.packs.firstOrNull { it.folderName == folderName }
    val customizedCards = remember(controller.cardItems) { controller.cardItems.count { it.isCustomized } }
    val customizedAudio = remember(controller.audioItems) { controller.audioItems.count { it.isCustomized } }

    Column(modifier.fillMaxSize()) {
        // 顶部返回与操作栏
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = controller::closeEditor, contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text("‹ 内容包列表")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { editMetaOpen = true }, enabled = !controller.busy) { Text("信息") }
                TextButton(onClick = onExport, enabled = !controller.busy) { Text("导出") }
                TextButton(onClick = { controller.refresh() }, enabled = !controller.busy) { Text("刷新") }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(
                        manifest.name.ifBlank { folderName },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        buildString {
                            append(manifest.id.ifBlank { folderName })
                            append(" · v").append(manifest.version.ifBlank { "1.0.0" })
                            if (manifest.author.isNotBlank()) append(" · ").append(manifest.author)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (packSummary != null) {
                    Switch(
                        checked = packSummary.enabled,
                        onCheckedChange = { controller.togglePack(packSummary, it) },
                        enabled = !controller.busy,
                    )
                }
            }

            SlidingPillSegmentedRow(
                options = ContentPatcherController.EditorTab.entries,
                selected = controller.editorTab,
                onSelect = controller::selectEditorTab,
            ) { tab, _ ->
                val count = when (tab) {
                    ContentPatcherController.EditorTab.CARDS -> customizedCards
                    ContentPatcherController.EditorTab.AUDIO -> customizedAudio
                    ContentPatcherController.EditorTab.RULES -> doc.changes.size
                }
                Text(
                    if (count > 0) "${tab.label} ($count)" else tab.label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (controller.busy && !Operations.busy && controller.progress.isNotBlank()) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(
                controller.progress,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        controller.notice?.let { msg ->
            Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                MessageBanner(
                    text = msg,
                    container = if (controller.failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                    content = if (controller.failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = controller::clearNotice) { Text("知道了") }
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (controller.editorTab) {
                ContentPatcherController.EditorTab.CARDS -> CardsEditorTab(controller, folderName)
                ContentPatcherController.EditorTab.AUDIO -> AudioEditorTab(controller, folderName)
                ContentPatcherController.EditorTab.RULES -> RulesEditorTab(controller, folderName, doc)
            }
        }
    }

    if (editMetaOpen) {
        EditManifestDialog(
            manifest = manifest,
            onDismiss = { editMetaOpen = false },
            onSave = { name, author, version, desc, license ->
                editMetaOpen = false
                controller.updateManifest(name, author, version, desc, license)
            },
        )
    }
}

@Composable
private fun CardsEditorTab(
    controller: ContentPatcherController,
    folderName: String,
) {
    var search by rememberSaveable(folderName) { mutableStateOf("") }
    var category by rememberSaveable(folderName) { mutableStateOf("全部") }
    var onlyCustom by rememberSaveable(folderName) { mutableStateOf(false) }
    var pendingImageKey by rememberSaveable(folderName) { mutableStateOf<String?>(null) }
    var pendingVideoCardId by rememberSaveable(folderName) { mutableStateOf<Int?>(null) }
    var pendingVideoFullCard by rememberSaveable(folderName) { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<ContentPatcherController.CardWorkspaceItem?>(null) }
    var addCustomOpen by rememberSaveable(folderName) { mutableStateOf(false) }
    var customKeyInput by rememberSaveable(folderName) { mutableStateOf("") }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = pendingImageKey
        pendingImageKey = null
        if (uri != null && key != null) controller.replaceCardImage(key, uri)
    }
    val usmPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cardId = pendingVideoCardId
        val fullCard = pendingVideoFullCard
        pendingVideoCardId = null
        if (uri != null && cardId != null) controller.replaceCardVideo(cardId, uri, fullCard)
    }
    val batchCardPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.batchReplaceCards(uris)
    }

    val categories = remember(controller.cardItems) {
        listOf("全部") + controller.cardItems.map { it.category }.distinct()
    }
    val customizedCount = remember(controller.cardItems) { controller.cardItems.count { it.isCustomized } }
    val filtered = remember(controller.cardItems, category, onlyCustom, search) {
        val q = search.trim()
        controller.cardItems.filter { card ->
            (!onlyCustom || card.isCustomized) &&
                (category == "全部" || card.category == category) &&
                (q.isEmpty() ||
                    card.cardName.contains(q, true) ||
                    card.assetKey.contains(q, true) ||
                    (card.cardId > 0 && card.cardId.toString().contains(q)))
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            label = { Text("搜索卡牌名称 / ID / 素材名") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                keyboardController?.hide()
            }),
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = onlyCustom,
                onClick = { onlyCustom = !onlyCustom },
                label = { Text("仅已修改 ($customizedCount)") },
            )
            categories.forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat) },
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HintText("点卡面换静态图；手牌可在 ⋯ 菜单绑定 .usm 动态卡面。批量替换按文件名（素材名 / ID / 卡牌名）自动匹配。")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { batchCardPicker.launch(CpBatchCardMimeTypes) },
                    enabled = !controller.busy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("批量替换…", maxLines = 1) }
                OutlinedButton(
                    onClick = { customKeyInput = ""; addCustomOpen = true },
                    enabled = !controller.busy,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) { Text("添加自定义卡面", maxLines = 1) }
            }
        }

        if (filtered.isEmpty() && !controller.busy) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                HintText(if (onlyCustom) "当前内容包还没有自定义卡面，关闭「仅已修改」即可挑选卡牌。" else "没有匹配的卡牌，可使用「添加自定义卡面」。")
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(146.dp),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                gridItems(filtered, key = { it.assetKey }) { card ->
                    CardPatchTile(
                        card = card,
                        busy = controller.busy,
                        loadPreview = {
                            val ck = card.previewCacheKey
                            if (ck != null && card.customFromFile.isNotBlank()) {
                                controller.loadCardPreview(folderName, card.customFromFile, ck)
                            } else null
                        },
                        onPickImage = {
                            pendingImageKey = card.assetKey
                            imagePicker.launch(arrayOf("image/*"))
                        },
                        onPickVideo = if (card.cardId > 0) {
                            {
                                pendingVideoCardId = card.cardId
                                pendingVideoFullCard = card.fullCard
                                usmPicker.launch(CpUsmMimeTypes)
                            }
                        } else null,
                        onToggleVideoMode = if (card.isVideo && card.cardId > 0) {
                            { controller.setCardVideoMode(card.cardId, !card.fullCard) }
                        } else null,
                        onRestore = if (card.isCustomized) {
                            { restoreTarget = card }
                        } else null,
                    )
                }
            }
        }
    }

    if (addCustomOpen) {
        val normalized = ContentPackManager.normalizeCardTextureKey(customKeyInput)
        val valid = ContentPackManager.isValidAssetKey(normalized)
        AlertDialog(
            onDismissRequest = { addCustomOpen = false },
            title = { Text("添加自定义卡面") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HintText("填写卡牌数字 ID（自动转为 UT_HandCard_<ID>）或完整素材名，例如 UT_HandCard_10001、UT_Event_30001。")
                    OutlinedTextField(
                        value = customKeyInput,
                        onValueChange = { customKeyInput = it },
                        label = { Text("卡牌 ID / 素材名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (customKeyInput.isNotBlank() && valid) {
                        HintText("将写入目标：Texture:$normalized")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        addCustomOpen = false
                        pendingImageKey = normalized
                        imagePicker.launch(arrayOf("image/*"))
                    },
                    enabled = valid,
                ) { Text("选择图片") }
            },
            dismissButton = {
                TextButton(onClick = { addCustomOpen = false }) { Text("取消") }
            },
        )
    }

    restoreTarget?.let { card ->
        ConfirmDialog(
            title = "恢复「${card.cardName}」原图？",
            lines = listOf(
                "将从当前内容包移除这张卡的替换规则与不再被引用的素材文件。",
                "其它卡面不受影响，游戏内将显示官方原版卡面。",
            ),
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

@Composable
private fun CardPatchTile(
    card: ContentPatcherController.CardWorkspaceItem,
    busy: Boolean,
    loadPreview: suspend () -> java.io.File?,
    onPickImage: () -> Unit,
    onPickVideo: (() -> Unit)?,
    onToggleVideoMode: (() -> Unit)?,
    onRestore: (() -> Unit)?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.toysPanel(ToysShape.Medium).padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(124.dp)
                .clip(ToysShape.Small)
                .clickable(enabled = !busy, onClick = onPickImage),
        ) {
            if (card.isVideo) {
                Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (card.fullCard) "全图动态" else "动态卡面",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            card.customFromFile.substringAfterLast('/'),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                }
            } else {
                AsyncPreview(
                    key = card.previewCacheKey,
                    modifier = Modifier.fillMaxSize(),
                    fallback = "原图",
                    reveal = true,
                    load = loadPreview,
                )
            }

            if (card.isCustomized) {
                Box(Modifier.align(Alignment.TopStart).padding(6.dp)) {
                    Badge(
                        text = when {
                            card.isVideo && card.fullCard -> "全图动态"
                            card.isVideo -> "动态"
                            else -> "已替换"
                        },
                    )
                }
            }
            if (card.isSfw) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
                    Badge(
                        text = "SFW",
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }

        Text(
            card.cardName,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (card.cardId > 0) "${card.category} · #${card.cardId}" else "${card.category} · ${card.assetKey}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(
                onClick = onPickImage,
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                modifier = Modifier.weight(1f),
            ) { Text("换图", maxLines = 1) }

            if (onPickVideo != null || onRestore != null) {
                Box {
                    TextButton(
                        onClick = { menuOpen = true },
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier = Modifier.width(38.dp),
                    ) { Text("⋯") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("替换静态图片…") },
                            onClick = { menuOpen = false; onPickImage() },
                        )
                        if (onPickVideo != null) {
                            DropdownMenuItem(
                                text = { Text("绑定动态 .usm…") },
                                onClick = { menuOpen = false; onPickVideo() },
                            )
                        }
                        if (onToggleVideoMode != null) {
                            DropdownMenuItem(
                                text = { Text(if (card.fullCard) "切换为普通动态" else "切换为全图动态") },
                                onClick = { menuOpen = false; onToggleVideoMode() },
                            )
                        }
                        if (onRestore != null) {
                            DropdownMenuItem(
                                text = { Text("恢复原图") },
                                onClick = { menuOpen = false; onRestore() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioEditorTab(
    controller: ContentPatcherController,
    folderName: String,
) {
    var category by rememberSaveable(folderName) { mutableStateOf("全部") }
    var status by rememberSaveable(folderName) { mutableStateOf("all") } // "all" | "custom" | "mute"
    var character by rememberSaveable(folderName) { mutableStateOf("") }
    var search by rememberSaveable(folderName) { mutableStateOf("") }
    var pendingAudioKey by rememberSaveable(folderName) { mutableStateOf<String?>(null) }
    var metaRow by remember { mutableStateOf<ContentPatcherController.AudioWorkspaceItem?>(null) }
    var addCustomOpen by rememberSaveable(folderName) { mutableStateOf(false) }
    var pendingCustomTarget by rememberSaveable(folderName) { mutableStateOf<String?>(null) }
    var pendingCustomChannel by rememberSaveable(folderName) { mutableStateOf("Sfx") }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val key = pendingAudioKey
        pendingAudioKey = null
        val row = if (key != null) controller.audioItems.firstOrNull { it.key == key } else null
        if (uri != null && row != null) controller.replaceAudio(row, uri)
    }
    val customAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingCustomTarget
        val ch = pendingCustomChannel
        pendingCustomTarget = null
        if (uri != null && !target.isNullOrBlank()) {
            controller.addCustomAudio(targetInput = target, uri = uri, channel = ch, muteOnly = false)
        }
    }
    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) controller.batchReplaceAudio(uris)
    }

    val customizedCount = remember(controller.audioItems) { controller.audioItems.count { it.isCustomized } }
    val mutedCount = remember(controller.audioItems) { controller.audioItems.count { it.action == "mute" } }
    val filtered = remember(controller.audioItems, category, status, character, search) {
        val q = search.trim()
        controller.audioItems.filter { row ->
            (category == "全部" || row.item.categoryLabel == category) &&
                (status == "all" || (status == "custom" && row.isCustomized) || (status == "mute" && row.action == "mute")) &&
                (character.isEmpty() || row.item.characterName == character) &&
                (q.isEmpty() ||
                    row.item.label.contains(q, true) ||
                    row.item.name.contains(q, true) ||
                    "#${row.item.id}".contains(q) ||
                    row.item.characterName.contains(q, true))
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(
                modifier = Modifier.fillMaxWidth().toysPanel(ToysShape.Medium).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HintText("支持 wav / mp3 / ogg / m4a / flac 等格式，自动转 WAV。批量替换按编号前缀（如 10101_xxx.mp3）或事件名匹配。")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { batchPicker.launch(CpAudioMimeTypes) },
                        enabled = !controller.busy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text("批量替换…", maxLines = 1) }
                    OutlinedButton(
                        onClick = { addCustomOpen = true },
                        enabled = !controller.busy,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f),
                    ) { Text("添加自定义音效", maxLines = 1) }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (listOf("全部") + AudioCatalog.Categories.map { it.second }).forEach { label ->
                        FilterChip(
                            selected = category == label,
                            onClick = {
                                category = label
                                if (label != "角色语音") character = ""
                            },
                            label = { Text(label) },
                        )
                    }
                }
                SlidingPillSegmentedRow(
                    options = listOf("all", "custom", "mute"),
                    selected = status,
                    onSelect = { status = it },
                ) { key, _ ->
                    val label = when (key) {
                        "custom" -> if (customizedCount > 0) "已改动 ($customizedCount)" else "已改动"
                        "mute" -> if (mutedCount > 0) "已静音 ($mutedCount)" else "已静音"
                        else -> "全部"
                    }
                    Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }

                if (category == "角色语音") {
                    PickerField(
                        label = "角色",
                        options = listOf("" to "全部角色") + controller.voiceCharacters.map { it to it },
                        selected = character,
                        onSelect = { character = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                val focusManager = LocalFocusManager.current
                val keyboardController = LocalSoftwareKeyboardController.current
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("搜索音效名、#编号、角色") },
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

        if (filtered.isEmpty() && !controller.busy) {
            item {
                HintText(
                    if (status != "all") "当前筛选下没有已修改的音效，切回「全部」可浏览完整音效目录。" else "没有符合条件的音效。",
                    Modifier.padding(vertical = 14.dp),
                )
            }
        } else {
            items(filtered, key = { it.key }) { row ->
                AudioPatchRow(
                    row = row,
                    playing = controller.playingAudioKey == row.key,
                    busy = controller.busy,
                    onPreview = { controller.previewAudio(row) },
                    onReplace = { pendingAudioKey = row.key; audioPicker.launch(CpAudioMimeTypes) },
                    onToggleMute = { controller.setAudioMute(row, row.action != "mute") },
                    onEditMeta = { metaRow = row },
                    onRevert = { controller.removeAudioRule(row) },
                )
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }

    if (addCustomOpen) {
        AddCustomAudioDialog(
            onDismiss = { addCustomOpen = false },
            onPickAudio = { target, ch ->
                addCustomOpen = false
                pendingCustomTarget = target
                pendingCustomChannel = ch
                customAudioPicker.launch(CpAudioMimeTypes)
            },
            onMute = { target, ch ->
                addCustomOpen = false
                controller.addCustomAudio(targetInput = target, uri = null, channel = ch, muteOnly = true)
            },
        )
    }

    metaRow?.let { row ->
        AudioMetaDialog(
            row = row,
            onDismiss = { metaRow = null },
            onSave = { ch, vol, loop ->
                metaRow = null
                controller.updateAudioMeta(row, ch, vol, loop)
            },
        )
    }
}

@Composable
private fun AddCustomAudioDialog(
    onDismiss: () -> Unit,
    onPickAudio: (target: String, channel: String) -> Unit,
    onMute: (target: String, channel: String) -> Unit,
) {
    var target by rememberSaveable { mutableStateOf("") }
    var channel by rememberSaveable { mutableStateOf("Sfx") }
    var channelTouched by rememberSaveable { mutableStateOf(false) }

    val cleanTarget = target.trim().removePrefix("Audio:").removePrefix("audio:").trim()
    val valid = ContentPackManager.isValidAssetKey(cleanTarget)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加自定义音效") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HintText("填写音效数字 ConfigId（如 10101）或 Wwise 事件名（如 BGM_Lobby、UI_Common_Click01），用于目录未收录的新音效。")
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
                Text("通道", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ContentPackManager.AudioChannels.forEach { (value, label) ->
                        FilterChip(
                            selected = channel.equals(value, true),
                            onClick = { channel = value; channelTouched = true },
                            label = { Text(label.substringBefore(' ')) },
                        )
                    }
                }
                if (cleanTarget.isNotEmpty() && valid) {
                    HintText("将写入目标：Audio:$cleanTarget")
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
private fun AudioPatchRow(
    row: ContentPatcherController.AudioWorkspaceItem,
    playing: Boolean,
    busy: Boolean,
    onPreview: () -> Unit,
    onReplace: () -> Unit,
    onToggleMute: () -> Unit,
    onEditMeta: () -> Unit,
    onRevert: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val channelLabel = when (row.channel.lowercase()) {
        "bgm" -> "音乐"
        "voice" -> "语音"
        else -> "音效"
    }
    Row(
        modifier = Modifier.fillMaxWidth().toysPanel(ToysShape.Medium).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(row.item.label, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                HintText(
                    buildString {
                        if (row.item.id > 0) append("#${row.item.id} · ")
                        append(row.item.categoryLabel)
                        if (row.item.characterName.isNotBlank()) append(" · ${row.item.characterName}")
                    },
                )
                when (row.action) {
                    "replace" -> Badge(
                        buildString {
                            append(channelLabel)
                            if (row.volume != 1f) append(" · %.2f×".format(row.volume))
                            if (row.channel.equals("Bgm", true) && row.loop) append(" · 循环")
                        },
                    )
                    "mute" -> Badge(
                        "已静音",
                        MaterialTheme.colorScheme.errorContainer,
                        MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }

        if (row.action == "replace") {
            TextButton(onClick = onPreview, enabled = !busy || playing) {
                RollingReel(
                    targetState = playing,
                    direction = { _, p -> if (p) 1 else -1 },
                    contentAlignment = Alignment.Center,
                    label = "cp-audio-preview-btn",
                ) { isPlaying ->
                    Text(if (isPlaying) "停止" else "试听", maxLines = 1)
                }
            }
        }

        TextButton(onClick = onReplace, enabled = !busy) { Text("替换") }
        Box {
            TextButton(
                onClick = { menuOpen = true },
                enabled = !busy,
                contentPadding = PaddingValues(horizontal = 6.dp),
            ) { Text("⋯") }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(if (row.action == "mute") "取消静音" else "静音") },
                    onClick = { menuOpen = false; onToggleMute() },
                )
                if (row.action == "replace") {
                    DropdownMenuItem(
                        text = { Text("通道 / 音量设置…") },
                        onClick = { menuOpen = false; onEditMeta() },
                    )
                }
                if (row.isCustomized) {
                    DropdownMenuItem(
                        text = { Text("恢复原版") },
                        onClick = { menuOpen = false; onRevert() },
                    )
                }
            }
        }
    }
}

@Composable
private fun AudioMetaDialog(
    row: ContentPatcherController.AudioWorkspaceItem,
    onDismiss: () -> Unit,
    onSave: (channel: String, volume: Float, loop: Boolean) -> Unit,
) {
    var channel by remember(row.key) { mutableStateOf(ContentPackManager.normalizeAudioChannel(row.channel)) }
    var volume by remember(row.key) {
        mutableFloatStateOf(row.volume.coerceIn(ContentPackManager.MinAudioVolume, ContentPackManager.MaxAudioVolume))
    }
    var loop by remember(row.key) { mutableStateOf(row.loop) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("音效通道与音量") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(row.item.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("通道", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ContentPackManager.AudioChannels.forEach { (value, label) ->
                        FilterChip(
                            selected = channel.equals(value, true),
                            onClick = { channel = value },
                            label = { Text(label.substringBefore(' ')) },
                        )
                    }
                }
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
                    HintText("如需彻底无声，请使用菜单中的「静音」。")
                }
                if (channel.equals("Bgm", true)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("循环播放 BGM", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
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
private fun RulesEditorTab(
    controller: ContentPatcherController,
    folderName: String,
    doc: ContentPatchDocument,
) {
    if (doc.changes.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                "当前内容包还没有规则。请切换到「卡面皮肤」或「音效皮肤」页签添加内容。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("共 ${doc.changes.size} 条规则")
                HintText("content-packs/$folderName/content.json")
            }
            HorizontalDivider(Modifier.padding(top = 8.dp))
        }
        itemsIndexed(doc.changes) { index, rule ->
            Row(
                modifier = Modifier.fillMaxWidth().toysPanel(ToysShape.Medium).padding(10.dp),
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
                            else if (rule.target.startsWith("Audio:", true)) append(" · 静音")
                            if (rule.fullCard) append(" · 全图")
                            if (rule.channel.isNotBlank()) append(" · ").append(rule.channel)
                            rule.volume?.takeIf { it != 1f }?.let { append(" · %.2f×".format(it)) }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = rule.enabled,
                    onCheckedChange = { controller.toggleRule(folderName, index, it) },
                    enabled = !controller.busy,
                )
                TextButton(
                    onClick = { controller.deleteRule(folderName, index) },
                    enabled = !controller.busy,
                ) { Text("删") }
            }
        }
        item { Spacer(Modifier.height(12.dp)) }
    }
}
