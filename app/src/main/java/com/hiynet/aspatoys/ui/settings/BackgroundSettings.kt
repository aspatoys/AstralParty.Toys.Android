package com.hiynet.aspatoys.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.produceState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.hiynet.aspatoys.ui.motion.FilmRevealImage
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.rememberFilmRevealState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.BackgroundImages
import com.hiynet.aspatoys.ui.theme.rememberBackgroundImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun BackgroundSettings(settings: AppSettings) {
    val context = LocalContext.current
    val images = remember(context, settings) { BackgroundImages(context, settings) }
    val selected by rememberBackgroundImage(settings)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    /** 刚导入成功的图片名：它的预览图读好后从灰度显影成彩色（demo-07）；其余时候预览直接是彩色。 */
    var revealFor by remember { mutableStateOf<String?>(null) }
    val preview by produceState<Pair<String, ImageBitmap>?>(null, selected) {
        value = if (selected.isEmpty()) null
        else runCatching {
            images.load(selected)?.let { full -> withContext(Dispatchers.Default) { full.toPreview() } }?.let { selected to it }
        }.getOrNull()
    }
    val reveal = rememberFilmRevealState(trigger = preview?.takeIf { it.first == revealFor }?.second)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true
            scope.launch {
                try {
                    images.importImage(uri)
                    revealFor = settings.backgroundImage
                    failed = false
                    notice = "背景已更换，重新打开应用后仍会保留。"
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failed = true
                    notice = error.message ?: "图片无法读取，请选择其他图片。"
                } finally {
                    busy = false
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("当前使用", style = MaterialTheme.typography.bodyMedium)
            RollingReel(
                targetState = selected.isNotEmpty(),
                direction = { _, to -> if (to) 1 else -1 },
                label = "bg-mode-status",
            ) { custom ->
                Text(if (custom) "自选" else "默认", style = MaterialTheme.typography.bodyMedium)
            }
            Text("背景", style = MaterialTheme.typography.bodyMedium)
        }
        Text("选择图片作为应用背景，保留原有主题色与背景模糊效果。支持最大 30 MB 的图片。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        preview?.let { (_, bitmap) ->
            FilmRevealImage(
                bitmap = bitmap,
                contentDescription = "当前背景预览",
                state = reveal,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp)),
            )
        }
        Button(
            onClick = { picker.launch(arrayOf("image/*")) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag("appearance.background.pick"),
        ) {
            RollingReel(
                targetState = busy,
                direction = { _, to -> if (to) 1 else -1 },
                contentAlignment = Alignment.Center,
                label = "bg-pick-btn",
            ) { saving ->
                Text(if (saving) "正在保存背景…" else "更换背景", maxLines = 1)
            }
        }
        OutlinedButton(
            onClick = {
                busy = true
                scope.launch {
                    try {
                        images.reset()
                        failed = false
                        notice = "已恢复默认背景。"
                    } finally { busy = false }
                }
            },
            enabled = !busy && selected.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().testTag("appearance.background.reset"),
        ) { Text("恢复默认背景") }
        notice?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
}

/** 预览只要卡片大小：长边缩到 [PreviewMaxSide] 以内，原图立刻回收，别和全屏背景再占一份大图内存。 */
private fun Bitmap.toPreview(): ImageBitmap {
    val longest = maxOf(width, height)
    if (longest <= PreviewMaxSide) return asImageBitmap()
    val scale = PreviewMaxSide.toFloat() / longest
    val scaled = Bitmap.createScaledBitmap(this, (width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1), true)
    if (scaled !== this) recycle()
    return scaled.asImageBitmap()
}

private const val PreviewMaxSide = 960
