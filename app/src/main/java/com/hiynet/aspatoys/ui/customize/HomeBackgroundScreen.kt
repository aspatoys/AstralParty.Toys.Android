package com.hiynet.aspatoys.ui.customize

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import com.hiynet.aspatoys.ui.components.BlockedGroup
import com.hiynet.aspatoys.ui.components.BlockedRow
import com.hiynet.aspatoys.ui.components.RefreshAction
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.filmReveal
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.background.HomeBackgroundRepository
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 主页背景：上面是现在的样子，下面换图片、换视频和显示方式。 */
@Composable
internal fun HomeBackgroundScreen(
    controller: HomeBackgroundController,
    loaderVersion: Int,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    onBack: () -> Unit,
    bottomInset: Dp,
) {
    LaunchedEffect(loaderVersion) { controller.enter() }
    var restoreConfirm by rememberSaveable { mutableStateOf(false) }
    var legacyPickerKind by rememberSaveable { mutableStateOf<String?>(null) }
    // 刚导入了图片：下一张出现在预览里的图要显影（预览位可能是导入后才出现的，见 PreviewImage）。
    var revealArmed by remember { mutableStateOf(false) }

    val imageFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { revealArmed = true; controller.setImage(uri) }
    }
    val videoFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) controller.setVideo(uri)
    }
    val imageGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) { revealArmed = true; controller.setImage(uri) }
    }
    val videoGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) controller.setVideo(uri)
    }
    val legacyGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = if (result.resultCode == Activity.RESULT_OK) result.data?.data else null
        val kind = legacyPickerKind
        legacyPickerKind = null
        if (uri != null) {
            if (kind == "video") controller.setVideo(uri) else { revealArmed = true; controller.setImage(uri) }
        }
    }

    fun launchGallery(kind: String) {
        try {
            if (kind == "video") {
                videoGalleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            } else {
                imageGalleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }
        } catch (_: ActivityNotFoundException) {
            legacyPickerKind = kind
            val intent = Intent(Intent.ACTION_PICK).apply {
                type = if (kind == "video") "video/*" else "image/*"
            }
            legacyGalleryPicker.launch(intent)
        }
    }

    val status = controller.status
    val enabled = !controller.busy
    val openMod = { onOpenMarketMod(HomeBackgroundRepository.ModId) }

    CustomizeFrame(controller.busy, controller.progress, controller.notice, controller::clearNotice, bottomInset, Modifier.testTag("homebg.screen")) {
        ToysPage(bottomInset) {
            ToysTopBar("主页背景", onBack = onBack) { RefreshAction(controller.busy) { controller.refresh() } }

            if (!status.loaderReady) {
                BlockedGroup("现在改不了", status.unavailableReason.ifBlank { "先装好加载器，并授权 Shizuku 或 Root。" }, "去加载器", onOpenLoader)
                return@ToysPage
            }
            if (!status.modInstalled) {
                ToysGroup {
                    ToysRow(
                        "先装一个模组",
                        subtitle = "换主页背景靠市场里的「自定义主页背景」。装好后回到这里选图片或视频。",
                        subtitleMaxLines = 4,
                        trailing = { ToysPillButton("去安装", openMod, Modifier.testTag("homebg.install_from_market")) },
                    )
                }
                return@ToysPage
            }

            BackgroundPreview(status, revealArmed) { revealArmed = false }

            if (!status.modEnabled) ToysGroup {
                BlockedRow("自定义背景已停用", "游戏现在用官方背景，之前选的文件都还在。", "启用", controller::enableMod, enabled)
            }

            ToysGroup(title = "换背景") {
                SourceRow("选图片", "homebg.pick_image", enabled, { launchGallery("image") }, { imageFilePicker.launch(arrayOf("image/*")) })
                SourceRow("选视频", "homebg.pick_video", enabled, { launchGallery("video") }, { videoFilePicker.launch(arrayOf("video/*")) },
                    subtitle = "会转成没有声音的 MP4，重启游戏后生效。")
                ToysRow(
                    "视频清晰度",
                    subtitle = if (controller.videoMaxHeight == 720) "更流畅" else "更清楚，也更吃性能",
                    rollingSubtitle = true,
                    trailing = {
                        SlidingPillSegmentedRow(
                            options = listOf(720, 1080),
                            selected = controller.videoMaxHeight,
                            onPanel = true,
                            onSelect = controller::selectVideoResolution,
                            enabled = enabled,
                            equalWidth = false,
                        ) { height, _ -> Text("${height}p", style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                    },
                )
                if (status.needsVideoUpgrade) ToysRow(
                    "视频可能会卡",
                    subtitle = "现在的模组是 ${status.installedVersion.ifBlank { "旧版本" }}，更新到 ${HomeBackgroundRepository.MinSmoothVideoVersion} 以上会流畅很多。",
                    subtitleMaxLines = 3,
                    trailing = { ToysPillButton("去更新", openMod) },
                )
            }

            ToysGroup(title = "显示") {
                ToysMenuRow(
                    "填充方式",
                    subtitle = if (status.supportsScaleMode) status.scaleMode.description
                    else "模组要更新到 ${HomeBackgroundRepository.MinScaleModeVersion} 以上才生效。",
                    value = status.scaleMode.label,
                    enabled = enabled,
                    rollingSubtitle = true,
                    modifier = Modifier.testTag("homebg.scale"),
                    items = HomeBackgroundRepository.ScaleMode.entries.map { mode ->
                        ToysMenuItem(mode.label, selected = mode == status.scaleMode) { controller.setScaleMode(mode) }
                    },
                )
                ToysSwitchRow(
                    "隐藏官方主题动画", status.hideThemeVideo, controller::setHideThemeVideo,
                    subtitle = "不挡住自定义背景，也更省电。", enabled = enabled,
                )
            }

            if (status.modEnabled) ToysGroup {
                ToysRow("恢复游戏默认背景", subtitle = "选过的文件会留着，随时能换回来。", enabled = enabled, trailing = {}, onClick = { restoreConfirm = true })
            }
        }
    }

    if (restoreConfirm) {
        ConfirmDialog(
            title = "恢复游戏默认主页背景？",
            lines = listOf("会停用「自定义主页背景」模组，选过的图片和视频都保留。", "完全重启游戏后生效。"),
            confirmLabel = "恢复默认",
            onConfirm = { restoreConfirm = false; controller.restoreDefault() },
            onDismiss = { restoreConfirm = false },
        )
    }
}

/** 选图片或视频：点开选从相册还是从文件里挑。 */
@Composable
private fun ToysGroupScope.SourceRow(
    title: String,
    tag: String,
    enabled: Boolean,
    onGallery: () -> Unit,
    onFile: () -> Unit,
    subtitle: String? = null,
) = ToysMenuRow(
    title,
    items = listOf(ToysMenuItem("从相册选", onClick = onGallery), ToysMenuItem("从文件选", onClick = onFile)),
    subtitle = subtitle,
    enabled = enabled,
    modifier = Modifier.testTag(tag),
)

/** 现在的背景。视频不解码画面，只写文件名和大小。 */
@Composable
private fun BackgroundPreview(status: HomeBackgroundRepository.Status, revealArmed: Boolean, onRevealUsed: () -> Unit) {
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).toysPanel(), contentAlignment = Alignment.Center) {
        if (status.mode == "image") {
            PreviewImage(status.imagePreviewFile, revealArmed, onRevealUsed)
            return@Box
        }
        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                when (status.mode) {
                    "video" -> "现在是视频背景"
                    "none" -> "还没有选背景"
                    else -> "现在是游戏默认背景"
                },
                style = MaterialTheme.typography.titleSmall,
            )
            if (status.mode == "video") HintText("${status.videoFile}，${Formats.bytes(status.videoSize)}")
        }
    }
}

/**
 * 当前主页背景预览。导入新图后，新图先灰度、再自下而上显影成彩色，交界处一条主色扫光线（demo-07 胶片显影）。
 *
 * 从视频 / 未设置换成图片时，这个预览是导入完成后才出现的，靠 [revealArmed] 让它出现的第一张图也显影。
 */
@Composable
private fun PreviewImage(file: File?, revealArmed: Boolean, onRevealUsed: () -> Unit) {
    val modified = file?.lastModified()
    val key = file?.let { "${it.path}|$modified" }
    val loaded by produceState<Pair<String?, androidx.compose.ui.graphics.ImageBitmap?>?>(null, file?.path, modified) {
        value = key to withContext(Dispatchers.IO) {
            file?.takeIf(File::isFile)?.let {
                runCatching { BitmapFactory.decodeFile(it.path)?.asImageBitmap() }.getOrNull()
            }
        }
    }
    val film = rememberReplaceReveal(key, loaded?.takeIf { it.second != null }?.first, revealArmed, onRevealUsed)
    val img = loaded?.second ?: return
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Image(
            bitmap = img,
            contentDescription = "当前主页背景预览",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().filmReveal({ film.progress }, MaterialTheme.colorScheme.primary),
        )
    }
}
