package com.hiynet.aspatoys.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.ShizukuShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.hiynet.aspatoys.ui.account.AccountController
import com.hiynet.aspatoys.ui.account.AccountScreen
import com.hiynet.aspatoys.ui.loader.LoaderScreen
import com.hiynet.aspatoys.ui.market.MarketController
import com.hiynet.aspatoys.ui.market.MarketScreen
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.aspatoys.ui.mods.ModsScreen
import com.hiynet.aspatoys.ui.customize.AudioController
import com.hiynet.aspatoys.ui.customize.CardCustomizationController
import com.hiynet.aspatoys.ui.customize.CharacterController
import com.hiynet.aspatoys.ui.customize.ContentPatcherController
import com.hiynet.aspatoys.ui.customize.SkinChanceController
import com.hiynet.aspatoys.ui.customize.CustomizeScreen
import com.hiynet.aspatoys.ui.customize.HomeBackgroundController
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.hiynet.aspatoys.ui.settings.SettingsScreen
import com.hiynet.aspatoys.ui.components.OperationHost
import com.hiynet.aspatoys.ui.components.ToysSnackbarHost
import com.hiynet.aspatoys.ui.onboarding.LoaderOnboarding
import com.hiynet.aspatoys.ui.theme.ToysBackdrop
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import com.hiynet.aspatoys.ui.theme.OverlayAppearanceSync

/** 顶层目的地：窄屏悬浮 Dock 保留 5 项（遵循 Material 3 3–5 项规范），宽屏 NavigationRail 全部展示。 */
enum class Destination(val label: String, val icon: Int) {
    MODS("模组", R.drawable.ic_nav_mods),
    MARKET("市场", R.drawable.ic_nav_market),
    CUSTOMIZE("自定义", R.drawable.ic_nav_customize),
    LOADER("加载器", R.drawable.ic_nav_loader),
    ACCOUNT("我的账号", R.drawable.ic_account_box),
    SETTINGS("设置", R.drawable.ic_nav_settings),
}

private val DockDestinations = listOf(
    Destination.MODS,
    Destination.MARKET,
    Destination.CUSTOMIZE,
    Destination.LOADER,
    Destination.SETTINGS,
)

/**
 * App 外壳：装配依赖、持有页面状态、按窗口宽度切换导航。
 *
 * 竖屏用悬浮 Dock；横屏改用左侧 NavigationRail，
 * 让内容拿到完整高度，市场页也能左右分栏。
 */
@Composable
fun ToysApp() {
    val appContext = LocalContext.current.applicationContext
    val container = remember { AppContainer(appContext) }
    val scope = rememberCoroutineScope()
    val market = remember { MarketController(container, scope) }
    val mods = remember { ModsController(container, scope, appContext) }
    val cards = remember { CardCustomizationController(container, scope, appContext) }
    val contentPatcher = remember { ContentPatcherController(container, scope, appContext, cards.store) }
    val homeBackground = remember { HomeBackgroundController(container, scope, appContext) }
    val audio = remember { AudioController(container, scope, appContext) }
    val skinChance = remember { SkinChanceController(container, scope, appContext) }
    val characters = remember { CharacterController(container, scope, appContext) }
    val account = remember { AccountController(container, scope) }
    DisposableEffect(Unit) {
        onDispose { account.disconnect() }
    }
    com.hiynet.aspatoys.ui.settings.UpdateAutomation()
    OverlayAppearanceSync(container.settings)

    val permissionVersion = ShizukuShell.permissionVersion

    /**
     * 首次使用引导：只在"还没走完引导"并且当前目标下确实没有加载器时出现。
     *
     * 老用户从旧版升上来时 `onboarding.completed` 还是 false，所以先问一次磁盘：
     * 已经装了加载器就顺手补上标记，不再打扰。读不到状态（还没授权）时交给引导，
     * 引导第一步可以跳过，不会把人卡住。
     */
    var onboarding by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(permissionVersion) {
        if (container.settings.onboardingCompleted) {
            onboarding = false
            return@LaunchedEffect
        }
        val status = withContext(Dispatchers.IO) {
            runCatching { LoaderInstaller(appContext, container.settings.gamePackage).status() }.getOrNull()
        }
        val needed = status == null || !status.shizukuGranted || !status.loaderPayload
        if (!needed) container.settings.onboardingCompleted = true
        onboarding = needed
    }

    LaunchedEffect(permissionVersion, onboarding) {
        // 引导在跑（或还没判定完）的时候不要自动改目标：那一步就是让用户自己选一个。
        if (onboarding != false) return@LaunchedEffect
        if (container.settings.selectedGamePackage != null) return@LaunchedEffect
        val target = withContext(Dispatchers.IO) {
            if (!ShizukuShell.isServiceAlive() || !ShizukuShell.hasPermission()) return@withContext null
            val installed = runCatching { LoaderInstaller.installedGamePackages() }.getOrDefault(emptyList())
            LoaderInstaller.autoSelectPackage(installed, container.settings.gamePackage, container.settings.selectedGamePackage)
        }
        if (target != null) {
            container.settings.gamePackage = target
            mods.reloadWorkspace()
        }
    }

    var destination by rememberSaveable { mutableStateOf(Destination.MODS) }

    // 遵循 Android 导航规范：非首页顶层目的地按系统返回键先回到起始页（模组），子页面自带的 BackHandler 优先级更高。
    BackHandler(enabled = onboarding != true && destination != Destination.MODS) {
        destination = Destination.MODS
    }

    CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val wide = maxWidth >= 600.dp
            val density = LocalDensity.current
            val navBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }

            ToysBackdrop(settings = container.settings)
            if (wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        modifier = Modifier
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Start + WindowInsetsSides.Top + WindowInsetsSides.Bottom),
                            )
                            .verticalScroll(rememberScrollState()),
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                    ) {
                        Spacer(Modifier.height(12.dp))
                        Destination.entries.forEach { item ->
                            val interactions = remember { MutableInteractionSource() }
                            NavigationRailItem(
                                selected = item == destination,
                                onClick = { if (destination != item) destination = item },
                                icon = { Icon(painterResource(item.icon), contentDescription = item.label) },
                                label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                modifier = Modifier.toysPressFeedback(interactions),
                                interactionSource = interactions,
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing
                                    .only(WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom),
                            ),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        DestinationContent(
                            destination = destination,
                            wide = true,
                            market = market,
                            mods = mods,
                            account = account,
                            contentPatcher = contentPatcher,
                            cards = cards,
                            homeBackground = homeBackground,
                            audio = audio,
                            skinChance = skinChance,
                            characters = characters,
                            container = container,
                            onOpenSettings = { destination = Destination.SETTINGS },
                            onOpenLoader = { destination = Destination.LOADER },
                            onOpenAccount = { destination = Destination.ACCOUNT },
                            onBackHome = { destination = Destination.MODS },
                            onOpenMarketMod = { modId ->
                                destination = Destination.MARKET
                                market.openDetail(modId)
                            },
                            modifier = if (destination == Destination.MARKET) Modifier.fillMaxSize()
                                else Modifier.widthIn(max = 980.dp).fillMaxHeight(),
                        )
                        ToysSnackbarHost(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))
                    }
                }
            } else {
                // 底部悬浮 Dock 锚定在屏幕底边（仅避让系统导航栏，不随软键盘顶起）；
                // 内容区底部取 max(Dock 预留, 键盘高度)，键盘收起时不遮挡列表尾部，键盘弹出时输入框紧贴键盘上方。
                val contentBottomPadding = maxOf(navBottomDp + 90.dp, imeBottomDp)
                Box(modifier = Modifier.fillMaxSize()) {
                    DestinationContent(
                        destination = destination,
                        wide = false,
                        market = market,
                        mods = mods,
                        account = account,
                        contentPatcher = contentPatcher,
                        cards = cards,
                        homeBackground = homeBackground,
                        audio = audio,
                        skinChance = skinChance,
                        characters = characters,
                        container = container,
                        onOpenSettings = { destination = Destination.SETTINGS },
                        onOpenLoader = { destination = Destination.LOADER },
                        onOpenAccount = { destination = Destination.ACCOUNT },
                        onBackHome = { destination = Destination.MODS },
                        onOpenMarketMod = { modId ->
                            destination = Destination.MARKET
                            market.openDetail(modId)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                            )
                            .padding(bottom = contentBottomPadding),
                    )
                    ToysDock(
                        destination = destination,
                        onSelect = { destination = it },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(
                                WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                            ),
                    )
                    ToysSnackbarHost(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = contentBottomPadding + 8.dp),
                    )
                }
            }
            if (onboarding == true) {
                // 首次使用引导：整屏盖住外壳；进度面板画在它上面（下面那行 OperationHost）。
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LoaderOnboarding(
                        settings = container.settings,
                        onModeChanged = { mode ->
                            container.settings.privilegeMode = mode
                            ShizukuShell.setMode(mode)
                        },
                        onFinished = {
                            onboarding = false
                            mods.reloadWorkspace()
                        },
                    )
                }
            }
            // 多步骤操作的进度面板：放在外壳最外层，切页签不会丢。
            // 收起后的胶囊在窄屏要让开悬浮导航栏（约 90dp 高），宽屏贴着底边。
            OperationHost(pillBottomPadding = if (wide) 16.dp else 96.dp)
        }
    }
}

@Composable
private fun DestinationContent(
    destination: Destination,
    wide: Boolean,
    market: MarketController,
    mods: ModsController,
    account: AccountController,
    contentPatcher: ContentPatcherController,
    cards: CardCustomizationController,
    homeBackground: HomeBackgroundController,
    audio: AudioController,
    skinChance: SkinChanceController,
    characters: CharacterController,
    container: AppContainer,
    onOpenSettings: () -> Unit,
    modifier: Modifier,
    onOpenLoader: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onBackHome: () -> Unit = {},
    onOpenMarketMod: (String) -> Unit = {},
) {
    Box(modifier = modifier) {
        AnimatedContent(
            targetState = destination,
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val direction = if (forward) 1 else -1
                (slideInHorizontally(
                    animationSpec = tween(ToysMotion.Enter, easing = ToysMotion.Easing),
                    initialOffsetX = { (it * 0.025f).toInt() * direction },
                ) + fadeIn(tween(ToysMotion.Enter))) togetherWith
                    (slideOutHorizontally(
                        animationSpec = tween(ToysMotion.Exit, easing = ToysMotion.Easing),
                        targetOffsetX = { -(it * 0.015f).toInt() * direction },
                    ) + fadeOut(tween(ToysMotion.Fast)))
            },
            label = "destination",
        ) { target ->
            when (target) {
                Destination.MODS -> ModsScreen(
                    controller = mods,
                    onOpenLoader = onOpenLoader,
                    onOpenAccount = onOpenAccount,
                )

                Destination.MARKET -> MarketScreen(controller = market)

                Destination.CUSTOMIZE -> CustomizeScreen(
                    gamePackage = container.settings.gamePackage,
                    loaderRoot = container.settings.loaderRootPath,
                    contentPatcher = contentPatcher,
                    cards = cards,
                    homeBackground = homeBackground,
                    audio = audio,
                    skinChance = skinChance,
                    characters = characters,
                    loaderVersion = container.loader.version,
                    onOpenMarketMod = onOpenMarketMod,
                    onOpenLoader = onOpenLoader,
                )

                Destination.LOADER -> LoaderScreen(
                    mods = mods,
                    settings = container.settings,
                    onModeChanged = { mode ->
                        container.settings.privilegeMode = mode
                        ShizukuShell.setMode(mode)
                    },
                    onOpenSettings = onOpenSettings,
                    onLoaderChanged = { container.loader.invalidate() },
                )

                Destination.ACCOUNT -> AccountScreen(
                    controller = account,
                    onOpenMarketMod = onOpenMarketMod,
                    onOpenLoader = onOpenLoader,
                    onBack = if (wide) null else onBackHome,
                )

                Destination.SETTINGS -> SettingsScreen(
                    settings = container.settings,
                    onChanged = {
                        market.reloadSettings()
                        mods.reloadWorkspace()
                    },
                    onReviewConsent = { market.reviewConsent() },
                    onOpenAccount = onOpenAccount,
                )
            }
        }
    }
}


/** 具有半透明与 Material 3 原生胶囊指示器风格的底部悬浮导航栏。 */
@Composable
internal fun ToysDock(
    destination: Destination,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier
            .testTag("navigation.dock")
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
            shape = RoundedCornerShape(32.dp),
            color = scheme.surfaceContainer.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
            shadowElevation = 0.dp,
        ) {
            Row(
                Modifier
                    .selectableGroup()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DockDestinations.forEach { item ->
                    val selected = item == destination
                    val interactions = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .testTag("navigation.${item.name.lowercase()}")
                            .clip(RoundedCornerShape(20.dp))
                            .toysPressFeedback(interactions)
                            .selectable(
                                selected = selected,
                                role = Role.Tab,
                                interactionSource = interactions,
                                indication = androidx.compose.foundation.LocalIndication.current,
                                onClick = { if (!selected) onSelect(item) },
                            )
                            .heightIn(min = 54.dp)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Box(
                            modifier = Modifier
                                .height(30.dp)
                                .clip(RoundedCornerShape(15.dp))
                                .background(
                                    if (selected) scheme.secondaryContainer.copy(alpha = 0.85f)
                                    else Color.Transparent
                                )
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(item.icon),
                                contentDescription = null,
                                tint = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
