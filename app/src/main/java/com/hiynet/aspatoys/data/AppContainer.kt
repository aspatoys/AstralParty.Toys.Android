package com.hiynet.aspatoys.data

import com.hiynet.aspatoys.data.loader.BuiltinModDeployer
import android.content.Context
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.core.Http
import com.hiynet.aspatoys.data.account.AccountGameCatalog
import com.hiynet.aspatoys.data.account.ReplaySummaryStore
import com.hiynet.aspatoys.data.loader.LoaderRepo
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.market.CoverStore
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.market.ModPackageService
import com.hiynet.aspatoys.data.market.ResourcePackageInstaller
import com.hiynet.aspatoys.data.market.StickerStore
import com.hiynet.aspatoys.data.mods.ModLayout
import com.hiynet.aspatoys.data.mods.ModPackageInspector
import com.hiynet.aspatoys.data.settings.AppSettings
import java.io.File

/** 每个工作区独立持有缓存、安装目标和控制器。异步任务始终使用发起时的路径。 */
class AppContainer(
    val context: Context,
    val settings: AppSettings = AppSettings(context),
    val workspace: AppSettings.Workspace = settings.workspace,
) {
    val client = MarketClient(Http.userAgent(BuildConfig.VERSION_NAME.ifBlank { "0.0.0" }))

    val coverStore = CoverStore(settings.coverCacheDir)

    val stickerStore = StickerStore(settings.stickerCacheDir)

    val accountCatalog = AccountGameCatalog(context)

    val replaySummaryStore = ReplaySummaryStore(
        cacheDir = File(context.cacheDir, "account-replay-summaries"),
        isBossMonster = accountCatalog::isBossMonster,
    )

    val builtInModIds by lazy {
        context.assets.list(BuiltinModDeployer.MODS_ASSET_DIR).orEmpty().map { it.lowercase() }.toSet()
    }

    /**
     * 加载器目录的读写入口；模组页、市场页、安装流程共用这一份。
     *
     * 中转文件放在**外部**目录：App 私有缓存是 `0600`、目录 `0700`，Shizuku 的 `shell`
     * 身份读不到；外部 files 目录是 `sdcard_rw` 组可读，与安装器拉取缓存包的路径一致。
     */
    val loader = LoaderRepo(
        layoutProvider = { layout() },
        stagingRoot = context.getExternalFilesDir(null) ?: context.cacheDir,
    )

    val resourceInstaller = ResourcePackageInstaller(
        context = context.applicationContext,
        fs = ShizukuLoaderFs(),
        tempDir = File(context.cacheDir, "resource-market-install"),
    )

    fun layout(): ModLayout = ModLayout(File(workspace.loaderRootPath))

    fun packageService(): ModPackageService =
        ModPackageService(
            client = client,
            inspector = ModPackageInspector(layout()),
            layout = layout(),
            downloadsDir = settings.downloadsDir,
            // 报告里的「加载器 SDK」必须与模组页显示的一致，所以走同一份加载器快照。
            installedSdkVersion = { loader.snapshot().sdkVersion },
            maxThreads = settings.downloadThreads,
        )
}
