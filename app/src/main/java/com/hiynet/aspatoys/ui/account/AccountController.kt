package com.hiynet.aspatoys.ui.account

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.account.AccountCredentialSummary
import com.hiynet.aspatoys.data.account.AccountCredentials
import com.hiynet.aspatoys.data.account.AccountFriendEntry
import com.hiynet.aspatoys.data.account.AccountMatchPlayer
import com.hiynet.aspatoys.data.account.AccountMatchSummary
import com.hiynet.aspatoys.data.account.AccountOverview
import com.hiynet.aspatoys.data.account.AccountQueryException
import com.hiynet.aspatoys.data.account.AccountSession
import com.hiynet.aspatoys.data.account.PlayerLookupResult
import com.hiynet.aspatoys.data.account.ReplayAnalysisStage
import com.hiynet.aspatoys.data.account.ReplayAnalysisState
import com.hiynet.aspatoys.data.account.ReplaySummaryAnalyzer
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.Snackbars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * 「我的账号」控制器（复刻 Windows Toys 同款流程）：
 * - 免责门禁
 * - 检查 `AccountCredentialMod` 安装/启用状态与 `<loaderRoot>/usercredentials/<uid>/account.json`
 * - 直连游戏 TCP 服务器，展示概览/生涯/角色/好友/近期战绩/单局明细与按 UID 查玩家
 * - 异步从回放 CDN 前 1 MB 补齐近期战绩的地图 ID
 */
class AccountController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
) {
    private val settings = container.settings
    private val fs = ShizukuLoaderFs()
    private val replayStore = container.replaySummaryStore
    val catalog = container.accountCatalog

    enum class Tab(val label: String) {
        ROLES("角色"),
        FRIENDS("好友"),
        MATCHES("战绩"),
        LOOKUP("查玩家"),
    }

    var consentGranted by mutableStateOf(settings.myAccountConsentGranted)
        private set

    var credentialModInstalled by mutableStateOf(false)
        private set
    var credentialModEnabled by mutableStateOf(false)
        private set
    var credentialModVersion by mutableStateOf("")
        private set

    var scanning by mutableStateOf(false)
        private set
    var scanError by mutableStateOf<String?>(null)
        private set
    var credentials by mutableStateOf<List<AccountCredentialSummary>>(emptyList())
        private set
    var selectedUid by mutableStateOf<Long?>(null)
        private set

    var connecting by mutableStateOf(false)
        private set
    var connected by mutableStateOf(false)
        private set
    var statusError by mutableStateOf<String?>(null)
        private set
    var overview by mutableStateOf<AccountOverview?>(null)
        private set

    var activeTab by mutableStateOf(Tab.ROLES)

    // 角色页筛选
    var roleQuery by mutableStateOf("")
    var onlyPlayedRoles by mutableStateOf(false)

    // 好友页状态
    var friends by mutableStateOf<List<AccountFriendEntry>>(emptyList())
        private set
    var friendsLoading by mutableStateOf(false)
        private set
    var friendsError by mutableStateOf<String?>(null)
        private set
    var friendQuery by mutableStateOf("")
    var onlyOnlineFriends by mutableStateOf(false)
    private var lastFriendRefreshMs = 0L

    // 单局明细展开缓存（key = match.stableKey）
    var expandedMatchKey by mutableStateOf<String?>(null)
        private set
    var matchDetails by mutableStateOf<Map<String, List<AccountMatchPlayer>>>(emptyMap())
        private set
    var matchDetailLoadingKey by mutableStateOf<String?>(null)
        private set
    var matchDetailError by mutableStateOf<String?>(null)
        private set

    // 异步回放 MapId 与完整摘要缓存（replayId -> mapId / state）
    var replayMapIds by mutableStateOf<Map<String, Int>>(emptyMap())
        private set
    var replayAnalyses by mutableStateOf<Map<String, ReplayAnalysisState>>(emptyMap())
        private set

    // 按 UID 查玩家
    var lookupInput by mutableStateOf("")
    var lookupLoading by mutableStateOf(false)
        private set
    var lookupError by mutableStateOf<String?>(null)
        private set
    var lookupResult by mutableStateOf<PlayerLookupResult?>(null)
        private set

    @Volatile
    private var session: AccountSession? = null
    private var connectionJob: Job? = null
    private var matchesAnalysisJob: Job? = null
    private var lookupAnalysisJob: Job? = null
    private val retryJobs = mutableMapOf<String, Job>()

    val language: String get() = settings.language()

    /** 本机凭据目录路径（供教程展示，不含敏感内容）。 */
    val credentialDirectoryPath: String
        get() = "${container.workspace.loaderRootPath.trimEnd('/')}/${AccountCredentials.DirectoryName}"

    fun acceptConsent() {
        settings.myAccountConsentVersion = AppSettings.CurrentAccountConsentVersion
        consentGranted = true
        refreshEnvironment()
    }

    fun revokeConsent() {
        disconnect()
        settings.myAccountConsentVersion = 0
        consentGranted = false
    }

    fun onEnter() {
        if (!consentGranted) return
        refreshEnvironment()
    }

    fun refreshEnvironment() {
        if (scanning || connecting || !consentGranted) return
        scanning = true
        scanError = null
        scope.launch {
            try {
                val root = container.workspace.loaderRootPath
                val snapshot = withContext(Dispatchers.IO) {
                    catalog.ensureLoaded()
                    val ws = container.loader.scan()
                    val credMod = ws.entries.firstOrNull {
                        it.name.equals(AccountCredentials.CredentialModId, ignoreCase = true)
                    }
                    val list = if (fs.isAvailable()) {
                        AccountCredentials.listSummaries(fs, root)
                    } else {
                        emptyList()
                    }
                    Triple(credMod, list, fs.lastError)
                }
                if (!consentGranted) return@launch
                val (mod, list, fsErr) = snapshot
                credentialModInstalled = mod != null
                credentialModEnabled = mod?.enabled == true
                credentialModVersion = mod?.version.orEmpty()
                credentials = list
                scanError = if (!fs.isAvailable()) {
                    "连接 Shizuku 或 Root 后，才能读取游戏目录里的登录信息。"
                } else {
                    fsErr
                }
                val current = selectedUid
                if (connected && list.none { it.uid == current }) disconnect()
                selectedUid = when {
                    current != null && list.any { it.uid == current } -> current
                    else -> list.firstOrNull()?.uid
                }
            } catch (e: Exception) {
                scanError = e.message ?: "读取登录信息失败。"
            } finally {
                scanning = false
            }
        }
    }

    fun enableCredentialMod() {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val ws = container.loader.scan()
                    val entry = ws.entries.firstOrNull {
                        it.name.equals(AccountCredentials.CredentialModId, ignoreCase = true)
                    } ?: error("未找到 ${AccountCredentials.CredentialModId}")
                    if (!entry.enabled) {
                        container.loader.setEnabled(entry, true)
                    }
                }
                Snackbars.show("已启用。进一次游戏主界面，再回来刷新。")
                refreshEnvironment()
            } catch (e: Exception) {
                statusError = "启用模组失败：${e.message}"
            }
        }
    }

    fun selectUid(uid: Long) {
        if (selectedUid == uid) return
        if (connected) disconnect()
        selectedUid = uid
        statusError = null
    }

    fun deleteSelectedCredential() {
        if (scanning || connecting || !consentGranted) return
        val uid = selectedUid ?: return
        if (connected) disconnect()
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    AccountCredentials.delete(fs, container.workspace.loaderRootPath, uid)
                }
                Snackbars.show("已删除 UID $uid 的登录信息。")
                refreshEnvironment()
            } catch (e: Exception) {
                statusError = "删除失败：${e.message}"
            }
        }
    }

    fun connect() {
        val uid = selectedUid ?: run {
            statusError = "先选一个账号。"
            return
        }
        if (connecting || scanning || !consentGranted) return
        disconnect()
        connecting = true
        statusError = null
        connectionJob = scope.launch {
            var pending: AccountSession? = null
            try {
                val data = withContext(Dispatchers.IO) {
                    catalog.ensureLoaded()
                    val cred = AccountCredentials.read(fs, container.workspace.loaderRootPath, uid)
                    ensureActive()
                    val candidate = AccountSession(cred, catalog)
                    pending = candidate
                    candidate.connectAndFetchOverview()
                }
                if (!consentGranted || selectedUid != uid) return@launch
                session = pending
                pending = null
                overview = data
                connected = true
                friends = emptyList()
                friendsError = null
                expandedMatchKey = null
                matchDetails = emptyMap()
                loadFriends(force = true)
                seedCachedReplaySummaries(data.recentMatches)
                if (activeTab == Tab.MATCHES) {
                    startReplayAnalysis(data.region, data.recentMatches, forLookup = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: AccountQueryException) {
                statusError = e.message
                connected = false
            } catch (e: Exception) {
                statusError = "连接失败：${e.message ?: e.javaClass.simpleName}"
                connected = false
            } finally {
                pending?.let { candidate ->
                    withContext(NonCancellable + Dispatchers.IO) { runCatching { candidate.close() } }
                }
                connecting = false
            }
        }
    }

    fun disconnect() {
        connectionJob?.cancel()
        connectionJob = null
        matchesAnalysisJob?.cancel()
        matchesAnalysisJob = null
        lookupAnalysisJob?.cancel()
        lookupAnalysisJob = null
        retryJobs.values.forEach { it.cancel() }
        retryJobs.clear()
        val old = session
        session = null
        connected = false
        overview = null
        friends = emptyList()
        friendsError = null
        expandedMatchKey = null
        matchDetails = emptyMap()
        matchDetailError = null
        if (old != null) {
            // 外壳销毁时工作区作用域也会取消，关闭旧连接不能依赖其生命周期。
            Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext) { runCatching { old.close() } }
        }
    }

    fun loadFriends(force: Boolean = false) {
        val s = session ?: return
        if (friendsLoading) return
        val now = System.currentTimeMillis()
        if (!force && now - lastFriendRefreshMs < 3_000L) {
            Snackbars.show("刚刷新过，过几秒再试。")
            return
        }
        friendsLoading = true
        friendsError = null
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { s.fetchFriends() }
                friends = list
                lastFriendRefreshMs = System.currentTimeMillis()
            } catch (e: AccountQueryException) {
                handleSessionError(e) { friendsError = it }
            } catch (e: Exception) {
                friendsError = "拉取好友失败：${e.message}"
            } finally {
                friendsLoading = false
            }
        }
    }

    fun toggleMatchDetail(ownerUid: Long, match: AccountMatchSummary) {
        val key = match.stableKey
        if (expandedMatchKey == key) {
            expandedMatchKey = null
            matchDetailError = null
            return
        }
        expandedMatchKey = key
        matchDetailError = null
        if (key in matchDetails) return
        val s = session ?: return
        matchDetailLoadingKey = key
        scope.launch {
            try {
                val players = withContext(Dispatchers.IO) {
                    s.fetchFightRecord(ownerUid, match.index, match.isReplay)
                }
                matchDetails = matchDetails + (key to players)
            } catch (e: AccountQueryException) {
                handleSessionError(e) { matchDetailError = it }
            } catch (e: Exception) {
                matchDetailError = "拉取单局明细失败：${e.message}"
            } finally {
                if (matchDetailLoadingKey == key) matchDetailLoadingKey = null
            }
        }
    }

    fun lookupPlayer(uidText: String = lookupInput) {
        val targetUid = uidText.trim().toLongOrNull()
        if (targetUid == null || targetUid <= 0L) {
            lookupError = "UID 是一串数字"
            return
        }
        lookupInput = targetUid.toString()
        activeTab = Tab.LOOKUP
        val s = session ?: run {
            lookupError = "先连接自己的账号，才能查其他玩家。"
            return
        }
        if (lookupLoading) return
        lookupLoading = true
        lookupError = null
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { s.lookupPlayer(targetUid) }
                lookupResult = res
                overview?.region?.let { startReplayAnalysis(it, res.recentMatches, forLookup = true) }
            } catch (e: AccountQueryException) {
                handleSessionError(e) { lookupError = it }
            } catch (e: Exception) {
                lookupError = "查询玩家失败：${e.message}"
            } finally {
                lookupLoading = false
            }
        }
    }

    fun ensureMatchesAnalyzed() {
        val ov = overview ?: return
        startReplayAnalysis(ov.region, ov.recentMatches, forLookup = false)
    }

    fun cancelReplayAnalysis(forLookup: Boolean) {
        if (forLookup) {
            lookupAnalysisJob?.cancel()
            lookupAnalysisJob = null
        } else {
            matchesAnalysisJob?.cancel()
            matchesAnalysisJob = null
        }
        val list = if (forLookup) lookupResult?.recentMatches.orEmpty() else overview?.recentMatches.orEmpty()
        val ids = list.map { it.replayId.trim() }.filter { it.isNotEmpty() }.toSet()
        if (ids.isEmpty()) return
        val updated = replayAnalyses.toMutableMap()
        var changed = false
        for (id in ids) {
            if (updated[id] is ReplayAnalysisState.Running) {
                updated[id] = ReplayAnalysisState.Error("已取消解析")
                changed = true
            }
        }
        if (changed) replayAnalyses = updated
    }

    fun retryReplayAnalysis(replayId: String) {
        val clean = replayId.trim()
        if (!ReplaySummaryAnalyzer.isValidReplayId(clean)) return
        val region = overview?.region ?: "china"
        retryJobs[clean]?.cancel()
        replayAnalyses = replayAnalyses + (clean to ReplayAnalysisState.Running(ReplayAnalysisStage.DOWNLOADING))
        retryJobs[clean] = scope.launch {
            try {
                val summary = withContext(Dispatchers.IO) {
                    catalog.ensureLoaded()
                    replayStore.invalidate(clean)
                    replayStore.fetchAndAnalyze(clean, region, forceRefresh = true) { stage ->
                        scope.launch(Dispatchers.Main) {
                            if (replayAnalyses[clean] is ReplayAnalysisState.Running) {
                                replayAnalyses = replayAnalyses + (clean to ReplayAnalysisState.Running(stage))
                            }
                        }
                    }
                }
                replayAnalyses = replayAnalyses + (clean to ReplayAnalysisState.Done(summary))
                if (summary.mapId > 0) {
                    replayMapIds = replayMapIds + (clean to summary.mapId)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                replayAnalyses = replayAnalyses + (clean to ReplayAnalysisState.Error(e.message ?: "回放解析失败"))
            } finally {
                retryJobs.remove(clean)
            }
        }
    }

    private fun seedCachedReplaySummaries(matches: List<AccountMatchSummary>) {
        val validIds = matches.map { it.replayId.trim() }.filter { ReplaySummaryAnalyzer.isValidReplayId(it) }.distinct()
        if (validIds.isEmpty()) return
        scope.launch {
            val cached = withContext(Dispatchers.IO) {
                validIds.mapNotNull { id -> replayStore.getCached(id)?.let { id to it } }
            }
            if (cached.isEmpty()) return@launch
            val nextStates = replayAnalyses.toMutableMap()
            val nextMaps = replayMapIds.toMutableMap()
            for ((id, summary) in cached) {
                nextStates[id] = ReplayAnalysisState.Done(summary)
                if (summary.mapId > 0) nextMaps[id] = summary.mapId
            }
            replayAnalyses = nextStates
            replayMapIds = nextMaps
        }
    }

    private fun startReplayAnalysis(region: String, matches: List<AccountMatchSummary>, forLookup: Boolean) {
        val distinctIds = matches
            .map { it.replayId.trim() }
            .filter { ReplaySummaryAnalyzer.isValidReplayId(it) }
            .distinct()
            .take(MAX_AUTO_ANALYZE_MATCHES)
        if (distinctIds.isEmpty()) return

        val pendingIds = distinctIds.filter { id ->
            val current = replayAnalyses[id]
            current !is ReplayAnalysisState.Done && current !is ReplayAnalysisState.Running
        }
        if (pendingIds.isEmpty()) return

        if (forLookup) {
            lookupAnalysisJob?.cancel()
        } else if (matchesAnalysisJob?.isActive == true) {
            return
        }

        val initial = replayAnalyses.toMutableMap()
        for (id in pendingIds) {
            initial[id] = ReplayAnalysisState.Running(ReplayAnalysisStage.QUEUED)
        }
        replayAnalyses = initial

        val job = scope.launch {
            withContext(Dispatchers.IO) { catalog.ensureLoaded() }
            val semaphore = Semaphore(MAX_CONCURRENT_REPLAY_JOBS)
            coroutineScope {
                pendingIds.map { replayId ->
                    async(Dispatchers.IO) {
                        val cached = replayStore.getCached(replayId)
                        if (cached != null) {
                            withContext(Dispatchers.Main) {
                                replayAnalyses = replayAnalyses + (replayId to ReplayAnalysisState.Done(cached))
                                if (cached.mapId > 0) replayMapIds = replayMapIds + (replayId to cached.mapId)
                            }
                            return@async
                        }
                        semaphore.withPermit {
                            ensureActive()
                            try {
                                val summary = replayStore.fetchAndAnalyze(replayId, region) { stage ->
                                    scope.launch(Dispatchers.Main) {
                                        if (replayAnalyses[replayId] is ReplayAnalysisState.Running) {
                                            replayAnalyses = replayAnalyses + (replayId to ReplayAnalysisState.Running(stage))
                                        }
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    replayAnalyses = replayAnalyses + (replayId to ReplayAnalysisState.Done(summary))
                                    if (summary.mapId > 0) replayMapIds = replayMapIds + (replayId to summary.mapId)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (e: Exception) {
                                withContext(Dispatchers.Main) {
                                    replayAnalyses = replayAnalyses + (replayId to ReplayAnalysisState.Error(e.message ?: "回放解析失败"))
                                }
                            }
                        }
                    }
                }.awaitAll()
            }
        }
        if (forLookup) lookupAnalysisJob = job else matchesAnalysisJob = job
    }

    private companion object {
        private const val MAX_CONCURRENT_REPLAY_JOBS = 3
        private const val MAX_AUTO_ANALYZE_MATCHES = 15
    }

    private fun handleSessionError(e: AccountQueryException, onNonFatal: (String) -> Unit) {
        if (e.reason in setOf("server_kick", "disconnected", "io_error", "rpc_timeout")) {
            disconnect()
            statusError = e.message
        } else {
            onNonFatal(e.message)
        }
    }
}
