package com.hiynet.aspatoys.data.updates

import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.installer.GameProcess
import java.io.File

/**
 * 在线更新与导入发布包共用的写入阶段：先停游戏，再换 SDK 和模组，最后同步悬浮窗。
 *
 * [target] 在任务开始时定死。下载要花不少时间，期间用户切换目标游戏也不能停错、写错。
 */
internal class LoaderPublisher(
    private val target: AppSettings.Workspace,
    private val fs: LoaderFs,
    private val stopGame: (String) -> Unit = GameProcess::stop,
    private val syncOverlay: (root: String, step: (String) -> Unit) -> BuiltinOverlay.Outcome,
) {
    data class Published(
        val result: ManagedLoaderUpdate.InstallResult,
        val overlay: BuiltinOverlay.Outcome,
        val hasLegacyBootstrap: Boolean,
    )

    /** 只能在下载和校验都完成之后调用。 */
    fun publish(
        pkg: ManagedLoaderUpdate.Package,
        bootstrap: File,
        source: String = ManagedLoaderUpdate.GITHUB_SOURCE,
        step: (String) -> Unit,
    ): Published {
        val root = target.loaderRootPath
        GameProcess.stopOrLog(step) { stopGame(target.gamePackage) }
        val result = ManagedLoaderUpdate(fs).install(root, pkg, source = source, bootstrap = bootstrap, progress = step)
        val overlay = syncOverlay(root, step)
        return Published(result, overlay, fs.exists("$root/${ManagedLoaderUpdate.LEGACY_BOOTSTRAP_RELATIVE}"))
    }
}
