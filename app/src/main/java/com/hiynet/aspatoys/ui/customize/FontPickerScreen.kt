package com.hiynet.aspatoys.ui.customize

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.ui.components.BlockedGroup
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.ToysChoiceRow
import com.hiynet.aspatoys.ui.components.ToysFilterToggle
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberPageInsets
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysSelected
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 游戏字体：默认、跟随手机，或者从手机里的字体中挑一种。 */
@Composable
internal fun FontPickerScreen(
    root: String,
    onOpenMarketMod: (String) -> Unit,
    onBack: () -> Unit,
    bottomInset: Dp,
) {
    val context = LocalContext.current.applicationContext
    val catalog = remember { PhoneFonts(context) }
    val game = remember { GameFontPicker(context) }
    val scope = rememberCoroutineScope()
    var faces by remember { mutableStateOf(emptyList<PhoneFace>()) }
    var query by rememberSaveable { mutableStateOf("") }
    val canImport = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val canCheckCoverage = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var chinese by rememberSaveable { mutableStateOf(canCheckCoverage) }
    var titles by rememberSaveable(root) { mutableStateOf(true) }
    var selection by remember(root) { mutableStateOf<GameFontPicker.Selection?>(null) }
    var message by remember(root) { mutableStateOf<String?>(null) }
    /** 读不到游戏里的字体设置的原因，例如没授权。 */
    var problem by remember(root) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(root, refresh) {
        withContext(Dispatchers.IO) { runCatching { game.current(root) } }
            .onSuccess { selection = it; titles = it.titles; problem = null }.onFailure { problem = it.message ?: "读取失败。" }
    }
    LaunchedEffect(catalog, refresh) {
        loading = true
        withContext(Dispatchers.IO) { runCatching { catalog.catalog() } }
            .onSuccess { faces = it }.onFailure { message = "读取字体失败：${it.message}" }
        loading = false
    }
    fun apply(mode: String, face: PhoneFace? = null) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { runCatching { game.apply(root, mode, face, titles) } }
                    .onSuccess {
                        selection = GameFontPicker.Selection(face?.name ?: if (mode == "theme") "跟随手机主题" else "游戏默认",
                            face?.id ?: mode, titles, installed = selection?.installed ?: true, enabled = mode != "default")
                        message = it
                    }.onFailure {
                        message = if (it.message == GameFontPicker.NotInstalled) it.message.orEmpty() else "应用失败：${it.message}"
                    }
            } finally { busy = false }
        }
    }
    fun saveTitles(next: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { runCatching { game.setTitles(root, next) } }
                    .onSuccess { titles = next }
                    .onFailure { message = it.message.orEmpty() }
            } finally { busy = false }
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { runCatching {
                        val source = catalog.importFile(uri)
                        val list = catalog.catalog()
                        check(list.any { it.id.startsWith("$source#") }) { "无法读取导入的字面" }
                        list to list.first { it.id.startsWith("$source#") }.name
                    } }.onSuccess {
                        faces = it.first; chinese = false; query = it.second; message = "已导入，点一下就能应用。"
                    }.onFailure { message = "导入失败：${it.message}" }
                } finally { busy = false }
            }
        }
    }
    // 多选只针对导入的字面（系统字体删不掉）；批量操作是删除导入的字体文件。
    var pickedRaw by remember { mutableStateOf(emptySet<String>()) }
    var pendingDelete by remember(root) { mutableStateOf<List<String>?>(null) }
    val importedIds = remember(faces) { faces.filter { it.imported }.map { it.id }.toSet() }
    val picked = pickedRaw intersect importedIds
    BackHandler(enabled = picked.isNotEmpty()) { pickedRaw = emptySet() }
    fun togglePick(id: String) { pickedRaw = if (id in picked) picked - id else picked + id }
    pendingDelete?.let { sources ->
        ConfirmDialog(
            title = "删除 ${sources.size} 个导入的字体文件？",
            lines = listOf(
                "只从工具箱里删掉导入的副本；同一个 TTC 文件里的其他字面会一起移除。",
                "已经应用到游戏的字体在字体模组里另有一份，不受影响。想再用需要重新导入。",
            ),
            confirmLabel = "删除", danger = true,
            onConfirm = {
                pendingDelete = null
                if (busy || loading) return@ConfirmDialog
                pickedRaw = emptySet()
                busy = true
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { runCatching { catalog.deleteImports(sources); catalog.catalog() } }
                            .onSuccess { faces = it; message = "已删除 ${sources.size} 个导入的字体文件" }
                            .onFailure {
                                message = "删除失败：${it.message}"
                                refresh++
                            }
                    } finally { busy = false }
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
    val visible = remember(faces, query, chinese) {
        faces.filter { (!chinese || it.chinese) && (it.aliases.contains(query.trim(), true) || it.name.contains(query.trim(), true)) }
    }
    val current = selection
    val usable = !busy && current?.installed == true
    val insets = rememberPageInsets(bottomInset)
    CustomizeFrame(busy || loading, if (loading) "正在读取字体" else "正在处理", message, { message = null }, bottomInset) {
        Column(Modifier.fillMaxSize().padding(bottom = insets.viewport)) {
            // 多选时批量操作钉在最上面，滚动到哪里都点得到。
            MotionExpandable(picked.isNotEmpty()) {
                SelectionTopBar(picked.size, onClear = { pickedRaw = emptySet() }, Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
                    TextButton(
                        { pendingDelete = picked.map { it.substringBeforeLast('#') }.distinct() },
                        enabled = !busy && !loading,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) { Text("删除") }
                }
            }
            LazyVerticalGrid(
                GridCells.Adaptive(152.dp),
                Modifier.weight(1f),
                contentPadding = insets.listPadding(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        ToysTopBar("游戏字体", onBack = onBack) {
                            MoreMenu(
                                listOf(
                                    ToysMenuItem("导入字体文件", enabled = canImport && !busy && !loading) { importer.launch(arrayOf("*/*")) },
                                    ToysMenuItem("重新读取", enabled = !busy && !loading) { refresh++ },
                                ),
                                modifier = Modifier.offset(x = 12.dp),
                            )
                        }
                        problem?.let { ToysGroup { ToysRow("现在改不了", subtitle = it, subtitleMaxLines = 4) } }
                        if (current?.installed == false) BlockedGroup(
                            "先装一个模组",
                            "换字体靠市场里的「手机字体（安卓）」。装好并重启游戏后，回到这里点一种字体。现在可以先看看预览。",
                            "去安装",
                        ) { onOpenMarketMod(GameFontPicker.ModId) }
                        ToysGroup {
                            ToysChoiceRow("游戏默认", current?.id == "default", { apply("default") }, enabled = usable)
                            ToysChoiceRow("跟随手机字体", current?.id == "theme", { apply("theme") }, subtitle = "用手机主题里正在用的字体。", enabled = usable)
                            if (current != null && current.id != "default" && current.id != "theme") {
                                ToysChoiceRow(current.label, true, {}, key = "current", subtitle = "从下面选的")
                            }
                            ToysSwitchRow("标题和数字也换", titles, ::saveTitles, enabled = !busy)
                        }
                        ToysSearchField(query, { query = it }, "搜索字体")
                        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            HintText(
                                when {
                                    !canImport -> "读取和导入字体需要 Android 10 以上。"
                                    loading -> "正在读取…"
                                    visible.isEmpty() -> "没有找到，换个词试试。"
                                    importedIds.isNotEmpty() -> "${visible.size} 种，长按导入的可以删除"
                                    else -> "${visible.size} 种"
                                },
                                Modifier.weight(1f),
                            )
                            if (canCheckCoverage) ToysFilterToggle("只看支持中文的", chinese) { chinese = it }
                        }
                    }
                }
                items(visible, key = { it.id }) { face ->
                    FontCard(
                        face = face,
                        chosen = current?.id == face.id,
                        picked = face.id in picked,
                        selecting = picked.isNotEmpty(),
                        enabled = !busy && !loading,
                        coverageKnown = canCheckCoverage,
                        onPick = { togglePick(face.id) },
                        onApply = { apply("manual", face) },
                    )
                }
            }
        }
    }
}

/** 一种字体的样张。点一下应用；长按导入的字体进入多选。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FontCard(
    face: PhoneFace,
    chosen: Boolean,
    picked: Boolean,
    selecting: Boolean,
    enabled: Boolean,
    coverageKnown: Boolean,
    onPick: () -> Unit,
    onApply: () -> Unit,
) {
    val family = remember(face) { FontFamily(face.preview) }
    Box(
        Modifier
            .fillMaxWidth()
            .toysPanel()
            .toysSelected(chosen || picked)
            .semantics { selected = chosen || picked }
            .combinedClickable(
                enabled = enabled,
                onLongClick = if (face.imported) onPick else null,
                onClick = { if (!selecting) onApply() else if (face.imported) onPick() },
            ),
    ) {
        if (selecting && face.imported) DrawnCheck(picked, Modifier.align(Alignment.TopEnd).padding(10.dp))
        Column(Modifier.padding(14.dp)) {
            Text("星引擎Party", fontFamily = family, fontSize = 22.sp, maxLines = 1)
            Text("星币 ×3  Lv.12", fontFamily = family, maxLines = 1)
            Spacer(Modifier.height(10.dp))
            Text(face.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            HintText(
                listOfNotNull(
                    "正在用".takeIf { chosen },
                    "自己导入的".takeIf { face.imported },
                    "没有中文".takeIf { coverageKnown && !face.chinese },
                    "字重 ${face.font.style.weight}",
                ).joinToString("，"),
            )
        }
    }
}
