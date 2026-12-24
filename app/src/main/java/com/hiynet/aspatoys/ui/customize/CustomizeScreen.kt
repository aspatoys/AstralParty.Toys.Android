package com.hiynet.aspatoys.ui.customize

import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ContentTransform
import androidx.compose.foundation.ScrollState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.theme.ToysMotion

/** 游戏自定义分类：先显示带图标的大卡片目录，点进去再进入二级操作菜单。 */
enum class CustomizeTab(
    val label: String,
    val subtitle: String,
    val iconRes: Int,
    val legacy: Boolean = false,
) {
    CONTENT_PATCHER("Content Patcher", "新建和编辑卡面、音效内容包，统一管理角色与视频资源包", R.drawable.ic_customize_patcher),
    HOME_BACKGROUND("主页背景", "替换游戏主页的背景图片或视频，调节显示模式", R.drawable.ic_settings_wallpaper),
    FONTS("游戏字体", "选择内置字体，或导入手机上的自定义字体文件", R.drawable.ic_customize_font),
    SKIN_CHANCE("战损立绘", "按血量档位自动切换对局左下角角色立绘", R.drawable.ic_favorite),
    RESOURCES("资源 MOD", "导入 .bundle 或资源包替换游戏贴图资源", R.drawable.ic_customize_bundle),
    CARDS("旧版卡牌", "导入 Win 版卡牌方案，或为单张卡牌更换图片", R.drawable.ic_customize_cards, legacy = true),
    AUDIO("旧版音效", "替换游戏里的音效、语音与背景音乐方案", R.drawable.ic_customize_audio, legacy = true),
    CHARACTERS("旧版角色", "替换官方皮肤，或自定义人物立绘、动画与文案", R.drawable.ic_customize_character, legacy = true),
}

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
) {
    val categoryScroll = rememberScrollState()
    var currentTab by rememberSaveable { mutableStateOf<CustomizeTab?>(null) }
    var lastTab by rememberSaveable { mutableStateOf<CustomizeTab?>(null) }
    val reducedMotion = rememberReducedMotion()

    // 列表 ↔ 二级页双向穿梭（demo-12）：前进时详情从右侧滑入、列表向左让位；返回时反向。
    AnimatedContent(
        targetState = currentTab,
        transitionSpec = { customizeTransition(targetState != null, reducedMotion) },
        modifier = modifier.fillMaxSize(),
        label = "customize-nav",
    ) { tab ->
        if (tab == null) {
            CustomizeCategoryList(
                scroll = categoryScroll,
                lastTab = lastTab,
                onSelect = { selected ->
                    lastTab = selected
                    currentTab = selected
                },
            )
        } else {
            val back: () -> Unit = { currentTab = null }
            BackHandler(enabled = currentTab == tab, onBack = back)
            when (tab) {
                CustomizeTab.CONTENT_PATCHER -> ContentPatcherScreen(
                    controller = contentPatcher,
                    loaderVersion = loaderVersion,
                    onOpenLoader = onOpenLoader,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.HOME_BACKGROUND -> HomeBackgroundScreen(
                    controller = homeBackground,
                    loaderVersion = loaderVersion,
                    onOpenMarketMod = onOpenMarketMod,
                    onOpenLoader = onOpenLoader,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.FONTS -> FontPickerScreen(
                    root = loaderRoot,
                    onOpenMarketMod = onOpenMarketMod,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.SKIN_CHANCE -> SkinChanceScreen(
                    controller = skinChance,
                    loaderVersion = loaderVersion,
                    onOpenMarketMod = onOpenMarketMod,
                    onOpenLoader = onOpenLoader,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.RESOURCES -> ResourceModsScreen(
                    pkg = gamePackage,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.CARDS -> CardCustomizationScreen(
                    controller = cards,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.AUDIO -> AudioScreen(
                    controller = audio,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
                CustomizeTab.CHARACTERS -> CharacterScreen(
                    controller = characters,
                    onBack = back,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

internal fun customizeTransition(forward: Boolean, reduced: Boolean): ContentTransform {
    if (reduced) return EnterTransition.None togetherWith ExitTransition.None
    val enter = fadeIn(tween(ToysMotion.Enter)) +
        slideInHorizontally(tween(ToysMotion.Enter, easing = ToysMotion.Easing)) { width ->
            (width * if (forward) 0.08f else -0.05f).toInt()
        }
    val exit = fadeOut(tween(ToysMotion.Fast)) +
        slideOutHorizontally(tween(ToysMotion.Exit, easing = ToysMotion.Easing)) { width ->
            (width * if (forward) -0.05f else 0.08f).toInt()
        }
    return enter togetherWith exit
}

@Composable
private fun CustomizeCategoryList(
    scroll: ScrollState,
    lastTab: CustomizeTab?,
    onSelect: (CustomizeTab) -> Unit,
) {
    val (legacyTabs, modernTabs) = remember { CustomizeTab.entries.partition { it.legacy } }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ToysTopBar("自定义")
        CustomizeGroup(modernTabs, lastTab, onSelect)
        CustomizeGroup(legacyTabs, lastTab, onSelect, title = "旧版独立皮肤包，建议改用 Content Patcher")
    }
}

@Composable
private fun CustomizeGroup(
    tabs: List<CustomizeTab>,
    lastTab: CustomizeTab?,
    onSelect: (CustomizeTab) -> Unit,
    title: String? = null,
) {
    // 从二级页回来时，底板停在刚才那一项上。
    ToysGroup(title = title, restingKey = lastTab?.takeIf { it in tabs }) {
        tabs.forEach { tab ->
            ToysRow(
                title = tab.label,
                key = tab,
                subtitle = tab.subtitle,
                icon = tab.iconRes,
                onClick = { onSelect(tab) },
                modifier = Modifier.testTag("customize.card.${tab.name.lowercase()}"),
            )
        }
    }
}
