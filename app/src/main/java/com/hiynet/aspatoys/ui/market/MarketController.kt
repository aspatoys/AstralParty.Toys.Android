package com.hiynet.aspatoys.ui.market

import androidx.compose.runtime.derivedStateOf
import com.hiynet.aspatoys.data.market.CheckIssue
import com.hiynet.aspatoys.data.market.ResourcePreview
import com.hiynet.aspatoys.data.market.newerMarketVersion
import com.hiynet.aspatoys.data.mods.SdkVersions
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import com.hiynet.aspatoys.data.mods.ModEntry
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.core.HttpCancellation
import com.hiynet.aspatoys.core.HttpCancelledException
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.market.DownloadProgress
import com.hiynet.aspatoys.data.market.MarketClient
import com.hiynet.aspatoys.data.market.MarketException
import com.hiynet.aspatoys.data.market.MarketListItem
import com.hiynet.aspatoys.data.market.MarketModDetail
import com.hiynet.aspatoys.data.market.MarketModSummary
import com.hiynet.aspatoys.data.market.MarketModVersion
import com.hiynet.aspatoys.data.market.PackageCheckReport
import com.hiynet.aspatoys.data.market.ResourceDetail
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.market.ResourceListItem
import com.hiynet.aspatoys.data.market.ResourceSummary
import com.hiynet.aspatoys.data.market.ResourceTypeItem
import com.hiynet.aspatoys.data.market.ResourceVersion
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.format.Formats
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** 市场页里用户做的、会影响「关掉详情后回哪里」的导航。 */
enum class MarketNavigation {
    /** 用户关掉了详情，或者没同意免责说明、详情没能打开。 */
    DETAIL_CLOSED,

    /** 切了市场分类，或者打开了另一个详情。 */
    BROWSED,
}

/** 市场页面状态：目录、详情、下载进度与检查报告。 */
class MarketController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
) {
    private val settings = container.settings
    private val client = container.client
    private val mainHandler = Handler(Looper.getMainLooper())

    /** 外壳用它记住来处；控制器内部为了换内容而关掉详情时不会触发。 */
    var onNavigation: (MarketNavigation) -> Unit = {}

    enum class Mode(val label: String) {
        MODS("模组"),
        RESOURCES("资源"),
    }

    enum class Layout(val label: String) {
        LIST("列表"),
        CARDS("卡片"),
    }

    var mode by mutableStateOf(Mode.MODS)
        private set

    /** 列表还是卡片，两个分栏共用，下次打开还是它。 */
    var layout by mutableStateOf(if (settings.marketCards) Layout.CARDS else Layout.LIST)
        private set

    var consentGranted by mutableStateOf(settings.marketConsentGranted)
        private set

    /** 首次进市场时要先看免责说明；「不同意」只关闭本次，不写任何设置。 */
    var showConsent by mutableStateOf(!settings.marketConsentGranted)
        private set

    var baseUrl by mutableStateOf(settings.marketBaseUrl)
        private set

    /** 搜索框里的文字；按下搜索键（[submitSearch]）或清空之后才生效。 */
    var query by mutableStateOf("")
        private set

    /** 列表正在用的搜索词。 */
    private var searched by mutableStateOf("")

    /** 当前排序，默认推荐（Forge 的 `updated`：精选置顶 + 最近更新），不持久化，每次冷启动回到默认。 */
    var sort by mutableStateOf(SortUpdated)
        private set

    var tag by mutableStateOf("")
        private set

    // --- 资源市场状态 ---
    var resourceType by mutableStateOf("")
        private set
    var resourceTypes by mutableStateOf<List<ResourceTypeItem>>(emptyList())
        private set
    var resourceTags by mutableStateOf<List<String>>(emptyList())
        private set
    var resourceDetail by mutableStateOf<ResourceDetail?>(null)
        private set
    var resourceDetailTargetId by mutableStateOf<String?>(null)
        private set
    var resourceDetailRequestedVersion by mutableStateOf<String?>(null)
        private set
    var resourceDetailLoading by mutableStateOf(false)
        private set
    var resourceDetailError by mutableStateOf<String?>(null)
        private set
    var tags by mutableStateOf<List<String>>(emptyList())
        private set

    private val coverMap = androidx.compose.runtime.mutableStateMapOf<String, String>()

    /** 模组 ID → 已缓存的封面文件路径（按 key 粒度订阅，避免单张封面到位触发整表重组）。 */
    val covers: Map<String, String> get() = coverMap

    var detail by mutableStateOf<MarketModDetail?>(null)
        private set

    var detailTargetId by mutableStateOf<String?>(null)
        private set

    var detailRequestedVersion by mutableStateOf<String?>(null)
        private set

    var detailLoading by mutableStateOf(false)
        private set

    var detailError by mutableStateOf<String?>(null)
        private set

    var download by mutableStateOf<DownloadState?>(null)
        private set

    var report by mutableStateOf<PackageCheckReport?>(null)
        private set

    /** 最近一次成功安装；界面让封面飞进底部导航后调用 [consumeLanding]。 */
    var landing by mutableStateOf<InstallLanding?>(null)
        private set

    /** 最近一次下载 / 安装失败的卡片；界面据此抖一下卡片。 */
    var failure by mutableStateOf<InstallFailure?>(null)
        private set

    private var signalSerial = 0L

    /** 一次性提示（取消、保存失败等），界面显示成 banner 后可调用 [clearMessage]。 */
    var message by mutableStateOf<String?>(null)
        private set

    private data class PendingDetail(val mode: Mode, val id: String, val version: String? = null)

    private var cancellation: HttpCancellation? = null
    private var pendingDetail: PendingDetail? = null
    private var detailJob: Job? = null
    private var resourceDetailJob: Job? = null

    val showingDetail: Boolean
        get() = detailLoading || detail != null || detailError != null ||
            resourceDetailLoading || resourceDetail != null || resourceDetailError != null

    fun dismissDetails() = closeByUser()

    private fun closeByUser() {
        if (!showingDetail) return
        clearDetails()
        onNavigation(MarketNavigation.DETAIL_CLOSED)
    }

    private fun clearDetails() {
        clearModDetail()
        clearResourceDetail()
    }

    // ============================== 列表 ==============================

    private data class ListKey(
        val source: String,
        val language: String,
        val type: String,
        val query: String,
        val tag: String,
        val sort: String,
    ) {
        /** 没有任何筛选，可以把完整目录里的可更新模组都置顶。 */
        val unfiltered: Boolean get() = query.isBlank() && tag.isBlank()
    }

    private fun listKey(target: Mode) = ListKey(
        source = baseUrl,
        language = settings.language(),
        type = if (target == Mode.RESOURCES) resourceType else "",
        query = searched,
        tag = tag,
        sort = sort,
    )

    private val modFeed = PagedFeed<ListKey, MarketModSummary>(
        scope = scope,
        idOf = { modKey(it.id) },
        describe = { describe(it, "读取模组目录失败") },
        fetch = { key, page, token ->
            val result = withContext(Dispatchers.IO) {
                client.list(key.source, key.language, key.query, key.tag, key.sort, page, PageSize, token)
            }
            if (page == 1) installedVersions = withContext(Dispatchers.IO) { installedIndex() }
            tags = result.tags
            FeedPage(result.items, result.total, page.toLong() * PageSize >= result.total)
        },
        onPage = { first, added ->
            if (first) pinned = emptyList()
            // 筛选后只在第一页里挑可更新的置顶；后面翻到的留在原位，免得列表往下跳。
            pinUpdates(if (first) added.map { modKey(it.id) } else emptyList())
            prepareRows()
        },
    )

    private val resourceFeed = PagedFeed<ListKey, ResourceSummary>(
        scope = scope,
        idOf = { modKey(it.id) },
        describe = { describe(it, "读取资源目录失败") },
        fetch = { key, page, token ->
            val result = withContext(Dispatchers.IO) {
                client.listResources(
                    baseUrl = key.source,
                    language = key.language,
                    type = key.type.ifBlank { null },
                    query = key.query.ifBlank { null },
                    tag = key.tag.ifBlank { null },
                    sort = key.sort,
                    page = page,
                    pageSize = PageSize,
                    cancellation = token,
                )
            }
            if (page == 1) installedResources = withContext(Dispatchers.IO) { installedResourceIndex() }
            if (result.types.isNotEmpty()) resourceTypes = result.types.filter { it.enabled }
            resourceTags = result.tags
            FeedPage(result.items, result.total, page.toLong() * PageSize >= result.total)
        },
        onPage = { _, added ->
            loadResourceCovers(added)
            stickers.refresh(added.map { StickerTarget(StickerKind.RESOURCE, it.id) })
        },
    )

    private val feed: PagedFeed<ListKey, *> get() = if (mode == Mode.RESOURCES) resourceFeed else modFeed

    val loading: Boolean get() = feed.loading
    val loadingMore: Boolean get() = feed.loadingMore
    val canLoadMore: Boolean get() = feed.canLoadMore
    val listFinished: Boolean get() = feed.finished
    val listPage: Int get() = feed.page
    val error: String? get() = feed.error

    /** 失败的是第一页或下拉刷新；为 false 时是继续往下翻失败。 */
    val errorAtTop: Boolean get() = feed.retryFirst
    val listEmpty: Boolean get() = feed.items.isEmpty()
    val modTotal: Int get() = modFeed.total
    val resourceTotal: Int get() = resourceFeed.total

    private var installedVersions by mutableStateOf<Map<String, ModEntry>>(emptyMap())
    private var installedResources by mutableStateOf<Map<String, String>>(emptyMap())

    /**
     * 置顶的可更新模组。加载第一页时重新挑，之后只会往里加：
     * 更新完一个，它留在原位变成「已安装」，不会从手指下面跳走。
     */
    private var pinned by mutableStateOf<List<String>>(emptyList())

    /** 列表里的模组：可更新的在最前，其余按服务端顺序，往下翻时一直追加。 */
    val displayedMods: List<MarketListItem> by derivedStateOf {
        val extra = if (modFeed.key?.unfiltered == true) catalog else emptyMap()
        arrange(modFeed.items, pinned, { modKey(it.id) }, extra).map { toListItem(it, installedVersions) }
    }

    val displayedResources: List<ResourceListItem> by derivedStateOf {
        resourceFeed.items.map { ResourceListItem(it, installedResources[modKey(it.id)].orEmpty()) }
    }

    /** 贴纸回应。 */
    val stickers = StickerController(
        container = container,
        scope = scope,
        baseUrl = { baseUrl },
        allowed = { consentGranted && settings.marketConsentGranted },
    )

    /** 没有筛选时从完整目录里挑，筛选后只从 [firstPage] 里挑。 */
    private fun pinUpdates(firstPage: List<String> = emptyList()) {
        val candidates = if (modFeed.key?.unfiltered == true) catalog.keys + firstPage else firstPage
        val loaded = modFeed.items.associateBy { modKey(it.id) }
        val fresh = candidates.filter { id ->
            id !in pinned && (loaded[id] ?: catalog[id])?.let { toListItem(it, installedVersions).updatable } == true
        }
        if (fresh.isNotEmpty()) pinned = pinned + fresh
    }

    /** 给列表里新出现的模组补封面和贴纸计数。 */
    private fun prepareRows() {
        val rows = displayedMods.map { it.summary }
        loadCovers(rows.filter { it.id !in covers })
        stickers.refresh(rows.map { StickerTarget(StickerKind.MOD, it.id) })
    }

    private fun describe(failure: Exception, action: String): String =
        (failure as? MarketException)?.message ?: "$action：${failure.message}"

    /** 当前分栏还没有内容，或者筛选条件变了时加载。 */
    fun ensureLoaded() {
        if (consentGranted) feed.ensure(listKey(mode))
    }

    /** 重新加载当前分栏，内容到了再替换；贴纸计数也重新读。 */
    fun refresh() {
        if (!requireConsent()) return
        feed.load(listKey(mode))
        val shown = if (mode == Mode.RESOURCES) resourceFeed.items.map { StickerTarget(StickerKind.RESOURCE, it.id) }
        else displayedMods.map { StickerTarget(StickerKind.MOD, it.summary.id) }
        stickers.refresh(shown, force = true)
    }

    fun loadMore() {
        if (consentGranted) feed.loadMore()
    }

    fun retry() {
        if (requireConsent()) feed.retry()
    }

    // 独立拉取公共目录，永远不把本地模组清单发给市场，也不沿用当前搜索条件。
    private data class CatalogKey(val source: String, val language: String, val sort: String)
    private var catalogKey: CatalogKey? = null
    private var catalogExpires = 0L

    private var catalogJob: Job? = null
    private var catalogRequest: HttpCancellation? = null
    var catalog by mutableStateOf<Map<String, MarketModSummary>>(emptyMap())
        private set

    fun checkModUpdates(force: Boolean = false) {
        val key = if (consentGranted && settings.marketConsentGranted) CatalogKey(baseUrl, settings.language(), sort) else null
        if (catalogKey != key) {
            catalogRequest?.cancel()
            catalogJob?.cancel()
            if (catalogKey?.source != key?.source || catalogKey?.language != key?.language) catalog = emptyMap()
            catalogExpires = 0L
            catalogKey = key
        }
        if (key == null || catalogJob?.isActive == true || (!force && SystemClock.elapsedRealtime() < catalogExpires)) return
        val token = HttpCancellation()
        catalogRequest = token
        catalogJob = scope.launch {
            val timeout = launch {
                delay(25_000)
                token.cancel()
            }
            try {
                val index = withContext(Dispatchers.IO) {
                    val all = linkedMapOf<String, MarketModSummary>()
                    var pageIndex = 1
                    while (true) {
                        ensureActive()
                        token.throwIfCancelled()
                        val batch = client.list(key.source, key.language, null, null, key.sort, pageIndex, 60, token)
                        val before = all.size
                        for (summary in batch.items) {
                            val id = summary.id.trim().lowercase()
                            if (id.isNotEmpty()) all.putIfAbsent(id, summary)
                        }
                        if (all.size == before || pageIndex.toLong() * batch.pageSize >= batch.total) break
                        pageIndex++
                    }
                    all
                }
                if (catalogKey == key && settings.marketConsentGranted && !token.isCancelled) {
                    catalog = index
                    // 首页已经显示出来才拿到目录时，把漏掉的可更新模组补进置顶。
                    if (!modFeed.items.isEmpty()) {
                        pinUpdates()
                        prepareRows()
                    }
                    catalogExpires = SystemClock.elapsedRealtime() + 120_000L
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 被动查询失败不影响本地管理，沿用同一来源的最近一次成功结果。
                if (catalogKey == key) catalogExpires = SystemClock.elapsedRealtime() + 15_000L
            } finally {
                timeout.cancel()
                if (catalogRequest === token) catalogRequest = null
            }
        }
    }

    /** 以本地目录名为键供已装列表定位，详情始终使用市场返回的原始 ID。 */
    fun updatesFor(entries: List<ModEntry>, pending: Set<String>): Map<String, MarketListItem> =
        if (!consentGranted || catalog.isEmpty()) emptyMap() else modUpdates(entries, pending, catalog, container.builtInModIds)

    // ============================== 筛选 ==============================

    fun switchMode(next: Mode) {
        if (mode == next) return
        onNavigation(MarketNavigation.BROWSED)
        applyMode(next)
    }

    private fun applyMode(next: Mode) {
        if (mode == next) return
        mode = next
        tag = ""
        ensureLoaded()
    }

    fun switchLayout(next: Layout) {
        layout = next
        settings.marketCards = next == Layout.CARDS
    }

    fun updateResourceType(value: String) {
        if (resourceType == value) return
        onNavigation(MarketNavigation.BROWSED)
        resourceType = value
        applyFilters()
    }

    fun updateQuery(value: String) {
        query = value
        if (value.isEmpty() && searched.isNotEmpty()) submitSearch()
    }

    fun updateTag(value: String) {
        if (tag == value) return
        onNavigation(MarketNavigation.BROWSED)
        tag = value
        applyFilters()
    }

    fun updateSort(value: String) {
        if (sort == value) return
        sort = value
        applyFilters()
    }

    /** 看某位作者的全部作品：收起详情，按作者名搜索当前这一栏。 */
    fun showAuthor(author: String) {
        // 先说明用户在市场里逛起来了，收起详情后就不会跳回来处。
        onNavigation(MarketNavigation.BROWSED)
        clearDetails()
        tag = ""
        resourceType = ""
        query = author.trim()
        submitSearch()
    }

    fun submitSearch() {
        searched = query.trim()
        applyFilters()
    }

    private fun applyFilters() {
        if (requireConsent()) feed.ensure(listKey(mode))
    }

    fun openResourceDetail(id: String, requestedVersion: String? = null) {
        onNavigation(MarketNavigation.BROWSED)
        loadResourceDetail(id, requestedVersion)
    }

    private fun loadResourceDetail(id: String, requestedVersion: String?) {
        val normalizedId = id.trim()
        if (normalizedId.isEmpty()) return
        val normalizedVersion = requestedVersion?.trim()?.takeIf { it.isNotEmpty() }
        applyMode(Mode.RESOURCES)
        if (!requireConsent()) {
            pendingDetail = PendingDetail(Mode.RESOURCES, normalizedId, normalizedVersion)
            return
        }
        clearDetails()
        resourceDetailTargetId = normalizedId
        resourceDetailRequestedVersion = normalizedVersion
        resourceDetailLoading = true
        resourceDetailJob = scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    client.resourceDetail(baseUrl, normalizedId, settings.language())
                }
                resourceDetail = loaded
                stickers.refresh(listOf(StickerTarget(StickerKind.RESOURCE, loaded.id)), force = true)
                ensureCover("res:${loaded.id}", loaded.coverUrl)
                resourceDetailLoading = false
                if (installedResources.isEmpty()) installedResources = withContext(Dispatchers.IO) { installedResourceIndex() }
            } catch (failure: MarketException) {
                if (isActive) resourceDetailError = failure.message
            } catch (failure: Exception) {
                if (!isActive) return@launch
                resourceDetailError = "读取资源详情失败：${failure.message}"
            } finally {
                if (isActive) resourceDetailLoading = false
            }
        }
    }

    fun closeResourceDetail() = closeByUser()

    private fun clearResourceDetail() {
        resourceDetailJob?.cancel()
        resourceDetailJob = null
        resourceDetailLoading = false
        resourceDetail = null
        resourceDetailTargetId = null
        resourceDetailRequestedVersion = null
        resourceDetailError = null
    }

    fun downloadResourceVersion(version: ResourceVersion) {
        val target = resourceDetail ?: return
        startResourceInstall(target.id, target.name, version.version, version.sizeBytes) { target to version }
    }

    /** 从列表直接安装（或更新）资源的最新版，不打开详情。 */
    fun installResource(item: ResourceListItem) {
        val summary = item.summary
        startResourceInstall(summary.id, summary.name, summary.latestVersion, summary.sizeBytes, if (item.installed) "更新" else "安装") { token ->
            val target = withContext(Dispatchers.IO) {
                client.resourceDetail(baseUrl, summary.id, settings.language(), token)
            }
            val version = target.versions.firstOrNull { it.version.equals(target.latestVersion, ignoreCase = true) }
                ?: target.versions.firstOrNull()
                ?: throw MarketException("市场没有登记可下载的版本。")
            target to version
        }
    }

    private fun startResourceInstall(
        id: String,
        title: String,
        versionLabel: String,
        sizeBytes: Long,
        verb: String = "安装",
        resolve: suspend (HttpCancellation) -> Pair<ResourceDetail, ResourceVersion>,
    ) {
        if (download != null) return
        if (!requireConsent()) return

        val name = title.ifBlank { id }
        val operation = Operations.start("${verb}资源「$name」v$versionLabel", onCancel = ::cancelDownload) ?: return
        activeOperation = operation
        operation.status("正在准备多线程下载…")

        val handle = HttpCancellation()
        cancellation = handle
        lastProgressBucket = -1
        download = DownloadState(
            modId = id,
            modName = name,
            version = versionLabel,
            phase = DownloadState.Phase.PREPARE,
            received = 0,
            total = sizeBytes.takeIf { it > 0 },
            percent = null,
        )

        scope.launch {
            try {
                val (target, version) = resolve(handle)
                val zipFile = withContext(Dispatchers.IO) {
                    val dir = File(settings.downloadsDir, "resources").apply { mkdirs() }
                    val safeId = target.id.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64).ifBlank { "resource" }
                    val safeVer = version.version.replace(Regex("[^A-Za-z0-9._-]"), "_").take(32).ifBlank { "latest" }
                    val out = File(dir, "$safeId-$safeVer.zip")
                    val dl = client.downloadPackage(
                        url = MarketClient.resolveUrl(baseUrl, version.downloadUrl),
                        target = out,
                        expectedSha256 = version.sha256,
                        onProgress = ::onProgress,
                        cancellation = handle,
                        maxPackageBytes = MarketClient.MaxResourcePackageBytes,
                        maxThreads = settings.downloadThreads,
                        resumeCacheDir = File(dir, ".resume"),
                    )
                    if (dl.sha256Matches == false) {
                        out.delete()
                        throw MarketException("下载到的文件与市场登记的 SHA-256 不一致，已拒绝安装。")
                    }
                    if (dl.fromCache) {
                        operation.status("已命中本地缓存（SHA-256 校验通过），跳过下载")
                    }
                    out
                }

                mainHandler.post { download = download?.copy(phase = DownloadState.Phase.INSTALL) }
                operation.allowCancel(false)
                operation.status("正在安装资源…")

                val outcome = withContext(Dispatchers.IO) {
                    container.resourceInstaller.install(
                        root = container.workspace.loaderRootPath,
                        gamePackage = container.workspace.gamePackage,
                        detail = target,
                        version = version,
                        zipFile = zipFile,
                        progress = { line -> operation.log(line) },
                    )
                }
                operation.succeed(
                    outcome.message + if (outcome.requiresRestart) " 请完全重启游戏生效。" else "",
                )
                signalLanding("res:$id", "res:$id", name, resource = true)
                refreshResourceInstalledBadges()
            } catch (cancelled: HttpCancelledException) {
                operation.cancelled("已取消下载，断点已保留。")
            } catch (failure: MarketException) {
                operation.fail(failure.message ?: "下载失败。")
                signalFailure("res:$id")
            } catch (failure: Exception) {
                operation.fail("安装失败：${failure.message}")
                signalFailure("res:$id")
            } finally {
                download = null
                cancellation = null
                activeOperation = null
            }
        }
    }

    private suspend fun refreshResourceInstalledBadges() {
        installedResources = withContext(Dispatchers.IO) { installedResourceIndex() }
    }

    private fun installedResourceIndex(): Map<String, String> =
        runCatching { container.resourceInstaller.loadInstalled(container.workspace.loaderRootPath) }
            .getOrDefault(emptyMap())
            .mapValues { it.value.version }

    private fun loadResourceCovers(summaries: List<ResourceSummary>) {
        val withCover = summaries.filter { !it.coverUrl.isNullOrBlank() && "res:${it.id}" !in coverMap }
        if (withCover.isEmpty()) return
        val currentBase = baseUrl
        scope.launch {
            val (known, pending) = withContext(Dispatchers.IO) {
                val found = mutableListOf<Pair<String, String>>()
                val missing = mutableListOf<ResourceSummary>()
                for (s in withCover) {
                    val key = "res:${s.id}"
                    val cached = container.coverStore.cached(key, s.coverUrl)
                    if (cached != null) found += key to cached.path else missing += s
                }
                found to missing
            }
            if (baseUrl != currentBase) return@launch
            for ((k, p) in known) {
                if (coverMap[k] != p) coverMap[k] = p
            }
            if (pending.isEmpty()) return@launch
            val gate = Semaphore(6)
            val results = pending.map { s ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val key = "res:${s.id}"
                        val file = container.coverStore.ensure(client, currentBase, key, s.coverUrl)
                        key to file?.path
                    }
                }
            }.awaitAll()
            if (baseUrl != currentBase) return@launch
            for ((k, p) in results) {
                if (p != null && coverMap[k] != p) coverMap[k] = p
            }
        }
    }

    // ============================== 同意 ==============================

    fun acceptConsent() {
        settings.marketConsentVersion = com.hiynet.aspatoys.data.settings.AppSettings.CurrentConsentVersion
        consentGranted = true
        showConsent = false
        message = null
        val pending = pendingDetail
        pendingDetail = null
        if (pending != null) {
            if (mode != pending.mode) {
                mode = pending.mode
                tag = ""
            }
            ensureLoaded()
            if (pending.mode == Mode.RESOURCES) {
                loadResourceDetail(pending.id, pending.version)
            } else {
                loadModDetail(pending.id, pending.version)
            }
        } else {
            ensureLoaded()
        }
    }

    fun dismissConsent() {
        showConsent = false
        val hadPending = pendingDetail != null
        pendingDetail = null
        if (hadPending) onNavigation(MarketNavigation.DETAIL_CLOSED)
    }

    fun reviewConsent() {
        showConsent = true
    }

    /** 设置页改了市场地址 / 语言 / 同意状态之后调用：重建状态并按需重新拉目录。 */
    fun reloadSettings() {
        val newBaseUrl = settings.marketBaseUrl
        val baseUrlChanged = newBaseUrl != baseUrl
        if (baseUrlChanged) clearDetails()
        baseUrl = newBaseUrl
        consentGranted = settings.marketConsentGranted
        if (baseUrlChanged || !consentGranted) {
            modFeed.clear()
            resourceFeed.clear()
            pinned = emptyList()
            stickers.reset()
        }
        if (baseUrlChanged) coverMap.clear()
        checkModUpdates()
        if (!consentGranted) {
            showConsent = true
            return
        }
        ensureLoaded()
    }

    private fun requireConsent(): Boolean {
        if (consentGranted) return true
        showConsent = true
        return false
    }

    // ============================== 详情 ==============================

    fun openDetail(id: String, requestedVersion: String? = null) {
        onNavigation(MarketNavigation.BROWSED)
        loadModDetail(id, requestedVersion)
    }

    private fun loadModDetail(id: String, requestedVersion: String?) {
        val normalizedId = id.trim()
        if (normalizedId.isEmpty()) return
        val normalizedVersion = requestedVersion?.trim()?.takeIf { it.isNotEmpty() }
        applyMode(Mode.MODS)
        if (!requireConsent()) {
            pendingDetail = PendingDetail(Mode.MODS, normalizedId, normalizedVersion)
            return
        }
        clearDetails()
        detailTargetId = normalizedId
        detailRequestedVersion = normalizedVersion
        detailLoading = true
        detailJob = scope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    client.detail(baseUrl, normalizedId, settings.language())
                }
                detail = loaded
                stickers.refresh(listOf(StickerTarget(StickerKind.MOD, loaded.id)), force = true)
                ensureCover(loaded.id, loaded.coverUrl)
                detailLoading = false
                // 从别的页面直接打开详情时列表还没加载过，主按钮要知道装没装。读加载器可能要等 Shizuku，放在内容之后。
                if (installedVersions.isEmpty()) installedVersions = withContext(Dispatchers.IO) { installedIndex() }
            } catch (failure: MarketException) {
                if (isActive) detailError = failure.message
            } catch (failure: Exception) {
                if (!isActive) return@launch
                detailError = "读取模组详情失败：${failure.message}"
            } finally {
                if (isActive) detailLoading = false
            }
        }
    }

    fun closeDetail() = closeByUser()

    private fun clearModDetail() {
        detailJob?.cancel()
        detailJob = null
        detailLoading = false
        detail = null
        detailTargetId = null
        detailRequestedVersion = null
        detailError = null
    }

    /** 详情主按钮：没装就安装，有新版就更新，已经是这一版就写已安装。 */
    internal fun detailAction(target: StickerTarget, version: String, windowsOnly: Boolean): DetailAction {
        val id = modKey(target.id)
        if (target.kind == StickerKind.RESOURCE) {
            val installed = installedResources[id].orEmpty()
            return DetailAction.of(version, windowsOnly, installed, SdkVersions.compare(version, installed) > 0, builtIn = false)
        }
        val entry = installedVersions[id]
        val installed = entry?.let { it.version.ifBlank { "?" } }.orEmpty()
        return DetailAction.of(version, windowsOnly, installed, newerMarketVersion(version, installed), builtIn = id in container.builtInModIds)
    }

    /** 拉取资源的预览图，和封面共用一份缓存。 */
    suspend fun loadPreviews(id: String, previews: List<ResourcePreview>) = coroutineScope {
        val gate = Semaphore(3)
        for (preview in previews) {
            val key = previewKey(id, preview)
            if (key in coverMap) continue
            val currentBase = baseUrl
            launch {
                val file = withContext(Dispatchers.IO) { gate.withPermit { container.coverStore.ensure(client, currentBase, key, preview.url) } }
                if (file != null && baseUrl == currentBase) coverMap[key] = file.path
            }
        }
    }

    /** 详情页里选中的版本；为空时按市场登记的 latestVersion 取。 */
    fun versionOf(detail: MarketModDetail, version: String?): MarketModVersion? =
        version?.let { wanted -> detail.versions.firstOrNull { it.version.equals(wanted, ignoreCase = true) } }
            ?: detail.versions.firstOrNull { it.version.equals(detail.latestVersion, ignoreCase = true) }
            ?: detail.versions.firstOrNull()

    // ============================== 下载 ==============================

    fun downloadVersion(version: MarketModVersion) {
        val target = detail ?: return
        if (download != null) return
        if (!requireConsent()) return

        val modName = target.name.ifBlank { target.id }
        val operation = Operations.start("安装「$modName」v${version.version}", onCancel = ::cancelDownload) ?: return
        activeOperation = operation
        operation.status("正在准备下载…")

        val handle = HttpCancellation()
        cancellation = handle
        report = null
        lastProgressBucket = -1
        download = DownloadState(
            modId = target.id,
            modName = target.name.ifBlank { target.id },
            version = version.version,
            phase = DownloadState.Phase.PREPARE,
            received = 0,
            total = null,
            percent = null,
        )

        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    container.packageService().downloadAndCheck(
                        baseUrl = baseUrl,
                        detail = target,
                        version = version,
                        onProgress = ::onProgress,
                        onPhase = ::onPhase,
                        cancellation = handle,
                    )
                }
                if (!result.success) {
                    // 检查没过就停在这里：报告会说明是哈希、结构还是 SDK 门槛的问题。
                    // 报告弹窗在用户关掉进度面板之后出现。
                    report = result
                    operation.fail("检查没通过，没有写入加载器。点「完成」后可以查看检查报告。")
                    signalFailure("mod:${target.id}")
                    return@launch
                }
                installIntoLoader(result, operation)
            } catch (cancelled: HttpCancelledException) {
                operation.cancelled("已取消下载，没有写入加载器。")
            } catch (failure: MarketException) {
                operation.fail(failure.message ?: "下载失败。")
                signalFailure("mod:${target.id}")
            } catch (failure: Exception) {
                operation.fail("下载失败：${failure.message}")
                signalFailure("mod:${target.id}")
            } finally {
                download = null
                cancellation = null
                activeOperation = null
            }
        }
    }

    /**
     * 在列表里直接更新到市场登记的最新版，不打开详情。
     *
     * 多个模组逐个下载、检查、写入，共用一个进度面板；一个没成不影响后面的。
     * [onFinished] 在全部结束（含失败、取消）之后调用，用来重扫已装列表。
     */
    fun updateMods(targets: List<MarketListItem>, onFinished: () -> Unit = {}) = installEach(targets, keepReport = false, onFinished)

    /** 从市场列表直接安装或更新一个模组。没成时留下检查报告，和在详情里安装一样。 */
    fun installMod(item: MarketListItem) = installEach(listOf(item), keepReport = true) {}

    private fun installEach(targets: List<MarketListItem>, keepReport: Boolean, onFinished: () -> Unit) {
        if (targets.isEmpty() || download != null || !requireConsent()) return
        fun nameOf(item: MarketListItem) = item.summary.name.ifBlank { item.summary.id }
        val verb = installVerb(targets)
        val single = targets.singleOrNull()
        val title = single?.let { "$verb「${nameOf(it)}」" } ?: "$verb ${targets.size} 个模组"
        val operation = Operations.start(title, onCancel = ::cancelDownload) ?: return
        val handle = HttpCancellation()
        activeOperation = operation
        cancellation = handle
        report = null
        if (single != null) download = preparing(single.summary.id, nameOf(single), single.summary.latestVersion)
        scope.launch {
            try {
                val summary = updateEach(targets, ::nameOf, verb) { index, item ->
                    handle.throwIfCancelled()
                    val prefix = if (targets.size > 1) "（${index + 1}/${targets.size}）" else ""
                    installOne(item, "$prefix${nameOf(item)}", operation, handle, keepReport)
                }
                val more = if (report != null) "点「完成」后可以查看检查报告。" else ""
                when {
                    summary.success -> operation.succeed(summary.text())
                    summary.cancelled -> operation.cancelled(summary.text())
                    else -> operation.fail(summary.text() + more)
                }
                if (single != null) {
                    val id = single.summary.id
                    if (summary.success) signalLanding("mod:$id", id, nameOf(single), resource = false)
                    else if (!summary.cancelled) signalFailure("mod:$id")
                }
                // 角标读不到不影响更新结果，下次进市场会再读。
                runCatching { refreshInstalledBadges() }
            } finally {
                download = null
                cancellation = null
                activeOperation = null
                onFinished()
            }
        }
    }

    private fun preparing(id: String, name: String, version: String) = DownloadState(
        modId = id,
        modName = name,
        version = version,
        phase = DownloadState.Phase.PREPARE,
        received = 0,
        total = null,
        percent = null,
    )

    private suspend fun installOne(
        item: MarketListItem,
        label: String,
        operation: Operations.Operation,
        handle: HttpCancellation,
        keepReport: Boolean,
    ) {
        operation.allowCancel(true)
        operation.status("$label：正在读取版本信息…")
        val target = withContext(Dispatchers.IO) { client.detail(baseUrl, item.summary.id, settings.language(), handle) }
        val version = versionOf(target, null) ?: error("市场没有登记可下载的版本")
        // 列表里的平台可能是旧的，以刚读到的版本为准。
        check(item.accepts(version.platforms)) { "最新版只支持 Windows，已保留现在的版本。想换可以进详情安装" }
        lastProgressBucket = -1
        // 按钮按列表里的 ID 认进度，所以这里沿用它。
        download = preparing(item.summary.id, target.name.ifBlank { target.id }, version.version)
        val result = withContext(Dispatchers.IO) {
            container.packageService().downloadAndCheck(
                baseUrl = baseUrl,
                detail = target,
                version = version,
                onProgress = ::onProgress,
                onPhase = ::onPhase,
                cancellation = handle,
            )
        }
        if (!result.success && keepReport) report = result
        check(result.success) {
            result.issues.firstOrNull { it.level == CheckIssue.Level.ERROR }?.message ?: result.headline
        }
        handle.throwIfCancelled()
        // shell 命令发出去之后就不能中断了。
        operation.allowCancel(false)
        operation.status("$label：正在写入加载器…")
        mainHandler.post { download = download?.copy(phase = DownloadState.Phase.INSTALL) }
        try {
            withContext(Dispatchers.IO) {
                container.loader.install(java.io.File(result.filePath)) { line -> operation.log(line) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // 已经下好了，别让它白下：在报告里可以重试写入。
            if (keepReport) report = result
            throw failure
        }
    }

    /** 下载并检查通过之后，直接写进加载器（`mods/<ModId>/` 或 `disabled_mods/`）。 */
    private suspend fun installIntoLoader(result: PackageCheckReport, operation: Operations.Operation) {
        // 市场里的 ID（封面、卡片都按它索引）；包里登记的 ModId 大小写可能不同。
        val marketId = download?.modId ?: result.modId
        mainHandler.post { download = download?.copy(phase = DownloadState.Phase.INSTALL) }
        // shell 命令发出去之后就不能中断了。
        operation.allowCancel(false)
        operation.status("正在写入加载器…")
        try {
            val installed = withContext(Dispatchers.IO) {
                container.loader.install(java.io.File(result.filePath)) { line -> operation.log(line) }
            }
            val where = if (installed.disabled) "disabled_mods" else "mods"
            val text = "已安装 ${result.modName} v${result.registeredVersion}：${installed.files} 个文件 → $where"
            val cleaned = if (installed.removed > 0) "（清理 ${installed.removed} 个旧文件）" else ""
            operation.succeed("$text$cleaned。完全重启游戏后生效。")
            signalLanding("mod:$marketId", marketId, result.modName, resource = false)
            report = null
            refreshInstalledBadges()
        } catch (failure: Exception) {
            // 已经下好了，别让它白下：把报告留给用户，关掉面板后可以在报告里重试写入。
            report = result
            // 底层的错误文字自己可能带句号，去掉再接后半句，免得出现「。。」。
            val reason = (failure.message ?: failure::class.java.simpleName).trimEnd('。', '.', ' ')
            operation.fail("下载完成，但写入加载器失败：$reason。点「完成」后可以在检查报告里重试。")
            signalFailure("mod:$marketId")
        }
    }

    private fun signalLanding(cardKey: String, coverKey: String, title: String, resource: Boolean) {
        landing = InstallLanding(++signalSerial, cardKey, coverKey, title, resource, SystemClock.uptimeMillis())
    }

    private fun signalFailure(cardKey: String) {
        failure = InstallFailure(++signalSerial, cardKey)
    }

    /** 界面放完（或决定不放）飞入动效之后调用。 */
    fun consumeLanding() {
        landing = null
    }

    /** 报告里那个包已经落盘了：再试一次写进加载器（失败原因修好后不用重新下载）。 */
    fun installReport() {
        val target = report ?: return
        if (download != null || !target.success) return
        val operation = Operations.start("安装「${target.modName}」v${target.registeredVersion}") ?: return
        lastProgressBucket = -1
        download = DownloadState(
            modId = target.modId,
            modName = target.modName,
            version = target.registeredVersion,
            phase = DownloadState.Phase.INSTALL,
            received = 0,
            total = null,
            percent = null,
        )
        scope.launch {
            try {
                installIntoLoader(target, operation)
            } finally {
                download = null
            }
        }
    }

    /** 装完之后重算目录里每个模组的「已装」角标。 */
    suspend fun syncInstalled() {
        if (!consentGranted) return
        if (modFeed.items.isNotEmpty()) {
            try {
                refreshInstalledBadges()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = "已装模组状态读取失败：${failure.message.orEmpty()}"
            }
        }
        if (resourceFeed.items.isNotEmpty()) refreshResourceInstalledBadges()
    }

    private suspend fun refreshInstalledBadges() {
        val installed = withContext(Dispatchers.IO) { container.loader.installedIndex() }
        installedVersions = installed
        pinUpdates()
        prepareRows()
    }

    fun cancelDownload() {
        cancellation?.cancel()
    }

    fun dismissReport() {
        report = null
    }

    fun clearMessage() {
        message = null
    }

    private var lastProgressBucket = -1

    /** 当前下载对应的进度面板；回调在 IO 线程上，经它把进度送到面板。 */
    @Volatile
    private var activeOperation: Operations.Operation? = null

    private fun onProgress(progress: DownloadProgress) {
        // 每 128 KB 都回推太吵：百分比（或 256 KB 桶）变了才更新一次界面。
        val bucket = progress.percent ?: ((progress.receivedBytes / (256 * 1024)).toInt())
        if (bucket == lastProgressBucket) return
        lastProgressBucket = bucket
        activeOperation?.let { operation ->
            val speedText = if (progress.speedBytesPerSec > 0) " · ${Formats.bytes(progress.speedBytesPerSec)}/s" else ""
            val threadText = if (progress.activeThreads > 1) " · ${progress.activeThreads} 线程" else ""
            val resumeText = if (progress.resumed) "（断点续传）" else ""
            operation.status("正在下载$resumeText$threadText$speedText")
            operation.progress(
                progress.percent?.let { it / 100f },
                Formats.progressText(progress.receivedBytes, progress.totalBytes, progress.percent),
            )
        }
        mainHandler.post {
            download = download?.copy(
                phase = DownloadState.Phase.DOWNLOAD,
                received = progress.receivedBytes,
                total = progress.totalBytes,
                percent = progress.percent,
            )
        }
    }

    private fun onPhase(phase: String) {
        if (phase == "cache") {
            activeOperation?.status("已命中本地缓存（SHA-256 校验通过），跳过下载")
            mainHandler.post { download = download?.copy(phase = DownloadState.Phase.VERIFY) }
            return
        }
        val mapped = when (phase) {
            "verify" -> DownloadState.Phase.VERIFY
            "inspect" -> DownloadState.Phase.INSPECT
            else -> return
        }
        activeOperation?.status(
            if (mapped == DownloadState.Phase.VERIFY) "正在校验 SHA-256…" else "正在检查压缩包…"
        )
        mainHandler.post { download = download?.copy(phase = mapped) }
    }

    // ============================== 封面 ==============================

    private fun loadCovers(summaries: List<MarketModSummary>) {
        val withCover = summaries.filter { !it.coverUrl.isNullOrBlank() && it.id !in coverMap }
        if (withCover.isEmpty()) return

        val currentBase = baseUrl
        scope.launch {
            val (known, pending) = withContext(Dispatchers.IO) {
                val found = mutableListOf<Pair<String, String>>()
                val missing = mutableListOf<MarketModSummary>()
                for (summary in withCover) {
                    val cached = container.coverStore.cached(summary.id, summary.coverUrl)
                    if (cached != null) found += summary.id to cached.path else missing += summary
                }
                found to missing
            }
            if (baseUrl != currentBase) return@launch
            for ((id, path) in known) {
                if (coverMap[id] != path) coverMap[id] = path
            }
            if (pending.isEmpty()) return@launch

            val gate = Semaphore(6)
            val results = pending.map { summary ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val file = container.coverStore.ensure(client, currentBase, summary.id, summary.coverUrl)
                        summary.id to file?.path
                    }
                }
            }.awaitAll()
            if (baseUrl != currentBase) return@launch
            for ((id, path) in results) {
                if (path != null && coverMap[id] != path) coverMap[id] = path
            }
        }
    }

    private fun ensureCover(modId: String, coverUrl: String?) {
        if (coverUrl.isNullOrBlank()) return
        if (coverMap[modId] != null) return
        val currentBase = baseUrl
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                container.coverStore.ensure(client, currentBase, modId, coverUrl)
            }
            if (file != null && baseUrl == currentBase && coverMap[modId] != file.path) {
                coverMap[modId] = file.path
            }
        }
    }

    // ============================== 已装状态 ==============================

    private fun installedIndex(): Map<String, ModEntry> {
        return try {
            // 走同一份加载器通道：市场看到的「已装」必须与模组页一致。
            container.loader.installedIndex()
        } catch (_: Exception) {
            // 没读到时按「未安装」显示即可
            emptyMap()
        }
    }

    private fun modKey(id: String) = id.trim().lowercase()

    private fun toListItem(
        summary: MarketModSummary,
        installed: Map<String, ModEntry>,
    ): MarketListItem {
        val entry = installed[summary.id.lowercase()]
        return MarketListItem(
            summary = summary,
            installedVersion = entry?.version ?: "",
            enabled = entry?.enabled ?: true,
            builtIn = summary.id.lowercase() in container.builtInModIds,
            installedPlatforms = entry?.platforms.orEmpty(),
        )
    }

    companion object {
        /** 面板标题和结果用的动词：只要有一个是新装的就叫「安装」。 */
        internal fun installVerb(targets: List<MarketListItem>): String =
            if (targets.all { it.installed }) "更新" else "安装"

        const val PageSize = 24
        const val SortDownloads = "downloads"
        const val SortUpdated = "updated"
        const val SortName = "name"
    }
}

/** [entries] 里哪些有更新，「全部更新」也按这份来。[catalog] 和 [builtIn] 的键是小写 ID；换不换平台见 [MarketListItem.accepts]。 */
internal fun modUpdates(
    entries: List<ModEntry>,
    pending: Set<String>,
    catalog: Map<String, MarketModSummary>,
    builtIn: Set<String>,
): Map<String, MarketListItem> = buildMap {
    for (entry in entries) {
        if (entry.name in pending || entry.name.lowercase() in builtIn) continue
        val id = entry.id.trim().ifBlank { entry.name }.lowercase()
        val summary = catalog[id] ?: continue
        val item = MarketListItem(summary, entry.version, entry.enabled, id in builtIn, entry.platforms)
        if (item.updatable) put(entry.name, item)
    }
}

/** 预览图在 [MarketController.covers] 里的键。 */
internal fun previewKey(resourceId: String, preview: ResourcePreview): String = "preview:$resourceId:${preview.sha256.ifBlank { preview.url }.take(16)}"
