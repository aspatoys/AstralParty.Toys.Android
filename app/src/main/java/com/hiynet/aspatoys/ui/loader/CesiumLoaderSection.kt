package com.hiynet.aspatoys.ui.loader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.installer.LoaderInstaller
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.EmphasisButton
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.mods.ModsController
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.settings.LoaderUpdateCard

private const val ImportReleaseAction = "导入加载器发布包"
private const val ForceUninstallAction = "强制卸载加载器"

/**
 * CesiumLoader 管理栏（放在「模组」页顶部，对应 Win 版加载器管理区域）：
 * 版本检测与更新、安装内置加载器、注入游戏，以及折叠区里的导入/启停/强卸与内置悬浮窗管理。
 */
@Composable
fun CesiumLoaderSection(
    mods: ModsController,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val gamePackage = mods.gamePackage
    val installer = remember(gamePackage) { LoaderInstaller(context.applicationContext, gamePackage) }
    val targetLabel = remember(gamePackage) { InstalledAppRepository.appLabel(context, gamePackage) }
    val status = mods.loaderStatus
    var pendingAction by remember { mutableStateOf<String?>(null) }
    val busy = mods.loaderBusy || mods.busyModIds.isNotEmpty() || mods.pendingDeleteIds.isNotEmpty() || Operations.busy
    val operationBusy = busy || updates.loaderBusy
    val expanded = mods.loaderExpanded ?: false
    LaunchedEffect(status) {
        if (status != null && mods.loaderExpanded == null) {
            mods.loaderExpanded = !status.loaderPayload || !status.entryPresent ||
                status.overlayState == BuiltinOverlay.State.DISABLED || status.overlayState == BuiltinOverlay.State.MISSING
        }
    }

    val pickReleaseZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !operationBusy) {
            Operations.runUpdateTask("导入加载器发布包") { listener ->
                updates.importLoader(uri, listener, mods::reloadWorkspace)
            }
        }
    }

    fun run(action: String, block: ((String) -> Unit) -> LoaderInstaller.Status) =
        mods.runLoader("$action → $targetLabel", block)

    val scheme = MaterialTheme.colorScheme
    val runBadge = loaderBadge(status)

    Column(modifier = modifier.fillMaxWidth()) {
        LoaderUpdateCard(
            enabled = !busy,
            onUpdated = mods::reloadWorkspace,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                RollingReel(
                    targetState = runBadge,
                    direction = { from, to -> if (to.ordinal <= from.ordinal) 1 else -1 },
                    label = "cesium-loader-run-badge",
                ) { badge ->
                    Pill(
                        text = if (badge == LoaderBadge.READY) "已启用" else badge.label,
                        container = when (badge) {
                            LoaderBadge.READY -> scheme.primaryContainer
                            LoaderBadge.DISABLED -> scheme.secondaryContainer
                            else -> if (badge.bad) scheme.errorContainer else scheme.surfaceVariant
                        },
                        content = when (badge) {
                            LoaderBadge.READY -> scheme.onPrimaryContainer
                            LoaderBadge.DISABLED -> scheme.onSecondaryContainer
                            else -> if (badge.bad) scheme.onErrorContainer else scheme.onSurfaceVariant
                        },
                    )
                }
                TextButton(onClick = { mods.loaderExpanded = !expanded }) {
                    RollingReel(
                        targetState = expanded,
                        direction = { _, to -> if (to) 1 else -1 },
                        contentAlignment = Alignment.Center,
                        label = "cesium-loader-expand-label",
                    ) { isExpanded ->
                        Text(if (isExpanded) "收起" else "更多操作与悬浮窗", maxLines = 1)
                    }
                    Icon(
                        painter = painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(90f)
                            .rotateOnExpand(expanded),
                    )
                }
            }

            // 两个主操作并排各占一半，都用实心高亮按钮。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EmphasisButton(
                    primary = true,
                    modifier = Modifier.weight(1f),
                    enabled = !operationBusy && status?.shizukuGranted == true,
                    onClick = { pendingAction = "安装内置加载器" },
                ) { Text("安装内置加载器", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                EmphasisButton(
                    primary = true,
                    modifier = Modifier.weight(1f),
                    enabled = !operationBusy && status?.shizukuGranted == true,
                    onClick = { pendingAction = "注入游戏" },
                ) { Text("注入游戏", maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }

            MotionExpandable(expanded = expanded) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "这些操作会先自动关闭游戏。禁用会保留文件；强制卸载会把游戏恢复成官方原样，并删除模组、配置和预设。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        "提示：如果游戏发生热更新导致加载器失效，点一下「注入游戏」即可重新注入最新缓存（保留现有加载器版本、模组与配置）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !operationBusy && status?.shizukuGranted == true,
                        onClick = { pendingAction = ImportReleaseAction },
                    ) { Text("导入发布包") }

                    val canToggle = status?.let { it.supportedVersion && it.loaderPayload } == true
                    val isInjected = status?.entryPresent == true
                    val toggleLabel = if (isInjected) "禁用加载器" else "启用加载器"
                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !operationBusy && canToggle,
                        onClick = { pendingAction = toggleLabel },
                    ) {
                        Row(
                            modifier = Modifier.clearAndSetSemantics { contentDescription = toggleLabel },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RollingReel(
                                targetState = isInjected,
                                direction = { _, to -> if (to) 1 else -1 },
                                contentAlignment = Alignment.Center,
                                label = "loader-toggle-action",
                            ) { injected ->
                                Text(if (injected) "禁用" else "启用", maxLines = 1)
                            }
                            Text("加载器", maxLines = 1)
                        }
                    }

                    if (status?.unknownCacheHook == true) {
                        Text(
                            "本机没有这份缓存的原包记录，不能在这里禁用。想恢复官方原包，可以在游戏内修复资源。",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )
                    }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
                        enabled = !operationBusy && status?.shizukuGranted == true,
                    onClick = { pendingAction = ForceUninstallAction },
                    ) { Text(ForceUninstallAction) }

                    HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))

                    Text("内置悬浮窗", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "游戏内头像入口，提供模组操作与变速控制。每次启动为 1 倍，仅通过悬浮窗变速。窗口跟随设置中的主题；无需系统悬浮窗权限。安装或更新时会先自动关闭游戏，完成后重启游戏生效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                    )
                    val overlayDisplayState = status?.overlayState?.takeUnless {
                        it == BuiltinOverlay.State.MISSING && status?.loaderPayload != true
                    }
                    if (overlayDisplayState != null) {
                        RollingReel(
                            targetState = overlayDisplayState,
                            direction = { _, to -> if (to == BuiltinOverlay.State.ENABLED) 1 else -1 },
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.TopStart,
                            label = "loader-overlay-status",
                        ) { state ->
                            when (state) {
                                BuiltinOverlay.State.DISABLED -> Text(
                                    "当前状态：已停用（位于 disabled_mods），游戏内不会显示悬浮窗。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.error,
                                )
                                BuiltinOverlay.State.MISSING -> Text(
                                    "当前状态：未安装（缺失 CesiumOverlayMod），请点击下方按钮安装。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.error,
                                )
                                BuiltinOverlay.State.ENABLED -> Text(
                                    "当前状态：已启用",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = scheme.primary,
                                )
                            }
                        }
                    }
                    if (status?.legacyBootstrapFound == true) {
                        Text(
                            "检测到旧版引导残留（CesiumLoader.Android.Bootstrap.dll），如悬浮窗或模组未生效，请先点一次「安装内置加载器」更新缓存入口。",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.error,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (status?.overlayState == BuiltinOverlay.State.DISABLED) {
                            EmphasisButton(
                                primary = true,
                                onClick = { run("启用悬浮窗") { log -> installer.enableOverlay(log) } },
                                enabled = !operationBusy && (status?.shizukuGranted == true),
                            ) { Text("启用悬浮窗") }
                        }
                        OutlinedButton(
                            onClick = { run("安装 / 更新悬浮窗") { log -> installer.installOverlay(log) } },
                            enabled = !operationBusy && (status?.shizukuGranted == true),
                        ) { Text("安装 / 更新悬浮窗") }
                    }
                }
            }
        }
    }

    pendingAction?.let { action ->
        val lines = when (action) {
            ForceUninstallAction -> listOf(
                "不论加载器当前是什么状态，都会先强制停止游戏，把每一个热更缓存恢复成官方原样：有校验过的原包就写回；找不到对应原包的已注入或损坏缓存会被清除，下次启动游戏时重新下载官方资源（需要联网）。",
                "然后永久删除整个 CesiumLoader 文件夹：加载器、全部模组、配置、皮肤、预设和日志。",
                "游戏本体保留，卸载后按原版运行。删除的内容找不回来；只想暂时不用，可以改用「禁用加载器」。",
            )
            "禁用加载器" -> listOf(
                "暂停游戏内加载，下次启动游戏生效。",
                "保留所有模组、配置和预设，随时可以重新启用。",
            )
            "启用加载器" -> listOf(
                "恢复游戏内加载，继续使用现有加载器版本、模组和配置。",
            )
            "注入游戏" -> listOf(
                "仅向当前最新的游戏热更缓存重新注入加载器入口，适用于游戏热更新后恢复加载器。",
                "保留现有加载器版本、全部模组、配置和预设，不会覆盖已有文件。",
            )
            ImportReleaseAction -> listOf(
                "从手机里选一个 CesiumLoader 发布的 cesium-loader-*.zip，校验清单和 SHA-256 后安装。",
                "校验通过后会先自动关闭游戏，再开始安装。",
                "会覆盖托管 SDK 和官方模组。",
                "保留安卓悬浮窗、变速、自由相机和已有配置。",
            )
            else -> listOf(
                "安装 APK 内置的加载器版本，会覆盖 SDK 和内置模组。",
                "已有的用户配置保留。",
            )
        } + (if (action in listOf("安装内置加载器", "注入游戏", "启用加载器")) {
            listOf("未识别的渠道资源无法直接编辑时，会尝试按大小选择兼容基准。若运行异常，可禁用加载器恢复原包。")
        } else emptyList()) + (if (action in listOf(ForceUninstallAction, ImportReleaseAction)) emptyList() else listOf("会先自动关闭游戏。"))
        ConfirmDialog(
            title = "$action？",
            lines = listOf("目标游戏：$targetLabel（$gamePackage）") + lines,
            confirmLabel = when (action) {
                ForceUninstallAction -> "强制卸载"
                ImportReleaseAction -> "选择发布包"
                "注入游戏" -> "注入"
                "禁用加载器" -> "禁用"
                "启用加载器" -> "启用"
                else -> "安装"
            },
            danger = action == ForceUninstallAction,
            onConfirm = {
                pendingAction = null
                if (operationBusy) return@ConfirmDialog
                if (action == ImportReleaseAction) {
                    pickReleaseZip.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                    return@ConfirmDialog
                }
                if (action == "注入游戏") {
                    mods.injectGame(targetLabel)
                    return@ConfirmDialog
                }
                run(action) { log ->
                    when (action) {
                        ForceUninstallAction -> installer.forceUninstall(log)
                        "禁用加载器" -> installer.setEnabled(false, log)
                        "启用加载器" -> installer.setEnabled(true, log)
                        else -> installer.install(log)
                    }
                }
            },
            onDismiss = { pendingAction = null },
        )
    }
}
