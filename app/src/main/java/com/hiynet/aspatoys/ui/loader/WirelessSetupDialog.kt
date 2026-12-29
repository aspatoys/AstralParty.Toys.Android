package com.hiynet.aspatoys.ui.loader

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.installer.wireless.WirelessPairingService
import com.hiynet.aspatoys.installer.wireless.WirelessShellManager
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 内置无线调试配置与启动弹窗。
 *
 * 支持两条路线：
 * 1. 通知栏配对 / 自动发现（推荐）：启动前台监听服务并跳转开发者选项，配对或开启开关后自动接管；
 * 2. 手动输入端口与配对码（分屏/小窗兜底）：兼容通知栏输入体验不佳的国产 ROM。
 */
@Composable
internal fun WirelessSetupDialog(
    onDismiss: () -> Unit,
    onReady: () -> Unit,
    autoStartOnOpen: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 观察响应式状态版本
    @Suppress("UNUSED_VARIABLE")
    val version = WirelessShellManager.stateVersion
    val busy = WirelessShellManager.busy
    val statusText = WirelessShellManager.statusText
    val lastError = WirelessShellManager.lastError
    val discoveredPairPort = WirelessShellManager.pairingPort
    val discoveredPairHost = WirelessShellManager.pairingHost ?: "127.0.0.1"
    val discoveredConnectPort = WirelessShellManager.connectPort
    val discoveredConnectHost = WirelessShellManager.connectHost ?: "127.0.0.1"
    val searching = WirelessShellManager.serviceSearching
    val paired = WirelessShellManager.isPaired()
    val daemonInfo = WirelessShellManager.currentDaemonInfo()
    val alive = daemonInfo != null && WirelessShellManager.isAlive()
    val canAutoEnable = WirelessShellManager.hasWriteSecureSettings()

    var pairPortInput by remember { mutableStateOf("") }
    var pairCodeInput by remember { mutableStateOf("") }
    var connectPortInput by remember { mutableStateOf("") }
    var showManual by remember { mutableStateOf(false) }
    var autoEnableSwitch by remember { mutableStateOf(WirelessShellManager.autoEnableWirelessDebugging) }

    LaunchedEffect(discoveredPairPort) {
        if (discoveredPairPort != null) pairPortInput = discoveredPairPort.toString()
    }
    LaunchedEffect(discoveredConnectPort) {
        if (discoveredConnectPort != null) connectPortInput = discoveredConnectPort.toString()
    }

    fun startNotificationHelperAndOpenSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Snackbars.show("内置无线调试需要 Android 11 或更高版本。")
            return
        }
        WirelessPairingService.start(context)
        openDeveloperOptions(context)
    }

    val requestNotificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // 即使未给通知权限也允许继续（可回应用或分屏手动输入）；给了通知权限可在通知栏直接输配对码。
        startNotificationHelperAndOpenSettings()
    }

    fun launchGuidedPairing() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startNotificationHelperAndOpenSettings()
        }
    }

    fun runAutoStart() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || busy) return
        scope.launch {
            val res = withContext(Dispatchers.IO) { WirelessShellManager.tryAutoStart() }
            if (res.isSuccess) {
                Snackbars.show("内置服务已启动")
                onReady()
            }
        }
    }

    LaunchedEffect(autoStartOnOpen) {
        if (autoStartOnOpen && paired && !alive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runAutoStart()
        }
    }

    ToysAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(
                when {
                    alive -> "内置无线调试（已就绪）"
                    paired -> "启动内置服务"
                    else -> "配对内置无线调试"
                },
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (alive && daemonInfo != null) {
                    Text(
                        "私有提权服务运行中（uid ${daemonInfo.uid}，PID ${daemonInfo.pid}）。" +
                            "已自动授权本应用，断开 Wi-Fi 或关闭无线调试后仍持续有效，直到重启手机。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else if (paired) {
                    Text(
                        "本机已完成配对。点击「一键启动」直接连接无线调试；若系统未开启无线调试，可点「打开无线调试」开启开关后自动接管。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "只需配对一次，后续自动授权，无需安装外部 Shizuku：\n" +
                            "1. 点击下方「通知栏配对并打开设置」\n" +
                            "2. 开启「无线调试」并点「使用配对码配对设备」\n" +
                            "3. 下拉通知栏直接输入 6 位配对码即可完成",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                statusText?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (lastError != null && msg == lastError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }

                if (searching) {
                    val foundText = buildList {
                        if (discoveredPairPort != null) add("配对端口 $discoveredPairPort")
                        if (discoveredConnectPort != null) add("连接端口 $discoveredConnectPort")
                    }.joinToString("，")
                    Text(
                        if (foundText.isNotEmpty()) "后台监听中：已发现 $foundText" else "后台监听中：正在等待无线调试广播…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (!alive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    if (paired) {
                        ToysPrimaryButton(
                            text = if (busy) "正在连接…" else "一键启动内置服务",
                            onClick = ::runAutoStart,
                            enabled = !busy,
                        )
                    } else {
                        ToysPrimaryButton(
                            text = "通知栏配对并打开设置",
                            onClick = ::launchGuidedPairing,
                            enabled = !busy,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (paired) {
                            ToysPillButton(
                                text = if (searching) "打开无线调试" else "监听并打开设置",
                                onClick = ::launchGuidedPairing,
                                enabled = !busy,
                            )
                        }
                        if (searching) {
                            ToysPillButton(
                                text = "停止监听",
                                onClick = { WirelessPairingService.stop(context) },
                                tonal = false,
                                enabled = !busy,
                            )
                        }
                        ToysPillButton(
                            text = if (showManual) "收起手动输入" else "手动输入",
                            onClick = { showManual = !showManual },
                            tonal = false,
                            enabled = !busy,
                        )
                    }
                }

                if (showManual && !alive && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HorizontalDivider()
                    Text(
                        "分屏/小窗手动配对（适合通知栏输入不便的机型）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = pairPortInput,
                            onValueChange = { pairPortInput = it.filter(Char::isDigit).take(5) },
                            label = { Text("配对端口") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = pairCodeInput,
                            onValueChange = { pairCodeInput = it.filter(Char::isDigit).take(6) },
                            label = { Text("6 位配对码") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ToysPillButton(
                        text = "手动配对并启动",
                        enabled = !busy && pairPortInput.toIntOrNull() in 1..65535 && pairCodeInput.length == 6,
                        onClick = {
                            val port = pairPortInput.toIntOrNull() ?: return@ToysPillButton
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    WirelessShellManager.pairAndStart(discoveredPairHost, port, pairCodeInput)
                                }
                                if (res.isSuccess && res.getOrNull() != null) {
                                    Snackbars.show("配对并启动成功")
                                    onReady()
                                }
                            }
                        },
                    )

                    if (paired) {
                        HorizontalDivider()
                        OutlinedTextField(
                            value = connectPortInput,
                            onValueChange = { connectPortInput = it.filter(Char::isDigit).take(5) },
                            label = { Text("无线调试连接端口（IP 和端口冒号后的数字）") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ToysPillButton(
                            text = "直连该端口并启动",
                            enabled = !busy && connectPortInput.toIntOrNull() in 1..65535,
                            onClick = {
                                val port = connectPortInput.toIntOrNull() ?: return@ToysPillButton
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        WirelessShellManager.connectAndStart(discoveredConnectHost, port)
                                    }
                                    if (res.isSuccess) {
                                        Snackbars.show("内置服务已启动")
                                        onReady()
                                    }
                                }
                            },
                        )
                    }
                }

                if (paired || alive) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("连接时自动开启无线调试", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                if (canAutoEnable) "已获系统设置权限，重启后连上 Wi-Fi 可尝试自动拉起并关闭开关。"
                                else "首次启动成功后会自动申请该权限（部分定制系统可能不支持）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = autoEnableSwitch,
                            onCheckedChange = {
                                autoEnableSwitch = it
                                WirelessShellManager.autoEnableWirelessDebugging = it
                            },
                            enabled = !busy,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (alive) {
                            ToysPillButton(
                                text = "停止内置服务",
                                onClick = { WirelessShellManager.stopDaemon() },
                                tonal = false,
                                enabled = !busy,
                            )
                        }
                        ToysPillButton(
                            text = "重置配对密钥",
                            onClick = { WirelessShellManager.resetPairing() },
                            tonal = false,
                            enabled = !busy,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(if (alive) "完成" else "关闭")
            }
        },
    )
}

private fun openDeveloperOptions(context: Context) {
    val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val opened = runCatching { context.startActivity(devIntent) }.isSuccess
    if (!opened) {
        runCatching {
            context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            Snackbars.show("无法打开系统设置，请手动进入「开发者选项 → 无线调试」。")
        }
    }
}
