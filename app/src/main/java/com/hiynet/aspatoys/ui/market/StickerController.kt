package com.hiynet.aspatoys.ui.market

import android.graphics.drawable.AnimatedImageDrawable
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.market.MarketException
import com.hiynet.aspatoys.data.market.Sticker
import com.hiynet.aspatoys.data.market.StickerCatalog
import com.hiynet.aspatoys.data.market.StickerState
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.Snackbars
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** 刚点过的一枚贴纸，界面据此弹一下。[at] 用 `SystemClock.uptimeMillis()`，过期的不补放。 */
internal data class StickerPop(val target: StickerTarget, val stickerId: String, val at: Long)

/**
 * 市场的贴纸回应：计数、目录、图片、最近使用和收藏。
 *
 * 没同意免责声明（[allowed] 为 false）时，这里的任何方法都不联网。
 */
class StickerController internal constructor(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val baseUrl: () -> String,
    private val allowed: () -> Boolean,
    onFailure: (String) -> Unit = { Snackbars.show(it) },
) {
    private val settings = container.settings
    private val client = container.client
    private val store = container.stickerStore

    private val reactions = StickerReactions(
        scope = scope,
        load = { kind, ids ->
            val url = baseUrl()
            withContext(Dispatchers.IO) { client.stickerCounts(url, kind, ids, settings.marketVoterId()) }
        },
        toggle = { target, stickerId ->
            val url = baseUrl()
            withContext(Dispatchers.IO) { client.toggleSticker(url, target.kind, target.id, stickerId, settings.marketVoterId()) }
        },
        onFailure = onFailure,
    )

    var catalog by mutableStateOf<StickerCatalog?>(null)
        private set

    var catalogLoading by mutableStateOf(false)
        private set

    /** 目录没拉到的原因；[catalog] 仍然有值时，说明用的是上次存下的目录。 */
    var catalogError by mutableStateOf<String?>(null)
        private set

    var recent by mutableStateOf(settings.recentStickers)
        private set

    var favorites by mutableStateOf(settings.favoriteStickers)
        private set

    var hintSeen by mutableStateOf(settings.stickerHintSeen)
        private set

    /** 正在给哪个条目选贴纸；null 时选择器关着。 */
    var picking by mutableStateOf<StickerTarget?>(null)
        private set

    internal var pop by mutableStateOf<StickerPop?>(null)
        private set

    private var catalogJob: Job? = null
    private var catalogFresh = false

    fun state(target: StickerTarget): StickerState? = reactions[target]

    fun sticker(id: String): Sticker? = catalog?.byId?.get(id)

    /** 市场地址变了，或者撤回了同意：计数和目录全部作废。 */
    fun reset() {
        reactions.clear()
        catalogJob?.cancel()
        catalogJob = null
        catalog = null
        catalogFresh = false
        catalogLoading = false
        catalogError = null
        picking = null
        pop = null
    }

    fun refresh(targets: Collection<StickerTarget>, force: Boolean = false) {
        if (targets.isEmpty() || !allowed()) return
        reactions.refresh(targets, force)
        // 读屏要念出贴纸属于哪个角色，角色名只在目录里有。
        loadCatalog()
    }

    fun press(target: StickerTarget, stickerId: String, imageUrl: String) {
        if (!allowed()) return
        recent = (listOf(stickerId) + recent.filter { it != stickerId }).take(AppSettings.MaxRecentStickers)
        settings.recentStickers = recent
        pop = StickerPop(target, stickerId, SystemClock.uptimeMillis())
        reactions.press(target, stickerId, imageUrl)
    }

    fun toggleFavorite(stickerId: String) {
        favorites = if (stickerId in favorites) favorites - stickerId
        else (listOf(stickerId) + favorites).take(AppSettings.MaxFavoriteStickers)
        settings.favoriteStickers = favorites
    }

    fun openPicker(target: StickerTarget) {
        if (!allowed()) return
        picking = target
        loadCatalog(retry = true)
    }

    fun closePicker() {
        picking = null
    }

    fun dismissHint() {
        if (hintSeen) return
        hintSeen = true
        settings.stickerHintSeen = true
    }

    /** 先用磁盘上的目录，再向市场要一次最新的；同一进程只要成功过就不再拉。失败后 [retry] 才会再试。 */
    fun loadCatalog(retry: Boolean = false) {
        if (!allowed() || catalogFresh || catalogLoading || (catalogError != null && !retry)) return
        val url = baseUrl()
        catalogLoading = true
        catalogError = null
        catalogJob = scope.launch {
            try {
                if (catalog == null) catalog = withContext(Dispatchers.IO) { store.cachedCatalog(url) }
                catalog = withContext(Dispatchers.IO) { store.fetchCatalog(client, url) }
                catalogFresh = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                catalogError = (failure as? MarketException)?.message ?: "读取贴纸目录失败，请稍后再试。"
            }
            catalogLoading = false
        }
    }

    // ============================== 图片 ==============================

    private val downloads = Semaphore(MaxDownloads)
    private val fileLocks = ConcurrentHashMap<String, Mutex>()

    /** 内存里已有的静态画面。 */
    internal fun cachedImage(imageUrl: String): ImageBitmap? = StickerImages.get(imageKey(baseUrl(), imageUrl))

    /** 贴纸的静态画面；没下载过就先下载。界面离开时协程取消，还在排队的下载就不发了。 */
    internal suspend fun image(imageUrl: String): ImageBitmap? {
        val url = baseUrl()
        cachedImage(imageUrl)?.let { return it }
        val file = file(url, imageUrl) ?: return null
        return withContext(Dispatchers.IO) { StickerImages.decode(imageKey(url, imageUrl), file) }
    }

    /** 会动的贴纸，每次都新建一个，由调用方播放和释放；静态图返回 null。 */
    internal suspend fun animation(imageUrl: String): AnimatedImageDrawable? {
        val file = file(baseUrl(), imageUrl) ?: return null
        return withContext(Dispatchers.IO) { StickerImages.decodeAnimation(file) }
    }

    private suspend fun file(url: String, imageUrl: String): File? {
        withContext(Dispatchers.IO) { store.cached(url, imageUrl) }?.let { return it }
        if (!allowed()) return null
        // 同一张图同时出现在几处时只下载一次。
        return fileLocks.getOrPut(imageKey(url, imageUrl)) { Mutex() }.withLock {
            downloads.withPermit { withContext(Dispatchers.IO) { store.ensure(client, url, imageUrl) } }
        }
    }

    private fun imageKey(url: String, imageUrl: String) = "$url\n$imageUrl"

    private companion object {
        const val MaxDownloads = 6
    }
}
