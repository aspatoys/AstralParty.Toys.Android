package com.hiynet.aspatoys.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.BackgroundImages
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSliderRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.motion.FilmRevealImage
import com.hiynet.aspatoys.ui.motion.rememberFilmRevealState
import com.hiynet.aspatoys.ui.theme.Appearance
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 应用背景：上面是不带蒙版的图，下面换图、裁剪、调虚化和透明度。整个应用跟着滑杆实时变。 */
@Composable
internal fun BackgroundSettings(settings: AppSettings, bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current
    val images = remember(context, settings) { BackgroundImages(context, settings) }
    val appearance = remember(context) { Appearance.get(context) }
    DisposableEffect(appearance) { onDispose(appearance.edit()) }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    /** 刚导入成功的图片名：它读好后从灰度显影成彩色（demo-07）；其余时候预览直接是彩色。 */
    var revealFor by remember { mutableStateOf<String?>(null) }
    val shown = appearance.shown?.takeIf { it.image == appearance.image }
    val reveal = rememberFilmRevealState(trigger = shown?.image?.takeIf { it == revealFor && !appearance.cropping })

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
            appearance.cropping = true
        }
    }
    val active = appearance.hasImage

    ToysPage(bottomInset) {
        ToysTopBar("应用背景", onBack = onBack)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).toysPanel(),
            contentAlignment = Alignment.Center,
        ) {
            if (shown != null) FilmRevealImage(
                bitmap = shown.bitmap,
                contentDescription = "当前背景预览",
                state = reveal,
                modifier = Modifier.fillMaxSize(),
            )
            else Text(
                when {
                    active -> "正在读取…"
                    appearance.image.isEmpty() -> "还没有背景图"
                    else -> "背景图读不出来了，换一张试试"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        ToysGroup {
            ToysRow(
                if (busy) "正在处理…" else if (active) "换一张图片" else "选一张图片",
                key = "pick",
                subtitle = "只保存在手机里，最大 30 MB。",
                enabled = !busy,
                onClick = { picker.launch(arrayOf("image/*")) },
                modifier = Modifier.testTag("appearance.background.pick"),
            )
            if (active) ToysRow(
                "裁剪",
                subtitle = "选图片的哪一块当背景",
                enabled = !busy,
                onClick = { appearance.cropping = true },
                modifier = Modifier.testTag("appearance.background.crop"),
            )
        }
        ToysGroup {
            ToysSliderRow(
                title = "虚化",
                value = appearance.blur.toFloat(),
                valueText = if (appearance.blur == 0) "清楚" else "${appearance.blur}",
                range = 0f..AppSettings.MaxBackgroundBlur.toFloat(),
                onValueChange = { appearance.previewBlur(it.roundToInt()) },
                onValueChangeFinished = appearance::commit,
                enabled = active,
                modifier = Modifier.testTag("appearance.background.blur"),
            )
            ToysSliderRow(
                title = "界面透明度",
                value = appearance.transparency.toFloat(),
                valueText = "${appearance.transparency}%",
                range = 0f..AppSettings.MaxTransparency.toFloat(),
                onValueChange = { appearance.previewTransparency(it.roundToInt()) },
                onValueChangeFinished = appearance::commit,
                enabled = active,
                modifier = Modifier.testTag("appearance.transparency"),
            )
            if (!active) ToysRow("选了背景图才能调", subtitle = "没有背景图时，界面后面没有东西可以透出来。")
            else if (appearance.blur != AppSettings.DefaultBackgroundBlur || appearance.transparency != AppSettings.DefaultTransparency) ToysRow(
                "恢复默认",
                subtitle = "虚化和界面透明度",
                onClick = {
                    appearance.previewBlur(AppSettings.DefaultBackgroundBlur)
                    appearance.previewTransparency(AppSettings.DefaultTransparency)
                    appearance.commit()
                },
                trailing = {},
                modifier = Modifier.testTag("appearance.effects.reset"),
            )
        }
        if (appearance.image.isNotEmpty()) ToysGroup {
            ToysRow(
                "不用背景图",
                danger = true,
                enabled = !busy,
                onClick = { run { images.reset(); Snackbars.show("已恢复默认背景。") } },
                modifier = Modifier.testTag("appearance.background.reset"),
            )
        }
    }
}
