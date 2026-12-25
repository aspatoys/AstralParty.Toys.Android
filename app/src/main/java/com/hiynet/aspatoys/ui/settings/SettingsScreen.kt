package com.hiynet.aspatoys.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.data.settings.ThemeMode
import com.hiynet.aspatoys.data.updates.GitHubUpdates
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.components.RowChevron
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.toysShuttle
import com.hiynet.aspatoys.ui.theme.Appearance
import com.hiynet.aspatoys.ui.theme.ThemeColor
import com.hiynet.aspatoys.ui.theme.rememberThemeMode

/** 有自己一页的设置。主题和内容语言选一下就完，直接放在列表里。 */
enum class SettingsSection(val title: String, val iconRes: Int) {
    COLOR("主题颜色", R.drawable.ic_settings_color),
    BACKGROUND("应用背景", R.drawable.ic_settings_wallpaper),
    OVERLAY("游戏内悬浮窗", R.drawable.ic_nav_mods),
    UPDATES("软件更新", R.drawable.ic_settings_info),
    SOURCES("下载源", R.drawable.ic_settings_source),
    MARKET("市场", R.drawable.ic_nav_market),
    STORAGE("目录与存储", R.drawable.ic_settings_storage),
    ABOUT("关于", R.drawable.ic_settings_info),
}

/**
 * 设置页：先是分组列表，点进去是各自的页面。
 *
 * @param onChanged 市场地址、语言、目录这些影响其他页面的设置改了之后调用。
 * @param onAcceptConsent 在这里重新看免责说明并同意时调用。
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onChanged: () -> Unit,
    onAcceptConsent: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    var current by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    /** 刚从哪一项回来：列表里的底板停在那一行。 */
    var last by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    val scroll = rememberScrollState()
    val storageGranted = rememberStorageAccess()
    val reducedMotion = rememberReducedMotion()
    val back: () -> Unit = { current = null }

    AnimatedContent(
        targetState = current,
        transitionSpec = { toysShuttle(forward = targetState != null, reduced = reducedMotion) },
        label = "settings-sections",
        modifier = modifier.fillMaxSize(),
    ) { section ->
        BackHandler(enabled = section != null && section == current, onBack = back)
        when (section) {
            null -> SettingsDirectory(
                settings = settings,
                storageGranted = storageGranted,
                last = last,
                scroll = scroll,
                bottomInset = bottomInset,
                onChanged = onChanged,
                onOpen = { last = it; current = it },
            )
            SettingsSection.COLOR -> ThemeColorSettings(bottomInset, back)
            SettingsSection.BACKGROUND -> BackgroundSettings(settings, bottomInset, back)
            SettingsSection.OVERLAY -> OverlaySettings(settings, bottomInset, back)
            SettingsSection.UPDATES -> UpdateSettings(bottomInset, back)
            SettingsSection.SOURCES -> DownloadSourceSettings(bottomInset, back)
            SettingsSection.MARKET -> MarketSettings(settings, bottomInset, onChanged, onAcceptConsent, back)
            SettingsSection.STORAGE -> StorageSettings(settings, storageGranted, bottomInset, onChanged, back)
            SettingsSection.ABOUT -> AboutSettings(settings, bottomInset, back)
        }
    }
}

@Composable
private fun SettingsDirectory(
    settings: AppSettings,
    storageGranted: Boolean,
    last: SettingsSection?,
    scroll: ScrollState,
    bottomInset: Dp,
    onChanged: () -> Unit,
    onOpen: (SettingsSection) -> Unit,
) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val theme by rememberThemeMode(settings)
    val appearance = remember(context) { Appearance.get(context) }
    var language by remember { mutableStateOf(settings.languageOverride) }

    @Composable
    fun ToysGroupScope.Entry(section: SettingsSection, value: String? = null) = ToysRow(
        title = section.title,
        key = section,
        icon = section.iconRes,
        value = value,
        onClick = { onOpen(section) },
        modifier = Modifier.testTag("settings.${section.name.lowercase()}"),
    )

    ToysPage(bottomInset, scroll = scroll) {
        ToysTopBar("设置")

        ToysGroup(restingKey = last) {
            ToysRow(
                title = "主题",
                icon = R.drawable.ic_settings_theme,
                trailing = {
                    SlidingPillSegmentedRow(
                        options = ThemeMode.entries,
                        selected = theme,
                        onSelect = { if (it != theme) settings.themeMode = it },
                        equalWidth = false,
                        onPanel = true,
                    ) { mode, _ -> Text(themeLabel(mode), style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                },
            )
            ToysRow(
                title = SettingsSection.COLOR.title,
                key = SettingsSection.COLOR,
                icon = SettingsSection.COLOR.iconRes,
                value = themeColorLabel(appearance.themeColor),
                onClick = { onOpen(SettingsSection.COLOR) },
                trailing = {
                    ColorDot(MaterialTheme.colorScheme.primary, 20.dp)
                    RowChevron()
                },
                modifier = Modifier.testTag("settings.color"),
            )
            Entry(SettingsSection.BACKGROUND, if (appearance.image.isEmpty()) "默认" else "自选图片")
            Entry(SettingsSection.OVERLAY)
        }

        ToysGroup(restingKey = last) {
            val newer = updates.appRelease?.version?.takeIf { GitHubUpdates.newer(it, BuildConfig.VERSION_NAME) }
            Entry(SettingsSection.UPDATES, if (newer != null) "可更新到 $newer" else BuildConfig.VERSION_NAME)
            Entry(SettingsSection.SOURCES, updates.sourceLabel)
            Entry(SettingsSection.MARKET, if (settings.marketConsentGranted) null else "未同意声明")
            ToysMenuRow(
                title = "内容语言",
                subtitle = "模组和角色的名称",
                icon = R.drawable.ic_settings_language,
                value = LanguageOptions.firstOrNull { it.first == language }?.second,
                items = LanguageOptions.map { (value, label) ->
                    ToysMenuItem(label, selected = value == language) {
                        if (value != language) {
                            language = value
                            settings.languageOverride = value
                            onChanged()
                        }
                    }
                },
            )
            Entry(SettingsSection.STORAGE, if (storageGranted) null else "未授权")
        }

        ToysGroup(restingKey = last) { Entry(SettingsSection.ABOUT) }
    }
}

private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "系统"
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
}

private fun themeColorLabel(color: ThemeColor): String = when (color) {
    ThemeColor.Wallpaper -> "跟随壁纸"
    ThemeColor.Image -> "跟随背景"
    is ThemeColor.Preset -> color.color.label
    is ThemeColor.Custom -> "自定义"
}

/** 存储权限有没有给；从系统设置里回来时重新查一次。 */
@Composable
private fun rememberStorageAccess(): Boolean {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var granted by remember { mutableStateOf(StorageAccess.hasAccess(context)) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = StorageAccess.hasAccess(context)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    return granted
}

/** 内容语言：设置值 → 显示名。 */
private val LanguageOptions = listOf(
    "" to "跟随系统",
    "zh-Hans" to "简体中文",
    "zh-Hant" to "繁體中文",
    "en" to "English",
    "ja" to "日本語",
)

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
