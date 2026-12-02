package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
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
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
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
internal fun ResourceModsScreen(pkg: String, tabs: @Composable () -> Unit, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val controller = remember(pkg, scope) { ResourceModsController(context, pkg, scope) }
    LaunchedEffect(controller, ShizukuShell.permissionVersion) { controller.refresh() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(controller::importPack)
    }
    val active = controller.active
    val known = controller.packs.map { it.id }.toSet()
    Column(modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { ToysPageHeading("自定义", "用安卓资源包替换游戏安装包或热更新缓存中的贴图。") }
            item { CustomizeTabRow(tabs, controller.busy) { controller.refresh() } }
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
            items(controller.packs, key = { it.id }) { pack ->
                ResourceModRow(pack.name, "${pack.bundles.size} 个替换包", pack.id, controller)
            }
            // An enabled pack can still be disabled after the private import library has been cleared.
            items((active - known).sorted(), key = { it }) { id ->
                ResourceModRow("游戏目录中的资源 MOD", id, id, controller)
            }
        }
        CustomizeFooter(controller)
    }
}

@Composable
private fun ResourceModRow(title: String, detail: String, id: String, controller: ResourceModsController) {
    val enabled = id in controller.active
    val ready = controller.catalog != null && controller.problem == null
    CustomizePanel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                PanelTitle(title, detail)
                if (ready) HintText(if (enabled) "已启用" else "未启用")
            }
            OutlinedButton(onClick = { controller.toggle(id, !enabled) }, enabled = ready && !controller.busy) {
                Text(if (enabled) "禁用" else "启用")
            }
        }
    }
}
