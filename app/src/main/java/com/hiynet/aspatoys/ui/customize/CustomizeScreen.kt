package com.hiynet.aspatoys.ui.customize

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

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

    val tabSelector: @Composable () -> Unit = {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CustomizeTab.entries.forEach { item ->
                FilterChip(
                    selected = tab == item,
                    onClick = { tab = item },
                    label = { Text(item.label) },
                    modifier = Modifier.testTag("customize.tab.${item.name.lowercase()}"),
                )
            }
        }
    }

    when (tab) {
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
    }
}
