package com.hiynet.aspatoys.ui.customize

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.contentpatcher.ContentPackSummary
import com.hiynet.aspatoys.ui.components.BlockedRow
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.toysShuttle
import kotlinx.coroutines.launch

/** 「自定义」里除内容包以外的二级页。[legacy] 的三个收在「旧版工具」里。 */
enum class CustomizeTab(val label: String, val iconRes: Int, val legacy: Boolean = false) {
    CONTENT_PATCHER("内容包设置", R.drawable.ic_customize_patcher),
    HOME_BACKGROUND("主页背景", R.drawable.ic_settings_wallpaper),
    FONTS("游戏字体", R.drawable.ic_customize_font),
    SKIN_CHANCE("战损立绘", R.drawable.ic_favorite),
    RESOURCES("资源 MOD", R.drawable.ic_customize_bundle),
    CARDS("旧版卡牌", R.drawable.ic_customize_cards, legacy = true),
    AUDIO("旧版音效", R.drawable.ic_customize_audio, legacy = true),
    CHARACTERS("旧版角色", R.drawable.ic_customize_character, legacy = true),
}

/** 「自定义」当前停在哪一页。编辑器开着与否由 [ContentPatcherController] 决定，盖在其他页上面，不保存。 */
internal sealed interface CustomizePage {
    val depth: Int

    data object Directory : CustomizePage { override val depth = 0 }
    data class Tab(val tab: CustomizeTab) : CustomizePage { override val depth = 1 }
    data class Pack(val folder: String) : CustomizePage { override val depth = 1 }
    data class Editor(val folder: String) : CustomizePage { override val depth = 2 }

    companion object {
        val Saver: Saver<CustomizePage, String> = Saver(
            save = { page ->
                when (page) {
                    is Tab -> "tab:${page.tab.name}"
                    is Pack -> "pack:${page.folder}"
                    else -> ""
                }
            },
            restore = { saved ->
                val value = saved.substringAfter(':')
                when (saved.substringBefore(':')) {
                    "tab" -> CustomizeTab.entries.firstOrNull { it.name == value }?.let(::Tab) ?: Directory
                    "pack" -> Pack(value)
                    else -> Directory
                }
            },
        )
    }
}

/** 自定义：首页直接列出内容包和每一项的当前设置，点进去是各自的页面。 */
@Composable
fun CustomizeScreen(
    contentPatcher: ContentPatcherController,
    cards: CardCustomizationController,
    loaderRoot: String,
    homeBackground: HomeBackgroundController,
    audio: AudioController,
    skinChance: SkinChanceController,
    characters: CharacterController,
    gamePackage: String,
    loaderVersion: Int,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    var page by rememberSaveable(stateSaver = CustomizePage.Saver) { mutableStateOf<CustomizePage>(CustomizePage.Directory) }
    /** 刚从哪一页回来：首页的底板停在那一行。 */
    var last by rememberSaveable(stateSaver = CustomizePage.Saver) { mutableStateOf<CustomizePage>(CustomizePage.Directory) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    // 首页展开了哪些组要记住，从二级页回来时还是原样。
    val directoryState = rememberSaveableStateHolder()
    val summary = rememberCustomizeSummary(loaderRoot, gamePackage, loaderVersion, atDirectory = page == CustomizePage.Directory)
    val reducedMotion = rememberReducedMotion()

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) contentPatcher.importZip(uri)
    }
    val export = rememberPackExport(contentPatcher)
    fun open(target: CustomizePage) {
        last = target
        page = target
    }

    val editing = contentPatcher.editingFolder?.takeIf { contentPatcher.editingManifest != null && contentPatcher.editingDocument != null }
    val back: () -> Unit = { page = CustomizePage.Directory }

    AnimatedContent(
        targetState = if (editing != null) CustomizePage.Editor(editing) else page,
        transitionSpec = {
            val shuttle = toysShuttle(forward = targetState.depth > initialState.depth, reduced = reducedMotion)
            // 编辑器一关，它的数据就清空了：直接撤掉，不拿空页面做退场。
            if (initialState is CustomizePage.Editor) shuttle.targetContentEnter togetherWith fadeOut(snap()) else shuttle
        },
        modifier = modifier.fillMaxSize(),
        label = "customize-nav",
    ) { shown ->
        BackHandler(enabled = shown != CustomizePage.Directory && editing == null && shown == page, onBack = back)
        when (shown) {
            CustomizePage.Directory -> directoryState.SaveableStateProvider("directory") {
                CustomizeDirectory(
                    contentPatcher = contentPatcher,
                    homeBackground = homeBackground,
                    summary = summary,
                    loaderVersion = loaderVersion,
                    last = last,
                    scroll = scroll,
                    bottomInset = bottomInset,
                    onOpen = ::open,
                    onOpenLoader = onOpenLoader,
                    onCreate = { creating = true },
                    onImport = { importPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                )
            }
            is CustomizePage.Pack -> ContentPackScreen(contentPatcher, shown.folder, export, back, bottomInset)
            is CustomizePage.Editor -> {
                BackHandler(enabled = editing != null) { contentPatcher.closeEditor() }
                val manifest = contentPatcher.editingManifest
                val document = contentPatcher.editingDocument
                if (manifest != null && document != null) ContentPackEditorScreen(
                    controller = contentPatcher,
                    folderName = shown.folder,
                    manifest = manifest,
                    doc = document,
                    onExport = { export(shown.folder, manifest.name) },
                    bottomInset = bottomInset,
                )
            }
            is CustomizePage.Tab -> when (shown.tab) {
                CustomizeTab.CONTENT_PATCHER -> ContentPatcherSettingsScreen(contentPatcher, loaderVersion, onOpenLoader, back, bottomInset)
                CustomizeTab.HOME_BACKGROUND -> HomeBackgroundScreen(homeBackground, loaderVersion, onOpenMarketMod, onOpenLoader, back, bottomInset)
                CustomizeTab.FONTS -> FontPickerScreen(loaderRoot, onOpenMarketMod, back, bottomInset)
                CustomizeTab.SKIN_CHANCE -> SkinChanceScreen(skinChance, loaderVersion, onOpenMarketMod, onOpenLoader, back, bottomInset)
                CustomizeTab.RESOURCES -> ResourceModsScreen(gamePackage, back, bottomInset)
                CustomizeTab.CARDS -> CardCustomizationScreen(cards, back, bottomInset)
                CustomizeTab.AUDIO -> AudioScreen(audio, back, bottomInset)
                CustomizeTab.CHARACTERS -> CharacterScreen(characters, back, bottomInset)
            }
        }
    }

    if (creating) {
        val existingIds = remember(contentPatcher.packs) {
            contentPatcher.packs.flatMap { listOf(it.folderName, it.id) }.map { it.lowercase() }.toSet()
        }
        CreateContentPackDialog(
            existingIds = existingIds,
            onDismiss = { creating = false },
            onCreate = { id, name, author, version, license, description, tab ->
                creating = false
                contentPatcher.createPack(id, name, author, version, license, description, tab)
            },
        )
    }
}

@Composable
private fun CustomizeDirectory(
    contentPatcher: ContentPatcherController,
    homeBackground: HomeBackgroundController,
    summary: CustomizeSummary,
    loaderVersion: Int,
    last: CustomizePage,
    scroll: ScrollState,
    bottomInset: Dp,
    onOpen: (CustomizePage) -> Unit,
    onOpenLoader: () -> Unit,
    onCreate: () -> Unit,
    onImport: () -> Unit,
) {
    LaunchedEffect(loaderVersion) {
        contentPatcher.peek()
        homeBackground.refresh(quiet = true)
    }
    var legacyOpen by rememberSaveable { mutableStateOf(false) }
    val ready = contentPatcher.connectionProblem == null

    @Composable
    fun ToysGroupScope.Entry(tab: CustomizeTab, value: String? = null) = ToysRow(
        title = tab.label,
        key = CustomizePage.Tab(tab),
        icon = tab.iconRes,
        value = value,
        onClick = { onOpen(CustomizePage.Tab(tab)) },
        modifier = Modifier.testTag("customize.card.${tab.name.lowercase()}"),
    )

    CustomizeFrame(contentPatcher.busy, contentPatcher.progress, contentPatcher.notice, contentPatcher::clearNotice, bottomInset) {
        ToysPage(bottomInset, scroll = scroll) {
            ToysTopBar("自定义") {
                MoreMenu(
                    listOf(
                        ToysMenuItem("新建内容包", enabled = ready && !contentPatcher.busy, onClick = onCreate),
                        ToysMenuItem("导入 ZIP 或旧皮肤包", enabled = ready && !contentPatcher.busy, onClick = onImport),
                    ),
                    icon = R.drawable.ic_add,
                    label = "新建或导入内容包",
                    modifier = Modifier.offset(x = 12.dp),
                )
            }

            ToysGroup(title = "内容包", restingKey = last) {
                PackRows(contentPatcher, onOpen, onOpenLoader)
                Entry(CustomizeTab.CONTENT_PATCHER, if (ready && contentPatcher.loaded && !contentPatcher.settings.enabled) "总开关已关" else null)
            }

            ToysGroup(title = "游戏外观", restingKey = last) {
                Entry(CustomizeTab.HOME_BACKGROUND, homeBackgroundLabel(homeBackground.status))
                Entry(CustomizeTab.FONTS, summary.font)
                Entry(CustomizeTab.SKIN_CHANCE, summary.skins)
                Entry(CustomizeTab.RESOURCES, summary.resources)
            }

            ToysGroup(restingKey = last) {
                ToysExpandableRow(
                    "旧版工具", legacyOpen, { legacyOpen = it },
                    subtitle = "卡牌、音效、角色，可以转成内容包",
                    icon = R.drawable.ic_customize_cards,
                ) { CustomizeTab.entries.filter { it.legacy }.forEach { Entry(it) } }
            }
        }
    }
}

/** 内容包列表和挡住它生效的问题。 */
@Composable
private fun ToysGroupScope.PackRows(controller: ContentPatcherController, onOpen: (CustomizePage) -> Unit, onOpenLoader: () -> Unit) {
    val problem = controller.connectionProblem
    if (problem != null) {
        BlockedRow("读不到内容包", problem, "去加载器", onOpenLoader)
        return
    }
    if (!controller.loaded) {
        ToysRow("正在读取…")
        return
    }
    val packs = controller.packs
    if (packs.isEmpty()) {
        ToysRow("还没有内容包", subtitle = "点右上角的加号新建或导入，市场的「资源」里也有现成的。")
        return
    }
    when {
        !controller.settings.mod.installed ->
            BlockedRow("内容包还不能生效", "加载器里少了 ContentPatcherMod，更新或重装加载器就会补上。", "去加载器", onOpenLoader)
        controller.assetHooksInstalled == false ->
            BlockedRow("内容包还不能生效", "游戏更新后少了资源替换功能，到加载器页点「安装内置加载器」补上。", "去加载器", onOpenLoader)
        controller.activeLegacyMods.isNotEmpty() ->
            BlockedRow("旧版皮肤模组还开着", "会和内容包互相覆盖。停用后，旧的配置和皮肤都保留。", "停用", controller::disableLegacyModsNow, !controller.busy)
    }
    // 太多时先列几个，免得把下面的外观设置顶出屏幕。
    val visible = if (packs.size <= PackPreview + 1) packs else packs.take(PackPreview)
    visible.forEach { PackRow(controller, it, onOpen) }
    if (packs.size > visible.size) {
        var more by rememberSaveable { mutableStateOf(false) }
        ToysExpandableRow("另外 ${packs.size - visible.size} 个", more, { more = it }, key = "more-packs") {
            packs.drop(visible.size).forEach { PackRow(controller, it, onOpen) }
        }
    }
}

@Composable
private fun ToysGroupScope.PackRow(controller: ContentPatcherController, pack: ContentPackSummary, onOpen: (CustomizePage) -> Unit) = ToysRow(
    title = pack.name,
    key = CustomizePage.Pack(pack.folderName),
    subtitle = if (pack.error != null) "内容包有问题，点开看原因" else packContents(pack),
    onClick = { onOpen(CustomizePage.Pack(pack.folderName)) },
    trailing = {
        Switch(
            checked = pack.enabled,
            onCheckedChange = { controller.togglePack(pack, it) },
            enabled = !controller.busy && pack.error == null,
            modifier = Modifier.semantics { contentDescription = "启用${pack.name}" },
        )
    },
)

/** 内容包替换了些什么，例如「卡面 12 处，音效 3 处」。 */
internal fun packContents(pack: ContentPackSummary): String = listOf(
    "卡面" to pack.cardRules,
    "角色" to pack.characterRules,
    "音效" to pack.audioRules,
    "视频" to pack.videoRules,
    "其他" to pack.otherRules,
).filter { it.second > 0 }.joinToString("，") { (kind, count) -> "$kind $count 处" }.ifEmpty { "还是空的" }

private const val PackPreview = 5
