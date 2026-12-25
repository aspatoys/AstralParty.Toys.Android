package com.hiynet.aspatoys.ui.customize

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.BlockedRow
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.RefreshAction
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysRowText
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.characters.CharacterBinding
import com.hiynet.aspatoys.data.characters.CharacterLayout
import com.hiynet.aspatoys.data.characters.CharacterManifest
import com.hiynet.aspatoys.data.characters.CharacterSkinFormat
import com.hiynet.aspatoys.data.characters.CharacterSkins
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.toysShuttle
import com.hiynet.aspatoys.ui.theme.ToysShape
import kotlinx.coroutines.launch

private val ZipTypes = arrayOf("application/zip", "application/octet-stream", "*/*")

private data class CharacterPage(val schemeId: String?, val manifest: CharacterManifest?) {
    val depth get() = if (manifest != null) 2 else if (schemeId != null) 1 else 0
    val key get() = "$depth:${schemeId.orEmpty()}:${manifest?.id.orEmpty()}"
}

/** 旧版角色：方案 → 方案里的人物 → 自定义皮肤包，三层页面。 */
@Composable
internal fun CharacterScreen(controller: CharacterController, onBack: () -> Unit, bottomInset: Dp) {
    LaunchedEffect(Unit) { controller.enter() }
    val schemeId = controller.openScheme
    val packageId = controller.openPackage
    BackHandler(enabled = schemeId != null || packageId != null) {
        if (packageId != null) controller.showPackage(null) else controller.showScheme(null)
    }
    val pages = rememberSaveableStateHolder()
    val reduced = rememberReducedMotion()
    CustomizeFrame(controller, bottomInset) {
        AnimatedContent(
            targetState = CharacterPage(schemeId, controller.manifest(packageId)),
            contentKey = { it.key },
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { toysShuttle(forward = targetState.depth > initialState.depth, reduced = reduced) },
            label = "character-pages",
        ) { page ->
            pages.SaveableStateProvider(page.key) {
                when {
                    page.manifest != null -> PackageEditor(controller, page.manifest, bottomInset)
                    page.schemeId != null -> SchemeDetail(controller, page.schemeId, bottomInset)
                    else -> SchemeList(controller, onBack, bottomInset)
                }
            }
        }
    }
}

// ====================================================================== 方案列表

@Composable
private fun SchemeList(controller: CharacterController, onBack: () -> Unit, bottomInset: Dp) {
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var metaId by rememberSaveable { mutableStateOf<String?>(null) }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) controller.importScheme(it) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = exportId; if (uri != null && id != null) controller.exportScheme(id, uri); exportId = null
    }
    val settings = controller.settings
    ToysPage(bottomInset) {
        ToysTopBar("旧版角色", onBack = onBack) {
            RefreshAction(controller.busy, controller::refresh)
            val usable = !controller.busy && settings != null
            MoreMenu(
                listOf(
                    ToysMenuItem("新建方案", enabled = usable) { createOpen = true },
                    ToysMenuItem("导入方案 ZIP", enabled = usable) { importPicker.launch(ZipTypes) },
                ),
                icon = R.drawable.ic_add,
                label = "新建或导入方案",
                modifier = Modifier.offset(x = 12.dp),
            )
        }
        controller.problem?.let { ToysGroup { ToysRow("现在改不了", subtitle = it, subtitleMaxLines = 4) } }
        if (settings != null) {
            RuntimeGroup(controller, settings)
            ToysGroup(title = "方案，同时只能启用一个") {
                if (controller.schemes.isEmpty()) ToysRow("还没有方案", subtitle = "点右上角的加号新建，或导入 Win 版的方案。")
                controller.schemes.forEach { profile ->
                    SchemeRow(controller, profile, settings.activeSchemeId == profile.id,
                        onMeta = { metaId = profile.id },
                        onExport = { exportId = profile.id; exportPicker.launch("${profile.id}.zip") },
                        onDelete = { deleteId = profile.id })
                }
            }
        }
    }
    if (createOpen) {
        var name by remember { mutableStateOf("") }
        ToysAlertDialog(onDismissRequest = { createOpen = false }, title = { Text("新建角色方案") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("方案名称") }, singleLine = true)
                HintText("先给搭配起个名字，之后再添加人物皮肤")
            }
        }, confirmButton = { TextButton(onClick = { createOpen = false; controller.createScheme(name) }, enabled = name.isNotBlank()) { Text("创建") } },
            dismissButton = { TextButton(onClick = { createOpen = false }) { Text("取消") } })
    }
    metaId?.let { id -> controller.scheme(id)?.let { s -> SchemeMetaDialog(s.name, s.author, s.description, { metaId = null }) { n, a, d -> metaId = null; controller.updateSchemeMeta(id, n, a, d) } } }
    deleteId?.let { id ->
        ConfirmDialog(
            title = "删除角色方案「${controller.schemeName(id)}」？",
            lines = listOf("方案会移到方案目录的 .deleted 文件夹。", "方案用到的自定义皮肤包会保留。"),
            footnote = if (settings?.activeSchemeId == id) "这是已启用的方案，删除后重启游戏生效" else null,
            confirmLabel = "删除", danger = true, onConfirm = { deleteId = null; controller.deleteScheme(id) }, onDismiss = { deleteId = null },
        )
    }
}

/** 角色皮肤模组的状态：缺了就装，旧了就更新。 */
@Composable
private fun RuntimeGroup(controller: CharacterController, settings: CharacterSkins.Settings) {
    val mod = settings.mod
    val enabled = !controller.busy
    val status = settings.status
    ToysGroup {
        when {
            !controller.runtimeBundled -> ToysRow("用不了角色皮肤", subtitle = "这个安装包里没有角色皮肤模组，请更新应用。")
            controller.updateRequired -> BlockedRow(
                if (mod.installed) "角色皮肤模组有新版本" else "还没装角色皮肤模组",
                if (mod.installed) "现在是 ${mod.version}，可更新到 ${controller.bundledVersion}。" else "应用里自带一份，装上后方案才会生效。",
                if (mod.installed) "更新" else "安装", controller::installRuntime, enabled,
            )
            else -> ToysRow("角色皮肤模组", subtitle = if (mod.enabled) "已启用" else "已停用，启用任意方案会一起打开。", value = mod.version)
        }
        if (status != null && status.state == "Failed") ToysRow(
            "上次在游戏里没换成",
            subtitle = status.error.ifEmpty { status.warnings.take(3).joinToString("；") }.ifEmpty { "没有更多信息。" },
            subtitleMaxLines = 5,
        ) else if (status != null && status.warnings.isNotEmpty()) ToysRow(
            "上次在游戏里有警告", subtitle = status.warnings.take(3).joinToString("；"), subtitleMaxLines = 5,
        )
    }
}

@Composable
private fun ToysGroupScope.SchemeRow(
    controller: CharacterController, profile: CharacterSkins.SchemeProfile, active: Boolean,
    onMeta: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit,
) {
    val scheme = profile.scheme
    val enabled = !controller.busy
    ToysRow(
        title = scheme?.name?.ifBlank { null } ?: "未命名方案",
        key = profile.id,
        subtitle = when {
            profile.error != null -> profile.error
            scheme == null || scheme.rules.isEmpty() -> "还没有人物"
            else -> scheme.rules.take(4).joinToString("、") { controller.catalog.heroName(it.heroId) } + if (scheme.rules.size > 4) " 等 ${scheme.rules.size} 个人物" else ""
        },
        enabled = enabled,
        onClick = { if (scheme != null) controller.showScheme(profile.id) },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = active,
                    onCheckedChange = { if (it) controller.activate(profile.id) else controller.deactivate() },
                    enabled = enabled && profile.error == null,
                    modifier = Modifier.semantics { contentDescription = "启用这个方案" },
                )
                MoreMenu(
                    listOfNotNull(
                        if (scheme != null) ToysMenuItem("改名称和简介", enabled = enabled, onClick = onMeta) else null,
                        if (scheme != null) ToysMenuItem("导出 ZIP", enabled = enabled, onClick = onExport) else null,
                        ToysMenuItem("删除方案", danger = true, enabled = enabled, onClick = onDelete),
                    ),
                )
            }
        },
    )
}

@Composable
private fun SchemeMetaDialog(name0: String, author0: String, desc0: String, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var author by remember { mutableStateOf(author0) }
    var desc by remember { mutableStateOf(desc0) }
    ToysAlertDialog(onDismissRequest = onDismiss, title = { Text("编辑方案信息") }, text = {
        DialogColumn {
            OutlinedTextField(name, { name = it }, label = { Text("方案名称") }, singleLine = true)
            OutlinedTextField(author, { author = it }, label = { Text("作者") }, singleLine = true)
            OutlinedTextField(desc, { desc = it }, label = { Text("简介") }, minLines = 2)
        }
    }, confirmButton = { TextButton(onClick = { onSave(name, author, desc) }, enabled = name.isNotBlank()) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

// ====================================================================== 方案详情

@Composable
private fun SchemeDetail(controller: CharacterController, schemeId: String, bottomInset: Dp) {
    val scheme = controller.scheme(schemeId)
    var ruleDialog by remember { mutableStateOf<CharacterBinding?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var removeRule by remember { mutableStateOf<CharacterBinding?>(null) }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) controller.importPackage(schemeId, it) }
    val active = controller.settings?.activeSchemeId == schemeId
    val enabled = !controller.busy
    ToysPage(bottomInset) {
        ToysTopBar(scheme?.name?.ifBlank { null } ?: "未命名方案", onBack = { controller.showScheme(null) }, subtitle = scheme?.description) {
            MoreMenu(
                listOf(
                    ToysMenuItem("添加人物皮肤", enabled = enabled && scheme != null) { addOpen = true },
                    ToysMenuItem("导入皮肤包 ZIP", enabled = enabled && scheme != null) { importPicker.launch(ZipTypes) },
                ),
                icon = R.drawable.ic_add,
                label = "添加人物皮肤",
                modifier = Modifier.offset(x = 12.dp),
            )
        }
        if (scheme == null) {
            ToysGroup { ToysRow("方案读不出来", subtitle = "返回后点「刷新」再试。") }
            return@ToysPage
        }
        ToysGroup {
            ToysSwitchRow(
                "启用这个方案", active, { if (it) controller.activate(schemeId) else controller.deactivate() },
                subtitle = "改动要完全重启游戏才生效。", enabled = enabled,
            )
        }
        ToysGroup(title = "人物") {
            if (scheme.rules.isEmpty()) ToysRow("还没有人物", subtitle = "点右上角的加号，选一个人物和要换的外观。")
            scheme.rules.forEach { rule ->
                RuleRow(controller, rule, onEdit = { ruleDialog = rule }, onOpenPackage = { controller.showPackage(rule.customPackageId) }, onRemove = { removeRule = rule })
            }
        }
    }
    if (addOpen) RuleDialog(controller, schemeId, null) { addOpen = false }
    ruleDialog?.let { rule -> RuleDialog(controller, schemeId, rule) { ruleDialog = null } }
    removeRule?.let { rule ->
        ConfirmDialog(
            title = "移除「${controller.catalog.heroName(rule.heroId)}」？",
            lines = listOf("只删掉方案里的这一条配置", "用到的人物皮肤包不会被删除，以后还能再加回来"),
            footnote = if (active) "这个方案正在启用，完全退出并重启游戏后生效" else null,
            confirmLabel = "移除", danger = true, onConfirm = { removeRule = null; controller.removeRule(schemeId, rule.id) }, onDismiss = { removeRule = null },
        )
    }
}

@Composable
private fun RuleRow(controller: CharacterController, rule: CharacterBinding, onEdit: () -> Unit, onOpenPackage: () -> Unit, onRemove: () -> Unit) {
    val cat = controller.catalog
    val manifest = controller.manifest(rule.customPackageId)
    val pkgError = rule.customPackageId.takeIf { it.isNotEmpty() }?.let { id -> controller.packages[id]?.error ?: if (controller.packages[id] == null) "找不到皮肤包" else null }
    val enabled = !controller.busy
    Row(
        Modifier.fillMaxWidth().clip(ToysShape.Medium).clickable(enabled = enabled, onClick = if (manifest != null) onOpenPackage else onEdit).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val thumb = manifest?.let { controller.thumbnail(it) }
        AsyncPreview(thumb?.let { "${manifest.id}|$it" }, Modifier.size(52.dp), cat.heroName(rule.heroId).take(2), ContentScale.Crop) {
            thumb?.let { controller.packageImage(manifest.id, it) }
        }
        val source = when {
            rule.customPackageId.isNotEmpty() && rule.officialSourceSkinItemId != 0 -> "自定义加「${cat.skinLabel(rule.officialSourceSkinItemId)}」"
            rule.customPackageId.isNotEmpty() -> "「${manifest?.name ?: rule.customPackageId}」"
            else -> "「${cat.skinLabel(rule.officialSourceSkinItemId)}」"
        }
        val target = if (rule.targetSkinItemId == 0) "全部皮肤" else "「${cat.skinLabel(rule.targetSkinItemId)}」"
        ToysRowText(cat.heroName(rule.heroId), pkgError ?: "${target}换成$source", error = pkgError != null)
        MoreMenu(
            listOfNotNull(
                if (manifest != null) ToysMenuItem("编辑皮肤包", enabled = enabled, onClick = onOpenPackage) else null,
                ToysMenuItem("改人物和来源", enabled = enabled, onClick = onEdit),
                ToysMenuItem("移除", danger = true, enabled = enabled, onClick = onRemove),
            ),
            label = "修改${cat.heroName(rule.heroId)}",
        )
    }
}

/** 添加 / 修改人物皮肤：选人物 → 选要替换的外观 → 选资源来源。 */
@Composable
private fun RuleDialog(controller: CharacterController, schemeId: String, rule: CharacterBinding?, onDismiss: () -> Unit) {
    val cat = controller.catalog
    var hero by remember { mutableIntStateOf(rule?.heroId ?: cat.heroes.firstOrNull()?.id ?: 0) }
    var target by remember { mutableIntStateOf(rule?.targetSkinItemId ?: 0) }
    var source by remember {
        mutableStateOf(when {
            rule == null -> CharacterController.Source.OFFICIAL
            rule.customPackageId.isNotEmpty() && rule.officialSourceSkinItemId != 0 -> CharacterController.Source.BOTH
            rule.customPackageId.isNotEmpty() -> CharacterController.Source.CUSTOM
            else -> CharacterController.Source.OFFICIAL
        })
    }
    var official by remember { mutableIntStateOf(rule?.officialSourceSkinItemId ?: 0) }
    var pkg by remember { mutableStateOf(rule?.customPackageId ?: "") }
    val skins = cat.skinsOf(hero)
    val heroPackages = controller.packages.values.mapNotNull { it.manifest }.filter { it.heroId == hero }
    val scheme = controller.scheme(schemeId)
    val duplicate = scheme?.rules?.any { it.id != rule?.id && it.heroId == hero && it.targetSkinItemId == target } == true
    val needsOfficial = source != CharacterController.Source.CUSTOM
    val valid = hero > 0 && !duplicate && (!needsOfficial || official != 0)
    ToysAlertDialog(onDismissRequest = onDismiss, title = { Text(if (rule == null) "添加人物皮肤" else "编辑人物皮肤") }, text = {
        DialogColumn {
            PickerField("选人物", cat.heroes.map { it.id to it.name.ifBlank { "角色 ${it.id}" } }, hero, {
                if (it != hero) { hero = it; target = 0; official = 0; pkg = "" }
            })
            PickerField("替换范围", listOf(0 to "这个人物的全部原皮肤") + skins.map { it.itemId to it.name }, target, { target = it })
            if (duplicate) HintText("这个人物的同一款原皮肤已经配置过了，请编辑原来那一条。", error = true)
            Text("选外观", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CharacterController.Source.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { source = option }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(source == option, { source = option })
                    Column {
                        Text(option.label, style = MaterialTheme.typography.bodyMedium)
                        HintText(when (option) {
                            CharacterController.Source.OFFICIAL -> "换成这个人物的另一款官方皮肤，不需要任何图片"
                            CharacterController.Source.CUSTOM -> "使用自定义皮肤包；包里没给的部分沿用游戏原版"
                            CharacterController.Source.BOTH -> "以一款官方皮肤为基础，再用皮肤包覆盖部分素材"
                        })
                    }
                }
            }
            if (needsOfficial) PickerField("官方皮肤", skins.map { it.itemId to it.name }, official, { official = it })
            if (source != CharacterController.Source.OFFICIAL) {
                PickerField("自定义皮肤包", listOf("" to "新的自定义皮肤包") + heroPackages.map { it.id to it.name.ifBlank { it.id } }, pkg, { pkg = it })
                if (pkg.isEmpty()) HintText("保存后会新建一个空的皮肤包并打开编辑，在里面替换图片、动画与文案。")
            }
        }
    }, confirmButton = {
        TextButton(onClick = {
            onDismiss()
            controller.saveRule(schemeId, rule?.id, hero, target, source, if (needsOfficial) official else 0, pkg.ifEmpty { null })
        }, enabled = valid && !controller.busy) { Text(if (rule == null && source != CharacterController.Source.OFFICIAL && pkg.isEmpty()) "下一步：创建皮肤包" else if (rule == null) "添加到方案" else "保存") }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}

// ====================================================================== 皮肤包编辑

@Composable
private fun PackageEditor(controller: CharacterController, manifest: CharacterManifest, bottomInset: Dp) {
    var tab by rememberSaveable { mutableStateOf("图片") }
    var pendingSlot by remember { mutableStateOf<String?>(null) }
    var framesAction by remember { mutableStateOf<String?>(null) }
    var framesUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var metaOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var pendingFramesAction by remember { mutableStateOf<String?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val slot = pendingSlot; if (uri != null && slot != null) controller.setImage(manifest.id, slot, uri); pendingSlot = null
    }
    val framesPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) { framesUris = uris; framesAction = pendingFramesAction }
        pendingFramesAction = null
    }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { if (it != null) controller.exportPackage(manifest.id, it) }
    val cat = controller.catalog
    ToysPage(bottomInset) {
        ToysTopBar(
            manifest.name.ifBlank { manifest.id },
            onBack = { controller.showPackage(null) },
            subtitle = "${cat.heroName(manifest.heroId)}，${cat.skinLabel(manifest.skinItemId)}。没换的部分用游戏原版，改动要重启游戏才生效。",
        ) {
            MoreMenu(
                listOf(
                    ToysMenuItem("改名称和简介", enabled = !controller.busy) { metaOpen = true },
                    ToysMenuItem("导出 ZIP", enabled = !controller.busy) { exportPicker.launch("${manifest.id}.zip") },
                    ToysMenuItem("删除皮肤包", danger = true, enabled = !controller.busy) { deleteOpen = true },
                ),
                modifier = Modifier.offset(x = 12.dp),
            )
        }
        SlidingPillSegmentedRow(
            options = listOf("图片", "动画", "文案", "布局"),
            selected = tab,
            onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth(),
        ) { label, _ -> Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
        when (tab) {
            "图片" -> ToysGroup {
                val slots = CharacterSkinFormat.ImageSlots + manifest.images.keys.filter { it.startsWith("asset:") }
                slots.forEach { slot -> ImageSlotRow(controller, manifest, slot, onPick = { pendingSlot = slot; imagePicker.launch(arrayOf("image/*")) }) }
            }
            "动画" -> {
                HintText("一次选多张 PNG 或 JPG，按文件名排成一段动作。", Modifier.padding(horizontal = 4.dp))
                ToysGroup {
                    val actions = CharacterSkinFormat.Actions.map { it.first } + manifest.animations.keys.filter { key -> CharacterSkinFormat.Actions.none { it.first == key } }
                    actions.forEach { action ->
                        ActionRow(controller, manifest, action, onImport = { pendingFramesAction = action; framesPicker.launch(arrayOf("image/png", "image/jpeg")) })
                    }
                }
            }
            "文案" -> CharacterSkinFormat.TextSlots.forEach { slot -> key(slot) { TextSlotRow(controller, manifest, slot) } }
            else -> LayoutPanel(controller, manifest)
        }
    }
    framesAction?.let { action ->
        var fps by remember { mutableStateOf("15") }
        var loop by remember { mutableStateOf(action !in setOf("Show", "Talent", "Die", "Lose")) }
        ToysAlertDialog(onDismissRequest = { framesAction = null }, title = { Text("导入「${CharacterSkinFormat.actionLabel(action)}」动画") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                HintText("已选 ${framesUris.size} 张图片，按文件名排序。")
                NumberField("帧率 (1~120)", fps, { fps = it })
                Row(verticalAlignment = Alignment.CenterVertically) { Text("循环播放", Modifier.weight(1f)); Switch(loop, { loop = it }) }
            }
        }, confirmButton = {
            val value = fps.toFloatOrNull()
            TextButton(onClick = { framesAction = null; controller.setFrames(manifest.id, action, framesUris, value!!, loop) }, enabled = value != null && value in 1f..120f) { Text("导入") }
        }, dismissButton = { TextButton(onClick = { framesAction = null }) { Text("取消") } })
    }
    if (metaOpen) SchemeMetaDialog(manifest.name, manifest.author, manifest.description, { metaOpen = false }) { n, a, d -> metaOpen = false; controller.updatePackageMeta(manifest.id, n, a, d) }
    if (deleteOpen) ConfirmDialog(
        title = "删除皮肤包「${manifest.name.ifBlank { manifest.id }}」？",
        lines = listOf("皮肤包会移到皮肤目录的 .deleted 文件夹。", "想留一份的话，先用菜单里的「导出 ZIP」备份。"),
        footnote = "还被方案引用的皮肤包不能删除，请先在方案里移除那条规则。",
        confirmLabel = "删除", danger = true, onConfirm = { deleteOpen = false; controller.deletePackage(manifest.id) }, onDismiss = { deleteOpen = false },
    )
}

@Composable
private fun ImageSlotRow(controller: CharacterController, manifest: CharacterManifest, slot: String, onPick: () -> Unit) {
    val path = manifest.images[slot]
    val size = controller.catalog.slotSize(manifest.heroId, manifest.skinItemId, slot)
    val enabled = !controller.busy
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncPreview(path?.let { "${manifest.id}|$it" }, Modifier.size(64.dp), "原版", reveal = true) { path?.let { controller.packageImage(manifest.id, it) } }
        ToysRowText(
            CharacterSkinFormat.slotLabel(slot),
            listOfNotNull(CharacterSkinFormat.SlotDescriptions[slot], if (size?.verified == true) "${size.width}×${size.height}" else null).joinToString("，"),
            subtitleMaxLines = 3,
        )
        SlotActions(path != null, enabled, onPick) { controller.clearImage(manifest.id, slot) }
    }
}

@Composable
private fun ActionRow(controller: CharacterController, manifest: CharacterManifest, action: String, onImport: () -> Unit) {
    val animation = manifest.animations[action]
    val enabled = !controller.busy
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        val first = animation?.frames?.firstOrNull()
        AsyncPreview(first?.let { "${manifest.id}|$it" }, Modifier.size(52.dp), "原版") { first?.let { controller.packageImage(manifest.id, it) } }
        ToysRowText(
            CharacterSkinFormat.actionLabel(action),
            animation?.let { "${it.frames.size} 帧，每秒 ${"%.0f".format(it.fps)} 帧，${if (it.loop) "循环" else "播一次"}" } ?: "原版动画",
        )
        SlotActions(animation != null, enabled, onImport) { controller.clearAction(manifest.id, action) }
    }
}

/** 换成自己的；换过之后多一个「恢复原版」。 */
@Composable
private fun SlotActions(changed: Boolean, enabled: Boolean, onReplace: () -> Unit, onReset: () -> Unit) {
    Column(horizontalAlignment = Alignment.End) {
        ToysPillButton(if (changed) "重选" else "替换", onReplace, enabled = enabled)
        if (changed) ToysPillButton("恢复原版", onReset, enabled = enabled, tonal = false)
    }
}

@Composable
private fun TextSlotRow(controller: CharacterController, manifest: CharacterManifest, slot: String) {
    val saved = manifest.texts[slot]
    var text by remember(manifest.id, saved) { mutableStateOf(saved ?: "") }
    CustomizePanel {
        Text(CharacterSkinFormat.slotLabel(slot), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = if (slot in setOf("Biography", "Lines", "SkinLong")) 3 else 1,
            placeholder = { Text("留空沿用官方文案") })
        if (slot !in setOf("SkinLong", "SkinShort")) HintText("同一方案里同一人物的多条规则，这项文案必须一致。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (text != (saved ?: "")) ToysPillButton("保存", { controller.setText(manifest.id, slot, text.ifEmpty { null }) }, enabled = !controller.busy && text.length <= 32000)
            if (saved != null) ToysPillButton("恢复官方文案", { controller.setText(manifest.id, slot, null) }, enabled = !controller.busy, tonal = false)
        }
    }
}

@Composable
private fun LayoutPanel(controller: CharacterController, manifest: CharacterManifest) {
    val l = manifest.layout
    var useOriginal by remember(manifest) { mutableStateOf(manifest.useOriginalSpriteLayout) }
    var pivotX by remember(manifest) { mutableStateOf(l.pivotX.toString()) }
    var pivotY by remember(manifest) { mutableStateOf(l.pivotY.toString()) }
    var ppu by remember(manifest) { mutableStateOf(l.pixelsPerUnit.toString()) }
    var scale by remember(manifest) { mutableStateOf(l.scale.toString()) }
    var hudScale by remember(manifest) { mutableStateOf(l.hudScale.toString()) }
    var hudX by remember(manifest) { mutableStateOf(l.hudOffsetX.toString()) }
    var hudY by remember(manifest) { mutableStateOf(l.hudOffsetY.toString()) }
    CustomizePanel {
        Row(
            Modifier.fillMaxWidth().toggleable(useOriginal, role = Role.Switch, onValueChange = { useOriginal = it }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("沿用原版的位置和大小", style = MaterialTheme.typography.titleSmall)
                HintText("推荐开着，不用自己对齐。")
            }
            Switch(useOriginal, null)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField("锚点 X (0~1)", pivotX, { pivotX = it }, Modifier.weight(1f))
            NumberField("锚点 Y (0~1)", pivotY, { pivotY = it }, Modifier.weight(1f))
            NumberField("PPU", ppu, { ppu = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField("小人缩放", scale, { scale = it }, Modifier.weight(1f))
            NumberField("HUD 缩放", hudScale, { hudScale = it }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NumberField("HUD 横向偏移", hudX, { hudX = it }, Modifier.weight(1f))
            NumberField("HUD 纵向偏移", hudY, { hudY = it }, Modifier.weight(1f))
        }
        val values = listOf(pivotX, pivotY, ppu, scale, hudScale, hudX, hudY).map { it.toFloatOrNull() }
        ToysPillButton("保存布局", {
            val (px, py, p, s, hs, hx, hy) = values.map { it!! }
            controller.setLayout(manifest.id, useOriginal, CharacterLayout(px, py, p, s, hs, hx, hy))
        }, enabled = !controller.busy && values.all { it != null })
    }
}

private operator fun <T> List<T>.component6(): T = this[5]
private operator fun <T> List<T>.component7(): T = this[6]
