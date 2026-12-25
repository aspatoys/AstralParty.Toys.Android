package com.hiynet.aspatoys.ui.customize

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.skinchance.SkinChanceRepository
import com.hiynet.aspatoys.ui.components.BlockedGroup
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.RefreshAction
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysFilterButton
import com.hiynet.aspatoys.ui.components.ToysFilterToggle
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysLazyList
import com.hiynet.aspatoys.ui.components.ToysLazyRow
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysRowText
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.toysShuttle
import kotlinx.coroutines.launch

/** 战损立绘：上面是模组开关，下面按角色列出皮肤；点一张皮肤去配每个血量档位的图。 */
@Composable
internal fun SkinChanceScreen(
    controller: SkinChanceController,
    loaderVersion: Int,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    onBack: () -> Unit,
    bottomInset: Dp,
) {
    LaunchedEffect(loaderVersion) { controller.enter() }
    val editing = controller.editing
    val reduced = rememberReducedMotion()
    val listState = rememberLazyListState()
    // 看完一张皮肤回来，筛选和搜索还在。
    val pages = rememberSaveableStateHolder()
    BackHandler(enabled = editing != null) { controller.close() }
    CustomizeFrame(controller, bottomInset) {
        AnimatedContent(
            targetState = editing,
            contentKey = { it?.folder },
            transitionSpec = { toysShuttle(forward = targetState != null, reduced = reduced) },
            label = "skin-pages",
        ) { skin ->
            pages.SaveableStateProvider(skin?.folder.orEmpty()) {
                if (skin == null) SkinList(controller, onOpenMarketMod, onOpenLoader, onBack, bottomInset, listState)
                else SkinEditor(controller, skin, bottomInset)
            }
        }
    }
}

@Composable
private fun SkinList(
    controller: SkinChanceController,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    onBack: () -> Unit,
    bottomInset: Dp,
    listState: LazyListState,
) {
    var hero by rememberSaveable { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var onlyConfigured by rememberSaveable { mutableStateOf(false) }
    val state = controller.state
    val mod = state?.mod
    val installed = state != null && mod?.installed == true
    val skins = if (!installed) emptyList() else state!!.skins.filter { skin ->
        (hero == 0 || skin.heroId == hero) && (!onlyConfigured || skin.configured > 0 || skin.missing > 0) &&
            (search.isBlank() || listOf(skin.name, skin.heroName, skin.folder, skin.itemId.toString()).any { it.contains(search.trim(), true) })
    }
    val headers = buildList<@Composable () -> Unit> {
        add { ToysTopBar("战损立绘", onBack = onBack) { RefreshAction(controller.busy, controller::refresh) } }
        controller.problem?.let { add { ToysGroup { ToysRow("现在改不了", subtitle = it, subtitleMaxLines = 4) } } }
        if (state != null && !installed) add {
            if (!state.loaderInstalled) BlockedGroup("还没装加载器", "战损立绘靠加载器里的模组实现。", "去加载器", onOpenLoader)
            else BlockedGroup("先装一个模组", "靠市场里的「战损立绘」模组，它本身不带图。装好后回到这里，给每张皮肤的各个血量配图。", "去安装") {
                onOpenMarketMod(SkinChanceRepository.ModId)
            }
        }
        if (installed) {
            add { SkinModGroup(controller, state!!) }
            add {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToysSearchField(search, { search = it }, "搜索角色、皮肤或编号")
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val heroes = state!!.skins.filter { it.heroId > 0 }.map { it.heroId to it.heroName }.distinct()
                        ToysFilterButton(
                            label = heroes.firstOrNull { it.first == hero }?.second ?: "全部角色",
                            description = "角色",
                            active = hero != 0,
                            items = (listOf(0 to "全部角色") + heroes).map { (id, name) -> ToysMenuItem(name, selected = id == hero) { hero = id } },
                        )
                        ToysFilterToggle("只看配过的", onlyConfigured) { onlyConfigured = it }
                    }
                    if (skins.isEmpty()) HintText("没有找到，换个条件试试。", Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }
    ToysLazyList(skins, { it.folder }, bottomInset, state = listState, headers = headers) { skin, rowModifier, onActive ->
        ToysLazyRow(rowModifier, onActive, onClick = { controller.open(skin.folder) }, enabled = !controller.busy) {
            ToysRowText(
                skin.name.ifBlank { skin.folder },
                when {
                    skin.error.isNotEmpty() -> "配置文件坏了，点开修复"
                    else -> listOf(skin.heroName.ifBlank { "未知角色" }, skinStages(skin)).filter { it.isNotEmpty() }.joinToString("，")
                },
                error = skin.error.isNotEmpty() || skin.missing > 0,
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 一张皮肤配了哪些档位，例如「70%、40% 已换图」；没配过返回空串。 */
internal fun skinStages(skin: SkinChanceRepository.Skin): String {
    if (!skin.configExists) return ""
    fun list(stages: List<SkinChanceRepository.Stage>) = stages.sortedByDescending { it.hpPercent }.joinToString("、") { "${it.hpPercent}%" }
    val ready = skin.stages.filter { !it.isOriginal && it.hasImage }
    val missing = skin.stages.filter { !it.isOriginal && !it.hasImage }
    return listOfNotNull(
        if (ready.isNotEmpty()) "${list(ready)} 已换图" else null,
        if (missing.isNotEmpty()) "${list(missing)} 缺图" else null,
    ).joinToString("，")
}

/** 模组开关和不常改的设置。 */
@Composable
private fun SkinModGroup(controller: SkinChanceController, state: SkinChanceRepository.State) {
    val mod = state.mod!!
    val root = state.root
    var advanced by rememberSaveable { mutableStateOf(false) }
    var reload by remember(root) { mutableStateOf(root.reloadSeconds.toString()) }
    var key by remember(root) { mutableStateOf(root.editKey) }
    fun save(enabled: Boolean = root.enabled, hide: Boolean = root.hideFightVideo, seconds: Int = root.reloadSeconds, editKey: String = root.editKey) =
        controller.saveRoot(SkinChanceRepository.RootOptions(enabled, hide, seconds, editKey))

    ToysGroup {
        ToysSwitchRow(
            "启用战损立绘", mod.enabled, controller::setModEnabled,
            subtitle = "配好了 ${state.configuredCount} 张皮肤，共 ${state.skins.size} 张。开关后重启游戏生效。",
            enabled = !controller.busy,
        )
        if (!state.compatible) ToysRow("模组版本太旧", subtitle = "需要 1.2.0 以上，请到市场更新「战损立绘」。")
        ToysExpandableRow("高级设置", advanced, { advanced = it }) {
            ToysSwitchRow("替换立绘", root.enabled, { save(enabled = it) }, subtitle = "关掉后模组还在，只是不换图。", enabled = !controller.busy)
            ToysSwitchRow("立绘是视频时也替换", root.hideFightVideo, { save(hide = it) }, enabled = !controller.busy)
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("几秒检查一次改动", reload, { reload = it }, Modifier.weight(1f), decimal = false,
                        error = reload.toIntOrNull()?.takeIf { it !in 1..60 }?.let { "范围 1~60" })
                    OutlinedTextField(key, { key = it }, label = { Text("局内编辑键") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                HintText("编辑键是电脑键盘上的键名，例如 F12，手机上一般用不到；写 None 停用。")
                val seconds = reload.toIntOrNull()
                if (seconds != root.reloadSeconds || key != root.editKey) {
                    ToysPillButton("保存", { save(seconds = seconds ?: 2, editKey = key) }, enabled = !controller.busy && seconds != null && seconds in 1..60)
                }
            }
        }
    }
}

@Composable
private fun SkinEditor(controller: SkinChanceController, skin: SkinChanceRepository.Skin, bottomInset: Dp) {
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
    ToysPage(bottomInset) {
        ToysTopBar(
            skin.name.ifBlank { skin.folder },
            onBack = controller::close,
            subtitle = "${skin.heroName.ifBlank { "未知角色" }}。血量降到某一档就换成那张图，回血会换回来。",
        ) {
            MoreMenu(
                listOf(ToysMenuItem("编辑 JSON", enabled = !controller.busy && skin.configExists) { rawOpen = true }),
                modifier = Modifier.offset(x = 12.dp),
            )
        }
        if (skin.error.isNotEmpty()) BlockedGroup("配置文件读不懂", "${skin.error}。常见原因是多了逗号，或者写了 // 注释。", "修复") { rawOpen = true }
        skin.stages.sortedByDescending { it.hpPercent }.forEach { stage ->
            key(stage.index) {
                StageCard(controller, skin, stage,
                    onPick = { pendingStage = stage.index; picker.launch(arrayOf("image/*")) },
                    onReset = { resetStage = stage.index },
                    onRemove = { removeStage = stage.index })
            }
        }
        if (skin.error.isEmpty()) ToysGroup {
            ToysRow("添加血量档位", subtitle = "缺图的档位会借用相邻档位的图。", enabled = !controller.busy, trailing = {}, onClick = { addOpen = true })
        }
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
        ToysAlertDialog(onDismissRequest = { addOpen = false }, title = { Text("添加血量档位") }, text = {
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
        ToysAlertDialog(onDismissRequest = { rawOpen = false }, title = { Text("编辑 config.json") }, text = {
            DialogColumn {
                HintText("原样编辑这张皮肤的配置。模组不支持 // 注释，保存前会校验 stages。")
                OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), minLines = 8)
            }
        }, confirmButton = { TextButton(onClick = { rawOpen = false; controller.saveRaw(text) }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { rawOpen = false }) { Text("取消") } })
    }
}

/** 一个血量档位：预览图、换图，位置和缩放收在「微调」里。 */
@Composable
private fun StageCard(controller: SkinChanceController, skin: SkinChanceRepository.Skin, stage: SkinChanceRepository.Stage, onPick: () -> Unit, onReset: () -> Unit, onRemove: () -> Unit) {
    var tuning by rememberSaveable(stage.index) { mutableStateOf(false) }
    var hp by remember(stage) { mutableStateOf(stage.hpPercent.toString()) }
    var scale by remember(stage) { mutableStateOf(stage.scale.toString()) }
    var ox by remember(stage) { mutableStateOf(stage.offsetX.toString()) }
    var oy by remember(stage) { mutableStateOf(stage.offsetY.toString()) }
    val enabled = !controller.busy
    ToysGroup {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val fallback = when { stage.isOriginal -> "游戏原图"; !stage.hasImage -> "缺图"; else -> "加载中" }
            AsyncPreview(if (stage.hasImage) "${skin.folder}|${stage.image}" else null, Modifier.size(width = 88.dp, height = 124.dp), fallback, reveal = true) {
                controller.previewFile(skin, stage.image)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RollingNumber("血量 ${stage.hpPercent}% 以下", style = MaterialTheme.typography.titleSmall)
                HintText(
                    when {
                        stage.isOriginal -> "用游戏原图"
                        !stage.hasImage -> "找不到图片 ${stage.image}"
                        else -> "已换图"
                    },
                    error = !stage.isOriginal && !stage.hasImage,
                )
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToysPillButton(if (stage.isOriginal) "选图片" else "换图片", onPick, enabled = enabled)
                    if (!stage.isOriginal) ToysPillButton("用原图", onReset, enabled = enabled, tonal = false)
                }
            }
        }
        ToysExpandableRow("微调", tuning, { tuning = it }, subtitle = "血量、缩放和位置") {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("血量上限 %", hp, { hp = it }, Modifier.weight(1f), decimal = false,
                        error = hp.toIntOrNull()?.takeIf { it !in 1..100 }?.let { "范围 1~100" })
                    NumberField("缩放", scale, { scale = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("右移像素", ox, { ox = it }, Modifier.weight(1f))
                    NumberField("下移像素", oy, { oy = it }, Modifier.weight(1f))
                }
                val dirty = hp != stage.hpPercent.toString() || scale != stage.scale.toString() || ox != stage.offsetX.toString() || oy != stage.offsetY.toString()
                val valid = hp.toIntOrNull() != null && scale.toDoubleOrNull() != null && ox.toDoubleOrNull() != null && oy.toDoubleOrNull() != null
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (dirty) {
                        ToysPillButton("保存", {
                            controller.updateStage(stage.index, hp.toIntOrNull(), scale.toDoubleOrNull(), ox.toDoubleOrNull(), oy.toDoubleOrNull())
                        }, enabled = enabled && valid)
                        ToysPillButton("撤销", {
                            hp = stage.hpPercent.toString(); scale = stage.scale.toString(); ox = stage.offsetX.toString(); oy = stage.offsetY.toString()
                        }, tonal = false)
                    }
                    Spacer(Modifier.weight(1f))
                    if (skin.stages.size > 1) TextButton(onRemove, enabled = enabled, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("删除这一档") }
                }
            }
        }
    }
}
