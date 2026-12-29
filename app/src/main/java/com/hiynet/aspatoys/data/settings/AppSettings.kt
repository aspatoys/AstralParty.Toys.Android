package com.hiynet.aspatoys.data.settings

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.cesiumloader.core.AndroidPaths
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * 应用设置（SharedPreferences）。
 *
 * 路径只在这里解析，界面与数据层不各自拼路径：
 * - [loaderRoot]：CesiumLoader 的加载器根目录。默认位于目标包体的 Android/data 目录，
 *   市场下载、随包内置与更新替换的模组都落在它的 `mods/<ModId>/` 下；
 * - [downloadsDir]：市场下载与本地包暂存处；
 * - [coverCacheDir]：市场封面缓存（可随时删）。
 *
 * 读写共享存储中的目录需要对应系统版本的存储权限（[StorageAccess]）。
 */
class AppSettings(context: Context) {
    data class Workspace(val gamePackage: String, val loaderRootPath: String)

    val workspace: Workspace
        get() = Workspace(gamePackage, loaderRoot.absolutePath)

    fun observeWorkspace(onChanged: (Workspace) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KeyGamePackage || key == loaderRootKey(gamePackage)) onChanged(workspace)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("aspatoys", Context.MODE_PRIVATE)

    /** Appearance only; changing this does not invalidate the market or loader state. */
    var themeMode: ThemeMode
        get() = ThemeMode.fromPreference(prefs.getString(KeyThemeMode, null))
        set(value) { prefs.edit().putString(KeyThemeMode, value.preferenceValue).apply() }

    /** Empty selects the bundled backdrop. Only app-private imported filenames are stored. */
    val backgroundImage: String
        get() = prefs.getString(KeyBackgroundImage, "") ?: ""

    /** 背景图露出哪一块；换图时一起换掉。 */
    var backgroundFrame: BackgroundFrame
        get() = BackgroundFrame.decode(prefs.getString(KeyBackgroundFrame, null))
        set(value) { prefs.edit().putString(KeyBackgroundFrame, value.encode()).apply() }

    /** 背景图的虚化，0 是完全清楚。 */
    var backgroundBlur: Int
        get() = prefs.getInt(KeyBackgroundBlur, DefaultBackgroundBlur).coerceIn(0, MaxBackgroundBlur)
        set(value) { prefs.edit().putInt(KeyBackgroundBlur, value.coerceIn(0, MaxBackgroundBlur)).apply() }

    /** 有背景图时界面有多透明，数值越大越透。 */
    var interfaceTransparency: Int
        get() = prefs.getInt(KeyTransparency, DefaultTransparency).coerceIn(0, MaxTransparency)
        set(value) { prefs.edit().putInt(KeyTransparency, value.coerceIn(0, MaxTransparency)).apply() }

    /** 主题颜色，格式见 `ui/theme/ThemeColor`；空串是跟随系统壁纸。 */
    var themeColor: String
        get() = prefs.getString(KeyThemeColor, "") ?: ""
        set(value) { prefs.edit().putString(KeyThemeColor, value).apply() }

    /** 从现在这张背景图里取到的颜色；换了图还没重新取时是 null。 */
    val backgroundSeed: Int?
        get() = prefs.getString(KeyBackgroundSeed, null)?.split('|')
            ?.takeIf { it.size == 2 && it[0] == backgroundImage }?.get(1)?.toLongOrNull(16)?.toInt()

    fun saveBackgroundSeed(image: String, argb: Int) {
        prefs.edit().putString(KeyBackgroundSeed, "$image|%08X".format(argb)).apply()
    }

    /** 上次量到的背景明暗，下次启动时图还没读出来就能先用上。竖屏和横屏露出的不一样，各记一份。 */
    fun backgroundTone(landscape: Boolean): BackgroundTone? =
        prefs.getString(toneKey(landscape), null)?.split('|')
            ?.takeIf { it.size == 3 && it[0] == backgroundImage && it[1] == backgroundFrame.encode() }?.let { BackgroundTone.decode(it[2]) }

    fun saveBackgroundTone(landscape: Boolean, image: String, frame: BackgroundFrame, tone: BackgroundTone) {
        prefs.edit().putString(toneKey(landscape), "$image|${frame.encode()}|${tone.encode()}").apply()
    }

    private fun toneKey(landscape: Boolean) = if (landscape) "$KeyBackgroundTone.landscape" else KeyBackgroundTone

    /** 换图时取景一起清掉，中间不会拿旧取景去裁新图。 */
    fun replaceBackground(image: String) {
        prefs.edit().putString(KeyBackgroundImage, image).remove(KeyBackgroundFrame).apply()
    }

    /** 背景、透明度、主题颜色里有任何一项变了。 */
    fun observeAppearance(onChanged: () -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key in AppearanceKeys) onChanged() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** Returns a cleanup function so each UI observer unregisters with its composition. */
    fun observeThemeMode(onChanged: (ThemeMode) -> Unit): () -> Unit {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key == KeyThemeMode) onChanged(themeMode)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun observeLoaderRoot(onChanged: (String) -> Unit): () -> Unit =
        observeWorkspace { onChanged(it.loaderRootPath) }

    /** 市场地址；永远是规范化后的合法地址。 */
    var marketBaseUrl: String
        get() = MarketClient.normalizeBaseUrl(prefs.getString(KeyMarketBaseUrl, null))
        set(value) {
            prefs.edit().putString(KeyMarketBaseUrl, MarketClient.normalizeBaseUrl(value)).apply()
        }

    /** 已同意的市场免责声明版本；0 = 还没同意过。 */
    var marketConsentVersion: Int
        get() = prefs.getInt(KeyConsentVersion, 0)
        set(value) {
            prefs.edit().putInt(KeyConsentVersion, value).apply()
        }

    val marketConsentGranted: Boolean
        get() = marketConsentVersion >= CurrentConsentVersion

    /** 贴纸回应用的匿名身份；还没生成过时为 null。它不能进日志，诊断导出靠它做最后一道涂抹。 */
    val marketVoterIdOrNull: String?
        get() = prefs.getString(KeyVoterId, null)?.takeIf { it.isNotBlank() }

    /** 首次需要时生成随机身份，之后一直不变。只随贴纸请求发给当前市场地址。 */
    fun marketVoterId(): String = synchronized(VoterLock) {
        marketVoterIdOrNull ?: UUID.randomUUID().toString().also { prefs.edit().putString(KeyVoterId, it).apply() }
    }

    /** 最近用过的贴纸，新的在前。 */
    var recentStickers: List<String>
        get() = readLines(KeyRecentStickers)
        set(value) { prefs.edit().putString(KeyRecentStickers, value.take(MaxRecentStickers).joinToString("\n")).apply() }

    /** 收藏的贴纸，新的在前。 */
    var favoriteStickers: List<String>
        get() = readLines(KeyFavoriteStickers)
        set(value) { prefs.edit().putString(KeyFavoriteStickers, value.take(MaxFavoriteStickers).joinToString("\n")).apply() }

    /** 市场用卡片排布；默认是列表。 */
    var marketCards: Boolean
        get() = prefs.getBoolean(KeyMarketCards, false)
        set(value) { prefs.edit().putBoolean(KeyMarketCards, value).apply() }

    /** 「长按看大图」的提示是否已经看过。 */
    var stickerHintSeen: Boolean
        get() = prefs.getBoolean(KeyStickerHintSeen, false)
        set(value) { prefs.edit().putBoolean(KeyStickerHintSeen, value).apply() }

    private fun readLines(key: String): List<String> =
        prefs.getString(key, "").orEmpty().split('\n').filter { it.isNotBlank() }

    /** 界面/市场语言覆盖（`zh-Hans` / `zh-Hant` / `en` / `ja`）；空串 = 跟随系统。 */
    var languageOverride: String
        get() = prefs.getString(KeyLanguage, "") ?: ""
        set(value) {
            prefs.edit().putString(KeyLanguage, value).apply()
        }

    /**
     * 提权方式：`wireless`（内置无线调试，Android 11+）、`shizuku`（外部 Shizuku）或 `root`。
     *
     * 老用户已有持久化值则原样保留；Android 9/10 不支持无线调试时自动回退到 `shizuku`。
     */
    var privilegeMode: String
        get() {
            val saved = prefs.getString(KeyPrivilegeMode, null)
            return when (saved) {
                PrivilegeRoot -> PrivilegeRoot
                PrivilegeWireless -> if (com.hiynet.aspatoys.installer.wireless.WirelessShellManager.isSupported()) PrivilegeWireless else PrivilegeShizuku
                PrivilegeShizuku -> PrivilegeShizuku
                else -> if (!onboardingCompleted && com.hiynet.aspatoys.installer.wireless.WirelessShellManager.isSupported()) {
                    PrivilegeWireless
                } else {
                    PrivilegeShizuku
                }
            }
        }
        set(value) {
            val normalized = when (value) {
                PrivilegeRoot -> PrivilegeRoot
                PrivilegeWireless -> if (com.hiynet.aspatoys.installer.wireless.WirelessShellManager.isSupported()) PrivilegeWireless else PrivilegeShizuku
                else -> PrivilegeShizuku
            }
            prefs.edit().putString(KeyPrivilegeMode, normalized).apply()
        }

    /** 用户（或引导）已经定过提权方式。 */
    val privilegeModeSaved: Boolean get() = prefs.contains(KeyPrivilegeMode)

    val selectedGamePackage: String?
        get() = prefs.getString(KeyGamePackage, null)?.takeIf(AndroidPaths::isValidPackageName)

    var gamePackage: String
        get() = selectedGamePackage ?: GamePackage
        set(value) {
            require(AndroidPaths.isValidPackageName(value)) { "不支持的应用包名：$value" }
            prefs.edit().putString(KeyGamePackage, value).apply()
        }

    /** 市场多线程下载并发数（1–16，默认 6）。 */
    var downloadThreads: Int
        get() = prefs.getInt(KeyDownloadThreads, com.hiynet.aspatoys.data.market.RangeDownloader.DefaultThreads)
            .coerceIn(com.hiynet.aspatoys.data.market.RangeDownloader.MinThreads, com.hiynet.aspatoys.data.market.RangeDownloader.MaxThreads)
        set(value) {
            val clamped = value.coerceIn(
                com.hiynet.aspatoys.data.market.RangeDownloader.MinThreads,
                com.hiynet.aspatoys.data.market.RangeDownloader.MaxThreads,
            )
            prefs.edit().putInt(KeyDownloadThreads, clamped).apply()
        }

    /** 渠道资源兼容已默认常开（界面不再提供开关）。 */
    val forceChannelCompatibility: Boolean get() = true

    /**
     * 首次使用引导是否已经走完（或用户主动跳过）。
     *
     * 只有它是 false、并且当前目标下确实没有加载器时才弹引导；老用户升级上来时
     * 启动检查会把已经装过加载器的情况自动标成 true，不会再被打扰。
     */
    var onboardingCompleted: Boolean
        get() = prefs.getBoolean(KeyOnboardingCompleted, false)
        set(value) { prefs.edit().putBoolean(KeyOnboardingCompleted, value).apply() }

    /**
     * 当前游戏渠道的加载器根目录。
     *
     * 旧版本把这里默认成 `/sdcard/CesiumLoader`（桌面时代的布局）；现在的加载器装在游戏私有目录，
     * 所以读到一个「旧默认值」时顺手迁到新默认位置，避免升级后界面还指着不存在的老路径。
     */
    var loaderRootPath: String
        get() {
            val target = gamePackage
            val key = loaderRootKey(target)
            val stored = prefs.getString(key, null).orEmpty()
            if (stored.isEmpty()) return defaultLoaderRoot(target).path
            val legacy = stored.endsWith("/$LegacyLoaderFolderName") && !stored.contains("/Android/data/")
            if (!legacy) return stored

            val migrated = defaultLoaderRoot(target).path
            prefs.edit().putString(key, migrated).apply()
            return migrated
        }
        set(value) {
            prefs.edit().putString(loaderRootKey(gamePackage), value.trim()).apply()
        }

    private fun loaderRootKey(target: String): String = if (target == GamePackage) KeyLoaderRoot else "$KeyLoaderRoot.$target"

    var downloadsPath: String
        get() = prefs.getString(KeyDownloads, null) ?: defaultDownloadsDir().path
        set(value) {
            prefs.edit().putString(KeyDownloads, value.trim()).apply()
        }

    val loaderRoot: File get() = File(loaderRootPath)
    val downloadsDir: File get() = File(downloadsPath)
    val coverCacheDir: File get() = File(app.cacheDir, "market/covers")
    val stickerCacheDir: File get() = File(app.cacheDir, "market/stickers")

    /** 应用自己占的空间，见 [StorageUsage]。 */
    fun storageUsage() = StorageUsage(
        cacheDir = app.cacheDir,
        imageDirs = listOf(coverCacheDir, stickerCacheDir, File(app.cacheDir, "customize/character-previews"), File(app.cacheDir, "customize/skinchance-previews")),
        downloadsDir = downloadsDir,
        ownsDownloads = downloadsDir == defaultDownloadsDir(),
    )

    /** 「我的账号」免责声明版本：须明确告知连接会踢掉游戏客户端在线状态。 */
    var myAccountConsentVersion: Int
        get() = prefs.getInt(KeyAccountConsentVersion, 0)
        set(value) { prefs.edit().putInt(KeyAccountConsentVersion, value.coerceAtLeast(0)).apply() }

    val myAccountConsentGranted: Boolean
        get() = myAccountConsentVersion >= CurrentAccountConsentVersion

    /** 市场请求用的语言标签（决定服务端返回哪个语言的名称与说明）。 */
    fun language(): String {
        val override = languageOverride
        if (override.isNotEmpty()) return override
        return resolveLanguage(Locale.getDefault().toLanguageTag())
    }

    private fun externalBase(): File = app.getExternalFilesDir(null) ?: app.filesDir

    /**
     * 安卓版加载器的默认根目录。
     *
     * 加载器装在**游戏的私有目录**里（Android 11+ 之后别的应用读写不到 `/sdcard/Android/data`
     * 之外的第二份副本，加载器也必须落在游戏自己的目录才能被游戏进程读到）。
     * 这里给出默认位置，实际读写要经 Shizuku（见 `data/loader/LoaderFs`）。
     */
    private fun defaultLoaderRoot(target: String): File =
        File(Environment.getExternalStorageDirectory(), "Android/data/$target/files/${AndroidPaths.LoaderFolderName}")

    /** 下载暂存放在 App 自己的外部目录，不需要额外权限。 */
    private fun defaultDownloadsDir(): File = File(externalBase(), "downloads")

    companion object {
        /** 免责说明的版本：文案有实质变化时提高它，会重新询问一次（与桌面版一致）。 */
        const val CurrentConsentVersion = 3

        /** 「我的账号」免责声明版本。 */
        const val CurrentAccountConsentVersion = 1

        /** 安卓版 CesiumLoader 的根目录名（`/sdcard/CesiumLoader`）。 */
        /** 目标游戏包名。 */
        const val GamePackage = "com.feimo.astralparty"

        /** 加载器根目录（相对外部存储）：游戏私有目录下，与加载器核心的 CesiumLayout 一致。 */
        const val LoaderFolderName = "Android/data/$GamePackage/files/CesiumLoader"

        /** 旧版本用的根目录名，只用于识别并迁移旧设置。 */
        const val LegacyLoaderFolderName = "CesiumLoader"

        const val MaxRecentStickers = 24
        const val MaxFavoriteStickers = 200

        const val MaxBackgroundBlur = 100
        const val DefaultBackgroundBlur = 0
        const val MaxTransparency = 60
        const val DefaultTransparency = 40

        private val VoterLock = Any()

        const val PrivilegeWireless = "wireless"
        const val PrivilegeShizuku = "shizuku"
        const val PrivilegeRoot = "root"

        private const val KeyMarketBaseUrl = "market.baseUrl"
        private const val KeyConsentVersion = "market.consentVersion"
        private const val KeyVoterId = "market.voterId"
        private const val KeyRecentStickers = "market.recentStickers"
        private const val KeyFavoriteStickers = "market.favoriteStickers"
        private const val KeyMarketCards = "market.cards"
        private const val KeyStickerHintSeen = "market.stickerHintSeen"
        private const val KeyLanguage = "ui.language"
        private const val KeyThemeMode = "ui.theme"
        private const val KeyBackgroundImage = "ui.background"
        private const val KeyBackgroundFrame = "ui.background.frame"
        private const val KeyBackgroundBlur = "ui.background.blur"
        private const val KeyBackgroundTone = "ui.background.tone"
        private const val KeyBackgroundSeed = "ui.background.seed"
        private const val KeyTransparency = "ui.transparency"
        private const val KeyThemeColor = "ui.themeColor"
        private val AppearanceKeys = setOf(
            KeyBackgroundImage, KeyBackgroundFrame, KeyBackgroundBlur, KeyBackgroundSeed, KeyTransparency, KeyThemeColor,
        )
        private const val KeyPrivilegeMode = "privilege.mode"
        private const val KeyGamePackage = "game.package"
        private const val KeyOnboardingCompleted = "onboarding.completed"
        private const val KeyLoaderRoot = "paths.loaderRoot"
        private const val KeyDownloads = "paths.downloads"
        private const val KeyDownloadThreads = "market.downloadThreads"
        private const val KeyAccountConsentVersion = "account.consentVersion"

        /** 系统语言 → 市场接口支持的四种语言标签。 */
        fun resolveLanguage(tag: String): String {
            val normalized = tag.replace('_', '-').lowercase()
            return when {
                normalized.startsWith("zh-hant") || normalized.startsWith("zh-tw") ||
                    normalized.startsWith("zh-hk") || normalized.startsWith("zh-mo") -> "zh-Hant"
                normalized.startsWith("zh") -> "zh-Hans"
                normalized.startsWith("ja") -> "ja"
                else -> "en"
            }
        }
    }
}
