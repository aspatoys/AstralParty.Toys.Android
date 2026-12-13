package com.hiynet.aspatoys.ui.customize

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.font.FontWeight
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** 游戏自定义页签（优先 Content Patcher，同时保留旧版皮肤包独立操作入口）。 */
enum class CustomizeTab(val label: String) {
    CONTENT_PATCHER("Content Patcher"),
    HOME_BACKGROUND("主页背景"),
    FONTS("字体"),
    SKIN_CHANCE("战损立绘"),
    RESOURCES("资源 MOD"),
    CARDS("旧版卡牌"),
    AUDIO("旧版音效"),
    CHARACTERS("旧版角色"),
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
    var tab by rememberSaveable { mutableStateOf(CustomizeTab.CONTENT_PATCHER) }
    // 页签行长在每个子页面里，切页时会随页面重建。记住切换前的页签与横向滚动位置，
    // 新页面的页签行先把胶囊放在旧页签处、下一帧再换到新页签，胶囊就会弹簧滑过去（demo-05 layoutId 分段器）。
    var previous by remember { mutableStateOf(tab) }
    val tabScroll = rememberScrollState()
    val swap = rememberCustomizeSwap(tab)

    val tabSelector: @Composable () -> Unit = {
        var shown by remember { mutableStateOf(previous) }
        LaunchedEffect(tab) {
            if (shown != tab) withFrameNanos { }
            shown = tab
            previous = tab
        }
        SlidingPillSegmentedRow(
            options = CustomizeTab.entries,
            selected = shown,
            onSelect = { if (it != tab) { previous = tab; tab = it } },
            modifier = Modifier.horizontalScroll(tabScroll),
            equalWidth = false,
        ) { item, selected ->
            Text(item.label, Modifier.testTag("customize.tab.${item.name.lowercase()}"), maxLines = 1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, style = MaterialTheme.typography.labelLarge)
        }
    }

    CompositionLocalProvider(LocalCustomizeSwap provides swap) { when (tab) {
        CustomizeTab.CONTENT_PATCHER -> ContentPatcherScreen(
            controller = contentPatcher,
            onOpenLoader = onOpenLoader,
            tabSelector = tabSelector,
            modifier = modifier,
        )
        CustomizeTab.FONTS -> FontPickerScreen(loaderRoot, onOpenMarketMod, tabSelector, modifier)
        CustomizeTab.CARDS -> CardCustomizationScreen(
            controller = cards,
            tabSelector = tabSelector,
            modifier = modifier,
        )
        CustomizeTab.AUDIO -> AudioScreen(audio, tabSelector, modifier)
        CustomizeTab.HOME_BACKGROUND -> HomeBackgroundScreen(
            controller = homeBackground,
            loaderVersion = loaderVersion,
            onOpenMarketMod = onOpenMarketMod,
            onOpenLoader = onOpenLoader,
            tabSelector = tabSelector,
            modifier = modifier,
        )
        CustomizeTab.SKIN_CHANCE -> SkinChanceScreen(skinChance, loaderVersion, onOpenMarketMod, onOpenLoader, tabSelector, modifier)
        CustomizeTab.CHARACTERS -> CharacterScreen(characters, tabSelector, modifier)
        CustomizeTab.RESOURCES -> ResourceModsScreen(gamePackage, tabSelector, modifier)
    } }
}
