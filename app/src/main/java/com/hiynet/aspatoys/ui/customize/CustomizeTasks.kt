package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.motion.filmReveal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 自定义页控制器的公共部分：一次只跑一个操作；写游戏文件、要等一会儿的操作画进全局进度面板，
 * 小操作只用页面底部的状态条。与卡牌页的行为保持一致。
 */
abstract class CustomizeTasks(protected val scope: CoroutineScope) {
    var busy by mutableStateOf(false); private set
    var progress by mutableStateOf(""); private set
    var notice by mutableStateOf<String?>(null); protected set
    var failed by mutableStateOf(false); private set

    @Volatile private var panel: Operations.Operation? = null

    fun clearNotice() { notice = null }

    /** 进度文字：页面状态条与面板一起更新。可在后台线程调用。 */
    protected fun step(text: String) {
        progress = text
        panel?.log(text)
    }

    protected fun operation(message: String, title: String? = null, block: suspend () -> Unit) {
        if (busy) return
        val sheet = if (title != null) Operations.start(title) ?: return else null
        sheet?.status(message)
        panel = sheet
        busy = true; progress = message; notice = null; failed = false
        scope.launch {
            try {
                block()
                if (sheet != null) { sheet.succeed(notice ?: "已完成。"); notice = null }
            } catch (cancelled: CancellationException) {
                sheet?.fail("已中断。"); throw cancelled
            } catch (error: Exception) {
                val text = error.message ?: "操作失败。"
                if (sheet != null) sheet.fail(text) else { failed = true; notice = text }
            } finally {
                busy = false; progress = ""; panel = null
            }
        }
    }

    protected suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}

/** 图片导入：任意系统能解码的图片 → PNG（EXIF 自动摆正）。 */
object CustomizeImages {
    fun displayName(context: Context, uri: Uri, fallback: String): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: fallback

    fun copyToFile(context: Context, uri: Uri, target: File) {
        context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } ?: error("无法读取所选文件。")
    }

    /** 等比缩小到最长边不超过 [maxEdge]，存 PNG，返回最终尺寸。 */
    fun toPng(context: Context, uri: Uri, target: File, maxEdge: Int = 2048): Pair<Int, Int> {
        val bitmap = decode(context, uri, maxEdge)
        try { save(bitmap, target); return bitmap.width to bitmap.height } finally { bitmap.recycle() }
    }

    /**
     * 按游戏原版尺寸「铺满后居中裁切」：比例不同时裁掉多出来的边，不变形、无黑边。
     * 与 Win 版裁剪框的默认位置一致（居中、最大覆盖）。
     */
    fun coverCrop(context: Context, uri: Uri, target: File, width: Int, height: Int) {
        require(width in 1..8192 && height in 1..8192) { "目标尺寸无效。" }
        val source = decode(context, uri, max(width, height) * 2)
        try {
            val scale = max(width / source.width.toFloat(), height / source.height.toFloat())
            val scaledW = (source.width * scale).roundToInt().coerceAtLeast(width)
            val scaledH = (source.height * scale).roundToInt().coerceAtLeast(height)
            val scaled = Bitmap.createScaledBitmap(source, scaledW, scaledH, true)
            try {
                val cropped = Bitmap.createBitmap(scaled, (scaledW - width) / 2, (scaledH - height) / 2, width, height)
                try { save(cropped, target) } finally { if (cropped !== scaled) cropped.recycle() }
            } finally { if (scaled !== source) scaled.recycle() }
        } finally { source.recycle() }
    }

    private fun decode(context: Context, uri: Uri, maxEdge: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            require(info.size.width > 0 && info.size.height > 0) { "图片尺寸无效。" }
            val factor = minOf(1f, maxEdge.toFloat() / max(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * factor).roundToInt().coerceAtLeast(1), (info.size.height * factor).roundToInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    private fun save(bitmap: Bitmap, target: File) {
        target.parentFile?.mkdirs()
        target.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) { "无法保存图片。" } }
    }
}

/**
 * 游戏目录里图片的本地预览缓存：按「来源 + 字节数」缓存原始文件，解码时按显示尺寸采样。
 * 读一次远端文件要走一次提权通道，所以同一张图只拉一次。
 */
class RemoteImageCache(private val dir: File) {
    fun file(key: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, digest)
    }

    fun get(key: String, fetch: () -> ByteArray?): File? {
        val file = file(key)
        if (file.isFile && file.length() > 0) return file
        val bytes = fetch() ?: return null
        if (bytes.isEmpty()) return null
        dir.mkdirs()
        val temp = File(dir, file.name + ".tmp")
        temp.writeBytes(bytes)
        return if (temp.renameTo(file)) file else { temp.delete(); null }
    }

    fun invalidate(key: String) { file(key).delete() }

    companion object {
        fun decode(file: File, maxEdge: Int = 480): ImageBitmap? = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0) return@runCatching null
            val sample = BitmapFactory.Options().apply { inSampleSize = (max(bounds.outWidth, bounds.outHeight) / maxEdge).coerceAtLeast(1) }
            BitmapFactory.decodeFile(file.path, sample)?.asImageBitmap()
        }.getOrNull()
    }
}

/**
 * 异步加载一张预览图；[load] 在 IO 线程执行，返回本地文件。
 *
 * [reveal] 为 true 时，这个预览位换成另一张图后会灰度 → 彩色自下而上显影一次（demo-07）；最初那张直接显示。
 */
@Composable
fun AsyncPreview(key: String?, modifier: Modifier, fallback: String, contentScale: ContentScale = ContentScale.Fit, reveal: Boolean = false, load: suspend () -> File?) {
    // 连同 key 一起保存，才知道正显示的是哪张图；换 key 加载期间继续显示旧图。
    val loaded by produceState<Pair<String, ImageBitmap?>?>(null, key) {
        value = if (key == null) null else key to withContext(Dispatchers.IO) { runCatching { load()?.let { RemoteImageCache.decode(it) } }.getOrNull() }
    }
    val bitmap = loaded?.second?.takeIf { key != null }
    val film = rememberReplaceReveal(key, loaded?.takeIf { it.second != null && reveal }?.first)
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) Image(image, contentDescription = fallback, contentScale = contentScale,
            modifier = Modifier.fillMaxSize().filmReveal({ film.progress }, MaterialTheme.colorScheme.primary))
        else Text(fallback, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, textAlign = TextAlign.Center)
    }
}

