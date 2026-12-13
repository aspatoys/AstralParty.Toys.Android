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
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.components.Snackbars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
    val catalog = container.accountCatalog

    enum class Tab(val label: String) {
        ROLES("角色"),
        FRIENDS("好友"),
        MATCHES("近期战绩"),
        LOOKUP("玩家查询"),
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

    // 异步回放 MapId 缓存（replayId -> mapId）
    var replayMapIds by mutableStateOf<Map<String, Int>>(emptyMap())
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
    private var mapLookupJob: Job? = null

    val language: String get() = settings.language()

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
                    "尚未获得 Shizuku / Root 授权，无法读取游戏加载器目录。"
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
                scanError = e.message ?: "扫描账号凭据失败"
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
                Snackbars.show("已启用「获取账号凭据」模组，请进入游戏主界面后返回刷新")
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
                Snackbars.show("已删除 UID $uid 的本地账号凭据")
                refreshEnvironment()
            } catch (e: Exception) {
                statusError = "删除凭据失败：${e.message}"
            }
        }
    }

    fun connect() {
        val uid = selectedUid ?: run {
            statusError = "请先选择一个账号凭据。"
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
                resolveReplayMaps(data.region, data.recentMatches)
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
        mapLookupJob?.cancel()
        mapLookupJob = null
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
            Snackbars.show("刷新过于频繁，请 3 秒后再试")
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
            lookupError = "请输入有效的数字 UID。"
            return
        }
        lookupInput = targetUid.toString()
        activeTab = Tab.LOOKUP
        val s = session ?: run {
            lookupError = "请先连接一个账号凭据后再查询其他玩家。"
            return
        }
        if (lookupLoading) return
        lookupLoading = true
        lookupError = null
        scope.launch {
            try {
                val res = withContext(Dispatchers.IO) { s.lookupPlayer(targetUid) }
                lookupResult = res
                overview?.region?.let { resolveReplayMaps(it, res.recentMatches) }
            } catch (e: AccountQueryException) {
                handleSessionError(e) { lookupError = it }
            } catch (e: Exception) {
                lookupError = "查询玩家失败：${e.message}"
            } finally {
                lookupLoading = false
            }
        }
    }

    private fun resolveReplayMaps(region: String, matches: List<AccountMatchSummary>) {
        val pending = matches
            .mapNotNull { it.replayId.takeIf { id -> id.isNotBlank() && id !in replayMapIds } }
            .distinct()
            .take(15)
        if (pending.isEmpty()) return
        mapLookupJob = scope.launch(Dispatchers.IO) {
            for (replayId in pending) {
                val mapId = AccountSession.fetchReplayMapId(region, replayId)
                if (mapId != null) {
                    withContext(Dispatchers.Main) {
                        replayMapIds = replayMapIds + (replayId to mapId)
                    }
                }
            }
        }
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
