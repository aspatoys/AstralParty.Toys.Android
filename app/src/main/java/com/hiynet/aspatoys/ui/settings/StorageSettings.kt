package com.hiynet.aspatoys.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.data.settings.StorageKind
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberStoragePermissionRequest
import com.hiynet.aspatoys.ui.format.Formats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun StorageSettings(
    settings: AppSettings,
    granted: Boolean,
    bottomInset: Dp,
    onChanged: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val canChangeRoot = !Operations.busy && !updates.loaderBusy
    var root by remember { mutableStateOf(settings.loaderRootPath) }
    var downloads by remember { mutableStateOf(settings.downloadsPath) }
    // 从系统设置里回来时，外层会自己重新查；这里只处理直接在弹窗里给权限的系统。
    var grantedHere by remember(granted) { mutableStateOf(granted) }
    val request = rememberStoragePermissionRequest { grantedHere = StorageAccess.hasAccess(context) }

    fun saveRoot(value: String, message: String) {
        settings.loaderRootPath = value
        root = settings.loaderRootPath
        Snackbars.show(message)
        onChanged()
    }

    fun saveDownloads(value: String, message: String) {
        settings.downloadsPath = value
        downloads = settings.downloadsPath
        Snackbars.show(message)
        onChanged()
    }

    ToysPage(bottomInset) {
        ToysTopBar("目录与存储", onBack = onBack)
        ToysGroup {
            ToysRow(
                title = StorageAccess.permissionLabel,
                key = "access",
                subtitle = if (grantedHere) "已授权" else "没有它就不能直接读写模组目录。",
                rollingSubtitle = true,
                trailing = { if (!grantedHere) ToysPillButton("去授权", request) },
            )
        }
        CleanupGroup(settings, downloads)
        ToysGroup(title = "目录") {
            ToysRow(
                "当前管理的游戏",
                subtitle = settings.gamePackage,
                value = InstalledAppRepository.appLabel(context, settings.gamePackage),
            )
            ToysEditRow(
                title = "加载器目录",
                subtitle = root,
                current = root,
                hint = if (canChangeRoot) "模组、配置和日志都在这里面。换目录不会搬走已有的文件。" else "有操作正在进行，等它结束再改。",
                enabled = canChangeRoot,
                onSave = { saveRoot(it, "加载器目录已保存。") },
                onReset = { saveRoot("", "已恢复默认目录。") },
            )
            ToysEditRow(
                title = "下载目录",
                subtitle = downloads,
                current = downloads,
                hint = "市场下载的包放在这里。",
                onSave = { saveDownloads(it, "下载目录已保存。") },
                onReset = { saveDownloads("", "已恢复默认目录。") },
            )
        }
    }
}

/** 应用自己占的空间，一类一行，点「清理」就清。 */
@Composable
private fun CleanupGroup(settings: AppSettings, downloads: String) {
    val scope = rememberCoroutineScope()
    val usage = remember(downloads) { settings.storageUsage() }
    var sizes by remember { mutableStateOf<Map<StorageKind, Long>>(emptyMap()) }
    var clearing by remember { mutableStateOf<StorageKind?>(null) }

    suspend fun measure() {
        sizes = withContext(Dispatchers.IO) { StorageKind.entries.associateWith(usage::sizeOf) }
    }
    LaunchedEffect(usage) { measure() }
    ToysGroup(title = "可以清掉的空间") {
        StorageKind.entries.forEach { kind ->
            val size = sizes[kind]
            ToysRow(
                title = kind.title,
                key = kind,
                subtitle = kind.note,
                value = when {
                    size == null -> "…"
                    size == 0L -> "没有"
                    else -> Formats.bytes(size)
                },
                trailing = {
                    ToysPillButton(
                        if (clearing == kind) "清理中…" else "清理",
                        {
                            clearing = kind
                            scope.launch {
                                val freed = withContext(Dispatchers.IO) { usage.clear(kind) }
                                measure()
                                clearing = null
                                Snackbars.show("腾出了 ${Formats.bytes(freed)}")
                            }
                        },
                        // 正在下载或安装时先不清，免得删掉它们正在用的文件。
                        enabled = clearing == null && !Operations.busy && (size ?: 0L) > 0L,
                    )
                },
            )
        }
    }
}
