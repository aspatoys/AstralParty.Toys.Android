package com.hiynet.aspatoys.ui.customize

import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.characters.CharacterBinding
import com.hiynet.aspatoys.data.characters.CharacterLayout
import com.hiynet.aspatoys.data.characters.CharacterManifest
import com.hiynet.aspatoys.data.characters.CharacterSkinFormat
import com.hiynet.aspatoys.data.characters.CharacterSkins
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.theme.toysPanel

private val ZipTypes = arrayOf("application/zip", "application/octet-stream", "*/*")

private data class CharacterPage(val schemeId: String?, val manifest: CharacterManifest?) {
    val depth get() = if (manifest != null) 2 else if (schemeId != null) 1 else 0
    val key get() = "$depth:${schemeId.orEmpty()}:${manifest?.id.orEmpty()}"
}

@Composable
fun CharacterScreen(controller: CharacterController, onBack: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    LaunchedEffect(Unit) { controller.enter() }
    val schemeId = controller.openScheme
    val packageId = controller.openPackage
    BackHandler(enabled = schemeId != null || packageId != null) {
        if (packageId != null) controller.showPackage(null) else controller.showScheme(null)
    }
    val pages = rememberSaveableStateHolder()
    val reduced = rememberReducedMotion()
    Column(modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = CharacterPage(schemeId, controller.manifest(packageId)),
            contentKey = { it.key },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = { customizeTransition(targetState.depth > initialState.depth, reduced) },
            label = "character-pages",
        ) { page ->
            pages.SaveableStateProvider(page.key) {
                when {
                    page.manifest != null -> PackageEditor(controller, page.manifest, Modifier.fillMaxSize())
                    page.schemeId != null -> SchemeDetail(controller, page.schemeId, Modifier.fillMaxSize())
                    else -> SchemeList(controller, onBack, Modifier.fillMaxSize())
                }
            }
        }
        CustomizeFooter(controller)
    }
}

// ====================================================================== 方案列表

@Composable
private fun SchemeList(controller: CharacterController, onBack: (() -> Unit)?, modifier: Modifier) {
    var createOpen by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var exportId by rememberSaveable { mutableStateOf<String?>(null) }
    var metaId by rememberSaveable { mutableStateOf<String?>(null) }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) controller.importScheme(it) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = exportId; if (uri != null && id != null) controller.exportScheme(id, uri); exportId = null
    }
    val settings = controller.settings
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            CustomizeSubHeader(
                title = "旧版角色",
                subtitle = "把人物换成其他官方皮肤，或用自己的立绘、动画与文案。",
                onBack = onBack,
                busy = controller.busy,
                onRefresh = controller::refresh,
            )
        }
        controller.problem?.let { item { CustomizePanel { HintText(it) } } }
        if (settings != null) {
            item { RuntimePanel(controller, settings) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { createOpen = true }, enabled = !controller.busy, modifier = Modifier.weight(1f)) { Text("新建方案") }
                    OutlinedButton(onClick = { importPicker.launch(ZipTypes) }, enabled = !controller.busy, modifier = Modifier.weight(1f)) { Text("导入方案 ZIP") }
                }
            }
            item { HintText("一个方案是一组人物皮肤搭配；同一时间只启用一个方案。添加或修改人物后，完全退出并重启游戏才会生效。") }
            if (controller.schemes.isEmpty() && !controller.busy) item {
                CustomizePanel {
                    PanelTitle("还没有角色方案", "新建一个方案，先给搭配起个名字，之后再添加人物皮肤；也可以导入 Win 版导出的方案 ZIP。")
                }
            }
            items(controller.schemes, key = { it.id }) { profile ->
                SchemeCard(controller, profile, settings.activeSchemeId == profile.id,
                    onOpen = { controller.showScheme(profile.id) },
                    onMeta = { metaId = profile.id },
                    onExport = { exportId = profile.id; exportPicker.launch("${profile.id}.zip") },
                    onDelete = { deleteId = profile.id })
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    if (createOpen) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { createOpen = false }, title = { Text("新建角色方案") }, text = {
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

@Composable
private fun RuntimePanel(controller: CharacterController, settings: CharacterSkins.Settings) {
    CustomizePanel {
        val mod = settings.mod
        val active = settings.activeSchemeId.takeIf { it.isNotEmpty() }
        PanelTitle("角色皮肤模组", when {
            !mod.installed -> "未安装 · 先安装角色皮肤模组，方案才能在游戏里生效"
            !mod.enabled -> "CharacterSkinMod ${mod.version} · 已停用"
            else -> "CharacterSkinMod ${mod.version} · " + (active?.let { "启用方案「${controller.schemeName(it)}」" } ?: "未启用方案")
        })
        if (!controller.runtimeBundled) HintText("这个安装包没有打包角色皮肤模组，请更新应用。", error = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (controller.updateRequired) Button(onClick = controller::installRuntime, enabled = !controller.busy) {
                Text(if (mod.installed) "更新到 ${controller.bundledVersion}" else "安装")
            }
            if (active != null) OutlinedButton(onClick = controller::deactivate, enabled = !controller.busy) { Text("停用方案") }
        }
        settings.status?.let { status ->
            val state = when (status.state) { "Applied" -> "已生效"; "Failed" -> "应用失败"; "Disabled" -> "未启用"; else -> status.state }
            HintText("上次游戏内状态：$state" + (if (status.activeSchemeId.isNotEmpty()) " · 方案 ${status.activeSchemeId}" else "") +
                (if (status.error.isNotEmpty()) " · ${status.error}" else ""), error = status.state == "Failed")
            if (status.warnings.isNotEmpty()) HintText("警告：" + status.warnings.take(3).joinToString("；"))
        }
    }
}

@Composable
private fun SchemeCard(controller: CharacterController, profile: CharacterSkins.SchemeProfile, active: Boolean,
                       onOpen: () -> Unit, onMeta: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val scheme = profile.scheme
    Column(Modifier.fillMaxWidth().toysPanel()
        .border(if (active) 2.dp else 0.dp, if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
        .clickable(enabled = !controller.busy && scheme != null, onClick = onOpen).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(scheme?.name?.ifBlank { null } ?: "未命名方案", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (active) Badge("已启用")
        }
        if (scheme != null) HintNumber(scheme.author.takeIf { it.isNotBlank() }?.let { "作者 $it · " }.orEmpty(), "${scheme.rules.size}", " 个人物 · ${profile.id}")
        else HintText(profile.id)
        profile.error?.let { HintText(it, error = true) }
        if (scheme != null && scheme.rules.isNotEmpty()) HintText(scheme.rules.take(6).joinToString("、") { controller.catalog.heroName(it.heroId) } + if (scheme.rules.size > 6) " 等" else "")
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!active) Button(onClick = { controller.activate(profile.id) }, enabled = !controller.busy && profile.error == null) { Text("启用") }
            TextButton(onClick = onOpen, enabled = !controller.busy && scheme != null) { Text("打开") }
            Spacer(Modifier.weight(1f))
            Column {
                TextButton(onClick = { menu = true }, enabled = !controller.busy) { Text("更多") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (scheme != null) DropdownMenuItem(text = { Text("编辑方案信息…") }, onClick = { menu = false; onMeta() })
                    if (scheme != null) DropdownMenuItem(text = { Text("导出方案 ZIP") }, onClick = { menu = false; onExport() })
                    DropdownMenuItem(text = { Text("删除方案…") }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun SchemeMetaDialog(name0: String, author0: String, desc0: String, onDismiss: () -> Unit, onSave: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf(name0) }
    var author by remember { mutableStateOf(author0) }
    var desc by remember { mutableStateOf(desc0) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("编辑方案信息") }, text = {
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
private fun SchemeDetail(controller: CharacterController, schemeId: String, modifier: Modifier) {
    val scheme = controller.scheme(schemeId)
    var ruleDialog by remember { mutableStateOf<CharacterBinding?>(null) }
    var addOpen by remember { mutableStateOf(false) }
    var removeRule by remember { mutableStateOf<CharacterBinding?>(null) }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) controller.importPackage(schemeId, it) }
    val active = controller.settings?.activeSchemeId == schemeId
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = { controller.showScheme(null) }) { Text("‹ 方案列表") } }
        if (scheme == null) { item { HintText("方案读取失败，请返回刷新。", error = true) }; return@LazyColumn }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(scheme.name.ifBlank { "未命名方案" }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (active) Badge("已启用")
                }
                if (scheme.description.isNotBlank()) HintText(scheme.description)
                HintText("添加或修改人物后，完全退出并重启游戏才会生效")
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { addOpen = true }, enabled = !controller.busy) { Text("添加人物皮肤") }
                OutlinedButton(onClick = { importPicker.launch(ZipTypes) }, enabled = !controller.busy) { Text("导入皮肤包 ZIP") }
                if (!active) OutlinedButton(onClick = { controller.activate(schemeId) }, enabled = !controller.busy) { Text("启用此方案") }
            }
        }
        if (scheme.rules.isEmpty()) item { CustomizePanel { HintText("这个方案还没有人物。点「添加人物皮肤」选人物与外观，或导入别人分享的皮肤包 ZIP。") } }
        items(scheme.rules, key = { it.id }) { rule ->
            RuleCard(controller, rule, onEdit = { ruleDialog = rule }, onOpenPackage = { controller.showPackage(rule.customPackageId) }, onRemove = { removeRule = rule })
        }
        item { Spacer(Modifier.height(8.dp)) }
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
private fun RuleCard(controller: CharacterController, rule: CharacterBinding, onEdit: () -> Unit, onOpenPackage: () -> Unit, onRemove: () -> Unit) {
    val cat = controller.catalog
    val manifest = controller.manifest(rule.customPackageId)
    val pkgError = rule.customPackageId.takeIf { it.isNotEmpty() }?.let { id -> controller.packages[id]?.error ?: if (controller.packages[id] == null) "找不到皮肤包" else null }
    Row(Modifier.fillMaxWidth().toysPanel().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val thumb = manifest?.let { controller.thumbnail(it) }
        AsyncPreview(thumb?.let { "${manifest.id}|$it" }, Modifier.size(64.dp), cat.heroName(rule.heroId).take(2), ContentScale.Crop) {
            thumb?.let { controller.packageImage(manifest.id, it) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(cat.heroName(rule.heroId), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            HintText(if (rule.targetSkinItemId == 0) "替换这个人物的全部原皮肤" else "替换「${cat.skinLabel(rule.targetSkinItemId)}」")
            val source = when {
                rule.customPackageId.isNotEmpty() && rule.officialSourceSkinItemId != 0 -> "自定义 + 官方基础「${cat.skinLabel(rule.officialSourceSkinItemId)}」"
                rule.customPackageId.isNotEmpty() -> "自定义皮肤「${manifest?.name ?: rule.customPackageId}」"
                else -> "官方皮肤「${cat.skinLabel(rule.officialSourceSkinItemId)}」"
            }
            HintText(source)
            pkgError?.let { HintText(it, error = true) }
        }
        Column(horizontalAlignment = Alignment.End) {
            if (manifest != null) TextButton(onClick = onOpenPackage, enabled = !controller.busy) { Text("编辑皮肤包") }
            Row {
                TextButton(onClick = onEdit, enabled = !controller.busy) { Text("修改") }
                TextButton(onClick = onRemove, enabled = !controller.busy) { Text("移除") }
            }
        }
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
    AlertDialog(onDismissRequest = onDismiss, title = { Text(if (rule == null) "添加人物皮肤" else "编辑人物皮肤") }, text = {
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
private fun PackageEditor(controller: CharacterController, manifest: CharacterManifest, modifier: Modifier) {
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
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { controller.showPackage(null) }) { Text("‹ 返回方案") }
                Spacer(Modifier.weight(1f))
                var menu by remember { mutableStateOf(false) }
                Column {
                    TextButton(onClick = { menu = true }, enabled = !controller.busy) { Text("更多") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("编辑皮肤包信息…") }, onClick = { menu = false; metaOpen = true })
                        DropdownMenuItem(text = { Text("导出皮肤包 ZIP") }, onClick = { menu = false; exportPicker.launch("${manifest.id}.zip") })
                        DropdownMenuItem(text = { Text("删除皮肤包…") }, onClick = { menu = false; deleteOpen = true })
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(manifest.name.ifBlank { manifest.id }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                HintText("${cat.heroName(manifest.heroId)} · ${cat.skinLabel(manifest.skinItemId)}" + if (manifest.author.isNotBlank()) " · 作者 ${manifest.author}" else "")
                HintText("留空的槽位沿用游戏原版素材。图片按原版尺寸铺满居中裁切；完全退出并重启游戏后生效。")
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("图片", "动画", "文案", "布局").forEach { label -> FilterChip(selected = tab == label, onClick = { tab = label }, label = { Text(label) }) }
            }
        }
        when (tab) {
            "图片" -> {
                val slots = CharacterSkinFormat.ImageSlots + manifest.images.keys.filter { it.startsWith("asset:") }
                items(slots, key = { "slot:$it" }) { slot ->
                    ImageSlotRow(controller, manifest, slot, onPick = { pendingSlot = slot; imagePicker.launch(arrayOf("image/*")) })
                }
            }
            "动画" -> {
                item { HintText("战斗内小人的逐帧动作。一次选多张 PNG/JPG，按文件名排序作为帧序列；没给的动作保留游戏原版。") }
                val actions = CharacterSkinFormat.Actions.map { it.first } + manifest.animations.keys.filter { key -> CharacterSkinFormat.Actions.none { it.first == key } }
                items(actions, key = { "action:$it" }) { action ->
                    ActionRow(controller, manifest, action, onImport = { pendingFramesAction = action; framesPicker.launch(arrayOf("image/png", "image/jpeg")) })
                }
            }
            "文案" -> items(CharacterSkinFormat.TextSlots, key = { "text:$it" }) { slot -> TextSlotRow(controller, manifest, slot) }
            else -> item { LayoutPanel(controller, manifest) }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    framesAction?.let { action ->
        var fps by remember { mutableStateOf("15") }
        var loop by remember { mutableStateOf(action !in setOf("Show", "Talent", "Die", "Lose")) }
        AlertDialog(onDismissRequest = { framesAction = null }, title = { Text("导入「${CharacterSkinFormat.actionLabel(action)}」动画") }, text = {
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
        lines = listOf("皮肤包会移到皮肤目录的 .deleted 文件夹", "想留个备份，先在「更多」里「导出皮肤包 ZIP」"),
        footnote = "还被方案引用的皮肤包不能删除，请先在方案里移除那条规则。",
        confirmLabel = "删除", danger = true, onConfirm = { deleteOpen = false; controller.deletePackage(manifest.id) }, onDismiss = { deleteOpen = false },
    )
}

@Composable
private fun ImageSlotRow(controller: CharacterController, manifest: CharacterManifest, slot: String, onPick: () -> Unit) {
    val path = manifest.images[slot]
    val size = controller.catalog.slotSize(manifest.heroId, manifest.skinItemId, slot)
    Row(Modifier.fillMaxWidth().toysPanel(16).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncPreview(path?.let { "${manifest.id}|$it" }, Modifier.size(72.dp), "原版", reveal = true) { path?.let { controller.packageImage(manifest.id, it) } }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(CharacterSkinFormat.slotLabel(slot), style = MaterialTheme.typography.titleSmall)
                if (path != null) Badge("已自定义") else Badge("使用原版", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HintText(CharacterSkinFormat.SlotDescriptions[slot] ?: "角色皮肤图片槽位，留空则沿用游戏原版素材。")
            HintText(if (size?.verified == true) "原版尺寸 ${size.width}×${size.height}" else "原版尺寸未知，按原图比例导入")
        }
        Column(horizontalAlignment = Alignment.End) {
            TextButton(onClick = onPick, enabled = !controller.busy) { Text("替换") }
            if (path != null) TextButton(onClick = { controller.clearImage(manifest.id, slot) }, enabled = !controller.busy) { Text("恢复原版") }
        }
    }
}

@Composable
private fun ActionRow(controller: CharacterController, manifest: CharacterManifest, action: String, onImport: () -> Unit) {
    val animation = manifest.animations[action]
    Row(Modifier.fillMaxWidth().toysPanel(16).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        val first = animation?.frames?.firstOrNull()
        AsyncPreview(first?.let { "${manifest.id}|$it" }, Modifier.size(56.dp), "原版") { first?.let { controller.packageImage(manifest.id, it) } }
        Column(Modifier.weight(1f)) {
            Text("${CharacterSkinFormat.actionLabel(action)}（$action）", style = MaterialTheme.typography.titleSmall)
            HintText(animation?.let { "${it.frames.size} 帧 · ${"%.0f".format(it.fps)} fps · ${if (it.loop) "循环" else "单次"}" } ?: "使用原版动画")
        }
        Column(horizontalAlignment = Alignment.End) {
            TextButton(onClick = onImport, enabled = !controller.busy) { Text("导入帧") }
            if (animation != null) TextButton(onClick = { controller.clearAction(manifest.id, action) }, enabled = !controller.busy) { Text("清除") }
        }
    }
}

@Composable
private fun TextSlotRow(controller: CharacterController, manifest: CharacterManifest, slot: String) {
    val saved = manifest.texts[slot]
    var text by remember(manifest.id, saved) { mutableStateOf(saved ?: "") }
    CustomizePanel {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(CharacterSkinFormat.slotLabel(slot), style = MaterialTheme.typography.titleSmall)
            if (saved != null) Badge("已自定义") else Badge("使用原版", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = if (slot in setOf("Biography", "Lines", "SkinLong")) 3 else 1,
            placeholder = { Text("留空沿用官方文案") })
        if (slot !in setOf("SkinLong", "SkinShort")) HintText("同一方案里同一人物的多条规则，这项文案必须一致。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (text != (saved ?: "")) Button(onClick = { controller.setText(manifest.id, slot, text.ifEmpty { null }) }, enabled = !controller.busy && text.length <= 32000) { Text("保存") }
            if (saved != null) TextButton(onClick = { controller.setText(manifest.id, slot, null) }, enabled = !controller.busy) { Text("恢复官方文案") }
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("沿用原帧锚点与像素密度", style = MaterialTheme.typography.bodyMedium)
                HintText("推荐开启：自定义帧按对应原帧的 pivot / PPU 摆放，不用手动对齐")
            }
            Switch(useOriginal, { useOriginal = it })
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
        Button(onClick = {
            val (px, py, p, s, hs, hx, hy) = values.map { it!! }
            controller.setLayout(manifest.id, useOriginal, CharacterLayout(px, py, p, s, hs, hx, hy))
        }, enabled = !controller.busy && values.all { it != null }) { Text("保存布局") }
    }
}

private operator fun <T> List<T>.component6(): T = this[5]
private operator fun <T> List<T>.component7(): T = this[6]
