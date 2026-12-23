package com.hiynet.aspatoys.ui.settings

import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.components.Operations
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingHighlightBox
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.shake
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.core.AspatoysProtocol
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.data.settings.ThemeMode
import com.hiynet.aspatoys.ui.components.DiagnosticExportButton
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.rememberStoragePermissionRequest
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.ToysSection
import com.hiynet.aspatoys.ui.theme.rememberThemeMode
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/** 设置分区定义。 */
enum class SettingsSection(
    val title: String,
    val subtitle: String,
    val iconRes: Int,
) {
    APPEARANCE("外观", "主题模式与显示效果", R.drawable.ic_settings_theme),
    OVERLAY("悬浮窗", "分组与正方形窗口大小", R.drawable.ic_nav_mods),
    BACKGROUND("背景", "自定义应用背景图", R.drawable.ic_settings_wallpaper),
    MARKET("市场", "模组市场地址与免责声明", R.drawable.ic_nav_market),
    LANGUAGE("语言", "界面与市场展示语言", R.drawable.ic_settings_language),
    STORAGE("目录与存储", "加载器目录与下载存储位置", R.drawable.ic_settings_storage),
    UPDATES("软件更新", "检查、下载和安装软件更新", R.drawable.ic_settings_info),
    ABOUT("关于", "版本信息、作者与联系方式", R.drawable.ic_settings_info),
}

/**
 * 重做后的设置页：
 * - 默认展示分区列表（分类导航）；
 * - 点击具体分区进入该分区的详细设置；
 * - 支持返回按钮及系统返回键。
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChanged: () -> Unit,
    onReviewConsent: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAccount: (() -> Unit)? = null,
) {
    var currentSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    /** 上次进入过的分区：回到列表时高亮底板停在这里，告诉用户刚从哪儿回来。 */
    var lastSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val selectedTheme by rememberThemeMode(settings)
    val context = LocalContext.current
    var accessGranted by remember { mutableStateOf(StorageAccess.hasAccess(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                accessGranted = StorageAccess.hasAccess(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val reducedMotion = rememberReducedMotion()

    // 列表 ↔ 详情双向穿梭（demo-12）：前进时详情从右侧滑入、列表向左让位；返回时反向。
    AnimatedContent(
        targetState = currentSection,
        transitionSpec = {
            if (reducedMotion) {
                fadeIn(tween(ToysMotion.Fast)).togetherWith(fadeOut(tween(ToysMotion.Fast)))
            } else if (targetState != null) {
                (slideInHorizontally(ShuttleSpring) { it / 4 } + fadeIn(tween(ToysMotion.Enter)))
                    .togetherWith(slideOutHorizontally(ShuttleSpring) { -it / 6 } + fadeOut(tween(ToysMotion.Fast)))
            } else {
                (slideInHorizontally(ShuttleSpring) { -it / 6 } + fadeIn(tween(ToysMotion.Enter)))
                    .togetherWith(slideOutHorizontally(ShuttleSpring) { it / 4 } + fadeOut(tween(ToysMotion.Fast)))
            }
        },
        label = "settings-sections",
        modifier = modifier.fillMaxSize(),
    ) { section ->
        if (section == null) {
            SettingsCategoryList(
                settings = settings,
                selectedTheme = selectedTheme,
                accessGranted = accessGranted,
                lastSection = lastSection,
                onSelectSection = {
                    lastSection = it
                    currentSection = it
                },
                onOpenAccount = onOpenAccount,
            )
        } else {
            BackHandler(enabled = section == currentSection) { currentSection = null }
            SettingsDetailView(
                section = section,
                settings = settings,
                selectedTheme = selectedTheme,
                accessGranted = accessGranted,
                onAccessChanged = { accessGranted = it },
                onChanged = onChanged,
                onReviewConsent = onReviewConsent,
                onBack = { currentSection = null },
            )
        }
    }
}

/**
 * 分区列表页。
 *
 * 列表身后有一块游走高亮底板（demo-09，共用 [SlidingHighlightBox]）：按下哪一项，底板就带弹簧滑到哪一项；
 * 松手后回到 [lastSection]（刚从哪个分区回来）。
 */
@Composable
private fun SettingsCategoryList(
    settings: AppSettings,
    selectedTheme: ThemeMode,
    accessGranted: Boolean,
    lastSection: SettingsSection?,
    onSelectSection: (SettingsSection) -> Unit,
    onOpenAccount: (() -> Unit)? = null,
) {
    var pressedSection by remember { mutableStateOf<SettingsSection?>(null) }
    val highlighted = pressedSection ?: lastSection

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ToysPageHeading("设置", "选择分类以调整相关配置与选项。")

        if (onOpenAccount != null) {
            val accountInteractions = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .toysPressFeedback(accountInteractions)
                    .clickable(
                        role = Role.Button,
                        interactionSource = accountInteractions,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = onOpenAccount,
                    ),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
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
                            .size(42.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_account_box),
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "我的账号",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "连接游戏服务器查看生涯、角色、好友、战绩与查玩家",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        SlidingHighlightBox(
            selectedKey = highlighted,
            modifier = Modifier.fillMaxWidth(),
            highlight = {
                SectionHalo()
            },
            spring = MotionSprings.Surface,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                SettingsSection.entries.forEach { section ->
                    val interactions = remember { MutableInteractionSource() }
                    val pressed by interactions.collectIsPressedAsState()
                    LaunchedEffect(pressed) {
                        if (pressed) pressedSection = section
                        else if (pressedSection == section) pressedSection = null
                    }
                    val summary = getSectionSummary(section, settings, selectedTheme, accessGranted)
                    val isHighlighted = highlighted == section

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .highlightAnchor(section)
                            .clip(RoundedCornerShape(18.dp))
                            .toysPressFeedback(interactions)
                            .clickable(
                                interactionSource = interactions,
                                indication = androidx.compose.foundation.LocalIndication.current,
                                onClick = { onSelectSection(section) },
                            ),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(
                            alpha = if (isHighlighted) 0.78f else 0.96f,
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (isHighlighted) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.52f)
                            },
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
                                    .size(42.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(section.iconRes),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = section.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_right),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

/**
 * 游走底板的样子：分区卡片本身几乎不透明，底板画成卡片外沿一圈主题色光晕，
 * 从卡片四周露出来，滑移时一眼能看到。
 */
@Composable
private fun SectionHalo() {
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

/** 分区摘要说明。 */
private fun getSectionSummary(
    section: SettingsSection,
    settings: AppSettings,
    selectedTheme: ThemeMode,
    accessGranted: Boolean,
): String = when (section) {
    SettingsSection.APPEARANCE -> when (selectedTheme) {
        ThemeMode.SYSTEM -> "跟随系统"
        ThemeMode.LIGHT -> "明亮模式"
        ThemeMode.DARK -> "暗黑模式"
    }
    SettingsSection.OVERLAY -> "自定义侧栏分组与显示大小"
    SettingsSection.BACKGROUND -> if (settings.backgroundImage.isEmpty()) "默认背景" else "自选背景"
    SettingsSection.MARKET -> {
        val host = settings.marketBaseUrl.removePrefix("https://").removePrefix("http://")
        val consent = if (settings.marketConsentGranted) "已同意" else "未同意"
        "$host · $consent"
    }
    SettingsSection.LANGUAGE -> when (settings.languageOverride) {
        "zh-Hans" -> "简体中文"
        "zh-Hant" -> "繁體中文"
        "en" -> "English"
        "ja" -> "日本語"
        else -> "跟随系统"
    }
    SettingsSection.STORAGE -> {
        val perm = if (accessGranted) "已授权" else "未授权"
        "${settings.loaderRoot.path} · $perm"
    }
    SettingsSection.UPDATES -> "自动检查与下载更新"
    SettingsSection.ABOUT -> "v${BuildConfig.VERSION_NAME} · 联系方式与致谢"
}

/** 详细设置视图。 */
@Composable
private fun SettingsDetailView(
    section: SettingsSection,
    settings: AppSettings,
    selectedTheme: ThemeMode,
    accessGranted: Boolean,
    onAccessChanged: (Boolean) -> Unit,
    onChanged: () -> Unit,
    onReviewConsent: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val openUrl: (String) -> Unit = { url ->
        val target = AspatoysProtocol.withInternalOrigin(url) ?: url
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            Snackbars.show("无法打开浏览器，已复制链接到剪贴板")
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("URL", target))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 顶部返回栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val backInteractions = remember { MutableInteractionSource() }
            Surface(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .toysPressFeedback(backInteractions)
                    .clickable(
                        role = Role.Button,
                        interactionSource = backInteractions,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = onBack,
                    ),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "返回",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                SettingsBreadcrumb(section = section, onBack = onBack)
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = section.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 分区内容
        when (section) {
            SettingsSection.APPEARANCE -> {
                ToysSection("主题模式") {
                    Text(
                        "主题切换立即生效，并在下次打开时保留。已安装的游戏内悬浮窗会在 Shizuku / Root 连接时同步；跟随系统可在游戏内自动切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(Modifier.fillMaxWidth().selectableGroup().padding(vertical = 4.dp)) {
                        listOf(
                            ThemeMode.SYSTEM to "跟随系统",
                            ThemeMode.LIGHT to "明亮",
                            ThemeMode.DARK to "暗黑",
                        ).forEach { (mode, label) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .selectable(
                                        selected = selectedTheme == mode,
                                        role = Role.RadioButton,
                                        onClick = { if (selectedTheme != mode) settings.themeMode = mode },
                                    )
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(selected = selectedTheme == mode, onClick = null)
                                Text(
                                    label,
                                    modifier = Modifier.padding(start = 12.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
            }

            SettingsSection.OVERLAY -> { OverlaySettings(settings) }

            SettingsSection.BACKGROUND -> {
                ToysSection("应用背景") {
                    BackgroundSettings(settings)
                }
            }

            SettingsSection.MARKET -> {
                var baseUrlDraft by remember(settings.marketBaseUrl) { mutableStateOf(settings.marketBaseUrl) }
                var notice by remember { mutableStateOf<String?>(null) }
                /** 地址非法时的提示；每次点保存失败都让输入框抖一下（demo-02）。 */
                var urlError by remember { mutableStateOf<String?>(null) }
                var urlErrorCount by remember { mutableIntStateOf(0) }

                ToysSection("市场服务器") {
                    OutlinedTextField(
                        value = baseUrlDraft,
                        onValueChange = {
                            baseUrlDraft = it
                            notice = null
                            urlError = null
                        },
                        label = { Text("市场地址") },
                        singleLine = true,
                        isError = urlError != null,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (!validServerPrefix(baseUrlDraft, mirror = false)) {
                                urlError = "请输入含主机名的 HTTP 或 HTTPS 地址，不含账号、查询参数或片段。"
                                urlErrorCount++
                                return@KeyboardActions
                            }
                            urlError = null
                            settings.marketBaseUrl = baseUrlDraft
                            baseUrlDraft = settings.marketBaseUrl
                            notice = "市场地址已保存。"
                            onChanged()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }),
                        modifier = Modifier.fillMaxWidth().shake(urlErrorCount),
                    )
                    ErrorCapsule(urlError)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(onClick = {
                            // 和 AppSettings 同一套规则：非空却会被打回默认值的地址，先拦下来提示，免得悄悄存成默认。
                            if (!validServerPrefix(baseUrlDraft, mirror = false)) {
                                urlError = "请输入含主机名的 HTTP 或 HTTPS 地址，不含账号、查询参数或片段。"
                                urlErrorCount++
                                return@Button
                            }
                            urlError = null
                            settings.marketBaseUrl = baseUrlDraft
                            baseUrlDraft = settings.marketBaseUrl
                            notice = "市场地址已保存。"
                            onChanged()
                        }) { Text("保存") }
                        OutlinedButton(onClick = {
                            urlError = null
                            baseUrlDraft = MarketClient.DefaultBaseUrl
                            settings.marketBaseUrl = MarketClient.DefaultBaseUrl
                            notice = "已恢复默认地址。"
                            onChanged()
                        }) { Text("恢复默认") }
                    }
                    Text(
                        "默认 $DefaultHint",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ToysSection("多线程断点续传") {
                    var threads by remember { mutableStateOf(settings.downloadThreads) }
                    Text(
                        "支持 HTTP Range 分段并发与断点续传；不支持 Range 的服务器自动回退为单线程。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SlidingPillSegmentedRow(
                        options = listOf(1, 4, 6, 8, 12),
                        selected = threads,
                        onSelect = { count ->
                            threads = count
                            settings.downloadThreads = count
                            notice = "下载并发线程已设为 $count。"
                        },
                        equalWidth = false,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) { count, _ ->
                        Text(
                            if (count == 1) "1 线程（单流）" else "$count 线程",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }

                ToysSection("免责声明") {
                    Text(
                        "访问市场需同意免责声明。撤回后下次进入市场将重新提示。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("当前状态：", style = MaterialTheme.typography.bodySmall)
                        RollingReel(
                            targetState = settings.marketConsentGranted to settings.marketConsentVersion,
                            direction = { _, to -> if (to.first) 1 else -1 },
                            label = "settings-consent-status",
                        ) { (granted, ver) ->
                            Text(
                                if (granted) "已同意（版本 $ver）" else "未同意",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(onClick = onReviewConsent) { Text("查看说明") }
                        if (settings.marketConsentGranted) {
                            OutlinedButton(onClick = {
                                settings.marketConsentVersion = 0
                                notice = "已撤回同意，下次进入市场会重新询问。"
                                onChanged()
                            }) { Text("撤回同意") }
                        }
                    }
                }

                if (notice != null) {
                    Text(notice!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            SettingsSection.LANGUAGE -> {
                ToysSection("展示语言") {
                    var language by remember { mutableStateOf(settings.languageOverride) }
                    Text(
                        "市场会按所选语言返回模组名称与说明；「跟随系统」由设备当前语言决定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 单选改成滑动胶囊分段器（demo-05）：选中胶囊在选项间弹簧滑移。
                    SlidingPillSegmentedRow(
                        options = LanguageOptions.map { it.first },
                        selected = language,
                        onSelect = { value ->
                            if (language != value) {
                                language = value
                                settings.languageOverride = value
                                onChanged()
                            }
                        },
                        equalWidth = false,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) { value, _ ->
                        Text(
                            LanguageOptions.first { it.first == value }.second,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
            }

            SettingsSection.STORAGE -> {
                val canChangeRoot = !Operations.busy && !Updates.get(context).loaderBusy
                var loaderRootDraft by remember(settings.loaderRootPath) { mutableStateOf(settings.loaderRootPath) }
                var downloadsDraft by remember(settings.downloadsPath) { mutableStateOf(settings.downloadsPath) }
                var notice by remember { mutableStateOf<String?>(null) }

                fun refreshAccess() {
                    val granted = StorageAccess.hasAccess(context)
                    onAccessChanged(granted)
                    notice = if (granted) "已获取${StorageAccess.permissionLabel}。" else "仍未检测到授权。"
                }
                val requestStoragePermission = rememberStoragePermissionRequest(::refreshAccess)

                ToysSection("存储权限") {
                    Text(
                        "直接读写共享存储中的模组目录需要「${StorageAccess.permissionLabel}」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("存储访问状态：", style = MaterialTheme.typography.bodySmall)
                        RollingReel(
                            targetState = accessGranted,
                            direction = { _, to -> if (to) 1 else -1 },
                            label = "settings-storage-status",
                        ) { granted ->
                            Text(
                                if (granted) "已授权" else "未授权",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutlinedButton(onClick = requestStoragePermission) {
                            Text("去授权")
                        }
                        OutlinedButton(onClick = ::refreshAccess) {
                            Text("重新检测")
                        }
                    }
                }

                ToysSection("加载器根目录") {
                    Text(
                        "当前管理：${InstalledAppRepository.appLabel(context, settings.gamePackage)}（${settings.gamePackage}）",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "默认根目录为 Android/data/${settings.gamePackage}/files/CesiumLoader；模组与它的 config.json 都在 mods/<ModId>/ 下（停用的在 disabled_mods/），日志在 logs/。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = loaderRootDraft,
                        enabled = canChangeRoot,
                        onValueChange = { loaderRootDraft = it },
                        label = { Text("根目录路径") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (!canChangeRoot) return@KeyboardActions
                            settings.loaderRootPath = loaderRootDraft
                            loaderRootDraft = settings.loaderRootPath
                            notice = "加载器根目录已保存。"
                            onChanged()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilledTonalButton(enabled = canChangeRoot, onClick = {
                            settings.loaderRootPath = loaderRootDraft
                            loaderRootDraft = settings.loaderRootPath
                            notice = "加载器根目录已保存。"
                            onChanged()
                        }) { Text("保存") }
                        OutlinedButton(enabled = canChangeRoot, onClick = {
                            settings.loaderRootPath = ""
                            loaderRootDraft = settings.loaderRootPath
                            notice = "已恢复默认工作区。"
                            onChanged()
                        }) { Text("恢复默认") }
                    }
                    Text(
                        settings.loaderRoot.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ToysSection("下载目录") {
                    Text(
                        "市场下载的模组包与 ZIP 检查文件均保存在此目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = downloadsDraft,
                        onValueChange = { downloadsDraft = it },
                        label = { Text("下载路径") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            settings.downloadsPath = downloadsDraft
                            downloadsDraft = settings.downloadsPath
                            notice = "下载目录已保存。"
                            onChanged()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilledTonalButton(onClick = {
                            settings.downloadsPath = downloadsDraft
                            downloadsDraft = settings.downloadsPath
                            notice = "下载目录已保存。"
                            onChanged()
                        }) { Text("保存") }
                        OutlinedButton(onClick = {
                            settings.downloadsPath = ""
                            downloadsDraft = settings.downloadsPath
                            notice = "已恢复默认下载目录。"
                            onChanged()
                        }) { Text("恢复默认") }
                    }
                    Text(
                        settings.downloadsDir.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (notice != null) {
                    Text(notice!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            SettingsSection.UPDATES -> { UpdateSettings() }

            SettingsSection.ABOUT -> {
                ToysSection("应用信息") {
                    Text(
                        "Astral Party Toys for Android",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "版本：${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "Astral Party（吉星派对）安卓端模组管理与加载器工具，支持 Shizuku / Root 加载器部署、" +
                            "模组市场下载与管理、配置热重载以及游戏内半屏悬浮窗。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                ToysSection("问题排查与诊断") {
                    Text(
                        "将设备环境、Shizuku/Root 状态、加载器目录权限、热更缓存列表、已装模组与配置（敏感凭据自动脱敏）以及分离的游戏与工具箱日志打包为 ZIP，通过系统分享发送排查。不包含 DLL 与游戏资源包。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DiagnosticExportButton(
                        settings = settings,
                        modifier = Modifier.fillMaxWidth(),
                        label = "导出诊断日志并分享",
                    )
                }

                ToysSection("开发者联系方式") {
                    Text(
                        "点击即可在浏览器或对应客户端打开个人主页：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    ContributorCard(
                        name = "TenkinMori",
                        role = "开发者",
                        githubUrl = "https://github.com/TenkinMori",
                        bilibiliUrl = "https://space.bilibili.com/3546911206280055",
                        onOpenUrl = openUrl,
                    )

                    ContributorCard(
                        name = "囚魚玖",
                        role = "开发者",
                        githubUrl = "https://github.com/Aperfish",
                        bilibiliUrl = "https://space.bilibili.com/354301784",
                        onOpenUrl = openUrl,
                    )
                }

                ToysSection("相关项目仓库") {
                    Text(
                        "点击即可在浏览器中访问对应开源仓库：",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    RepositoryItem(
                        title = "安卓版 Toys 仓库",
                        description = "安卓端模组管理、加载器部署与游戏内悬浮窗",
                        url = "https://github.com/higashitaniyume/AstralParty.Toys.Android",
                        onOpenUrl = openUrl,
                    )

                    RepositoryItem(
                        title = "桌面版 Toys 仓库",
                        description = "Windows 桌面端多功能工具箱与模组管理",
                        url = "https://github.com/higashitaniyume/AstralParty.Toys",
                        onOpenUrl = openUrl,
                    )

                    RepositoryItem(
                        title = "CesiumLoader 加载器",
                        description = "原生注入补丁、引导器与模组 SDK 核心",
                        url = "https://github.com/higashitaniyume/CesiumLoader",
                        onOpenUrl = openUrl,
                    )
                }

                ToysSection("开源许可") {
                    Text(
                        "本项目采用 GNU Affero General Public License v3.0 (AGPL-3.0) 协议开源。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

/**
 * 详情页顶部的面包屑「设置 › 分区」（demo-12）。
 *
 * 「设置」可点，等同返回；当前分区段进入时从左侧轻推入位，提示层级是往下钻了一层。
 */
@Composable
private fun SettingsBreadcrumb(section: SettingsSection, onBack: () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    val entered = remember { MutableTransitionState(reducedMotion) }
    entered.targetState = true
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = "设置",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClickLabel = "返回设置", onClick = onBack)
                .padding(horizontal = 2.dp, vertical = 1.dp),
        )
        AnimatedVisibility(
            visibleState = entered,
            enter = if (reducedMotion) fadeIn(tween(ToysMotion.Fast))
            else fadeIn(tween(ToysMotion.Enter)) + slideInHorizontally(ShuttleSpring) { -it / 3 },
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                )
                Text(
                    text = section.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 关于页卡片的指针 / 触摸全息高光（demo-06）。
 *
 * 触点下方叠一层随手指移动的主题色径向高光与镜面亮点，卡片向触点方向轻微 3D 倾斜，松手弹回。
 * 只在 Initial 阶段旁听指针、不消费事件，卡片里的链接行照常可点、页面照常可滚。
 * 触点只在绘制 / 图层阶段读取，移动时不触发重组（对应原版直接改 CSS 变量的做法）。
 * 系统关闭动画时不倾斜，只保留高光。
 */
@Composable
private fun Modifier.holographicSheen(shape: Shape): Modifier {
    val reducedMotion = rememberReducedMotion()
    val glare = remember { Animatable(0f) }
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    var touch by remember { mutableStateOf(Offset.Unspecified) }
    val tiltTargets = remember { Channel<Pair<Float, Float>?>(Channel.CONFLATED) }
    val glareTargets = remember { Channel<Float>(Channel.CONFLATED) }
    LaunchedEffect(reducedMotion) {
        coroutineScope {
            launch {
                for (goal in glareTargets) {
                    val dur = if (goal > 0f) ToysMotion.Enter else ToysMotion.Enter * 2
                    glare.animateTo(goal, tween(dur))
                }
            }
            launch {
                for (target in tiltTargets) {
                    if (target == null || reducedMotion) {
                        launch { tiltX.animateTo(0f, TiltSpring) }
                        launch { tiltY.animateTo(0f, TiltSpring) }
                    } else {
                        launch { tiltY.animateTo(target.first, TiltSpring) }
                        launch { tiltX.animateTo(target.second, TiltSpring) }
                    }
                }
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val sheenA = scheme.primary.copy(alpha = if (dark) 0.22f else 0.16f)
    val sheenB = scheme.tertiary.copy(alpha = if (dark) 0.14f else 0.10f)
    val specular = Color.White.copy(alpha = if (dark) 0.16f else 0.5f)
    return this
        .pointerInput(reducedMotion) {
            try {
                awaitPointerEventScope {
                    var wasActive = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull()
                        if (change == null) {
                            if (wasActive || glare.targetValue != 0f || tiltX.targetValue != 0f || tiltY.targetValue != 0f) {
                                wasActive = false
                                glareTargets.trySend(0f)
                                tiltTargets.trySend(null)
                            }
                            continue
                        }
                        val mouse = change.type == PointerType.Mouse
                        val active = when (event.type) {
                            PointerEventType.Exit -> false
                            PointerEventType.Release -> mouse
                            else -> change.pressed || mouse
                        }
                        if (active && size.width > 0 && size.height > 0) {
                            touch = change.position
                            val nx = (change.position.x / size.width).coerceIn(0f, 1f) - 0.5f
                            val ny = (change.position.y / size.height).coerceIn(0f, 1f) - 0.5f
                            if (!wasActive || glare.targetValue != 1f) {
                                glareTargets.trySend(1f)
                            }
                            wasActive = true
                            if (!reducedMotion) {
                                tiltTargets.trySend((nx * MaxTiltDegrees * 2) to (-ny * MaxTiltDegrees * 2))
                            }
                        } else if (wasActive || glare.targetValue != 0f || tiltX.targetValue != 0f || tiltY.targetValue != 0f) {
                            wasActive = false
                            glareTargets.trySend(0f)
                            tiltTargets.trySend(null)
                        }
                    }
                }
            } finally {
                glareTargets.trySend(0f)
                tiltTargets.trySend(null)
            }
        }
        .graphicsLayer {
            rotationX = tiltX.value
            rotationY = tiltY.value
            cameraDistance = 14f * density
            this.shape = shape
            clip = true
        }
        .drawWithContent {
            drawContent()
            val strength = glare.value
            val point = touch
            if (strength <= 0f || !point.isSpecified) return@drawWithContent
            val reach = maxOf(size.width, size.height)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(sheenA, sheenB, Color.Transparent),
                    center = point,
                    radius = reach * 0.7f,
                ),
                alpha = strength,
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(specular, Color.Transparent),
                    center = point,
                    radius = reach * 0.22f,
                ),
                alpha = strength,
            )
        }
}

/** 开发者联系卡片。 */
@Composable
private fun ContributorCard(
    name: String,
    role: String,
    githubUrl: String,
    bilibiliUrl: String,
    onOpenUrl: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().holographicSheen(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Pill(
                    text = role,
                    container = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    content = MaterialTheme.colorScheme.primary,
                )
            }

            // GitHub
            val githubInteractions = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .toysPressFeedback(githubInteractions)
                    .clickable(
                        interactionSource = githubInteractions,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = { onOpenUrl(githubUrl) },
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("GitHub", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        githubUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = "打开",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Bilibili
            val biliInteractions = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .toysPressFeedback(biliInteractions)
                    .clickable(
                        interactionSource = biliInteractions,
                        indication = androidx.compose.foundation.LocalIndication.current,
                        onClick = { onOpenUrl(bilibiliUrl) },
                    )
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("哔哩哔哩 (Bilibili)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        bilibiliUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = "打开",
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 开源项目仓库列表项。 */
@Composable
private fun RepositoryItem(
    title: String,
    description: String,
    url: String,
    onOpenUrl: (String) -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .toysPressFeedback(interactions)
            .clickable(
                interactionSource = interactions,
                indication = androidx.compose.foundation.LocalIndication.current,
                onClick = { onOpenUrl(url) },
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = url,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = "访问仓库",
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 展示语言选项：设置值 → 显示名。 */
private val LanguageOptions = listOf(
    "" to "跟随系统",
    "zh-Hans" to "简体中文",
    "zh-Hant" to "繁體中文",
    "en" to "English",
    "ja" to "日本語",
)

private const val DefaultHint = MarketClient.DefaultBaseUrl

/** 两个客户端都会在前缀后拼接路径。市场留空恢复默认，镜像允许省略 https://。 */
internal fun validServerPrefix(input: String, mirror: Boolean): Boolean {
    val raw = input.trim()
    if (raw.isEmpty()) return !mirror
    val prefix = if (mirror && "://" !in raw) "https://$raw" else raw
    val text = prefix.trimEnd('/')
    val uri = runCatching { java.net.URI(text) }.getOrNull() ?: return false
    if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return false
    if (uri.rawAuthority.endsWith(':') || (uri.port != -1 && uri.port !in 1..65535)) return false
    return if (mirror) uri.scheme == "https" else MarketClient.normalizeBaseUrl(text) == text
}

/** 列表 ↔ 详情穿梭与面包屑的位移弹簧（demo-12：520 / 36）。 */
private val ShuttleSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)

/** 全息卡倾斜跟手与回弹（demo-06 morph 弹簧）。 */
private val TiltSpring = MotionSprings.Morph.spec(0.01f)

/** 全息卡单侧最大倾斜角（度）。 */
private const val MaxTiltDegrees = 4f
