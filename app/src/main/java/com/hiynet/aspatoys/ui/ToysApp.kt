package com.hiynet.aspatoys.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.data.settings.AppSettings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.core.AspatoysLink
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.loader.LoaderPage
import com.hiynet.aspatoys.ui.market.MarketNavigation
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.motion.SlidingHighlightDefaults
import com.hiynet.aspatoys.ui.motion.motionSpec
import com.hiynet.aspatoys.ui.motion.toysShuttle
import com.hiynet.aspatoys.ui.profiles.ModProfilesController
import com.hiynet.aspatoys.ui.profiles.ModProfilesSheet
import com.hiynet.aspatoys.ui.settings.BackgroundCropHost
import com.hiynet.aspatoys.ui.settings.DownloadSourceSettings
import com.hiynet.aspatoys.ui.theme.Appearance
import com.hiynet.aspatoys.ui.theme.LocalGlass
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.dock
import com.hiynet.aspatoys.ui.theme.toysBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.hiynet.aspatoys.ui.account.AccountController
import com.hiynet.aspatoys.ui.account.AccountScreen
import com.hiynet.aspatoys.ui.loader.OverviewScreen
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
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysSnackbarHost
import com.hiynet.aspatoys.ui.onboarding.LoaderOnboarding
import com.hiynet.aspatoys.ui.theme.ToysBackdrop
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import com.hiynet.aspatoys.ui.theme.OverlayAppearanceSync
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.runtime.Stable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.boundsInRoot
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.components.LocalSystemReducedMotion
import com.hiynet.aspatoys.ui.components.observeSystemReducedMotion
import kotlin.math.sqrt

/** 顶层目的地：窄屏悬浮 Dock 保留 5 项（遵循 Material 3 3–5 项规范），宽屏 NavigationRail 另外放「我的账号」。 */
enum class Destination(val label: String, val icon: Int) {
    OVERVIEW("概览", R.drawable.ic_home),
    MODS("模组", R.drawable.ic_nav_mods),
    MARKET("市场", R.drawable.ic_nav_market),
    CUSTOMIZE("自定义", R.drawable.ic_nav_customize),
    ACCOUNT("我的账号", R.drawable.ic_account_box),
    SETTINGS("设置", R.drawable.ic_nav_settings),

    /** 从概览（或提示去装加载器的页面）进入，不在底栏和侧栏里。 */
    LOADER("加载器", R.drawable.ic_customize_patcher),

    /** 从加载器页进入；设置里也有同样的一页。 */
    SOURCES("下载源", R.drawable.ic_settings_source),
}

/** 从别的页面进入、按返回会回去的页面，数字是隔了几层。 */
private val Destination.depth: Int
    get() = when (this) {
        Destination.LOADER, Destination.ACCOUNT -> 1
        Destination.SOURCES -> 2
        else -> 0
    }

private val DockDestinations = listOf(
    Destination.OVERVIEW,
    Destination.MODS,
    Destination.MARKET,
    Destination.CUSTOMIZE,
    Destination.SETTINGS,
)

/** 外部 `aspatoys://` 协议唤起事件；带自增序号确保连续点击同一链接也会重新触发。 */
data class IncomingProtocolLink(val id: Long, val link: AspatoysLink)

/**
 * App 外壳：装配依赖、持有页面状态、按窗口宽度切换导航。
 *
 * 竖屏用悬浮 Dock；横屏改用左侧 NavigationRail，
 * 让内容拿到完整高度，市场页也能左右分栏。
 */
@Composable
fun ToysApp(
    pendingLink: IncomingProtocolLink? = null,
    onConsumeLink: (Long) -> Unit = {},
) {
    val appContext = LocalContext.current.applicationContext
    val settings = remember { AppSettings(appContext) }
    var workspace by remember { mutableStateOf(settings.workspace) }
    DisposableEffect(settings) {
        val unsubscribe = settings.observeWorkspace { workspace = it }
        onDispose { unsubscribe() }
    }
    com.hiynet.aspatoys.ui.settings.UpdateAutomation()
    OverlayAppearanceSync(settings)

    val permissionVersion = ShizukuShell.permissionVersion

    /**
     * 首次使用引导：只在"还没走完引导"并且当前目标下确实没有加载器时出现。
     *
     * 老用户从旧版升上来时 `onboarding.completed` 还是 false，所以先问一次磁盘：
     * 已经装了加载器就顺手补上标记，不再打扰。读不到状态（还没授权）时交给引导，
     * 引导第一步可以跳过，不会把人卡住。
     */
    var onboarding by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(Unit) {
        if (settings.onboardingCompleted) {
            onboarding = false
            return@LaunchedEffect
        }
        // 很早的版本没有这个标记，也没存过提权方式：已经授权过 Shizuku 的继续用它，不改成内置授权。
        if (!settings.privilegeModeSaved && withContext(Dispatchers.IO) { ShizukuShell.externalShizukuGranted(appContext) }) {
            settings.privilegeMode = AppSettings.PrivilegeShizuku
            ShizukuShell.setMode(AppSettings.PrivilegeShizuku)
        }
        val status = withContext(Dispatchers.IO) {
            runCatching { LoaderInstaller(appContext, settings.gamePackage).status() }.getOrNull()
        }
        val needed = status == null || !status.shizukuGranted || !status.loaderPayload
        if (!needed) {
            // 没存过时读到的是默认值；标记一打上默认值就变了，先把现在能用的这个存下来。
            settings.privilegeMode = ShizukuShell.selectedMode()
            settings.onboardingCompleted = true
        }
        onboarding = needed
    }

    LaunchedEffect(permissionVersion, onboarding) {
        // 引导在跑（或还没判定完）的时候不要自动改目标：那一步就是让用户自己选一个。
        if (onboarding != false) return@LaunchedEffect
        if (settings.selectedGamePackage != null) return@LaunchedEffect
        val target = withContext(Dispatchers.IO) {
            if (!ShizukuShell.isServiceAlive() || !ShizukuShell.hasPermission()) return@withContext null
            val installed = runCatching { LoaderInstaller.installedGamePackages() }.getOrDefault(emptyList())
            LoaderInstaller.autoSelectPackage(installed, settings.gamePackage, settings.selectedGamePackage)
        }
        if (target != null && settings.selectedGamePackage == null && !Operations.busy) {
            settings.gamePackage = target
        }
    }

    var navigation by rememberSaveable(stateSaver = ToysNavigation.Saver) { mutableStateOf(ToysNavigation()) }
    val reducedMotion = observeSystemReducedMotion()

    LaunchedEffect(pendingLink?.id, onboarding) {
        val incoming = pendingLink ?: return@LaunchedEffect
        if (onboarding == null) return@LaunchedEffect
        if (incoming.link is AspatoysLink.Invalid) {
            Snackbars.show("这个 aspatoys 链接格式不对，打不开详情页。")
            onConsumeLink(incoming.id)
        }
    }

    if (onboarding == null) return
    if (onboarding == true) {
        CompositionLocalProvider(LocalSystemReducedMotion provides reducedMotion) {
            Box(Modifier.fillMaxSize()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    LoaderOnboarding(
                        settings = settings,
                        onModeChanged = {
                            settings.privilegeMode = it
                            ShizukuShell.setMode(it)
                        },
                        onFinished = {
                            workspace = settings.workspace
                            onboarding = false
                        },
                    )
                }
                ToysSnackbarHost(Modifier.align(Alignment.BottomCenter))
                OperationHost(pillBottomPadding = 16.dp)
            }
        }
        return
    }
    // 首次引导、手动切包、修改根目录共用同一个边界。旧队列和待删倒计时随作用域取消。
    key(workspace) {
        val container = remember { AppContainer(appContext, settings, workspace) }
        WorkspaceApp(container, navigation, { change -> navigation = change(navigation) }, reducedMotion, pendingLink, onConsumeLink)
    }
}

@Composable
private fun WorkspaceApp(
    container: AppContainer,
    navigation: ToysNavigation,
    navigate: ((ToysNavigation) -> ToysNavigation) -> Unit,
    reducedMotion: Boolean,
    pendingLink: IncomingProtocolLink?,
    onConsumeLink: (Long) -> Unit,
) {
    val appContext = container.context
    val scope = rememberCoroutineScope()
    val destination = navigation.destination
    val market = remember { MarketController(container, scope) }
    SideEffect { market.onNavigation = { event -> navigate { it.onMarket(event) } } }
    /** 底栏、侧栏和页面里的普通跳转：直接换页，不留来处。 */
    val select: (Destination) -> Unit = { target -> navigate { it.select(target) } }
    val goBack: () -> Unit = { navigate { it.back() } }
    val openAccount: () -> Unit = { navigate { it.openAccount() } }
    val openLoader: () -> Unit = { navigate { it.openLoader() } }
    val openSources: () -> Unit = { navigate { it.openSources() } }
    // 先打开详情再记来处：打开详情本身会被当成「在市场里导航」，把旧的来处清掉。
    val openMarketMod: (String) -> Unit = { modId ->
        market.openDetail(modId)
        navigate { it.openMarketDetail(modId) }
    }
    // 界面被系统重建后详情不在了，但来处还记着：重新打开那份详情，关掉后照样能回去。
    LaunchedEffect(Unit) {
        val modId = navigation.detailModId ?: return@LaunchedEffect
        if (destination != Destination.MARKET || market.showingDetail) return@LaunchedEffect
        market.openDetail(modId)
        navigate { navigation }
    }
    // 跳走再回来时，来处那一页还停在原来的子页和滚动位置；普通切换页签仍从头开始。
    val pages = rememberSaveableStateHolder()
    LaunchedEffect(navigation) {
        Destination.entries
            .filter { it != destination && it !in navigation.origins }
            .forEach(pages::removeState)
    }
    val mods = remember { ModsController(container, scope, appContext) }
    val profiles = remember { ModProfilesController(container, scope, mods) }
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
    val permissionVersion = ShizukuShell.permissionVersion
    LaunchedEffect(permissionVersion) {
        mods.reloadWorkspace()
        if (destination == Destination.ACCOUNT) account.onEnter()
    }
    val hasMods = mods.installed.isNotEmpty()
    LaunchedEffect(destination, hasMods, market.consentGranted, market.baseUrl, market.sort) {
        if (hasMods && destination in listOf(Destination.OVERVIEW, Destination.MODS, Destination.MARKET)) {
            market.checkModUpdates()
        }
    }
    LaunchedEffect(pendingLink?.id) {
        val incoming = pendingLink ?: return@LaunchedEffect
        when (val link = incoming.link) {
            is AspatoysLink.InstallMod -> {
                select(Destination.MARKET)
                market.openDetail(link.modId, link.version)
                onConsumeLink(incoming.id)
            }

            is AspatoysLink.InstallResource -> {
                select(Destination.MARKET)
                market.openResourceDetail(link.resourceId, link.version)
                onConsumeLink(incoming.id)
            }

            is AspatoysLink.Invalid -> {
                Snackbars.show("这个 aspatoys 链接格式不对，打不开详情页。")
                onConsumeLink(incoming.id)
            }
        }
    }
    val configuration = LocalConfiguration.current
    val dockFlights = remember(configuration.screenWidthDp, configuration.screenHeightDp, reducedMotion) { DockFlights() }

    // 遵循 Android 导航规范：非首页顶层目的地按系统返回键先回到来处，没有来处就回起始页（概览），子页面自带的 BackHandler 优先级更高。
    BackHandler(enabled = destination != Destination.OVERVIEW, onBack = goBack)

    CompositionLocalProvider(
        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
        LocalSystemReducedMotion provides reducedMotion,
        LocalDockFlights provides dockFlights,
    ) {
        val context = LocalContext.current
        val cropping = remember(context) { Appearance.get(context) }.let { it.cropping && it.hasImage }
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
                // 裁剪页盖住整个应用时，下面的内容不给读屏和键盘焦点。
                .then(if (cropping) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false } else Modifier),
        ) {
            val wide = maxWidth >= 600.dp
            val modal = destination == Destination.MARKET && market.showingDetail
            val density = LocalDensity.current
            val navBottomDp = with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
            val imeBottomDp = with(density) { WindowInsets.ime.getBottom(density).toDp() }

            ToysBackdrop()
            if (wide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    MarketNavigation(modal, market::dismissDetails) {
                        NavigationRail(
                            modifier = Modifier
                                .fillMaxHeight()
                                .windowInsetsPadding(
                                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                        .only(WindowInsetsSides.Start + WindowInsetsSides.Top + WindowInsetsSides.Bottom),
                                )
                                .verticalScroll(rememberScrollState()),
                            containerColor = LocalGlass.current?.run { navigation(solid.surfaceContainerLow) } ?: MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        ) {
                            Spacer(Modifier.height(12.dp))
                            Destination.entries.filter { it != Destination.LOADER && it != Destination.SOURCES }.forEach { item ->
                                val interactions = remember { MutableInteractionSource() }
                                NavigationRailItem(
                                    selected = item == if (destination == Destination.ACCOUNT) destination else navigation.tab,
                                    onClick = { select(item) },
                                    icon = {
                                        Icon(
                                            painterResource(item.icon),
                                            contentDescription = item.label,
                                            modifier = Modifier.size(24.dp).dockFlightTarget(dockFlights, item),
                                        )
                                    },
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
                            navigation = navigation,
                            wide = true,
                            market = market,
                            mods = mods,
                            profiles = profiles,
                            account = account,
                            contentPatcher = contentPatcher,
                            cards = cards,
                            homeBackground = homeBackground,
                            audio = audio,
                            skinChance = skinChance,
                            characters = characters,
                            container = container,
                            onOpenSettings = { select(Destination.SETTINGS) },
                            onOpenOverview = { select(Destination.OVERVIEW) },
                            onOpenMods = { select(Destination.MODS) },
                            onOpenLoader = openLoader,
                            onOpenSources = openSources,
                            onOpenAccount = openAccount,
                            onBack = goBack,
                            pages = pages,
                            onOpenMarketMod = openMarketMod,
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
                        navigation = navigation,
                        bottomInset = contentBottomPadding,
                        wide = false,
                        market = market,
                        mods = mods,
                        profiles = profiles,
                        account = account,
                        contentPatcher = contentPatcher,
                        cards = cards,
                        homeBackground = homeBackground,
                        audio = audio,
                        skinChance = skinChance,
                        characters = characters,
                        container = container,
                        onOpenSettings = { select(Destination.SETTINGS) },
                        onOpenOverview = { select(Destination.OVERVIEW) },
                        onOpenMods = { select(Destination.MODS) },
                        onOpenLoader = openLoader,
                        onOpenSources = openSources,
                        onOpenAccount = openAccount,
                        onBack = goBack,
                        pages = pages,
                        onOpenMarketMod = openMarketMod,
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(
                                WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                            ),
                    )
                    DockFade(modal, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(navBottomDp + 96.dp))
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .windowInsetsPadding(
                                WindowInsets.navigationBars.union(WindowInsets.displayCutout)
                                    .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                            ),
                    ) {
                        ToysDock(
                            destination = navigation.tab,
                            onSelect = { target ->
                                // 详情开着时底栏照样能用：先收起详情，再去点的那一页；点「市场」就是回到列表。
                                if (modal) market.dismissDetails()
                                select(target)
                            },
                            flights = dockFlights,
                        )
                    }
                    ToysSnackbarHost(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = contentBottomPadding + 8.dp),
                    )
                }
            }
            ModProfilesSheet(profiles)
            // 多步骤操作的进度面板：放在外壳最外层，切页签不会丢。
            // 收起后的胶囊在窄屏要让开悬浮导航栏（约 90dp 高），宽屏贴着底边。
            OperationHost(pillBottomPadding = if (wide) 16.dp else 96.dp)
            // 安装成功后封面飞进导航图标（demo-15）：画在最上层，不拦截触摸。
            DockFlightOverlay(dockFlights)
        }
        BackgroundCropHost()
    }
}

/**
 * 列表从底栏下面滚过去：越靠近屏幕底边越淡，底栏四周不会露出半截文字。
 * 市场详情的面板也从这里滚过去，那时换成面板的颜色。
 *
 * 有背景图时不能盖一条纯色：改成把背景原样画在上面，再让它从透明渐变到不透明，看起来就是内容自己淡掉了。
 */
@Composable
private fun DockFade(modal: Boolean, modifier: Modifier) {
    val glass = LocalGlass.current
    if (glass == null) {
        val scheme = MaterialTheme.colorScheme
        val fade by animateColorAsState(
            if (modal) scheme.surfaceContainerLow else scheme.background,
            motionSpec(MotionSprings.Smooth),
            label = "dock-fade",
        )
        Box(modifier.background(Brush.verticalGradient(0f to fade.copy(alpha = 0f), 0.7f to fade.copy(alpha = 0.9f), 1f to fade)))
        return
    }
    val sheet by animateFloatAsState(if (modal) 1f else 0f, motionSpec(MotionSprings.Smooth), label = "dock-fade-sheet")
    // 只有这一窄条单独成层，内容是静止的，滚动时不会重画。
    Box(
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.7f to Color.Black.copy(alpha = 0.9f), 1f to Color.Black), blendMode = BlendMode.DstIn)
            },
    ) { Box(Modifier.fillMaxSize().toysBackdrop(glass.sheet.let { it.copy(alpha = it.alpha * sheet) }) { sheet }) }
}

// 详情层与列表共用一棵布局树，导航区也应属于模态遮罩。变暗由详情层的 [windowScrim] 一起画，这里只管点击和焦点。
@Composable
private fun MarketNavigation(modal: Boolean, dismiss: () -> Unit, content: @Composable () -> Unit) {
    Box {
        Box(if (modal) Modifier.clearAndSetSemantics { }.focusProperties { canFocus = false } else Modifier) {
            content()
        }
        if (modal) {
            Box(
                Modifier.matchParentSize()
                    .clickable(interactionSource = null, indication = null, onClickLabel = "关闭详情", onClick = dismiss),
            )
        }
    }
}

@Composable
private fun DestinationContent(
    navigation: ToysNavigation,
    pages: SaveableStateHolder,
    wide: Boolean,
    market: MarketController,
    mods: ModsController,
    profiles: ModProfilesController,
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
    bottomInset: Dp = 0.dp,
    onOpenOverview: () -> Unit = {},
    onOpenMods: () -> Unit = {},
    onOpenLoader: () -> Unit = {},
    onOpenSources: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onBack: () -> Unit = {},
    onOpenMarketMod: (String) -> Unit = {},
) {
    val availableUpdates = remember(market.catalog, market.consentGranted, mods.installed, mods.pendingDeleteIds) {
        market.updatesFor(mods.installed, mods.pendingDeleteIds)
    }
    Box(modifier = modifier) {
        val reducedMotion = rememberReducedMotion()
        AnimatedContent(
            targetState = navigation.destination,
            transitionSpec = {
                if (targetState.depth != initialState.depth) {
                    toysShuttle(forward = targetState.depth > initialState.depth, reduced = reducedMotion)
                } else if (reducedMotion) {
                    fadeIn(snap()) togetherWith fadeOut(snap())
                } else {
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
                }
            },
            label = "destination",
        ) { target ->
            // 各页自己把 bottomInset 加进滚动内容，从底栏下面滚过去。
            pages.SaveableStateProvider(target) {
                when (target) {
                    Destination.OVERVIEW -> OverviewScreen(
                        mods = mods,
                        settings = container.settings,
                        bottomInset = bottomInset,
                        updateCount = availableUpdates.size,
                        onOpenUpdates = {
                            mods.requestUpdates()
                            onOpenMods()
                        },
                        onUpdateAll = { market.updateMods(availableUpdates.values.toList(), mods::refresh) },
                        onModeChanged = { mode ->
                            container.settings.privilegeMode = mode
                            ShizukuShell.setMode(mode)
                        },
                        onOpenLoader = onOpenLoader,
                        onOpenAccount = onOpenAccount,
                        profiles = profiles,
                    )

                    Destination.LOADER -> LoaderPage(
                        mods = mods,
                        settings = container.settings,
                        bottomInset = bottomInset,
                        onBack = onBack,
                        onAuthorize = onOpenOverview,
                        onOpenSettings = onOpenSettings,
                        onChangeSource = onOpenSources,
                    )

                    Destination.SOURCES -> DownloadSourceSettings(bottomInset, onBack)

                    Destination.MODS -> ModsScreen(
                        controller = mods,
                        bottomInset = bottomInset,
                        updates = availableUpdates,
                        updatingId = market.download?.modId,
                        onUpdate = { market.updateMods(listOf(it), mods::refresh) },
                        onOpenMarket = onOpenMarketMod,
                        onCheckUpdates = { market.checkModUpdates(force = true) },
                        onOpenOverview = onOpenOverview,
                        onOpenLoader = onOpenLoader,
                        onOpenProfiles = { profiles.open() },
                    )

                    Destination.MARKET -> MarketScreen(controller = market, bottomInset = bottomInset)

                    Destination.CUSTOMIZE -> CustomizeScreen(
                        gamePackage = container.workspace.gamePackage,
                        loaderRoot = container.workspace.loaderRootPath,
                        contentPatcher = contentPatcher,
                        cards = cards,
                        homeBackground = homeBackground,
                        audio = audio,
                        skinChance = skinChance,
                        characters = characters,
                        loaderVersion = container.loader.version,
                        onOpenMarketMod = onOpenMarketMod,
                        onOpenLoader = onOpenLoader,
                        bottomInset = bottomInset,
                    )

                    Destination.ACCOUNT -> AccountScreen(
                        controller = account,
                        onOpenMarketMod = onOpenMarketMod,
                        onOpenLoader = onOpenLoader,
                        // 宽屏侧栏里有「我的账号」，直接点进来时没有来处，不需要返回按钮。
                        onBack = onBack.takeIf { !wide || navigation.accountOrigin != null },
                        bottomInset = bottomInset,
                    )

                    Destination.SETTINGS -> SettingsScreen(
                        settings = container.settings,
                        onChanged = {
                            market.reloadSettings()
                            if (container.workspace == container.settings.workspace) mods.reloadWorkspace()
                        },
                        onAcceptConsent = market::acceptConsent,
                        bottomInset = bottomInset,
                    )
                }
            }
        }
    }
}


/** 底部悬浮导航栏。选中底板只有一块，换页时用弹簧滑到新图标身后（demo-05）。 */
@Composable
internal fun ToysDock(
    destination: Destination,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
    flights: DockFlights? = null,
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
            // 列表会从底栏下面滚过去，所以只留一点点透明，免得文字透上来。
            color = LocalGlass.current?.run { navigation(solid.dock) } ?: scheme.dock.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.35f)),
            shadowElevation = 0.dp,
        ) {
            SlidingHighlightBox(
                selectedKey = destination.takeIf { it in DockDestinations },
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                highlight = { SlidingHighlightDefaults.Pill(color = scheme.secondaryContainer, shadowElevation = 0.dp) },
                spring = MotionSprings.Snappy,
            ) {
                Row(
                    Modifier.selectableGroup(),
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
                                .clip(ToysShape.Large)
                                .toysPressFeedback(interactions)
                                .selectable(
                                    selected = selected,
                                    role = Role.Tab,
                                    interactionSource = interactions,
                                    indication = androidx.compose.foundation.LocalIndication.current,
                                    // 停在加载器、账号这类子页时，点已高亮的那一项就是回到它本身。
                                    onClick = { onSelect(item) },
                                )
                                .heightIn(min = 54.dp)
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                        ) {
                            Box(
                                modifier = Modifier
                                    .highlightAnchor(item)
                                    .then(if (flights != null) Modifier.dockFlightTarget(flights, item) else Modifier)
                                    .height(30.dp)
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
                                fontSize = 11.sp,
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
}

// ============================== 封面飞入导航（demo-15） ==============================

/**
 * 安装成功后「封面缩略图沿弧线飞进导航图标」的调度器（demo-15 弧线归档入袋）。
 *
 * Dock（竖屏）或 NavigationRail（横屏）的图标用 [dockFlightTarget] 登记自己在根坐标里的位置；
 * 页面调 [launch] 把封面从它当前的位置抛向目标图标，[DockFlightOverlay] 在外壳最上层画飞行，
 * 落入时目标图标弹一下（[bump]）。减少动画时调用方不发射即可。
 */
@Stable
class DockFlights {
    /** 各导航图标的根坐标位置；只在布局阶段写、发射时读，不需要是 State。 */
    internal val targets = mutableMapOf<Destination, Rect>()
    internal val flights = mutableStateListOf<DockFlight>()
    internal val bumps = mutableStateMapOf<Destination, Int>()
    private var nextId = 0L

    /**
     * 把封面从 [fromInRoot]（根坐标，像素）抛向 [target] 的图标。
     * [cover] 为空时画 [fallback] 的首字。目标图标还没登记位置（比如被引导页挡着）时返回 false。
     */
    fun launch(fromInRoot: Rect, cover: ImageBitmap?, fallback: String, target: Destination): Boolean {
        val to = targets[target] ?: return false
        flights += DockFlight(nextId++, fromInRoot, to, cover, fallback, target)
        return true
    }

    /** 让 [target] 的图标单独弹一下（没有起点可飞时用）。 */
    fun bump(target: Destination) {
        bumps[target] = (bumps[target] ?: 0) + 1
    }
}

internal class DockFlight(
    val id: Long,
    val from: Rect,
    val to: Rect,
    val cover: ImageBitmap?,
    val fallback: String,
    val target: Destination,
) {
    val progress = Animatable(0f)
}

/** 外壳提供的飞行调度器；不在 [ToysApp] 里（比如 Preview）时为 null。 */
val LocalDockFlights = staticCompositionLocalOf<DockFlights?> { null }

/** 原版 demo-15 的飞行时长 0.46s 是桌面尺度；手机上从详情飞到底栏路程长得多，稍放慢一点。 */
private const val DockFlightMillis = 560

/** 原版 ease: [0.22, 1, 0.36, 1]，起步快、落袋前收住。 */
private val DockFlightEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 导航图标：登记位置，并在收到封面时轻弹一下（先快速放大，再用低阻尼弹簧回到原大小）。
 * 位置登记放在缩放之前，量到的是静止时的尺寸。
 */
@Composable
internal fun Modifier.dockFlightTarget(flights: DockFlights, item: Destination): Modifier {
    val reducedMotion = rememberReducedMotion()
    val scale = remember { Animatable(1f) }
    val bump = flights.bumps[item] ?: 0
    // 横竖屏切换会重建导航：只对之后新增的落入做反应，不把旧计数补弹一次。
    var handled by remember { mutableIntStateOf(bump) }
    LaunchedEffect(bump, reducedMotion) {
        if (reducedMotion) scale.snapTo(1f)
        if (bump == handled) return@LaunchedEffect
        handled = bump
        if (reducedMotion) return@LaunchedEffect
        scale.animateTo(1.18f, tween(90, easing = FastOutLinearInEasing))
        scale.animateTo(1f, spring(dampingRatio = 0.42f, stiffness = 520f))
    }
    return this
        .onGloballyPositioned {
            val bounds = it.boundsInRoot()
            if (bounds.isEmpty) flights.targets.remove(item) else flights.targets[item] = bounds
        }
        .graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        }
}

/** 飞行覆盖层：铺满外壳、不处理触摸；没有飞行时什么都不画。 */
@Composable
private fun DockFlightOverlay(flights: DockFlights) {
    if (flights.flights.isEmpty()) return
    val origin = remember { FlightOrigin() }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin.value = it.positionInRoot() }) {
        flights.flights.toList().forEach { flight ->
            key(flight.id) {
                FlyingCover(
                    flight = flight,
                    origin = origin,
                    onArrive = { flights.bump(flight.target) },
                    onDone = { flights.flights.remove(flight) },
                )
            }
        }
    }
}

private class FlightOrigin(var value: Offset = Offset.Zero)

/**
 * 一张飞行中的封面。轨迹是二次贝塞尔：照原版「途中先抬到两端较高者上方一点再落下」，
 * 反解控制点让弧线的最高点正好比起止点中较高的那个再高 32dp；
 * 缩放照原版 1 → 1.06 → 收成图标大小，最后一小段淡出，像是钻进了图标里。
 */
@Composable
private fun FlyingCover(
    flight: DockFlight,
    origin: FlightOrigin,
    onArrive: () -> Unit,
    onDone: () -> Unit,
) {
    val density = LocalDensity.current
    val startSize = with(density) { minOf(flight.from.width, flight.from.height).toDp() }
    val endPx = with(density) { 26.dp.toPx() }
    val liftPx = with(density) { 32.dp.toPx() }
    val p0 = flight.from.center
    val p2 = flight.to.center
    val control = remember(p0, p2, liftPx) {
        // 最高点 m（屏幕坐标 y 向下，越小越高）；二次贝塞尔 y 方向极值为 m 时控制点 cy = m - √((y0-m)(y2-m))。
        val m = minOf(p0.y, p2.y) - liftPx
        Offset((p0.x + p2.x) / 2f, m - sqrt((p0.y - m) * (p2.y - m)))
    }
    LaunchedEffect(flight) {
        var arrived = false
        flight.progress.animateTo(1f, tween(DockFlightMillis, easing = DockFlightEasing)) {
            // 基本到位就让图标接住，不等最后那段淡出。
            if (!arrived && value >= 0.92f) {
                arrived = true
                onArrive()
            }
        }
        if (!arrived) onArrive()
        onDone()
    }
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(startSize)
            .graphicsLayer {
                val t = flight.progress.value
                val u = 1f - t
                val x = u * u * p0.x + 2f * u * t * control.x + t * t * p2.x - origin.value.x
                val y = u * u * p0.y + 2f * u * t * control.y + t * t * p2.y - origin.value.y
                translationX = x - size.width / 2f
                translationY = y - size.height / 2f
                val endScale = (endPx / size.width).coerceAtMost(1f)
                val s = if (t < 0.5f) 1f + 0.06f * (t / 0.5f) else 1.06f + (endScale - 1.06f) * ((t - 0.5f) / 0.5f)
                scaleX = s
                scaleY = s
                alpha = if (t > 0.85f) (1f - (t - 0.85f) / 0.15f).coerceIn(0f, 1f) else 1f
                shadowElevation = 10.dp.toPx() * u
                shape = ToysShape.Small
                clip = true
            }
            .background(scheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val cover = flight.cover
        if (cover != null) {
            Image(
                bitmap = cover,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                flight.fallback.take(1).ifBlank { "?" },
                style = MaterialTheme.typography.titleLarge,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}
