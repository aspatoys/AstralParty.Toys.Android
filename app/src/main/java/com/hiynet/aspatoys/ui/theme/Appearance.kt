package com.hiynet.aspatoys.ui.theme

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.BackgroundFrame
import com.hiynet.aspatoys.data.settings.BackgroundImages
import com.hiynet.aspatoys.data.settings.BackgroundPixels
import com.hiynet.aspatoys.data.settings.BackgroundTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 应用现在的外观：背景图、虚化、透明度、主题颜色。整个进程一份，主题、背景层和设置页都看它。
 *
 * 拖滑杆时改的是这里的值，界面立刻跟着变；松手调 [commit] 才写进设置。
 * 内存里平时只留正在显示的那一张图（虚化后的很小）；原图读出来裁好就放掉。
 */
@Stable
internal class Appearance private constructor(private val app: Context) {
    private val settings = AppSettings(app)
    private val images = BackgroundImages(app, settings)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** 正在使用的背景图；空串是没设。 */
    var image by mutableStateOf(settings.backgroundImage)
        private set
    var frame by mutableStateOf(settings.backgroundFrame)
        private set
    var blur by mutableIntStateOf(settings.backgroundBlur)
        private set
    var transparency by mutableIntStateOf(settings.interfaceTransparency)
        private set
    var themeColor by mutableStateOf(ThemeColor.fromPreference(settings.themeColor))
        private set
    /** 从背景图里取到的颜色。 */
    var imageSeed by mutableStateOf(settings.backgroundSeed?.let(::Color))
        private set

    /** 已经裁好、虚化好的背景；还没读出来时是 null。转屏时先继续显示旧的，不会闪白。 */
    var shown by mutableStateOf<Shown?>(null)
        private set
    /** 裁剪页是不是开着，见 `BackgroundCropHost`。 */
    var cropping by mutableStateOf(false)
    /** 图片文件丢了或读不出来的那张图，当成没设背景。 */
    private var broken by mutableStateOf<String?>(null)
    private var landscape by mutableStateOf(false)
    private var tones by mutableStateOf(readTones())

    val hasImage: Boolean get() = image.isNotEmpty() && image != broken

    /** 现在露出的那一块有多亮多暗。这个方向还没量过时先借另一个方向的。 */
    val tone: BackgroundTone get() = tones[landscape] ?: tones[!landscape] ?: BackgroundTone.Unknown

    /** 正在调整外观的页面数。大于 0 时多留一张清楚的图，拖虚化滑杆时不用每一格都重新读文件。 */
    private var editors = 0
    private val requests = MutableStateFlow<Request?>(null)
    private var width = 0
    private var height = 0
    private var density = 1f

    /** 系统只弱引用设置监听，必须自己留着它，不然过一会儿就收不到变化了。 */
    @Suppress("unused")
    private val observing = settings.observeAppearance(::reload)

    init {
        // 只认最新的一次：拖得比算得快时，中间的几格直接跳过。
        scope.launch { requests.filterNotNull().collect(::render) }
    }

    private fun readTones(): Map<Boolean, BackgroundTone?> = listOf(false, true).associateWith(settings::backgroundTone)

    private fun reload() {
        val nextImage = settings.backgroundImage
        val nextFrame = settings.backgroundFrame
        if (nextImage != image || nextFrame != frame) {
            image = nextImage
            frame = nextFrame
            tones = readTones()
        }
        if (image.isEmpty()) {
            // 移除背景后不再有新的请求来替换它们，在这里放掉。
            shown = null
            sharp = null
            rendered = null
            requests.value = null
        }
        blur = settings.backgroundBlur
        transparency = settings.interfaceTransparency
        themeColor = ThemeColor.fromPreference(settings.themeColor)
        imageSeed = settings.backgroundSeed?.let(::Color)
        request()
    }

    /** 背景层量到自己的尺寸后告诉这里。 */
    fun resize(width: Int, height: Int, density: Float) {
        if (width <= 0 || height <= 0) return
        // 有的系统弹出键盘时会把窗口压矮：宽度没变就不重新裁，画的时候照样居中铺满。
        if (width == this.width && height < this.height && density == this.density) return
        this.width = width
        this.height = height
        this.density = density
        landscape = width > height
        request()
    }

    /** 打开调整外观的页面时调用，返回的函数在离开时调用。 */
    fun edit(): () -> Unit {
        editors++
        request()
        return { editors--; request() }
    }

    fun previewBlur(value: Int) { blur = value; request() }
    fun previewTransparency(value: Int) { transparency = value }
    fun previewThemeColor(value: ThemeColor) { themeColor = value }

    /** 把正在预览的值写进设置。 */
    fun commit() {
        if (settings.backgroundBlur != blur) settings.backgroundBlur = blur
        if (settings.interfaceTransparency != transparency) settings.interfaceTransparency = transparency
        if (settings.themeColor != themeColor.preferenceValue) settings.themeColor = themeColor.preferenceValue
    }

    fun choose(color: ThemeColor) { themeColor = color; commit() }

    fun saveFrame(next: BackgroundFrame) { settings.backgroundFrame = next }

    private fun request() {
        if (width == 0 || !hasImage) return
        // 0–100 每格 0.24dp，和 Win 版一致。
        requests.value = Request(image, frame, width, height, blur * BlurPerStep * density, editors > 0)
    }

    private data class Request(val image: String, val frame: BackgroundFrame, val width: Int, val height: Int, val sigma: Float, val editing: Boolean) {
        fun sameCrop(other: Request?) = other != null && image == other.image && frame == other.frame && width == other.width && height == other.height
    }

    /** 裁好、还没虚化的图，以及它是按哪次请求裁的。 */
    private var sharp: Pair<Request, Bitmap>? = null
    private var rendered: Request? = null

    private suspend fun render(request: Request) {
        if (request.image != image) return
        if (request.sameCrop(rendered) && request.sigma == rendered?.sigma) {
            if (!request.editing) sharp = null
            return
        }
        try {
            val base = sharp?.takeIf { request.sameCrop(it.first) }?.second ?: crop(request) ?: return
            val frost = FrostBlur * density / request.width
            val (bitmap, frosted) = withContext(Dispatchers.Default) {
                val bitmap = BackgroundPixels.blur(base, request.sigma * base.width / request.width)
                bitmap to BackgroundPixels.blur(bitmap, frost * bitmap.width)
            }
            sharp = (request to base).takeIf { request.editing }
            if (request.image != image) return
            rendered = request
            shown = Shown(request.image, bitmap.asImageBitmap(), frosted.asImageBitmap())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            broken = request.image
        } catch (_: OutOfMemoryError) {
            sharp = null
            broken = request.image
        }
    }

    private suspend fun crop(request: Request): Bitmap? {
        sharp = null
        val full = images.load(request.image)
        if (full == null) {
            broken = request.image
            return null
        }
        val base = images.crop(full, request.frame, request.width, request.height)
        withContext(Dispatchers.Default) {
            val wide = request.width > request.height
            // 一格大约一个字那么大。
            val tone = BackgroundPixels.tone(base, (request.width / density / ToneCell).toInt())
            val seed = if (settings.backgroundSeed == null) imageSeed(BackgroundPixels.sample(full)).toArgb() else null
            withContext(Dispatchers.Main) {
                if (request.image == settings.backgroundImage) {
                    if (request.frame == frame) tones = tones + (wide to tone)
                    settings.saveBackgroundTone(wide, request.image, request.frame, tone)
                    seed?.let { settings.saveBackgroundSeed(request.image, it) }
                }
            }
        }
        if (base !== full) full.recycle()
        return base
    }

    /** 裁剪页用的整张图。 */
    suspend fun wholeImage(): ImageBitmap? = runCatching { images.load(image, CropImageSide)?.asImageBitmap() }.getOrNull()

    /** [frosted] 是 [bitmap] 再虚化一遍的小图，给盖在页面上面的面板当毛玻璃。 */
    class Shown(val image: String, val bitmap: ImageBitmap, val frosted: ImageBitmap)

    companion object {
        private const val BlurPerStep = 0.24f
        /** 毛玻璃在背景自己的虚化之外再加多少 dp，和 Win 版弹层一致。 */
        private const val FrostBlur = 22f
        private const val ToneCell = 24f
        private const val CropImageSide = 1600

        private var instance: Appearance? = null

        fun get(context: Context): Appearance {
            val app = context.applicationContext ?: context
            return instance?.takeIf { it.app === app } ?: Appearance(app).also { instance = it }
        }
    }
}
