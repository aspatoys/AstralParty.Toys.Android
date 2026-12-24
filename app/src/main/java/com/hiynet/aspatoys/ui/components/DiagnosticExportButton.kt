package com.hiynet.aspatoys.ui.components

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.diagnostics.DiagnosticExporter
import com.hiynet.aspatoys.data.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 打包诊断日志并拉起系统分享面板；[running] 期间再点不会重复打包。 */
@Stable
class DiagnosticExport internal constructor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: AppSettings,
) {
    var running by mutableStateOf(false)
        private set

    fun start() {
        if (running) return
        running = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { DiagnosticExporter.export(context, settings) }
            }
            running = false
            result.onSuccess { exported ->
                runCatching { DiagnosticExporter.shareArchive(context, exported.archive) }
                    .onFailure { error ->
                        Snackbars.show("无法打开系统分享：${error.message ?: "请检查系统分享组件"}")
                    }
            }.onFailure { error ->
                Snackbars.show("导出诊断日志失败：${error.message ?: error.javaClass.simpleName}")
            }
        }
    }
}

@Composable
fun rememberDiagnosticExport(settings: AppSettings): DiagnosticExport {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, settings) { DiagnosticExport(context, scope, settings) }
}

/** 一键打包设备环境、加载器状态与日志并拉起系统分享面板的按钮。 */
@Composable
fun DiagnosticExportButton(
    settings: AppSettings,
    modifier: Modifier = Modifier,
    label: String = "导出诊断日志",
    enabled: Boolean = true,
) {
    val export = rememberDiagnosticExport(settings)
    OutlinedButton(modifier = modifier, enabled = enabled && !export.running, onClick = export::start) {
        if (export.running) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text("正在打包诊断日志…")
        } else {
            Text(label)
        }
    }
}
