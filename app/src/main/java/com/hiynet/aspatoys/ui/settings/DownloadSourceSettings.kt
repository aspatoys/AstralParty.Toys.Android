package com.hiynet.aspatoys.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.updates.DownloadSource
import com.hiynet.aspatoys.data.updates.SourceCheck
import com.hiynet.aspatoys.data.updates.SourceChecker
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.ui.components.ToysChoiceRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage

/** 下载源：选一个，或者填自己的镜像，可以先测哪个快。应用和加载器的更新共用，设置页和加载器页都能进来。 */
@Composable
internal fun DownloadSourceSettings(bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val updates = remember { Updates.get(context) }
    val sources = updates.sources
    val focus = LocalFocusManager.current
    val enabled = !updates.appBusy && !updates.loaderBusy
    val selected = DownloadSource.of(updates.mirrorType)
    var draft by rememberSaveable { mutableStateOf(updates.customMirror) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorCount by remember { mutableIntStateOf(0) }

    fun applyCustom() {
        runCatching {
            require(validServerPrefix(draft, mirror = true)) { "要用 HTTPS 地址，不带账号和参数" }
            updates.mirror(DownloadSource.CUSTOM.id, draft)
        }.onSuccess {
            error = null
            editing = false
            focus.clearFocus()
        }.onFailure {
            error = it.message.orEmpty().ifEmpty { "这个镜像地址用不了" }
            errorCount++
        }
    }

    fun choose(source: DownloadSource) {
        if (source != DownloadSource.CUSTOM) {
            updates.mirror(source.id, updates.customMirror)
            editing = false
            error = null
            return
        }
        // 填过能用的地址就直接切过去，同时展开方便改。
        if (validServerPrefix(updates.customMirror, mirror = true)) updates.mirror(source.id, updates.customMirror)
        editing = true
    }

    ToysPage(bottomInset) {
        ToysTopBar("下载源", onBack = onBack)

        ToysGroup {
            ToysRow(
                title = "测试连通性",
                subtitle = checkSummary(sources),
                rollingSubtitle = true,
                trailing = {
                    if (sources.running) ToysPillButton("停止", sources::cancel, tonal = false)
                    else ToysPillButton(if (sources.tested) "重新测试" else "测试", { sources.start(updates.customMirror) }, enabled = enabled)
                },
            )
        }

        ToysGroup {
            DownloadSource.entries.forEach { source ->
                val address = updates.customMirror.takeIf { source == DownloadSource.CUSTOM && it.isNotBlank() }
                ToysChoiceRow(
                    title = source.label,
                    selected = source == selected,
                    onSelect = { choose(source) },
                    key = source,
                    subtitle = address ?: source.note,
                    enabled = enabled,
                    footer = {
                        // 没填地址的自定义镜像不会测，不用占位。
                        val shown = sources[source] != null || sources.running && (source != DownloadSource.CUSTOM || address != null)
                        MotionExpandable(shown) { CheckChips(sources[source], measuring = sources.measuring == source, fastest = !sources.running && sources.fastest == source) }
                    },
                )
            }
            MotionExpandable(editing) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it; error = null },
                            placeholder = { Text("https://…") },
                            singleLine = true,
                            enabled = enabled,
                            isError = error != null,
                            shape = ToysShape.Small,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { applyCustom() }),
                            modifier = Modifier.fillMaxWidth().shake(errorCount).semantics { contentDescription = "自定义镜像地址" },
                        )
                        ErrorCapsule(error)
                    }
                    ToysPillButton("使用这个地址", ::applyCustom, enabled = enabled)
                }
            }
        }

        Text(
            "更新应用和加载器都从选中的源下载。",
            style = MaterialTheme.typography.bodySmall.onPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

private fun checkSummary(sources: SourceChecker): String {
    val measuring = sources.measuring
    val fastest = sources.fastest
    return when {
        measuring != null -> "正在测 ${measuring.label} 的速度…"
        sources.running -> "正在测延迟…"
        fastest != null -> "最快的是 ${fastest.label}。"
        sources.tested -> "没有测到能用的源，检查一下网络。"
        else -> "测延迟和下载速度，每个源约用 3 MB 流量。"
    }
}

/** 延迟和速度两个小标签；哪一步没成功，那个位置就写原因。 */
@Composable
private fun CheckChips(check: SourceCheck?, measuring: Boolean, fastest: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val latency = check?.latencyMs
        val speed = check?.bytesPerSecond
        val failure = check?.error
        if (latency != null) Chip("$latency ms", scheme.secondaryContainer, scheme.onSecondaryContainer, "延迟 $latency 毫秒")
        else if (failure == null) Chip("检测中", scheme.surfaceVariant, scheme.onSurfaceVariant)
        when {
            failure != null -> (if (latency != null) "下载$failure" else failure).let { Chip(it, scheme.errorContainer, scheme.onErrorContainer) }
            speed != null -> {
                val text = "${Formats.bytes(speed)}/s"
                if (fastest) Chip(text, scheme.primary, scheme.onPrimary, "速度每秒 ${Formats.bytes(speed)}，最快")
                else Chip(text, scheme.tertiaryContainer, scheme.onTertiaryContainer, "速度每秒 ${Formats.bytes(speed)}")
            }
            measuring -> Chip("测速中", scheme.surfaceVariant, scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Chip(text: String, container: Color, content: Color, spoken: String = text) = Text(
    text,
    style = MaterialTheme.typography.labelMedium,
    color = content,
    maxLines = 1,
    modifier = Modifier
        .background(container, CircleShape)
        .padding(horizontal = 10.dp, vertical = 4.dp)
        .semantics { contentDescription = spoken },
)
