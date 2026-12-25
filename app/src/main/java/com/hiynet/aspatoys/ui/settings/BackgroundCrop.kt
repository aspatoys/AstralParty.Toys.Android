package com.hiynet.aspatoys.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.settings.BackgroundFrame
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.ToysSliderRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.theme.Appearance
import com.hiynet.aspatoys.ui.theme.ToysFloating
import java.util.Locale
import kotlin.math.roundToInt

/** 裁剪背景的全屏页，盖住整个应用。挂在外壳最外层，由 [Appearance.cropping] 打开。 */
@Composable
internal fun BackgroundCropHost() {
    val context = LocalContext.current
    val appearance = remember(context) { Appearance.get(context) }
    if (!appearance.cropping || !appearance.hasImage) return
    val close = { appearance.cropping = false }
    val image by produceState<ImageBitmap?>(null, appearance.image) {
        value = appearance.wholeImage()
        if (value == null) {
            Snackbars.show("背景图读不出来了，换一张试试。")
            close()
        }
    }
    ToysFloating {
        // 换图后马上打开时，新图可能晚一拍才到：按图重建，不拿上一张图的取景接着用。
        key(appearance.image) {
            BackgroundCropScreen(
                image = image,
                initial = appearance.frame,
                onCancel = close,
                onDone = { appearance.saveFrame(it); close() },
            )
        }
    }
}

/**
 * 选背景露出哪一块。框的比例就是现在屏幕的比例，框里看到的就是最后的样子；框外的部分压暗，仍然看得见整张图。
 *
 * 单指拖、双指缩放；下面的三根滑杆做同样的事，给读屏和键盘用。
 */
@Composable
internal fun BackgroundCropScreen(image: ImageBitmap?, initial: BackgroundFrame, onCancel: () -> Unit, onDone: (BackgroundFrame) -> Unit) {
    var frame by rememberSaveable(stateSaver = FrameSaver) { mutableStateOf(initial) }
    val change = { next: BackgroundFrame -> frame = next }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler(onBack = onCancel)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // 挡住下面的页面。
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .semantics { paneTitle = "裁剪背景" }
            .focusRequester(focus)
            .focusable()
            .testTag("background.crop"),
    ) {
        val aspect = maxWidth / maxHeight
        val wide = maxWidth >= 600.dp && aspect > 1f
        val area = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        val stage: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier, contentAlignment = Alignment.Center) {
                if (image == null) CircularProgressIndicator() else CropStage(image, { frame }, aspect, change, Modifier.fillMaxSize())
            }
        }
        val top: @Composable () -> Unit = {
            ToysTopBar("裁剪背景") {
                ToysPillButton("重置", { change(BackgroundFrame()) }, enabled = image != null && frame != BackgroundFrame(), tonal = false)
                ToysPillButton("取消", onCancel, tonal = false)
            }
        }
        val controls: @Composable () -> Unit = {
            CropControls(image, frame, aspect, change)
            ToysPrimaryButton("完成", { onDone(frame) }, enabled = image != null)
        }
        if (wide) Row(area.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            stage(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(320.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                top()
                controls()
            }
        } else Column(area.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 20.dp)) { top() }
            stage(Modifier.fillMaxWidth().weight(1f))
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { controls() }
        }
    }
}

@Composable
private fun CropStage(image: ImageBitmap, frame: () -> BackgroundFrame, aspect: Float, onChange: (BackgroundFrame) -> Unit, modifier: Modifier) {
    // 一帧里可能来好几次手势事件，每次都要接着上一次的结果算，所以直接读状态。
    val current by rememberUpdatedState(frame)
    val change by rememberUpdatedState(onChange)
    val shade = MaterialTheme.colorScheme.background.copy(alpha = 0.72f)
    Canvas(
        modifier
            .clipToBounds()
            .semantics { contentDescription = "背景取景，单指拖动，双指缩放" }
            .pointerInput(image, aspect) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    val window = cropWindow(Size(size.width.toFloat(), size.height.toFloat()), aspect)
                    change(current().moved(image, aspect, window, centroid, pan, zoom))
                }
            },
    ) {
        val window = cropWindow(size, aspect)
        val crop = frame().crop(image.width, image.height, aspect)
        val scale = window.width / crop.width
        drawImage(
            image,
            dstOffset = IntOffset((window.left - crop.left * scale).roundToInt(), (window.top - crop.top * scale).roundToInt()),
            dstSize = IntSize((image.width * scale).roundToInt(), (image.height * scale).roundToInt()),
            filterQuality = FilterQuality.Medium,
        )
        // 框外压暗，不盖死：看得见还有多少可以拖。
        drawRect(shade, size = Size(size.width, window.top))
        drawRect(shade, Offset(0f, window.bottom), Size(size.width, size.height - window.bottom))
        drawRect(shade, Offset(0f, window.top), Size(window.left, window.height))
        drawRect(shade, Offset(window.right, window.top), Size(size.width - window.right, window.height))
        val line = 2.dp.toPx()
        // 深浅两圈，什么颜色的图上都看得见。
        drawRect(Color.Black.copy(alpha = 0.5f), window.topLeft - Offset(line, line), Size(window.width + line * 2, window.height + line * 2), style = Stroke(line))
        drawRect(Color.White, window.topLeft, window.size, style = Stroke(line))
    }
}

private val FrameSaver = Saver<BackgroundFrame, String>(save = { it.encode() }, restore = { BackgroundFrame.decode(it) })

/** 取景框：屏幕的比例，居中，四周留一圈能看到框外的图。 */
private fun cropWindow(area: Size, aspect: Float): Rect {
    val width = minOf(area.width * 0.86f, area.height * 0.94f * aspect)
    val size = Size(width, width / aspect)
    return Rect(Offset((area.width - size.width) / 2, (area.height - size.height) / 2), size)
}

/** 手指在屏幕上拖了 [pan]、放大了 [zoom] 倍之后的取景；两指中间的那一点留在原处。 */
internal fun BackgroundFrame.moved(image: ImageBitmap, aspect: Float, window: Rect, centroid: Offset, pan: Offset, zoom: Float): BackgroundFrame {
    val before = crop(image.width, image.height, aspect)
    val scale = window.width / before.width
    val pointX = before.left + (centroid.x - window.left) / scale
    val pointY = before.top + (centroid.y - window.top) / scale
    val next = (this.zoom * zoom).coerceIn(BackgroundFrame.MinZoom, BackgroundFrame.MaxZoom)
    val applied = next / this.zoom
    return BackgroundFrame(
        centerX = (pointX + (before.left + before.width / 2 - pointX) / applied - pan.x / (scale * applied)) / image.width,
        centerY = (pointY + (before.top + before.height / 2 - pointY) / applied - pan.y / (scale * applied)) / image.height,
        zoom = next,
    ).settled(image.width, image.height, aspect)
}

@Composable
private fun CropControls(image: ImageBitmap?, frame: BackgroundFrame, aspect: Float, onChange: (BackgroundFrame) -> Unit) {
    val width = image?.width ?: 1
    val height = image?.height ?: 1
    val crop = frame.crop(width, height, aspect)
    fun update(next: BackgroundFrame) = onChange(next.settled(width, height, aspect))

    @Composable
    fun Position(title: String, start: Float, room: Float, side: Int, move: (Float) -> Unit) {
        // 这个方向上图正好占满时没有地方可以移。
        val movable = image != null && room > 1f
        val position = if (movable) start / room else 0.5f
        ToysSliderRow(title, position, "${(position * 100).roundToInt()}%", 0f..1f, { move((it * room + (side - room) / 2) / side) }, enabled = movable)
    }
    ToysGroup {
        ToysSliderRow(
            title = "缩放",
            value = frame.zoom,
            valueText = String.format(Locale.ROOT, "%.1f 倍", frame.zoom),
            range = BackgroundFrame.MinZoom..BackgroundFrame.MaxZoom,
            onValueChange = { update(frame.copy(zoom = it)) },
            enabled = image != null,
        )
        Position("左右", crop.left, width - crop.width, width) { update(frame.copy(centerX = it)) }
        Position("上下", crop.top, height - crop.height, height) { update(frame.copy(centerY = it)) }
    }
}
