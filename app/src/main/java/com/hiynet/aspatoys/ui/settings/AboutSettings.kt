package com.hiynet.aspatoys.ui.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.DevelopersSection
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberDiagnosticExport
import com.hiynet.aspatoys.ui.components.rememberUrlOpener
import com.hiynet.aspatoys.ui.theme.onPage

@Composable
internal fun AboutSettings(settings: AppSettings, bottomInset: Dp, onBack: () -> Unit) {
    val openUrl = rememberUrlOpener()
    val export = rememberDiagnosticExport(settings)
    ToysPage(bottomInset) {
        ToysTopBar("关于", onBack = onBack)

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Image(
                bitmap = ImageBitmap.imageResource(R.drawable.toys_mascot),
                contentDescription = null,
                // 原图 16×16，按整数倍放大并保持像素边缘。
                filterQuality = FilterQuality.None,
                modifier = Modifier.size(64.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Astral Party Toys", style = MaterialTheme.typography.titleLarge.onPage())
                Text(
                    "${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                    style = MaterialTheme.typography.bodyMedium.onPage(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        ToysGroup {
            ToysRow(
                "导出诊断日志",
                subtitle = if (export.running) "正在打包…" else "打包设备信息、加载器状态和日志，用系统分享发送。账号凭据会自动抹掉。",
                subtitleMaxLines = 3,
                rollingSubtitle = true,
                enabled = !export.running,
                onClick = export::start,
            )
        }

        DevelopersSection(onOpenUrl = openUrl)

        ToysGroup(title = "开源仓库") {
            ToysRow("安卓版 Toys", subtitle = "就是这个应用。", onClick = { openUrl("https://github.com/aspatoys/AstralParty.Toys.Android") })
            ToysRow("桌面版 Toys", subtitle = "Windows 上的工具箱。", onClick = { openUrl("https://github.com/higashitaniyume/AstralParty.Toys") })
            ToysRow("CesiumLoader", subtitle = "加载器和模组 SDK。", onClick = { openUrl("https://github.com/higashitaniyume/CesiumLoader") })
        }

        ToysGroup { ToysRow("开源许可", value = "AGPL-3.0") }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { openUrl(ForgeTermsUrl) }) {
                Text("用户协议", style = MaterialTheme.typography.bodySmall.onPage())
            }
            Text(
                "|",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            TextButton(onClick = { openUrl(ForgePrivacyUrl) }) {
                Text("隐私协议", style = MaterialTheme.typography.bodySmall.onPage())
            }
        }
    }
}

private const val ForgeTermsUrl = "https://forge.hiynet.com/terms"
private const val ForgePrivacyUrl = "https://forge.hiynet.com/privacy"
