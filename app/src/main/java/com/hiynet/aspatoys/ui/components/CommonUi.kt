package com.hiynet.aspatoys.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import com.hiynet.aspatoys.ui.theme.ToysMotion
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.ToysShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 封面缩略图内存 LRU 缓存（约 24 MB 上限）与宽高比表，避免列表滚动反复解码与二次读盘。 */
internal object CoverThumbCache {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }
    private val ratios = ConcurrentHashMap<String, Float>()

    fun get(key: String): ImageBitmap? = synchronized(cache) { cache.get(key) }

    fun put(key: String, bitmap: ImageBitmap) = synchronized(cache) { cache.put(key, bitmap) }

    fun cachedRatio(key: String): Float? = ratios[key]

    fun putRatio(key: String, width: Int, height: Int): Float? {
        if (width <= 0 || height <= 0) return null
        val ratio = width.toFloat() / height
        ratios[key] = ratio
        return ratio
    }

    fun decodeSampled(file: File, reqPx: Int = 256): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        putRatio(file.path, bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqPx && bounds.outHeight / (sample * 2) >= reqPx) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.path, opts)?.asImageBitmap()
    }
}

/** 封面缩略图：带降采样与内存 LRU 缓存解码本地封面；命中缓存时直接绘制，避免滚动中反复创建 Crossfade。 */
@Composable
fun CoverThumb(
    path: String?,
    modifier: Modifier = Modifier,
    fallback: String = "?",
) {
    val cached = remember(path) { path?.let { CoverThumbCache.get(it) } }
    val bitmap by produceState<ImageBitmap?>(initialValue = cached, path) {
        if (path.isNullOrBlank()) {
            value = null
            return@produceState
        }
        CoverThumbCache.get(path)?.let {
            value = it
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.isFile) return@withContext null
            CoverThumbCache.decodeSampled(file)?.also { CoverThumbCache.put(path, it) }
        }
    }

    val shape = ToysShape.Small
    Box(
        modifier = modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            if (cached != null) {
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val fade = remember(path) { Animatable(0f) }
                LaunchedEffect(path, image) {
                    fade.animateTo(1f, tween(ToysMotion.Enter))
                }
                Image(
                    bitmap = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
                )
            }
        } else {
            Text(
                text = fallback.take(1).ifBlank { "?" },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 小标签（已装 / 可更新 / 内置之类）。 */
@Composable
fun Pill(
    text: String,
    container: Color = MaterialTheme.colorScheme.secondaryContainer,
    content: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = content,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(ToysShape.Full)
            .background(container)
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

/** 一行「标签 — 值」。 */
@Composable
fun InfoLine(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** 错误横幅（带一个关闭按钮的位置由调用方决定）。 */
@Composable
fun MessageBanner(
    text: String,
    container: Color = MaterialTheme.colorScheme.errorContainer,
    content: Color = MaterialTheme.colorScheme.onErrorContainer,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = content,
        modifier = modifier
            .fillMaxWidth()
            .clip(ToysShape.Small)
            .background(container)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}
