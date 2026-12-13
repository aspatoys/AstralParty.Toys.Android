package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Alignment
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.resources.GameResourceMods
import com.hiynet.aspatoys.data.resources.ResourcePack
import com.hiynet.aspatoys.installer.ShizukuShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException

private class ResourceModsController(context: Context, pkg: String, scope: CoroutineScope) : CustomizeTasks(scope) {
    private val store = GameResourceMods(context, pkg)
    var packs by mutableStateOf(emptyList<ResourcePack>()); private set
    var catalogs by mutableStateOf(emptyList<String>()); private set
    var catalog by mutableStateOf<String?>(null); private set
    var active by mutableStateOf(emptySet<String>()); private set
    var problem by mutableStateOf<String?>(null); private set

    fun refresh(selected: String? = catalog) = operation("读取资源目录") { reload(selected) }

    fun importPack(uri: Uri) = operation("导入资源 MOD", "导入资源 MOD") {
        io { store.importPack(uri) }
        reload(catalog)
        notice = "已导入，可在列表中启用。"
    }

    fun toggle(id: String, enable: Boolean) {
        val selected = catalog ?: return
        operation("更新游戏资源目录", if (enable) "启用资源 MOD" else "禁用资源 MOD") {
            try {
                io { store.setEnabled(selected, id, enable, ::step) }
                notice = if (enable) "已启用，下次启动游戏时加载替换资源。" else "已禁用，下次启动游戏时加载原资源。"
            } finally { reload(selected) }
        }
    }

    /** 多选批量启用 / 禁用：已经是目标状态的跳过，其余逐个走单项启停的同一套流程。 */
    fun toggleMany(ids: Collection<String>, enable: Boolean) {
        val selected = catalog ?: return
        val todo = ids.filter { (it in active) != enable }
        if (todo.isEmpty()) { notice = if (enable) "所选资源 MOD 都已启用。" else "所选资源 MOD 都已禁用。"; return }
        operation("更新游戏资源目录", if (enable) "批量启用资源 MOD" else "批量禁用资源 MOD") {
            try {
                todo.forEachIndexed { index, id ->
                    step("（${index + 1}/${todo.size}）$id")
                    io { store.setEnabled(selected, id, enable, ::step) }
                }
                notice = (if (enable) "已启用 ${todo.size} 个，下次启动游戏时加载替换资源。" else "已禁用 ${todo.size} 个，下次启动游戏时加载原资源。")
            } finally { reload(selected) }
        }
    }

    /** 多选批量删除导入的资源 MOD（与单项删除相同：启用中的会先恢复原版）。 */
    fun deleteMany(ids: Collection<String>) {
        val todo = ids.filter { id -> packs.any { it.id == id } }
        if (todo.isEmpty()) return
        operation("删除资源 MOD", "删除 ${todo.size} 个资源 MOD") {
            try {
                todo.forEachIndexed { index, id ->
                    step("（${index + 1}/${todo.size}）$id")
                    io { store.deletePack(id, ::step) }
                }
                notice = "已删除 ${todo.size} 个。启用过的资源目录已恢复原版，下次启动游戏生效。"
            } finally { reload(catalog) }
        }
    }

    fun rename(id: String, name: String) = operation("保存名称") {
        io { store.renamePack(id, name) }
        reload(catalog)
        notice = "名称已保存。"
    }

    fun removeBundle(id: String, fileName: String) = operation("移除替换包") {
        io { store.removeBundle(id, fileName) }
        reload(catalog)
        notice = "已移除 $fileName。"
    }

    fun delete(id: String, name: String) = operation("删除资源 MOD", "删除资源 MOD「$name」") {
        try {
            io { store.deletePack(id, ::step) }
            notice = "已删除。启用过的资源目录已恢复原版，下次启动游戏生效。"
        } finally { reload(catalog) }
    }

    private suspend fun reload(preferred: String?) {
        packs = io { store.packs() }
        problem = null
        active = emptySet()
        try {
            val selection = io { store.catalogs(preferred) }
            catalogs = selection.names
            catalog = selection.selected
            selection.selected?.let { active = io { store.active(it) } }
            if (catalogs.isEmpty()) problem = "未找到热更新资源目录，请先启动所选游戏并完成资源下载。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            problem = error.message ?: "读取失败，请检查工具箱的 Shizuku 或 Root 权限后刷新。"
        }
    }
}

@Composable
internal fun ResourceModsScreen(pkg: String, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val controller = remember(pkg, scope) { ResourceModsController(context, pkg, scope) }
    LaunchedEffect(controller, ShizukuShell.permissionVersion) { controller.refresh() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(controller::importPack)
    }
    val active = controller.active
    val known = controller.packs.map { it.id }.toSet()
    var editing by remember { mutableStateOf<String?>(null) }
    // 多选：长按或点行首圆圈进入；资源目录刷新后只保留仍然存在的项。
    var pickedRaw by remember(pkg, controller.catalog) { mutableStateOf(emptySet<String>()) }
    var pendingDelete by remember(pkg, controller.catalog) { mutableStateOf<List<String>?>(null) }
    val present = known + active
    val picked = pickedRaw intersect present
    BackHandler(enabled = picked.isNotEmpty()) { pickedRaw = emptySet() }
    fun togglePick(id: String) { pickedRaw = if (id in picked) picked - id else picked + id }
    pendingDelete?.let { deletable ->
        ConfirmDialog(
            title = "删除 ${deletable.size} 个资源 MOD？",
            lines = listOf(
                "启用中的会先禁用、把游戏资源恢复成原版（会强制停止游戏）。",
                "然后删除工具箱里导入的副本和转换缓存。删除后找不回来，想再用需要重新导入。",
            ) + if (deletable.size < picked.size) listOf("所选里有 ${picked.size - deletable.size} 个不在导入库中，只能禁用，不会被删除。") else emptyList(),
            confirmLabel = "删除", danger = true,
            onConfirm = {
                pendingDelete = null
                if (controller.busy || !known.containsAll(deletable)) return@ConfirmDialog
                controller.deleteMany(deletable)
                pickedRaw = emptySet()
            },
            onDismiss = { pendingDelete = null },
        )
    }
    editing?.let { id ->
        val pack = controller.packs.firstOrNull { it.id == id }
        if (pack == null) editing = null
        else ResourcePackEditor(pack, id in active, controller, onDismiss = { editing = null })
    }
    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                CustomizeSubHeader(
                    title = "资源 MOD",
                    subtitle = "用安卓资源包替换游戏安装包或热更新缓存中的贴图。",
                    onBack = if (picked.isNotEmpty()) ({ pickedRaw = emptySet() }) else onBack,
                    busy = controller.busy,
                    onRefresh = { controller.refresh() },
                )
            }
            item {
                CustomizePanel {
                    PanelTitle("资源 MOD", pkg)
                    HintText("导入 .bundle 或资源 MOD ZIP。首次启用 Windows 包时会匹配安卓原包并转换；请先在游戏内下载对应资源。启停后重新启动游戏生效。")
                    Button(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !controller.busy) { Text("导入资源 MOD") }
                    if (controller.catalogs.size > 1) {
                        PickerField("选择游戏当前使用的资源目录", controller.catalogs.map { it to it },
                            controller.catalog, { controller.refresh(it) }, enabled = !controller.busy)
                    } else controller.catalog?.let { HintText(it) }
                    controller.problem?.let { HintText(it, error = true) }
                }
            }
            if (present.isNotEmpty()) stickyHeader(key = "selection-bar") {
                val ready = controller.catalog != null && controller.problem == null && !controller.busy
                SelectionTopBar(picked.size, onClear = { pickedRaw = emptySet() }, idle = {
                    Text("共 ${present.size} 个资源 MOD", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    HintText("长按可多选")
                }) {
                    TextButton(onClick = { controller.toggleMany(picked, true); pickedRaw = emptySet() }, enabled = ready) { Text("启用") }
                    TextButton(onClick = { controller.toggleMany(picked, false); pickedRaw = emptySet() }, enabled = ready) { Text("禁用") }
                    TextButton(onClick = { pendingDelete = picked.filter { it in known } }, enabled = !controller.busy && picked.any { it in known },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除") }
                }
            }
            items(controller.packs, key = { it.id }) { pack ->
                ResourceModRow(pack.name, "${pack.bundles.size} 个替换包", pack.id, controller, pack.id in picked, picked.isNotEmpty(),
                    onPick = { togglePick(pack.id) }, onEdit = { editing = pack.id })
            }
            // An enabled pack can still be disabled after the private import library has been cleared.
            items((active - known).sorted(), key = { it }) { id ->
                ResourceModRow("游戏目录中的资源 MOD", id, id, controller, id in picked, picked.isNotEmpty(), onPick = { togglePick(id) })
            }
        }
        CustomizeFooter(controller)
    }
}

/**
 * 一行资源 MOD。行首圆圈勾选；多选进行中时点整行也是勾选，平时长按整行进入多选。
 * 选中的行描边换主色，和顶栏态变一起提示「现在在批量模式」。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResourceModRow(
    title: String, detail: String, id: String, controller: ResourceModsController,
    picked: Boolean, selecting: Boolean, onPick: () -> Unit, onEdit: (() -> Unit)? = null,
) {
    val enabled = id in controller.active
    val ready = controller.catalog != null && controller.problem == null
    val outline by animateColorAsState(
        if (picked) MaterialTheme.colorScheme.primary else Color.Transparent, label = "resource-row-outline",
    )
    CustomizePanel(Modifier.clip(RoundedCornerShape(20.dp)).border(2.dp, outline, RoundedCornerShape(20.dp))
        .semantics { selected = picked }
        .combinedClickable(enabled = !controller.busy, onLongClick = onPick, onClick = { if (selecting) onPick() })) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            DrawnCheck(picked, Modifier.clip(CircleShape).clickable(enabled = !controller.busy, onClickLabel = "选择$title", onClick = onPick).padding(2.dp))
            Column(Modifier.weight(1f)) {
                PanelTitle(title, detail)
                if (ready) HintText(if (enabled) "已启用" else "未启用")
            }
            if (!selecting && onEdit != null) TextButton(onClick = onEdit, enabled = !controller.busy) { Text("编辑") }
            if (!selecting) OutlinedButton(onClick = { controller.toggle(id, !enabled) }, enabled = ready && !controller.busy) {
                Text(if (enabled) "禁用" else "启用")
            }
        }
    }
}

/** 编辑已导入的资源 MOD：改名、移除单个替换包、删除整个 MOD。 */
@Composable
private fun ResourcePackEditor(pack: ResourcePack, enabledHere: Boolean, controller: ResourceModsController, onDismiss: () -> Unit) {
    var name by remember(pack.id) { mutableStateOf(pack.name) }
    var confirmDelete by remember(pack.id) { mutableStateOf(false) }
    var removing by remember(pack.id) { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("编辑资源 MOD") }, text = {
        DialogColumn {
            OutlinedTextField(name, { name = it }, label = { Text("名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (name.trim() != pack.name) TextButton(onClick = { controller.rename(pack.id, name) },
                enabled = !controller.busy && name.isNotBlank()) { Text("保存名称") }
            Text("替换包（${pack.bundles.size}）", style = MaterialTheme.typography.titleSmall)
            if (enabledHere) HintText("正在当前资源目录中启用：要移除替换包，请先禁用。")
            pack.bundles.forEach { file ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(file.name, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        HintText(formatSize(file.length()))
                    }
                    if (pack.bundles.size > 1) TextButton(onClick = { removing = file.name }, enabled = !controller.busy && !enabledHere) { Text("移除") }
                }
            }
            OutlinedButton(onClick = { confirmDelete = true }, enabled = !controller.busy, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除这个资源 MOD") }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } })
    removing?.let { file ->
        ConfirmDialog(
            title = "移除 $file？",
            lines = listOf("只从工具箱导入的副本里移除这个替换包，游戏资源不受影响。", "想恢复需要重新导入整个资源 MOD。"),
            confirmLabel = "移除", danger = true,
            onConfirm = { removing = null; controller.removeBundle(pack.id, file) }, onDismiss = { removing = null },
        )
    }
    if (confirmDelete) ConfirmDialog(
        title = "删除资源 MOD「${pack.name}」？",
        lines = listOf(
            "如果它在某个资源目录中启用，会先禁用、把游戏资源恢复成原版（会强制停止游戏）。",
            "然后删除工具箱里导入的副本和转换缓存。删除后找不回来，想再用需要重新导入。",
        ),
        confirmLabel = "删除", danger = true,
        onConfirm = { confirmDelete = false; onDismiss(); controller.delete(pack.id, pack.name) },
        onDismiss = { confirmDelete = false },
    )
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
