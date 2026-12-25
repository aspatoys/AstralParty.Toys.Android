package com.hiynet.aspatoys.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.market.MarketConsentDialog

@Composable
internal fun MarketSettings(
    settings: AppSettings,
    bottomInset: Dp,
    onChanged: () -> Unit,
    onAcceptConsent: () -> Unit,
    onBack: () -> Unit,
) {
    var baseUrl by remember { mutableStateOf(settings.marketBaseUrl) }
    var threads by remember { mutableIntStateOf(settings.downloadThreads) }
    var granted by remember { mutableStateOf(settings.marketConsentGranted) }
    var reading by rememberSaveable { mutableStateOf(false) }

    fun saveUrl(value: String, message: String) {
        settings.marketBaseUrl = value
        baseUrl = settings.marketBaseUrl
        onChanged()
        Snackbars.show(message)
    }

    ToysPage(bottomInset) {
        ToysTopBar("市场", onBack = onBack)
        ToysGroup {
            ToysEditRow(
                title = "市场地址",
                value = if (baseUrl == MarketClient.DefaultBaseUrl) "默认" else "自定义",
                current = baseUrl,
                hint = "默认是 ${MarketClient.DefaultBaseUrl}",
                // 和 AppSettings 同一套规则：会被悄悄打回默认值的地址先拦下来说明。
                check = { if (validServerPrefix(it, mirror = false)) null else "要以 http:// 或 https:// 开头，不带账号和参数" },
                onSave = { saveUrl(it, "市场地址已保存。") },
                onReset = { saveUrl(MarketClient.DefaultBaseUrl, "已恢复默认地址。") },
            )
            ToysMenuRow(
                title = "下载线程",
                subtitle = "服务器不支持时自动用单线程",
                value = "$threads",
                items = listOf(1, 4, 6, 8, 12).map { count ->
                    ToysMenuItem("$count 线程", selected = count == threads) {
                        threads = count
                        settings.downloadThreads = count
                    }
                },
            )
        }
        ToysGroup(title = "服务协议与免责声明") {
            ToysRow("查看条款", value = if (granted) "已同意" else "未同意", onClick = { reading = true })
            if (granted) ToysRow(
                "撤回同意",
                subtitle = "市场会关闭，下次进入时重新询问。",
                trailing = {},
                onClick = {
                    settings.marketConsentVersion = 0
                    granted = false
                    onChanged()
                    Snackbars.show("已撤回同意，市场已关闭。")
                },
            )
        }
    }

    if (reading) MarketConsentDialog(
        baseUrl = baseUrl,
        accepted = granted,
        onAccept = {
            reading = false
            if (!granted) {
                onAcceptConsent()
                granted = true
            }
        },
        onDismiss = { reading = false },
    )
}
