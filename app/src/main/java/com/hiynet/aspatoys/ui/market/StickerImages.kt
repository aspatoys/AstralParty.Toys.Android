package com.hiynet.aspatoys.ui.market

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.hiynet.aspatoys.data.market.WebpFrames
import java.io.File
import kotlin.math.max

/** 贴纸静态画面的内存缓存（约 8 MB）和解码。 */
internal object StickerImages {
    /** 贴纸本来是 64×64；异常大的图按这个尺寸缩小，免得一张图吃掉几百 MB。 */
    private const val MaxPixels = 256

    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = (value.width * value.height * 4 / 1024).coerceAtLeast(1)
    }

    fun get(key: String): ImageBitmap? = cache.get(key)

    /** 解出静态画面并放进缓存：一般是首帧，动图首帧太空时换成中间的一帧。文件坏了就删掉，下次重新下载。 */
    fun decode(key: String, file: File): ImageBitmap? {
        cache.get(key)?.let { return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MaxPixels) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val first = BitmapFactory.decodeFile(file.path, options)
        if (first == null) {
            file.delete()
            return null
        }
        val image = (if (looksEmpty(first)) laterFrame(file, options) ?: first else first).asImageBitmap()
        cache.put(key, image)
        return image
    }

    /** 有内容的像素不到四成半。贴纸一般占画面六成以上，这么空多半是动图的角色还没入画。 */
    private fun looksEmpty(image: Bitmap): Boolean {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        return pixels.count { it ushr 24 >= 64 } < pixels.size * 0.45f
    }

    private fun laterFrame(file: File, options: BitmapFactory.Options): Bitmap? =
        WebpFrames.middle(file.readBytes())?.let { BitmapFactory.decodeByteArray(it, 0, it.size, options) }

    fun decodeAnimation(file: File): AnimatedImageDrawable? = runCatching {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
            var sample = 1
            while (max(info.size.width, info.size.height) / sample > MaxPixels) sample *= 2
            decoder.setTargetSampleSize(sample)
        } as? AnimatedImageDrawable
    }.getOrNull()
}
