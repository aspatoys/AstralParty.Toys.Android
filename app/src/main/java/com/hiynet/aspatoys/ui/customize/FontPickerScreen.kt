package com.hiynet.aspatoys.ui.customize

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.motion.RollingNumber
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FontPickerScreen(
    root: String,
    onOpenMarketMod: (String) -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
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
    var message by remember(root) { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(root, refresh) {
        withContext(Dispatchers.IO) { runCatching { game.current(root) } }
            .onSuccess { selection = it; titles = it.titles }.onFailure { message = it.message.orEmpty() }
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
                        faces = it.first; chinese = false; query = it.second; message = "已导入，点选字面即可应用"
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
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        CustomizeSubHeader(
            title = "游戏字体",
            subtitle = "选择游戏字体，或导入手机上的字体文件。",
            onBack = if (picked.isNotEmpty()) ({ pickedRaw = emptySet() }) else onBack,
            busy = busy || loading,
            onRefresh = { refresh++ },
        )
        LazyVerticalGrid(GridCells.Adaptive(152.dp), Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 88.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (selection?.installed == false) {
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("需要安装「手机字体（安卓）」模组", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "替换游戏字体依赖市场中的 ${GameFontPicker.ModId}；未安装时游戏保持默认字体。安装后完全重启游戏，再回到这里点选字体即可。下方可先预览本机字体。",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Button({ onOpenMarketMod(GameFontPicker.ModId) }) { Text("前往市场安装") }
                            }
                        }
                    } else if (selection?.installed == true && !selection!!.enabled) {
                        Text("字体模组当前未生效：点选字体或「跟随主题」会自动启用。", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("搜索中文名、英文名或文件名") },
                        modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (canCheckCoverage) FilterChip(chinese, { chinese = !chinese }, { Text("支持中文") })
                        FilterChip(titles, {
                            val next = !titles
                            busy = true
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { runCatching { game.setTitles(root, next) } }
                                        .onSuccess { titles = next; message = "已保存标题和数字设置" }
                                        .onFailure { message = it.message.orEmpty() }
                                } finally { busy = false }
                            }
                        }, { Text("替换标题 / 数字") }, enabled = !busy)
                    }
                    Row {
                        TextButton({ importer.launch(arrayOf("*/*")) }, enabled = canImport && !busy && !loading) { Text("导入字体") }
                        TextButton({ apply("theme") }, enabled = !busy) { Text("跟随主题") }
                        TextButton({ apply("default") }, enabled = !busy) { Text("恢复默认") }
                    }
                    if (!canImport) HintText("读取和导入字体需要 Android 10 或更高版本。")
                    else if (!canCheckCoverage) HintText("此系统无法检测中文覆盖范围，请查看字体预览。")
                    if (importedIds.isNotEmpty() && picked.isEmpty()) HintText("长按导入的字面可多选删除。")
                    if (busy || loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (message.isNotBlank()) Text(message, style = MaterialTheme.typography.bodySmall)
                    if (visible.isEmpty() && !loading) Text("没有匹配的字面，可调整关键词或中文筛选。")
                }
            }
            stickyHeader(key = "selection-bar") {
                SelectionTopBar(picked.size, onClear = { pickedRaw = emptySet() }, idle = {
                    Text("当前配置 · ${selection?.label ?: "未读取"}", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall)
                    Text("　显示 ", style = MaterialTheme.typography.bodySmall)
                    RollingNumber("${visible.size}", style = MaterialTheme.typography.bodySmall)
                    Text(" 个字面", style = MaterialTheme.typography.bodySmall)
                }) {
                    TextButton({
                        pendingDelete = picked.map { it.substringBeforeLast('#') }.distinct()
                    }, enabled = !busy && !loading && picked.isNotEmpty(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除导入") }
                }
            }
            items(visible, key = { it.id }) { face ->
                val isPicked = face.id in picked
                val outline by animateColorAsState(if (isPicked) MaterialTheme.colorScheme.primary else Color.Transparent, label = "font-outline")
                Card(Modifier.fillMaxWidth().semantics { if (face.imported) selected = isPicked }.clip(CardDefaults.shape).border(2.dp, outline, CardDefaults.shape).combinedClickable(
                    enabled = !busy && !loading,
                    onLongClick = if (face.imported) ({ togglePick(face.id) }) else null,
                    onClick = { if (picked.isNotEmpty()) { if (face.imported) togglePick(face.id) } else apply("manual", face) },
                )) {
                    Box(Modifier.fillMaxWidth()) {
                    if (picked.isNotEmpty() && face.imported) DrawnCheck(isPicked, Modifier.align(Alignment.TopEnd).padding(8.dp))
                    Column(Modifier.padding(12.dp)) {
                        val family = remember(face) { FontFamily(face.preview) }
                        Text("星引擎Party", fontFamily = family, fontSize = 22.sp)
                        Text("星币 ×3 · Lv.12", fontFamily = family)
                        Spacer(Modifier.height(8.dp))
                        Text(face.name, style = MaterialTheme.typography.labelLarge)
                        Text(listOfNotNull(if (selection?.id == face.id) "已选" else null,
                            if (face.imported) "已导入" else null, if (canCheckCoverage && !face.chinese) "中文需回退" else null, "字重 ${face.font.style.weight}",
                            "字面 ${face.font.ttcIndex}").joinToString(" · "), style = MaterialTheme.typography.labelSmall)
                    }
                    }
                }
            }
        }
    }
}
