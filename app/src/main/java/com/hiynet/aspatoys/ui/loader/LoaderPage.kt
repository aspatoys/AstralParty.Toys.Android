package com.hiynet.aspatoys.ui.loader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.updates.GitHubUpdates
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.installer.RootShell
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberDiagnosticExport
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.theme.ToysMotion
import kotlinx.coroutines.launch

/** 需要先确认的操作。能直接撤回或没有代价的（注入、启用、重装悬浮窗）不弹确认。 */
private enum class LoaderAction(val title: String, val confirm: String, val lines: List<String>) {
    UPDATE(
        "更新加载器", "更新",
        listOf("下载并更新官方 SDK 和模组。", "安卓悬浮窗、变速、自由相机和现有配置都会保留。", "下载并校验后会先自动关闭游戏。"),
    ),
    DISABLE(
        "停用加载器", "停用",
        listOf("游戏恢复成原版运行，下次启动生效。", "模组、配置和预设都会保留，随时可以重新启用。", "会先自动关闭游戏。"),
    ),
    INSTALL(
        "安装内置加载器", "安装",
        listOf("安装随应用附带的版本，会覆盖加载器和官方模组。", "已有的配置保留。", "会先自动关闭游戏。"),
    ),
    IMPORT(
        "导入发布包", "选择发布包",
        listOf(
            "从手机里选一个 cesium-loader-*.zip，校验通过后安装。",
            "会覆盖加载器和官方模组；安卓悬浮窗、变速、自由相机和已有配置保留。",
            "安装前会先自动关闭游戏。",
        ),
    ),
    UNINSTALL(
        "强制卸载加载器", "强制卸载",
        listOf(
            "先强制停止游戏，把每一个热更缓存恢复成官方原样：有校验过的原包就写回；找不到原包的会被清除，下次启动游戏时重新下载（需要联网）。",
            "然后永久删除整个 CesiumLoader 文件夹：加载器、全部模组、配置、皮肤、预设和日志。",
            "游戏本体保留，之后按原版运行。删除的内容找不回来；只想暂时不用，可以改成停用。",
        ),
    ),
}

/**
 * 加载器页：版本与更新、下载源、启停、悬浮窗、修复、技术详情和卸载，所有加载器操作都在这里。
 *
 * 日常只需要概览页的主按钮；这里是要手动处理时才来的地方。
 */
@Composable
fun LoaderPage(
    mods: ModsController,
    settings: AppSettings,
    onBack: () -> Unit,
    onAuthorize: () -> Unit,
    onOpenSettings: () -> Unit,
    onChangeSource: () -> Unit,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val updates = remember { Updates.get(context) }
    val gamePackage = mods.gamePackage
    val installer = remember(gamePackage) { LoaderInstaller(context.applicationContext, gamePackage) }
    val targetLabel = remember(gamePackage) { InstalledAppRepository.appLabel(context, gamePackage) }
    val status = mods.loaderStatus
    val granted = status?.shizukuGranted == true
    val busy = mods.loaderBusy || mods.busyModIds.isNotEmpty() || mods.pendingDeleteIds.isNotEmpty() ||
        Operations.busy || updates.loaderBusy
    val ready = granted && !busy
    var pending by remember { mutableStateOf<LoaderAction?>(null) }
    var details by rememberSaveable { mutableStateOf(false) }
    val export = rememberDiagnosticExport(settings)

    LaunchedEffect(Unit) {
        mods.onEnter()
        updates.refreshInstalled()
    }

    fun run(action: String, block: ((String) -> Unit) -> LoaderInstaller.Status) =
        mods.runLoader("$action → $targetLabel", block)

    val pickRelease = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { zip ->
        if (zip != null && !busy) {
            Operations.runUpdateTask("导入加载器发布包") { updates.importLoader(zip, it, mods::reloadWorkspace) }
        }
    }

    ToysPage(bottomInset, modifier) {
        ToysTopBar("加载器", onBack = onBack)

        if (status != null && !granted) {
            ToysGroup(Modifier.fullWidth()) {
                ToysRow("还没有授权", subtitle = "授权后才能管理加载器。", trailing = { ToysPillButton("去授权", onAuthorize) })
            }
        }
        status?.ownershipWarning?.let { MessageBanner(it, modifier = Modifier.fullWidth()) }
        if (status?.legacyBootstrapFound == true) {
            MessageBanner("检测到旧版引导残留。如果悬浮窗或模组没生效，请点一次下面的「安装内置加载器」。", modifier = Modifier.fullWidth())
        }

        ToysGroup {
            VersionRow(
                updates = updates,
                installed = updates.installedVersionFor(mods.loaderRootPath),
                // 没授权时读不到目录，不能说成「没安装」。
                missing = granted && status?.loaderPayload == false,
                enabled = !busy,
                canUpdate = ready,
                onUpdate = { pending = LoaderAction.UPDATE },
            )
            ToysRow("下载源", subtitle = updates.sourceLabel, trailing = { ToysPillButton("更换", onChangeSource) })
            val running = status?.entryPresent == true && status.loaderPayload
            // 缓存版本不认识时没有可写回的原包，不能停用；只差注入时可以直接启用。
            val canToggle = status != null && status.loaderPayload && (status.supportedVersion || status.needsReinject)
            ToysSwitchRow(
                title = "启用加载器",
                subtitle = when {
                    status?.unknownCacheHook == true -> "本机没有这份缓存的原包记录，不能在这里停用。"
                    status?.needsReinject == true -> "游戏更新过，打开后会重新注入。"
                    else -> "关闭后按原版运行，文件都保留。"
                },
                checked = running,
                enabled = ready && canToggle,
                onCheckedChange = { on ->
                    when {
                        !on -> pending = LoaderAction.DISABLE
                        status?.needsReinject == true -> mods.injectGame(targetLabel)
                        else -> run("启用加载器") { log -> installer.setEnabled(true, log) }
                    }
                },
            )
            OverlaySwitch(mods, granted, enabled = ready && status?.loaderPayload == true, install = { mods.installOverlay(targetLabel) })
        }

        ToysGroup(title = "修复") {
            ToysRow(
                "注入游戏", subtitle = "游戏更新后加载器没生效时用。",
                enabled = ready && status?.loaderPayload == true, onClick = { mods.injectGame(targetLabel) },
            )
            ToysRow(
                "安装内置加载器", subtitle = "加载器文件损坏或缺失时用。",
                enabled = ready, onClick = { pending = LoaderAction.INSTALL },
            )
            ToysRow(
                "重装悬浮窗",
                subtitle = mods.outdatedOverlay?.let { overlayUpgrade(it.version, mods.bundledOverlayVersion) } ?: "游戏里看不到悬浮窗时用。",
                enabled = ready && status?.loaderPayload == true,
                onClick = { mods.installOverlay(targetLabel) },
            )
            ToysRow(
                "导入发布包", subtitle = "从手机里的 zip 文件安装。",
                enabled = ready, onClick = { pending = LoaderAction.IMPORT },
            )
            ToysRow(
                "导出诊断日志", subtitle = if (export.running) "正在打包…" else "打包后通过系统分享发送。",
                rollingSubtitle = true, enabled = !busy && !export.running, onClick = export::start,
            )
        }

        ToysGroup {
            ToysExpandableRow("技术详情", details, { details = it }) {
                TechnicalDetails(status)
                ToysRow("加载器目录", subtitle = mods.loaderRootPath, subtitleMaxLines = 3, onClick = onOpenSettings)
            }
            ToysRow(
                "查看更新日志",
                onClick = {
                    uri.openUri(
                        if (updates.mirrorType == "cnb")
                            "https://cnb.cool/${GitHubUpdates.CNB_ORG}/${GitHubUpdates.LOADER_REPO.substringAfter('/')}/-/releases/latest"
                        else "https://github.com/${GitHubUpdates.LOADER_REPO}/releases/latest",
                    )
                },
            )
        }

        ToysGroup {
            ToysRow(
                "强制卸载加载器", subtitle = "同时删除全部模组和配置。", danger = true,
                enabled = ready, onClick = { pending = LoaderAction.UNINSTALL },
            )
        }
    }

    pending?.let { action ->
        val version = updates.loaderRelease?.version.orEmpty()
        ConfirmDialog(
            title = if (action == LoaderAction.UPDATE) "更新加载器到 $version？" else "${action.title}？",
            lines = listOf("目标游戏：$targetLabel") + action.lines,
            confirmLabel = action.confirm,
            danger = action == LoaderAction.UNINSTALL,
            onConfirm = {
                pending = null
                if (busy) return@ConfirmDialog
                when (action) {
                    LoaderAction.UPDATE ->
                        Operations.runUpdateTask("更新加载器到 $version", onCancel = updates::cancelLoader) {
                            updates.updateLoader(it, mods::reloadWorkspace)
                        }
                    LoaderAction.DISABLE -> run("停用加载器") { log -> installer.setEnabled(false, log) }
                    LoaderAction.INSTALL -> run(action.title) { log -> installer.install(log) }
                    LoaderAction.IMPORT -> pickRelease.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    LoaderAction.UNINSTALL -> run(action.title) { log -> installer.forceUninstall(log) }
                }
            },
            onDismiss = { pending = null },
        )
    }
}

@Composable
private fun ToysGroupScope.VersionRow(
    updates: Updates,
    installed: String,
    missing: Boolean,
    enabled: Boolean,
    canUpdate: Boolean,
    onUpdate: () -> Unit,
) {
    val newer = updates.loaderRelease?.version?.takeIf { installed.isNotBlank() && GitHubUpdates.newer(it, installed) }
    ToysRow(
        title = when {
            missing -> "还没安装"
            else -> installed.ifBlank { "版本未知" }
        },
        key = "version",
        subtitle = when {
            updates.loaderBusy -> "正在处理…"
            "失败" in updates.loaderStatus -> updates.loaderStatus
            newer != null -> "可更新到 $newer"
            updates.loaderRelease != null && installed.isNotBlank() -> "已是最新"
            updates.loaderRelease != null -> "最新版本 ${updates.loaderRelease?.version}"
            else -> updates.loaderStatus
        },
        rollingSubtitle = true,
        trailing = {
            when {
                updates.loaderBusy -> ToysPillButton("取消", updates::cancelLoader, tonal = false)
                newer != null -> ToysPillButton("更新", onUpdate, enabled = canUpdate)
                else -> ToysPillButton("检查更新", updates::checkLoader, enabled = enabled)
            }
        },
    )
}

/** 「旧版 1.2.0，可换成 1.3.1」；很早的版本没有清单，读不到版本号。 */
internal fun overlayUpgrade(installed: String, bundled: String): String =
    (if (installed.isBlank()) "已装的是旧版" else "旧版 $installed") + "，可换成 $bundled"

/** 悬浮窗就是一个内置模组：没装时打开开关会先装上，其余时候走模组启停。 */
@Composable
private fun ToysGroupScope.OverlaySwitch(
    mods: ModsController,
    granted: Boolean,
    enabled: Boolean,
    install: () -> Unit,
) {
    val entry = mods.installed.firstOrNull { it.name == BuiltinOverlay.ID }
    ToysSwitchRow(
        title = "游戏内悬浮窗",
        subtitle = if (entry == null && granted) "还没有安装，打开就会装上。" else "在游戏里开关模组、调节变速。",
        checked = entry?.enabled == true,
        enabled = enabled,
        onCheckedChange = { on ->
            if (entry != null) mods.setEnabled(entry, on)
            else install()
        },
    )
}

/** 排查问题时才需要看的原始状态。 */
@Composable
private fun TechnicalDetails(status: LoaderInstaller.Status?) {
    val selectedMode = ShizukuShell.selectedMode()
    val rootSelected = selectedMode == AppSettings.PrivilegeRoot
    val wirelessSelected = selectedMode == AppSettings.PrivilegeWireless
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (status == null) {
            Text("正在读取…", style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        DetailLine(
            "提权",
            when {
                rootSelected -> "Root"
                wirelessSelected -> "内置无线调试"
                else -> "Shizuku"
            } + if (status.shizukuGranted) "，已就绪" else "，不可用",
            bad = !status.shizukuGranted,
        )
        DetailLine("缓存包", status.bundlePath ?: "未找到", bad = status.bundlePath == null)
        DetailLine("缓存指纹", status.bundleSha256?.take(16) ?: "读不到")
        DetailLine("缓存状态", status.cacheState)
        DetailLine("加载器文件", if (status.loaderPayload) "齐全" else "缺失", bad = !status.loaderPayload)
        DetailLine("注入入口", if (status.entryPresent) "已写入" else "没有", bad = !status.entryPresent)
        DetailLine("原包备份", if (status.hasBackup) "可用" else "没有")
        DetailLine("启动日志", status.latestBootLog ?: "暂无，启动一次游戏后生成")
        val hint = when {
            status.entryPresent && status.latestBootLog == null && !ShizukuShell.isRootMode() && status.ownershipWarning == null ->
                "启动过游戏仍没有日志和悬浮窗时，可能是系统限制了游戏目录权限。可以导出诊断日志，或改用 Root。"
            else -> status.note
        }
        if (hint.isNotBlank()) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (rootSelected) RootShell.lastError?.let {
            Text("Root 检测：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (wirelessSelected) com.hiynet.aspatoys.installer.wireless.WirelessShellManager.lastError?.let {
            Text("内置无线调试：$it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

/** 一行「名称 — 值」；值变化时上下滚动并渐变颜色（demo-10）。 */
@Composable
private fun DetailLine(label: String, value: String, bad: Boolean = false) {
    val color by animateColorAsState(
        if (bad) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        tween(ToysMotion.Enter),
        label = "detail-tone",
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        RollingReel(value, modifier = Modifier.weight(1f), contentAlignment = Alignment.TopEnd, label = "detail-value") {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = color,
                textAlign = TextAlign.End,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
