package com.hiynet.aspatoys.ui.customize

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.skinchance.SkinChanceRepository
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysPanel

@Composable
fun SkinChanceScreen(
    controller: SkinChanceController,
    loaderVersion: Int,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(loaderVersion) { controller.enter() }
    val editing = controller.editing
    BackHandler(enabled = editing != null) { controller.close() }
    Column(modifier.fillMaxSize()) {
        if (editing == null) SkinList(controller, onOpenMarketMod, onOpenLoader, onBack, Modifier.weight(1f))
        else SkinEditor(controller, editing, Modifier.weight(1f))
        CustomizeFooter(controller)
    }
}

@Composable
private fun SkinList(controller: SkinChanceController, onOpenMarketMod: (String) -> Unit, onOpenLoader: () -> Unit, onBack: (() -> Unit)?, modifier: Modifier) {
    var hero by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var onlyConfigured by rememberSaveable { mutableStateOf(false) }
    val state = controller.state
    val mod = state?.mod
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            CustomizeSubHeader(
                title = "战损立绘",
                subtitle = "按血量自动切换对局左下角自己的立绘。",
                onBack = onBack,
                busy = controller.busy,
                onRefresh = controller::refresh,
            )
        }
        controller.problem?.let { item { CustomizePanel { HintText(it) } } }
        if (state != null && !state.loaderInstalled && mod?.installed != true) item {
            CustomizePanel {
                PanelTitle("还没有安装加载器", "战损立绘靠加载器里的模组实现，要先在「模组」页安装 CesiumLoader。")
                Button(onClick = onOpenLoader) { Text("前往模组页") }
            }
        } else if (state != null && mod?.installed != true) item {
            CustomizePanel {
                PanelTitle("还没有安装战损立绘", "需要先从市场安装 TenkinMori 的「战损立绘」模组（SkinChanceMod，本身不带资源，只做前置）。")
                HintText("装好后回到这里，为每张皮肤按血量档位放图即可；改动保存后游戏里 2 秒内生效。")
                Button(onClick = { onOpenMarketMod(SkinChanceRepository.ModId) }) { Text("去市场安装") }
            }
        }
        if (state != null && mod?.installed == true) {
            item { StatusPanel(controller, state) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val heroes = state.skins.filter { it.heroId > 0 }.map { it.heroId to it.heroName }.distinct()
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                        PickerField("筛选角色", listOf(0 to "全部角色") + heroes, hero, { hero = it }, Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("只看已配置", style = MaterialTheme.typography.bodySmall)
                            Switch(onlyConfigured, { onlyConfigured = it })
                        }
                    }
                    OutlinedTextField(search, { search = it }, label = { Text("搜索角色 / 皮肤 / 编号") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            }
            val skins = state.skins.filter { skin ->
                (hero == 0 || skin.heroId == hero) && (!onlyConfigured || skin.configured > 0 || skin.missing > 0) &&
                    (search.isBlank() || listOf(skin.name, skin.heroName, skin.folder, skin.itemId.toString()).any { it.contains(search.trim(), true) })
            }
            if (skins.isEmpty()) item { HintText("没有找到匹配的皮肤。", Modifier.padding(vertical = 12.dp)) }
            items(skins, key = { it.folder }) { skin -> SkinRow(skin, !controller.busy) { controller.open(skin.folder) } }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun StatusPanel(controller: SkinChanceController, state: SkinChanceRepository.State) {
    val mod = state.mod!!
    var hide by remember(state.root) { mutableStateOf(state.root.hideFightVideo) }
    var reload by remember(state.root) { mutableStateOf(state.root.reloadSeconds.toString()) }
    var key by remember(state.root) { mutableStateOf(state.root.editKey) }
    var enabled by remember(state.root) { mutableStateOf(state.root.enabled) }
    CustomizePanel {
        Column {
            PanelTitle("战损立绘 ${mod.version.ifBlank { "" }}".trim())
            RollingReel(
                targetState = mod.enabled,
                direction = { _, to -> if (to) 1 else -1 },
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopStart,
                label = "skinchance-mod-status",
            ) { enabled ->
                HintText(if (enabled) "已启用（重启游戏后加载）" else "已停用（在 disabled_mods 里）")
            }
            val hintStyle = MaterialTheme.typography.bodySmall
            val hintColor = MaterialTheme.colorScheme.onSurfaceVariant
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已配置 ", style = hintStyle, color = hintColor)
                RollingNumber("${state.configuredCount}", style = hintStyle, color = hintColor)
                Text(" / ", style = hintStyle, color = hintColor)
                RollingNumber("${state.skins.size}", style = hintStyle, color = hintColor)
                Text(" 张皮肤", style = hintStyle, color = hintColor)
            }
        }
        if (!state.compatible) HintText("当前模组版本过旧（需要 1.2.0 及以上的「每张皮肤一个 config.json」结构），请到市场更新。", error = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { controller.setModEnabled(!mod.enabled) }, enabled = !controller.busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RollingReel(
                        targetState = mod.enabled,
                        direction = { _, to -> if (to) 1 else -1 },
                        contentAlignment = Alignment.Center,
                        label = "skinchance-mod-btn",
                    ) { enabled ->
                        Text(if (enabled) "停用" else "启用", maxLines = 1)
                    }
                    Text("模组", maxLines = 1)
                }
            }
        }
        Text("模组设置", style = MaterialTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("接管立绘", style = MaterialTheme.typography.bodyMedium); HintText("关闭后模组不再替换立绘") }
            Switch(enabled, { enabled = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("隐藏战斗视频", style = MaterialTheme.typography.bodyMedium); HintText("立绘是视频时也允许接管（模组默认开启）") }
            Switch(hide, { hide = it })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("热重载间隔（秒，1~60）", reload, { reload = it }, Modifier.weight(1f), decimal = false,
                error = reload.toIntOrNull()?.takeIf { it !in 1..60 }?.let { "范围 1~60" })
            OutlinedTextField(key, { key = it }, label = { Text("局内编辑键") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        HintText("局内编辑键是 Unity 键名（如 F12），手机上一般用不到；写 None 停用。")
        val seconds = reload.toIntOrNull()
        val dirty = hide != state.root.hideFightVideo || seconds != state.root.reloadSeconds || key != state.root.editKey || enabled != state.root.enabled
        if (dirty) Button(onClick = { controller.saveRoot(SkinChanceRepository.RootOptions(enabled, hide, seconds ?: 2, key)) },
            enabled = !controller.busy && seconds != null && seconds in 1..60) { Text("保存设置") }
    }
}

@Composable
private fun SkinRow(skin: SkinChanceRepository.Skin, enabled: Boolean, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().toysPanel(ToysShape.Medium).clickable(enabled = enabled, onClick = onOpen).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(skin.name.ifBlank { skin.folder }, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            HintText(listOfNotNull(skin.heroName.ifBlank { null } ?: "未知角色", skin.itemId.takeIf { it > 0 }?.toString(), if (!skin.folderExists) "未创建" else null).joinToString(" · "))
        }
        when {
            skin.error.isNotEmpty() -> Badge("配置损坏", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
            !skin.configExists -> Badge("未配置", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
            else -> Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                skin.stages.sortedByDescending { it.hpPercent }.forEach { stage ->
                    when {
                        stage.isOriginal -> Badge("${stage.hpPercent}% 原图", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                        stage.hasImage -> Badge("${stage.hpPercent}% 已换")
                        else -> Badge("${stage.hpPercent}% 缺图", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun SkinEditor(controller: SkinChanceController, skin: SkinChanceRepository.Skin, modifier: Modifier) {
    var pendingStage by remember { mutableStateOf<Int?>(null) }
    var resetStage by remember { mutableStateOf<Int?>(null) }
    var removeStage by remember { mutableStateOf<Int?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var rawOpen by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val index = pendingStage
        if (uri != null && index != null) controller.setStageImage(index, uri)
        pendingStage = null
    }
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = controller::close) { Text("‹ 皮肤列表") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { rawOpen = true }, enabled = !controller.busy && skin.configExists) { Text("高级：编辑 JSON") }
            }
        }
        item {
            Column {
                Text(skin.name.ifBlank { skin.folder }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                HintText("${skin.heroName.ifBlank { "未知角色" }} · ItemID ${skin.itemId} · skins/${skin.folder}")
                HintText("档位规则：取「不小于当前血量」的档位里最低的一档；回血会实时换回。缺图时依次找更完好、更残的档位。")
            }
        }
        if (skin.error.isNotEmpty()) item {
            CustomizePanel {
                HintText("这张皮肤的 config.json 读不懂（${skin.error}），常见原因是多了逗号或写了 // 注释。用「高级：编辑 JSON」修好后再改。", error = true)
            }
        }
        items(skin.stages.sortedByDescending { it.hpPercent }, key = { it.index }) { stage ->
            StageCard(controller, skin, stage,
                onPick = { pendingStage = stage.index; picker.launch(arrayOf("image/*")) },
                onReset = { resetStage = stage.index },
                onRemove = { removeStage = stage.index })
        }
        if (skin.error.isEmpty()) item { OutlinedButton(onClick = { addOpen = true }, enabled = !controller.busy, modifier = Modifier.fillMaxWidth()) { Text("添加血量档位") } }
        item { Spacer(Modifier.height(8.dp)) }
    }
    resetStage?.let { index ->
        ConfirmDialog(
            title = "恢复这一档为游戏原图？",
            lines = listOf("只会把这一档的 image 改回 \"0\"，并把缩放/偏移恢复默认。", "之前导入的图片文件不会删除，想再用可以重新选择。"),
            confirmLabel = "恢复", onConfirm = { resetStage = null; controller.resetStage(index) }, onDismiss = { resetStage = null },
        )
    }
    removeStage?.let { index ->
        ConfirmDialog(
            title = "删除这一档？", lines = listOf("这一档的阈值与设置会从配置里移除，图片文件保留。"),
            confirmLabel = "删除", danger = true, onConfirm = { removeStage = null; controller.removeStage(index) }, onDismiss = { removeStage = null },
        )
    }
    if (addOpen) {
        var hp by remember { mutableStateOf("40") }
        val value = hp.toIntOrNull()
        val valid = value != null && value in 1..100 && skin.stages.none { it.hpPercent == value }
        AlertDialog(onDismissRequest = { addOpen = false }, title = { Text("添加血量档位") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HintText("这一档管的血量上限（1~100，不能和已有档位重复）。添加后为它选一张图。")
                NumberField("血量上限 %", hp, { hp = it }, decimal = false, error = when {
                    value == null -> null
                    value !in 1..100 -> "范围 1~100"
                    skin.stages.any { it.hpPercent == value } -> "已有 $value% 档位"
                    else -> null
                })
            }
        }, confirmButton = { TextButton(onClick = { addOpen = false; controller.addStage(value!!) }, enabled = valid) { Text("添加") } },
            dismissButton = { TextButton(onClick = { addOpen = false }) { Text("取消") } })
    }
    if (rawOpen) {
        var text by remember(skin.rawJson) { mutableStateOf(skin.rawJson) }
        AlertDialog(onDismissRequest = { rawOpen = false }, title = { Text("编辑 config.json") }, text = {
            DialogColumn {
                HintText("原样编辑这张皮肤的配置。模组不支持 // 注释，保存前会校验 stages。")
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), minLines = 8)
            }
        }, confirmButton = { TextButton(onClick = { rawOpen = false; controller.saveRaw(text) }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { rawOpen = false }) { Text("取消") } })
    }
}

@Composable
private fun StageCard(controller: SkinChanceController, skin: SkinChanceRepository.Skin, stage: SkinChanceRepository.Stage, onPick: () -> Unit, onReset: () -> Unit, onRemove: () -> Unit) {
    var hp by remember(stage) { mutableStateOf(stage.hpPercent.toString()) }
    var scale by remember(stage) { mutableStateOf(stage.scale.toString()) }
    var ox by remember(stage) { mutableStateOf(stage.offsetX.toString()) }
    var oy by remember(stage) { mutableStateOf(stage.offsetY.toString()) }
    CustomizePanel {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val fallback = when { stage.isOriginal -> "游戏原图"; !stage.hasImage -> "缺图"; else -> "加载中" }
            AsyncPreview(if (stage.hasImage) "${skin.folder}|${stage.image}" else null, Modifier.size(width = 96.dp, height = 140.dp), fallback, reveal = true) {
                controller.previewFile(skin, stage.image)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RollingNumber("血量 ≤ ${stage.hpPercent}%", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                HintText(when {
                    stage.isOriginal -> "使用游戏原图"
                    !stage.hasImage -> "配置指向的图片不存在：${stage.image}"
                    else -> stage.image
                }, error = !stage.isOriginal && !stage.hasImage)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = onPick, enabled = !controller.busy, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("选择图片") }
                    if (!stage.isOriginal) TextButton(onClick = onReset, enabled = !controller.busy) { Text("恢复") }
                    if (skin.stages.size > 1) TextButton(onClick = onRemove, enabled = !controller.busy) { Text("删除") }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField("血量上限 %", hp, { hp = it }, Modifier.weight(1f), decimal = false,
                error = hp.toIntOrNull()?.takeIf { it !in 1..100 }?.let { "范围 1~100" })
            NumberField("缩放", scale, { scale = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField("右移像素", ox, { ox = it }, Modifier.weight(1f))
            NumberField("下移像素", oy, { oy = it }, Modifier.weight(1f))
        }
        val dirty = hp != stage.hpPercent.toString() || scale != stage.scale.toString() || ox != stage.offsetX.toString() || oy != stage.offsetY.toString()
        if (dirty) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { controller.updateStage(stage.index, hp.toIntOrNull(), scale.toDoubleOrNull(), ox.toDoubleOrNull(), oy.toDoubleOrNull()) },
                enabled = !controller.busy && hp.toIntOrNull() != null && scale.toDoubleOrNull() != null && ox.toDoubleOrNull() != null && oy.toDoubleOrNull() != null) { Text("保存") }
            TextButton(onClick = { hp = stage.hpPercent.toString(); scale = stage.scale.toString(); ox = stage.offsetX.toString(); oy = stage.offsetY.toString() }) { Text("撤销") }
        }
        Spacer(Modifier.width(0.dp))
    }
}
