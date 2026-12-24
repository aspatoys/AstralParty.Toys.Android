package com.hiynet.aspatoys.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.motion.FilmRevealImage
import com.hiynet.aspatoys.ui.motion.rememberFilmRevealState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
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
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.BackgroundImages
import com.hiynet.aspatoys.ui.theme.rememberBackgroundImage
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 应用背景：上面是现在的样子，下面两行操作。 */
@Composable
internal fun BackgroundSettings(settings: AppSettings, bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val images = remember(context, settings) { BackgroundImages(context, settings) }
    val selected by rememberBackgroundImage(settings)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    /** 刚导入成功的图片名：它的预览图读好后从灰度显影成彩色（demo-07）；其余时候预览直接是彩色。 */
    var revealFor by remember { mutableStateOf<String?>(null) }
    val preview by produceState<Pair<String, ImageBitmap>?>(null, selected) {
        value = if (selected.isEmpty()) null
        else runCatching {
            images.load(selected)?.let { full -> withContext(Dispatchers.Default) { full.toPreview() } }?.let { selected to it }
        }.getOrNull()
    }
    val reveal = rememberFilmRevealState(trigger = preview?.takeIf { it.first == revealFor }?.second)

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Snackbars.show(error.message ?: "这张图片读不出来，换一张试试。")
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run {
            images.importImage(uri)
            revealFor = settings.backgroundImage
            Snackbars.show("背景已更换。")
        }
    }

    ToysPage(bottomInset) {
        ToysTopBar("应用背景", onBack = onBack)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).toysPanel(),
            contentAlignment = Alignment.Center,
        ) {
            val shown = preview
            if (shown != null) FilmRevealImage(
                bitmap = shown.second,
                contentDescription = "当前背景预览",
                state = reveal,
                modifier = Modifier.fillMaxSize(),
            )
            else Text(
                if (selected.isEmpty()) "现在是默认背景" else "正在读取…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ToysGroup {
            ToysRow(
                if (busy) "正在处理…" else "换一张图片",
                key = "pick",
                subtitle = "会自动模糊，不影响配色。最大 30 MB。",
                enabled = !busy,
                onClick = { picker.launch(arrayOf("image/*")) },
                modifier = Modifier.testTag("appearance.background.pick"),
            )
            if (selected.isNotEmpty()) ToysRow(
                "恢复默认背景",
                enabled = !busy,
                onClick = { run { images.reset(); Snackbars.show("已恢复默认背景。") } },
                modifier = Modifier.testTag("appearance.background.reset"),
            )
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
