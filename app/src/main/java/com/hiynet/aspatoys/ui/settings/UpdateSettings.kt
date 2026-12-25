package com.hiynet.aspatoys.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.data.updates.GitHubUpdates
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.theme.onPage

@Composable
fun UpdateAutomation() {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) updates.foreground(true)
            if (event == Lifecycle.Event.ON_PAUSE) updates.foreground(false)
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) updates.foreground(true)
        onDispose { lifecycle.removeObserver(observer); updates.foreground(false) }
    }
}

/** 软件更新：上面是当前版本和下一步能做的事，下面是自动更新。下载源在 [DownloadSourceSettings]。 */
@Composable
internal fun UpdateSettings(bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val uri = LocalUriHandler.current
    var notesOpen by rememberSaveable { mutableStateOf(false) }

    ToysPage(bottomInset) {
        ToysTopBar("软件更新", onBack = onBack)

        ToysGroup {
            val newer = updates.appRelease?.takeIf { GitHubUpdates.newer(it.version, BuildConfig.VERSION_NAME) }
            ToysRow(
                title = BuildConfig.VERSION_NAME,
                key = "version",
                subtitle = updates.appStatus,
                subtitleMaxLines = 4,
                // 下载时百分比一直在变，那会儿不滚动。
                rollingSubtitle = !updates.appBusy,
                trailing = {
                    when {
                        updates.appBusy -> ToysPillButton("取消", updates::cancelApp, tonal = false)
                        updates.ready -> ToysPillButton("安装", updates::installApp)
                        newer != null -> ToysPillButton("下载", {
                            Operations.runUpdateTask(
                                "下载软件更新 ${newer.version}",
                                onCancel = updates::cancelApp,
                                notStarted = "没有开始：已经是最新版本，或者正在检查、下载。",
                            ) { listener -> updates.downloadApp(listener) }
                        })
                        else -> ToysPillButton("检查更新", { updates.checkApp() })
                    }
                },
            )
            if (updates.appBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp))
            val notes = updates.appRelease?.notes?.trim().orEmpty()
            if (notes.isNotEmpty()) ToysExpandableRow("${updates.appRelease?.version} 改了什么", notesOpen, { notesOpen = it }, key = "notes") {
                Text(
                    notes.take(12_000),
                    Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ToysRow("历史版本", onClick = {
                uri.openUri(
                    if (updates.mirrorType == "cnb")
                        "https://cnb.cool/${GitHubUpdates.CNB_ORG}/${GitHubUpdates.APP_REPO.substringAfter('/')}/-/releases"
                    else "https://github.com/${GitHubUpdates.APP_REPO}/releases",
                )
            })
        }

        ToysGroup(title = "自动更新") {
            ToysSwitchRow("自动检查", updates.autoCheck, { updates.preference("autoCheck", it) }, subtitle = "每次打开应用时在后台检查。")
            ToysSwitchRow("自动下载", updates.autoDownload, { updates.preference("autoDownload", it) }, subtitle = "发现新版本就先下好。")
            ToysSwitchRow("自动打开安装", updates.autoInstall, { updates.preference("autoInstall", it) }, subtitle = "下载好后弹出系统的安装界面。")
        }

        Text(
            "安装时由系统确认，不会清空数据。第一次安装需要允许本应用安装未知应用。",
            style = MaterialTheme.typography.bodySmall.onPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}
