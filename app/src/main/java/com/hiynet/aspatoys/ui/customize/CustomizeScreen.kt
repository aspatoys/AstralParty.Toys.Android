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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/** 游戏自定义分类：先显示带图标的大卡片目录，点进去再进入二级操作菜单。 */
enum class CustomizeTab(
    val label: String,
    val subtitle: String,
    val iconRes: Int,
    val legacy: Boolean = false,
) {
    CONTENT_PATCHER("Content Patcher", "统一管理卡面（含动态 .usm）、角色、音效与视频内容包", R.drawable.ic_customize_patcher),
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
    var pressedTab by remember { mutableStateOf<CustomizeTab?>(null) }
    val highlighted = pressedTab ?: lastTab
    val modernTabs = remember { CustomizeTab.entries.filterNot { it.legacy } }
    val legacyTabs = remember { CustomizeTab.entries.filter { it.legacy } }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ToysPageHeading("自定义", "选择自定义模块，点击卡片进入对应设置与资源管理。")

        SlidingHighlightBox(
            selectedKey = highlighted,
            modifier = Modifier.fillMaxWidth(),
            highlight = { CustomizeCardHalo() },
            spring = MotionSprings.Surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                modernTabs.forEach { tab ->
                    CustomizeHubCard(
                        tab = tab,
                        isHighlighted = highlighted == tab,
                        onPressedChange = { pressed ->
                            if (pressed) pressedTab = tab
                            else if (pressedTab == tab) pressedTab = null
                        },
                        onClick = { onSelect(tab) },
                        modifier = Modifier.highlightAnchor(tab),
                    )
                }

                Text(
                    text = "旧版独立皮肤包（建议使用 Content Patcher）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )

                legacyTabs.forEach { tab ->
                    CustomizeHubCard(
                        tab = tab,
                        isHighlighted = highlighted == tab,
                        onPressedChange = { pressed ->
                            if (pressed) pressedTab = tab
                            else if (pressedTab == tab) pressedTab = null
                        },
                        onClick = { onSelect(tab) },
                        modifier = Modifier.highlightAnchor(tab),
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun CustomizeHubCard(
    tab: CustomizeTab,
    isHighlighted: Boolean,
    onPressedChange: (Boolean) -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    LaunchedEffect(pressed) { onPressedChange(pressed) }

    val iconContainer = if (tab.legacy) {
        scheme.secondaryContainer.copy(alpha = 0.65f)
    } else {
        scheme.primary.copy(alpha = 0.12f)
    }
    val iconTint = if (tab.legacy) scheme.onSecondaryContainer else scheme.primary

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("customize.card.${tab.name.lowercase()}")
            .clip(RoundedCornerShape(18.dp))
            .toysPressFeedback(interactions)
            .clickable(
                role = Role.Button,
                interactionSource = interactions,
                indication = LocalIndication.current,
                onClick = onClick,
            ),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerLow.copy(alpha = if (isHighlighted) 0.78f else 0.96f),
        border = BorderStroke(
            1.dp,
            if (isHighlighted) scheme.primary.copy(alpha = 0.45f)
            else scheme.outlineVariant.copy(alpha = 0.52f),
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(tab.iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                    tint = iconTint,
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = tab.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = scheme.onSurfaceVariant.copy(alpha = 0.65f),
            )
        }
    }
}

@Composable
private fun CustomizeCardHalo() {
    val tint = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val spread = 4.dp.toPx()
                val radius = CornerRadius(18.dp.toPx() + spread)
                drawRoundRect(
                    color = tint.copy(alpha = 0.24f),
                    topLeft = Offset(-spread, -spread),
                    size = Size(size.width + spread * 2, size.height + spread * 2),
                    cornerRadius = radius,
                )
                drawRoundRect(
                    color = tint.copy(alpha = 0.72f),
                    topLeft = Offset(-spread, -spread),
                    size = Size(size.width + spread * 2, size.height + spread * 2),
                    cornerRadius = radius,
                    style = Stroke(width = 2.dp.toPx()),
                )
            },
    )
}
