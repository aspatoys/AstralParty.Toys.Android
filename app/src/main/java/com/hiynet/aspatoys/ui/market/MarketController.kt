package com.hiynet.aspatoys.ui.market

import androidx.compose.runtime.derivedStateOf
import com.hiynet.aspatoys.data.market.CheckIssue
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import com.hiynet.aspatoys.data.mods.ModPlatforms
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
        MODS("模组市场"),
        RESOURCES("资源市场"),
    }

    var mode by mutableStateOf(Mode.MODS)
        private set

    var consentGranted by mutableStateOf(settings.marketConsentGranted)
        private set

    /** 首次进市场时要先看免责说明；「不同意」只关闭本次，不写任何设置。 */
    var showConsent by mutableStateOf(!settings.marketConsentGranted)
        private set

    var baseUrl by mutableStateOf(settings.marketBaseUrl)
        private set

    var query by mutableStateOf("")
        private set

    var sort by mutableStateOf(SortDownloads)
        private set

    var tag by mutableStateOf("")
        private set

    // --- 资源市场状态 ---
    var resourceType by mutableStateOf("")
        private set
    var resourceTypes by mutableStateOf<List<ResourceTypeItem>>(emptyList())
        private set
    var resourceItems by mutableStateOf<List<ResourceListItem>>(emptyList())
        private set
    var resourceTags by mutableStateOf<List<String>>(emptyList())
        private set
    var resourceTotal by mutableStateOf(0)
        private set
    var resourcePage by mutableStateOf(1)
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
    val resourcePageCount: Int get() = if (resourceTotal <= 0) 1 else (resourceTotal + PageSize - 1) / PageSize

    var items by mutableStateOf<List<MarketListItem>>(emptyList())
        private set

    var tags by mutableStateOf<List<String>>(emptyList())
        private set

    var total by mutableStateOf(0)
        private set

    var loading by mutableStateOf(false)
        private set

    var loadingMore by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** 模组 ID → 已缓存的封面文件路径。 */
    var covers by mutableStateOf<Map<String, String>>(emptyMap())
        private set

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

    private var loadedPage = 0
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

    /** 当前页码；翻页由 [goToPage] 负责替换列表，不再只追加。 */
    var page by mutableStateOf(1)
        private set

    val pageCount: Int get() = if (total <= 0) 1 else (total + PageSize - 1) / PageSize

    val hasMore: Boolean get() = items.size < total

    // 独立拉取公共目录，永远不把本地模组清单发给市场，也不沿用当前搜索条件。
    private data class CatalogKey(val source: String, val language: String, val sort: String)
    private var catalogKey: CatalogKey? = null
    private var catalogExpires = 0L
    private var loadedCatalogKey by mutableStateOf<CatalogKey?>(null)
    private var unfilteredPageKey by mutableStateOf<CatalogKey?>(null)
    private var installedVersions by mutableStateOf<Map<String, Pair<String, Boolean>>>(emptyMap())

    // 无筛选时先在全目录稳定置顶，再切页。搜索和标签保留服务端返回的匹配范围。
    val displayedMods by derivedStateOf {
        if (items.isNotEmpty() && catalog.size == total && loadedCatalogKey != null &&
            loadedCatalogKey == unfilteredPageKey && items.size <= PageSize
        ) {
            catalog.values.map { toListItem(it, installedVersions) }
                .sortedByDescending { it.updatable }
                .drop((page - 1) * PageSize).take(PageSize)
        } else items.sortedByDescending { it.updatable }
    }

    fun loadPinnedCovers(rows: List<MarketListItem>) {
        val pageIds = items.mapTo(mutableSetOf()) { it.summary.id }
        loadCovers(rows.map { it.summary }.filter { it.id !in pageIds && it.id !in covers })
    }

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
                    loadedCatalogKey = key
                    catalog = index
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
    fun updatesFor(entries: List<ModEntry>, pending: Set<String>): Map<String, MarketListItem> = buildMap {
        if (!consentGranted || catalog.isEmpty()) return@buildMap
        for (entry in entries) {
            if (entry.name in pending || entry.name.lowercase() in container.builtInModIds ||
                !ModPlatforms.supportsAndroid(entry.platforms)) continue
            val id = entry.id.trim().ifBlank { entry.name }.lowercase()
            val summary = catalog[id] ?: continue
            val item = MarketListItem(summary, entry.version, entry.enabled, id in container.builtInModIds)
            if (item.updatable) put(entry.name, item)
        }
    }

    // ============================== 目录 ==============================

    private suspend fun fetchModPage(number: Int): com.hiynet.aspatoys.data.market.MarketPage {
        val key = CatalogKey(baseUrl, settings.language(), sort)
        val search = query
        val selectedTag = tag
        val pageData = withContext(Dispatchers.IO) {
            client.list(key.source, key.language, search, selectedTag, key.sort, number, PageSize)
        }
        val installed = withContext(Dispatchers.IO) { installedIndex() }
        if (!consentGranted || key.source != baseUrl || key.language != settings.language()) {
            throw HttpCancelledException()
        }
        unfilteredPageKey = key.takeIf { search.isBlank() && selectedTag.isBlank() }
        installedVersions = installed
        items = pageData.items.map { toListItem(it, installed) }
        return pageData
    }

    fun refresh() {
        if (loading) return
        if (!requireConsent()) return
        loading = true
        error = null
        scope.launch {
            try {
                val result = fetchModPage(1)
                tags = result.tags
                total = result.total
                loadedPage = 1
                page = 1
                loadCovers(result.items)
            } catch (cancelled: HttpCancelledException) {
                message = "已取消。"
            } catch (failure: MarketException) {
                error = failure.message
            } catch (failure: Exception) {
                error = "读取模组目录失败：${failure.message}"
            } finally {
                loading = false
            }
        }
    }

    fun loadMore() {
        if (loading || loadingMore || !hasMore) return
        loadingMore = true
        scope.launch {
            try {
                val next = loadedPage + 1
                val page = withContext(Dispatchers.IO) {
                    client.list(baseUrl, settings.language(), query, tag, sort, next, PageSize)
                }
                val installed = withContext(Dispatchers.IO) { installedIndex() }
                val existing = items.map { it.summary.id }.toSet()
                val appended = page.items.filter { it.id !in existing }.map { toListItem(it, installed) }
                items = items + appended
                total = page.total
                loadedPage = next
                loadCovers(page.items)
            } catch (failure: MarketException) {
                error = failure.message
            } catch (failure: Exception) {
                error = "加载更多失败：${failure.message}"
            } finally {
                loadingMore = false
            }
        }
    }

    fun goToPage(target: Int) {
        if (loading || loadingMore) return
        if (!requireConsent()) return
        val next = target.coerceIn(1, pageCount)
        if (next == page) return
        loading = true
        error = null
        scope.launch {
            try {
                val result = fetchModPage(next)
                tags = result.tags
                total = result.total
                loadedPage = next
                page = next
                loadCovers(result.items)
            } catch (failure: MarketException) {
                error = failure.message
            } catch (failure: Exception) {
                error = "翻页失败：${failure.message}"
            } finally {
                loading = false
            }
        }
    }

    fun switchMode(next: Mode) {
        if (mode == next) return
        onNavigation(MarketNavigation.BROWSED)
        applyMode(next)
    }

    private fun applyMode(next: Mode) {
        if (mode == next) return
        mode = next
        tag = ""
        error = null
        if (next == Mode.RESOURCES) {
            if (resourceItems.isEmpty() && consentGranted) refreshResources()
        } else {
            if (items.isEmpty() && consentGranted) refresh()
        }
    }

    fun updateResourceType(value: String) {
        if (resourceType == value) return
        onNavigation(MarketNavigation.BROWSED)
        resourceType = value
        refreshResources()
    }

    fun refreshCurrent() {
        if (mode == Mode.RESOURCES) refreshResources() else refresh()
    }

    fun refreshResources(targetPage: Int = 1) {
        if (loading) return
        if (!requireConsent()) return
        loading = true
        error = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    client.listResources(
                        baseUrl = baseUrl,
                        language = settings.language(),
                        type = resourceType.ifBlank { null },
                        query = query.ifBlank { null },
                        tag = tag.ifBlank { null },
                        sort = sort,
                        page = targetPage.coerceAtLeast(1),
                        pageSize = PageSize,
                    )
                }
                val installed = withContext(Dispatchers.IO) {
                    runCatching { container.resourceInstaller.loadInstalled(container.workspace.loaderRootPath) }.getOrDefault(emptyMap())
                }
                resourceItems = result.items.map { s ->
                    ResourceListItem(
                        summary = s,
                        installedVersion = installed[s.id.lowercase()]?.version.orEmpty(),
                    )
                }
                if (result.types.isNotEmpty()) resourceTypes = result.types.filter { it.enabled }
                resourceTags = result.tags
                resourceTotal = result.total
                resourcePage = result.page
                loadResourceCovers(result.items)
            } catch (cancelled: HttpCancelledException) {
                message = "已取消。"
            } catch (failure: MarketException) {
                error = failure.message
            } catch (failure: Exception) {
                error = "读取资源市场目录失败：${failure.message}"
            } finally {
                loading = false
            }
        }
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
                ensureCover("res:${loaded.id}", loaded.coverUrl)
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
        if (download != null) return
        if (!requireConsent()) return

        val name = target.name.ifBlank { target.id }
        val operation = Operations.start("安装资源「$name」v${version.version}", onCancel = ::cancelDownload) ?: return
        activeOperation = operation
        operation.status("正在准备多线程下载…")

        val handle = HttpCancellation()
        cancellation = handle
        lastProgressBucket = -1
        download = DownloadState(
            modId = target.id,
            modName = name,
            version = version.version,
            phase = DownloadState.Phase.PREPARE,
            received = 0,
            total = version.sizeBytes.takeIf { it > 0 },
            percent = null,
        )

        scope.launch {
            try {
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
                signalLanding("res:${target.id}", "res:${target.id}", name, resource = true)
                refreshResourceInstalledBadges()
            } catch (cancelled: HttpCancelledException) {
                operation.cancelled("已取消下载，断点已保留。")
            } catch (failure: MarketException) {
                operation.fail(failure.message ?: "下载失败。")
                signalFailure("res:${target.id}")
            } catch (failure: Exception) {
                operation.fail("安装失败：${failure.message}")
                signalFailure("res:${target.id}")
            } finally {
                download = null
                cancellation = null
                activeOperation = null
            }
        }
    }

    private suspend fun refreshResourceInstalledBadges() {
        val installed = withContext(Dispatchers.IO) {
            runCatching { container.resourceInstaller.loadInstalled(container.workspace.loaderRootPath) }.getOrDefault(emptyMap())
        }
        resourceItems = resourceItems.map { item ->
            item.copy(installedVersion = installed[item.summary.id.lowercase()]?.version.orEmpty())
        }
    }

    private fun loadResourceCovers(summaries: List<ResourceSummary>) {
        val withCover = summaries.filter { !it.coverUrl.isNullOrBlank() }
        if (withCover.isEmpty()) return
        val known = covers.toMutableMap()
        val pending = mutableListOf<ResourceSummary>()
        for (s in withCover) {
            val key = "res:${s.id}"
            val cached = container.coverStore.cached(key, s.coverUrl)
            if (cached != null) known[key] = cached.path else pending += s
        }
        covers = known
        if (pending.isEmpty()) return
        scope.launch {
            val gate = Semaphore(6)
            val results = pending.map { s ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val key = "res:${s.id}"
                        val file = container.coverStore.ensure(client, baseUrl, key, s.coverUrl)
                        key to file?.path
                    }
                }
            }.awaitAll()
            val updated = covers.toMutableMap()
            var changed = false
            for ((k, p) in results) {
                if (p != null) { updated[k] = p; changed = true }
            }
            if (changed) covers = updated
        }
    }

    fun updateQuery(value: String) {
        query = value
    }

    fun updateTag(value: String) {
        onNavigation(MarketNavigation.BROWSED)
        tag = value
        refreshCurrent()
    }

    fun updateSort(value: String) {
        if (sort == value) return
        sort = value
        refreshCurrent()
    }

    fun submitSearch() = refreshCurrent()

    fun clearSearch() {
        if (query.isEmpty()) return
        query = ""
        refreshCurrent()
    }

    // ============================== 同意 ==============================

    fun acceptConsent() {
        settings.marketConsentVersion = com.hiynet.aspatoys.data.settings.AppSettings.CurrentConsentVersion
        consentGranted = true
        showConsent = false
        val pending = pendingDetail
        pendingDetail = null
        if (pending != null) {
            if (mode != pending.mode) {
                mode = pending.mode
                tag = ""
                error = null
            }
            refreshCurrent()
            if (pending.mode == Mode.RESOURCES) {
                loadResourceDetail(pending.id, pending.version)
            } else {
                loadModDetail(pending.id, pending.version)
            }
        } else {
            refreshCurrent()
        }
    }

    fun dismissConsent() {
        showConsent = false
        val hadPending = pendingDetail != null
        pendingDetail = null
        message = "未同意免责声明，本次不会连接市场。"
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
        checkModUpdates()
        if (!consentGranted) {
            showConsent = true
            return
        }
        if (baseUrlChanged) {
            items = emptyList()
            total = 0
            loadedPage = 0
            covers = emptyMap()
        }
        refresh()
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
                ensureCover(loaded.id, loaded.coverUrl)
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
    fun updateMods(targets: List<MarketListItem>, onFinished: () -> Unit = {}) {
        if (targets.isEmpty() || download != null || !requireConsent()) return
        fun nameOf(item: MarketListItem) = item.summary.name.ifBlank { item.summary.id }
        val title = targets.singleOrNull()?.let { "更新「${nameOf(it)}」" } ?: "更新 ${targets.size} 个模组"
        val operation = Operations.start(title, onCancel = ::cancelDownload) ?: return
        val handle = HttpCancellation()
        activeOperation = operation
        cancellation = handle
        report = null
        scope.launch {
            try {
                val summary = updateEach(targets, ::nameOf) { index, item ->
                    handle.throwIfCancelled()
                    val prefix = if (targets.size > 1) "（${index + 1}/${targets.size}）" else ""
                    updateOne(item, "$prefix${nameOf(item)}", operation, handle)
                }
                when {
                    summary.success -> operation.succeed(summary.text())
                    summary.cancelled -> operation.cancelled(summary.text())
                    else -> operation.fail(summary.text())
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

    private suspend fun updateOne(
        item: MarketListItem,
        label: String,
        operation: Operations.Operation,
        handle: HttpCancellation,
    ) {
        operation.allowCancel(true)
        operation.status("$label：正在读取版本信息…")
        val target = withContext(Dispatchers.IO) { client.detail(baseUrl, item.summary.id, settings.language()) }
        val version = versionOf(target, null) ?: error("市场没有登记可下载的版本")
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
        check(result.success) {
            result.issues.firstOrNull { it.level == CheckIssue.Level.ERROR }?.message ?: result.headline
        }
        handle.throwIfCancelled()
        // shell 命令发出去之后就不能中断了。
        operation.allowCancel(false)
        operation.status("$label：正在写入加载器…")
        withContext(Dispatchers.IO) {
            container.loader.install(java.io.File(result.filePath)) { line -> operation.log(line) }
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
        if (items.isNotEmpty()) {
            try {
                refreshInstalledBadges()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = "已装模组状态读取失败：${failure.message.orEmpty()}"
            }
        }
        if (resourceItems.isNotEmpty()) refreshResourceInstalledBadges()
    }

    private suspend fun refreshInstalledBadges() {
        val installed = withContext(Dispatchers.IO) { container.loader.installedIndex() }
        installedVersions = installed
        items = items.map { item ->
            val entry = installed[item.summary.id.lowercase()]
            item.copy(installedVersion = entry?.first ?: "", enabled = entry?.second ?: true)
        }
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

    fun clearError() {
        error = null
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
        val withCover = summaries.filter { !it.coverUrl.isNullOrBlank() }
        if (withCover.isEmpty()) return

        val known = covers.toMutableMap()
        val pending = mutableListOf<MarketModSummary>()
        for (summary in withCover) {
            val cached = container.coverStore.cached(summary.id, summary.coverUrl)
            if (cached != null) known[summary.id] = cached.path else pending += summary
        }
        covers = known
        if (pending.isEmpty()) return

        scope.launch {
            val gate = Semaphore(6)
            val results = pending.map { summary ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val file = container.coverStore.ensure(client, baseUrl, summary.id, summary.coverUrl)
                        summary.id to file?.path
                    }
                }
            }.awaitAll()
            val updated = covers.toMutableMap()
            var changed = false
            for ((id, path) in results) {
                if (path != null) {
                    updated[id] = path
                    changed = true
                }
            }
            if (changed) covers = updated
        }
    }

    private fun ensureCover(modId: String, coverUrl: String?) {
        if (coverUrl.isNullOrBlank()) return
        if (covers[modId] != null) return
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                container.coverStore.ensure(client, baseUrl, modId, coverUrl)
            }
            if (file != null) covers = covers + (modId to file.path)
        }
    }

    // ============================== 已装状态 ==============================

    private fun installedIndex(): Map<String, Pair<String, Boolean>> {
        return try {
            // 走同一份加载器通道：市场看到的「已装」必须与模组页一致。
            container.loader.installedIndex()
        } catch (_: Exception) {
            // 没读到时按「未安装」显示即可
            emptyMap()
        }
    }

    private fun toListItem(
        summary: MarketModSummary,
        installed: Map<String, Pair<String, Boolean>>,
    ): MarketListItem {
        val entry = installed[summary.id.lowercase()]
        return MarketListItem(
            summary = summary,
            installedVersion = entry?.first ?: "",
            enabled = entry?.second ?: true,
            builtIn = summary.id.lowercase() in container.builtInModIds,
        )
    }

    companion object {
        const val PageSize = 24
        const val SortDownloads = "downloads"
        const val SortUpdated = "updated"
        const val SortName = "name"
    }
}
