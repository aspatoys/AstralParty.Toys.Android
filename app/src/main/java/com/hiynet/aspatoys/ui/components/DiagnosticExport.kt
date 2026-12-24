package com.hiynet.aspatoys.ui.components

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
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
