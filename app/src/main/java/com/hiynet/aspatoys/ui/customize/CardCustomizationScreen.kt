package com.hiynet.aspatoys.ui.customize

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.RefreshAction
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysFilterButton
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberPageInsets
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.filmReveal
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.cards.CardPackageStore
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.motion.toysShuttle
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysSelected
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun CardCustomizationScreen(controller: CardCustomizationController, onBack: () -> Unit, bottomInset: Dp) {
    LaunchedEffect(Unit) { controller.enter() }
    var create by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var delete by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var replacementKey by rememberSaveable { mutableStateOf<String?>(null) }
    var replacementProfile by rememberSaveable { mutableStateOf<String?>(null) }
    var addCard by rememberSaveable { mutableStateOf(false) }
    var restore by rememberSaveable { mutableStateOf<String?>(null) }
    var restoreDefault by rememberSaveable { mutableStateOf(false) }
    var binding by rememberSaveable { mutableStateOf("") }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) controller.importZip(it) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = exportId
        if (uri != null && id != null) controller.export(id, uri)
        exportId = null
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val id = replacementProfile; val key = replacementKey
        if (uri != null && id != null && key != null) controller.replace(id, key, uri)
        replacementKey = null; replacementProfile = null
    }
    fun replace(id: String, key: String) {
        replacementProfile = id; replacementKey = key
        imagePicker.launch(arrayOf("image/*"))
    }
    val editing = controller.editing
    BackHandler(enabled = editing != null) { controller.closeEditor() }
    val reduced = rememberReducedMotion()
    val listState = rememberLazyListState()
    CustomizeFrame(controller.busy, controller.progress, controller.notice, controller::clearNotice, bottomInset, Modifier.testTag("customize.screen")) {
        AnimatedContent(
            targetState = editing,
            transitionSpec = {
                val shuttle = toysShuttle(forward = targetState != null, reduced = reduced)
                // 编辑页一关卡面列表就清空了，直接撤掉，不拿空页面做退场。
                if (targetState == null) shuttle.targetContentEnter togetherWith fadeOut(snap()) else shuttle
            },
            label = "card-pages",
        ) { shown ->
            if (shown != null) CardEditor(
                controller, shown, bottomInset,
                onReplace = { replace(shown, it) },
                onRestore = { restore = it },
                onAdd = { binding = ""; addCard = true },
                onExport = { exportId = shown; exportPicker.launch("$shown.zip") },
            )
            else ProfileList(
                controller, onBack, bottomInset, listState,
                onImport = { importPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                onCreate = { name = ""; create = true },
                onDefault = { restoreDefault = true },
                onExport = { id -> exportId = id; exportPicker.launch("$id.zip") },
                onDelete = { delete = it },
            )
        }
    }
    if (create) ToysAlertDialog(onDismissRequest = { create = false }, title = { Text("新建卡牌方案") }, text = {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("方案名称") }, singleLine = true, modifier = Modifier.testTag("cards.profile.name"))
    }, confirmButton = { TextButton(onClick = { create = false; controller.create(name) }, enabled = name.isNotBlank()) { Text("创建") } }, dismissButton = { TextButton(onClick = { create = false }) { Text("取消") } })
    delete?.let { id ->
        val inUse = controller.selected == id
        ConfirmDialog(
            title = "删除卡牌方案「${controller.profileName(id)}」？",
            lines = listOf(
                "删除这个方案在应用和游戏里的副本。",
                "其他方案和游戏原图不受影响。",
                "删除后找不回来。想留一份的话，先用菜单里的「导出 ZIP」备份。",
            ),
            footnote = if (inUse) "这个方案正在使用，要先切回游戏默认卡面，才能删除。" else null,
            confirmLabel = "删除",
            danger = true,
            onConfirm = { delete = null; controller.remove(id) },
            onDismiss = { delete = null },
        )
    }
    if (restore != null && editing != null) ConfirmDialog(
        title = "恢复这张卡的原图？",
        lines = listOf(
            "移除这个方案对这张卡的替换图片。",
            "其他卡不受影响；应用到游戏后，这张卡显示游戏原图。",
            "替换用的图片会从方案里删掉，想再用要重新选择。",
        ),
        confirmLabel = "恢复原图",
        danger = true,
        onConfirm = { val key = restore!!; restore = null; controller.restoreCard(editing, key) },
        onDismiss = { restore = null },
    )
    if (restoreDefault) ConfirmDialog(
        title = "恢复游戏默认卡面？",
        lines = listOf(
            "停用外部卡面，游戏改用内置原图。",
            "你的卡牌方案都保留，随时可以重新应用。",
            "完成后完全重启游戏生效。",
        ),
        confirmLabel = "恢复默认",
        onConfirm = { restoreDefault = false; controller.apply(CardPackageStore.GameDefault) },
        onDismiss = { restoreDefault = false },
    )
    if (addCard && editing != null) ToysAlertDialog(onDismissRequest = { addCard = false }, title = { Text("添加卡面") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("填写 Win 版使用的卡牌名称、数字 ID 或素材名，例如 UT_HandCard_10001。", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(binding, onValueChange = { binding = it }, label = { Text("卡牌名称 / ID / 素材名") }, singleLine = true)
        }
    }, confirmButton = { TextButton(onClick = { addCard = false; replace(editing, binding.trim()) }, enabled = CardPackageStore.validKey(binding.trim())) { Text("选择图片") } }, dismissButton = { TextButton(onClick = { addCard = false }) { Text("取消") } })
}

@Composable
private fun ProfileList(
    controller: CardCustomizationController,
    onBack: () -> Unit,
    bottomInset: Dp,
    listState: LazyListState,
    onImport: () -> Unit,
    onCreate: () -> Unit,
    onDefault: () -> Unit,
    onExport: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = rememberPageInsets(bottomInset).listPadding(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            ToysTopBar("旧版卡牌", onBack = onBack) {
                RefreshAction(controller.busy, controller::refresh)
                MoreMenu(
                    listOf(
                        ToysMenuItem("新建方案", enabled = !controller.busy, onClick = onCreate),
                        ToysMenuItem("导入方案 ZIP", enabled = !controller.busy, onClick = onImport),
                    ),
                    icon = R.drawable.ic_add,
                    label = "新建或导入方案",
                    modifier = Modifier.offset(x = 12.dp).testTag("cards.add"),
                )
            }
        }
        item {
            ToysGroup {
                controller.connectionProblem?.let { ToysRow("现在不能应用到游戏", subtitle = it, subtitleMaxLines = 4) }
                val isDefault = controller.selected == CardPackageStore.GameDefault
                ToysRow(
                    "游戏默认卡面",
                    subtitle = if (isDefault) "正在使用" else "切回去后，你的方案都保留。",
                    trailing = {
                        // 会改游戏里的卡面，先确认。
                        if (!isDefault) ToysPillButton(
                            "恢复", onDefault, Modifier.testTag("cards.default"),
                            enabled = !controller.busy && controller.connectionProblem == null,
                        )
                    },
                )
            }
        }
        if (controller.profiles.isEmpty() && !controller.busy) item {
            ToysGroup { ToysRow("还没有卡牌方案", subtitle = "点右上角的加号，导入 Win 版的方案，或者新建一个再换图。", subtitleMaxLines = 3) }
        }
        items(controller.profiles.chunked(2), key = { pair -> pair.first().id }) { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { profile ->
                    ProfileTile(
                        profile, controller.cover(profile.id), controller.selected == profile.id, controller.pending(profile.id), !controller.busy,
                        Modifier.weight(1f),
                        onOpen = { controller.edit(profile.id) },
                        onApply = { controller.apply(profile.id) },
                        onExport = { onExport(profile.id) },
                        onDelete = { onDelete(profile.id) },
                    )
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** 一个卡牌方案：封面、名称、应用；点封面进去换图。 */
@Composable
private fun ProfileTile(
    profile: CardPackageStore.Profile, cover: File?, selected: Boolean, pending: Boolean, enabled: Boolean, modifier: Modifier,
    onOpen: () -> Unit, onApply: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit,
) {
    Column(modifier.toysPanel().toysSelected(selected)) {
        Box(Modifier.fillMaxWidth().height(120.dp).clickable(enabled = enabled, onClickLabel = "编辑卡面", onClick = onOpen), contentAlignment = Alignment.Center) {
            CardPicture(cover, Modifier.fillMaxSize(), profile.name.take(1))
            if (selected || pending) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Badge(if (pending) "待应用" else "正在用") }
        }
        Column(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 6.dp)) {
            Text(profile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            HintText("${profile.cards} 张卡面")
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToysPillButton("应用", onApply, Modifier.testTag("cards.apply.${profile.id}"), enabled = enabled)
                Spacer(Modifier.weight(1f))
                MoreMenu(
                    listOf(
                        ToysMenuItem("编辑卡面", enabled = enabled, onClick = onOpen),
                        ToysMenuItem("导出 ZIP", enabled = enabled, onClick = onExport),
                        ToysMenuItem("删除方案", danger = true, enabled = enabled, onClick = onDelete),
                    ),
                    label = "${profile.name}的更多操作",
                )
            }
        }
    }
}

@Composable
private fun CardEditor(
    controller: CardCustomizationController, id: String, bottomInset: Dp,
    onReplace: (String) -> Unit, onRestore: (String) -> Unit, onAdd: () -> Unit, onExport: () -> Unit,
) {
    var search by rememberSaveable(id) { mutableStateOf("") }
    var category by rememberSaveable(id) { mutableStateOf(AllCards) }
    val profile = controller.profiles.firstOrNull { it.id == id }
    val categories = listOf(AllCards) + controller.editorCards.map { it.category }.distinct()
    val cards = controller.editorCards.filter { (category == AllCards || it.category == category) && (it.name.contains(search, true) || it.key.contains(search, true)) }
    val insets = rememberPageInsets(bottomInset)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(120.dp),
        modifier = Modifier.fillMaxSize().padding(bottom = insets.viewport).testTag("cards.editor.grid"),
        contentPadding = insets.listPadding(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ToysTopBar(profile?.name ?: id, onBack = controller::closeEditor, subtitle = "点一张卡换图。没换的继续用游戏原图。") {
                    MoreMenu(
                        listOf(
                            ToysMenuItem("按名称或 ID 添加", enabled = !controller.busy, onClick = onAdd),
                            ToysMenuItem("导出 ZIP", enabled = !controller.busy, onClick = onExport),
                        ),
                        modifier = Modifier.offset(x = 12.dp),
                    )
                }
                ToysPrimaryButton("应用到游戏", { controller.apply(id) }, enabled = !controller.busy)
                ToysSearchField(search, { search = it }, "搜索卡牌名称或 ID", Modifier.testTag("cards.search"))
                ToysFilterButton(category, "分类", category != AllCards, categories.map { name -> ToysMenuItem(name, selected = name == category) { category = name } })
                if (cards.isEmpty() && !controller.busy) HintText("没有找到。右上角的菜单里可以按名称或 ID 添加。")
            }
        }
        gridItems(cards, key = { it.key }) { card ->
            Column(Modifier.toysPanel(ToysShape.Medium).clickable(enabled = !controller.busy) { onReplace(card.binding) }.padding(8.dp)) {
                CardPicture(card.file, Modifier.fillMaxWidth().height(115.dp), if (card.file == null) "原图" else "")
                Text(card.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                HintText(if (card.animated) "动态卡面" else if (card.file != null) "已换图" else "原图")
                if (card.file != null) ToysPillButton("恢复原图", { onRestore(card.binding) }, enabled = !controller.busy, tonal = false)
            }
        }
    }
}

private const val AllCards = "全部"

/** 卡面预览。同一张卡换图后灰度 → 彩色自下而上显影（demo-07），列表初次显示的卡面直接彩色。 */
@Composable
private fun CardPicture(file: File?, modifier: Modifier, fallback: String) {
    val modified = file?.lastModified()
    val key = file?.let { "${it.path}|$modified" }
    val loaded by produceState<Pair<String?, androidx.compose.ui.graphics.ImageBitmap?>?>(null, file?.path, modified) {
        value = key to withContext(Dispatchers.IO) {
            file?.takeIf(File::isFile)?.let { runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(it.path, bounds)
                val sample = BitmapFactory.Options().apply { inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / 500).coerceAtLeast(1) }
                BitmapFactory.decodeFile(it.path, sample)?.asImageBitmap()
            }.getOrNull() }
        }
    }
    val bitmap = loaded?.second?.takeIf { file != null }
    val film = rememberReplaceReveal(key, loaded?.takeIf { it.second != null }?.first)
    Box(modifier.clip(ToysShape.Small).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) Image(image, contentDescription = "卡面预览", contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().filmReveal({ film.progress }, MaterialTheme.colorScheme.primary))
        else Text(fallback, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}
