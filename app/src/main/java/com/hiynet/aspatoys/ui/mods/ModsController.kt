package com.hiynet.aspatoys.ui.mods

import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.loader.ModChangeFailure
import com.hiynet.aspatoys.data.updates.Updates
import com.hiynet.aspatoys.installer.LoaderInstaller
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.loader.LoaderRepo
import com.hiynet.aspatoys.data.market.PackageCheckReport
import com.hiynet.aspatoys.data.mods.ConfigField
import com.hiynet.aspatoys.data.mods.ModConfigText
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.mods.ModIssue
import com.hiynet.aspatoys.data.mods.ModListFilter
import com.hiynet.aspatoys.data.mods.ModPackageException
import com.hiynet.aspatoys.data.mods.ModPackageInspector
import com.hiynet.aspatoys.data.mods.ModSort
import com.hiynet.aspatoys.data.settings.StorageAccess
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.components.Snackbars
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** 下载目录里的一个模组包。 */
data class DownloadedPackage(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val modifiedEpochMs: Long,
)

/** 会丢掉未保存配置的动作。 */
enum class ConfigPrompt { CLOSE, RELOAD }

/** 模组配置编辑器的状态。 */
data class ConfigEditorState(
    val entry: ModEntry,
    val modId: String,
    val title: String,
    val path: String,
    val loading: Boolean = true,
    /** 原始文本：保存时原样写回，注释与顺序都保留。 */
    val text: String = "",
    val fields: List<ConfigField> = emptyList(),
    val uneditable: List<String> = emptyList(),
    /** 文本编辑模式（表单改不了的东西在这里改）。 */
    val rawMode: Boolean = false,
    val error: String? = null,
    val saving: Boolean = false,
    /** 文本被改过、还没保存。 */
    val dirty: Boolean = false,
) {
    /** 模组当前是否停用（决定配置写在 mods 还是 disabled_mods 里）。 */
    val disabled: Boolean get() = entry.disabledFolder
    val editable: Boolean get() = fields.isNotEmpty() || rawMode
}

/**
 * 模组页状态：已装模组、下载目录里的模组包、单个包的检查与安装、单个模组的启停。
 *
 * 读写加载器全部经 [com.hiynet.aspatoys.data.loader.LoaderRepo]（设置改了就跟着变），
 * 页面自己不再判断「走 Shizuku 还是直读」。
 */
class ModsController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val context: Context,
    private val repo: LoaderRepo = container.loader,
) {
    private val settings = container.settings

    val loaderRootPath = container.workspace.loaderRootPath
    val gamePackage = container.workspace.gamePackage

    var downloadsPath by mutableStateOf(settings.downloadsDir.path)
        private set

    var installedSdkVersion by mutableStateOf<String?>(null)
        private set

    var installed by mutableStateOf<List<ModEntry>>(emptyList())
        private set

    var query by mutableStateOf("")
        private set

    var sortBy by mutableStateOf(ModSort.NAME)
        private set

    var sortAscending by mutableStateOf(ModSort.NAME.defaultAscending)
        private set

    val visibleInstalled: List<ModEntry>
        get() = ModListFilter.apply(
            installed.filterNot { it.name in pendingDeleteIds },
            query,
            sortBy,
            sortAscending,
        )

    fun updateQuery(value: String) {
        query = value
    }

    var focusUpdates by mutableStateOf(false)
        private set

    fun requestUpdates() {
        // 有未保存的编辑时保留草稿，退出配置页后再定位更新列表。
        if (configEditor?.dirty != true && configEditor?.saving != true) closeConfig()
        clearQuery()
        focusUpdates = true
    }

    fun consumeUpdatesFocus() { focusUpdates = false }

    fun clearQuery() {
        query = ""
    }

    fun selectSort(sort: ModSort) {
        if (sortBy == sort) {
            sortAscending = !sortAscending
        } else {
            sortBy = sort
            sortAscending = sort.defaultAscending
        }
    }

    var issues by mutableStateOf<List<ModIssue>>(emptyList())
        private set

    var packages by mutableStateOf<List<DownloadedPackage>>(emptyList())
        private set

    /** 正在做一次完整扫描（首屏或点「刷新」）。 */
    var scanning by mutableStateOf(false)
        private set

    var checking by mutableStateOf(false)
        private set

    var checkingName by mutableStateOf("")
        private set

    var report by mutableStateOf<PackageCheckReport?>(null)
        private set

    var message by mutableStateOf<String?>(null)
        private set

    /** 工具箱进程能否直接访问共享存储。 */
    var storageAccessGranted by mutableStateOf(StorageAccess.hasAccess(context))
        private set

    /** 加载器根目录的可读/可写状态。 */
    var loaderRootAccess by mutableStateOf<StorageAccess.Access?>(null)
        private set

    /** 这次扫描用的读取方式：`Shizuku` / `直读`。界面上直接显示，避免靠日志猜。 */
    var scanMode by mutableStateOf("")
        private set

    /** 扫描失败原因（含 Shizuku 命令失败的具体输出）。 */
    var scanError by mutableStateOf<String?>(null)
        private set

    private var queuedModIds by mutableStateOf<Set<String>>(emptySet())
    private var batchModIds by mutableStateOf<Set<String>>(emptySet())

    /** 正在执行或排队等待启停的模组名集合；按行显示各自状态徽章转圈。 */
    val busyModIds: Set<String> get() = if (batchModIds.isEmpty()) queuedModIds else queuedModIds + batchModIds

    private val toggleQueue = SerialModToggleCoordinator(
        scope = scope,
        execute = { targetEntry, enabled ->
            withContext(Dispatchers.IO) {
                if (settings.workspace != container.workspace) throw CancellationException("工作区已切换")
                repo.setEnabled(targetEntry, enabled)
            }
        },
        onSuccess = { targetEntry, enabled ->
            Snackbars.show(
                if (enabled) "${targetEntry.shownName} 已启用" else "${targetEntry.shownName} 已停用",
                actionLabel = "撤销",
                onAction = {
                    if (scope.isActive && targetEntry.name !in busyModIds && targetEntry.name !in pendingDeleteIds) {
                        installed.firstOrNull { it == targetEntry }?.let { setEnabled(it, !enabled) }
                    }
                },
            )
        },
        onFailure = { confirmed, _, failure ->
            installed = installed.map {
                if (it.name == confirmed.name) confirmed else it
            }
            val text = failure.message ?: failure::class.java.simpleName
            message = "切换状态失败：$text"
            Snackbars.show("切换失败：$text")
        },
        onBusyChanged = { queuedModIds = it },
        onSettled = {
            scanSafely()
            refreshStatus()
        },
    )

    /** 刚检查过的包：报告里可以直接装进加载器。 */
    var checkedPackage by mutableStateOf<File?>(null)
        private set

    var installing by mutableStateOf(false)
        private set

    /** 同一时间只跑一次扫描，避免两次结果互相覆盖。 */
    private var refreshJob: Job? = null

    /** 扫描序号；只有最新一次的结果才会写进界面。 */
    private var scanTicket = 0

    /** 上一次扫描对应的数据版本；市场装完模组后版本会变，再进这一页需要重扫。 */
    private var scannedVersion = -1

    var loaderStatus by mutableStateOf<LoaderInstaller.Status?>(null)
        private set
    var loaderBusy by mutableStateOf(false)
        private set
    private var statusJob: Job? = null

    private fun refreshStatus() {
        statusJob?.cancel()
        statusJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { synchronized(repo) { LoaderInstaller(context, gamePackage).status() } }
                    .getOrDefault(LoaderInstaller.Status(note = "状态读取失败"))
            }
            loaderStatus = result
        }
        Updates.get(context).refreshInstalled()
    }

    /** 列表项离屏或收起操作面板时，任务仍由工作区持有。 */
    fun runLoader(action: String, block: ((String) -> Unit) -> LoaderInstaller.Status) {
        if (loaderBusy || Updates.get(context).loaderBusy || busyModIds.isNotEmpty() ||
            pendingDeleteIds.isNotEmpty() || !scope.isActive
        ) return
        val operation = Operations.start(action) ?: return
        loaderBusy = true
        statusJob?.cancel()
        scope.launch {
            try {
                loaderStatus = withContext(Dispatchers.IO) {
                    synchronized(repo) { block { operation.log(it) } }
                }
                operation.succeed("已完成。完全退出并重新启动游戏后生效。")
            } catch (cancelled: CancellationException) {
                operation.fail("操作已中断，请重新检测加载器状态。")
                throw cancelled
            } catch (error: Exception) {
                operation.fail("没有完成：" + (error.message ?: error.toString()))
            } finally {
                loaderBusy = false
                if (isActive) reloadWorkspace()
            }
        }
    }

    /** 概览页与加载器页共用的注入流程；只重写缓存入口，不动 SDK、模组和配置。 */
    fun injectGame(targetLabel: String) = runLoader("注入游戏 → $targetLabel") { log ->
        LoaderInstaller(context, gamePackage).injectGame(log)
    }

    /** 随应用附带的悬浮窗版本；读出来之前是空的。 */
    var bundledOverlayVersion by mutableStateOf("")
        private set

    /** 已装的悬浮窗比随应用附带的旧：升级应用不会动游戏目录，要重装一次才会换新。 */
    val outdatedOverlay: ModEntry? get() = BuiltinOverlay.outdated(installed, bundledOverlayVersion)

    /** 安装或更新游戏内悬浮窗，保留启停状态和悬浮窗设置。会先关闭游戏。 */
    fun installOverlay(targetLabel: String) = runLoader("安装 / 更新悬浮窗 → $targetLabel") { log ->
        LoaderInstaller(context, gamePackage).installOverlay(log)
    }

    /** 进入页面时刷新加载器状态，只有清单失效时才重扫目录。 */
    fun onEnter() {
        if (bundledOverlayVersion.isEmpty()) scope.launch {
            bundledOverlayVersion = withContext(Dispatchers.IO) { runCatching { BuiltinOverlay(context).bundledVersion() }.getOrDefault("") }
        }
        if (scannedVersion != repo.version) refresh()
        else if (!loaderBusy) refreshStatus()
    }

    fun refresh() {
        if (refreshJob?.isActive == true || loaderBusy || batchModIds.isNotEmpty()) return
        refreshStatus()
        scanning = true
        refreshJob = scope.launch {
            try {
                scanSafely()
            } finally {
                if (isActive) scanning = false
            }
        }
    }

    private suspend fun scanSafely() {
        try {
            scanNow()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            scanError = "读取模组目录失败：${failure.message ?: failure::class.java.simpleName}"
            message = scanError
        }
    }

    /**
     * 扫一遍并把结果写进状态。启停之后也用这个对齐（此时不显示整页「刷新中」）。
     *
     * 每次扫描领一个号，只有**最新一次**的结果才会落地：一次扫描要跑几十条 shell 命令，
     * 连点两下开关时旧的那次会晚到，直接写进去就会把刚翻好的开关顶回去 —— 这正是
     * 「点了开关又自己弹回来」的来源。
     */
    private suspend fun scanNow() {
        val ticket = ++scanTicket
        val version = repo.version
        downloadsPath = container.settings.downloadsDir.path
        storageAccessGranted = StorageAccess.hasAccess(context)
        val loaderRoot = File(loaderRootPath)
        loaderRootAccess = withContext(Dispatchers.IO) { StorageAccess.describe(loaderRoot) }

        val snapshot = withContext(Dispatchers.IO) { repo.scan() }
        if (ticket != scanTicket) return

        // 若扫描期间仍有模组处于排队或搬移途中，保留乐观状态，防止旧快照把刚翻好的开关顶回去。
        installed = snapshot.entries.map { item ->
            val pending = toggleQueue.targetOrInFlight(item.name)
            if (pending != null) item.copy(enabled = pending, disabledFolder = !pending) else item
        }
        installedSdkVersion = snapshot.sdkVersion
        issues = snapshot.issues
        scanMode = if (snapshot.viaShizuku) ShizukuShell.modeName() else "直读（无提权）"
        scanError = snapshot.error
        val downloads = withContext(Dispatchers.IO) { listPackages() }
        if (ticket != scanTicket) return
        packages = downloads
        scannedVersion = version
    }

    /** 只重新检测存储权限与目录可读性（从系统设置授权回来后点一下）。 */
    fun refreshAccess() {
        scope.launch {
            storageAccessGranted = StorageAccess.hasAccess(context)
            loaderRootAccess = withContext(Dispatchers.IO) {
                StorageAccess.describe(File(loaderRootPath))
            }
            if (storageAccessGranted) refresh()
        }
    }

    fun reloadWorkspace() {
        if (!scope.isActive) return
        downloadsPath = settings.downloadsDir.path
        toggleQueue.cancelSettle()
        repo.invalidate()
        refreshJob?.cancel()
        refreshJob = null
        refresh()
    }

    /** 检查下载目录里的一个模组包。 */
    fun checkPackage(file: File) {
        if (checking) return
        checking = true
        checkingName = file.name
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { container.packageService().checkLocal(file) }
                report = result
                checkedPackage = file
            } catch (failure: Exception) {
                message = "检查失败：${failure.message}"
            } finally {
                checking = false
                checkingName = ""
            }
        }
    }

    /**
     * 检查用户从文件管理器选中的 ZIP：先复制到缓存目录（限定 1024 MB），再按本地包处理。
     * 用 SAF 的 content:// 而不是要求「所有文件访问权限」，避免为了检查一个包去申请全盘权限。
     */
    fun checkContentUri(uri: Uri) {
        if (checking) return
        checking = true
        checkingName = "选中的压缩包"
        scope.launch {
            try {
                val copied = withContext(Dispatchers.IO) { copyToCache(uri) }
                val result = withContext(Dispatchers.IO) { container.packageService().checkLocal(copied) }
                report = result
                checkedPackage = copied
            } catch (failure: ModPackageException) {
                message = failure.message
            } catch (failure: Exception) {
                message = "读取选中的文件失败：${failure.message}"
            } finally {
                checking = false
                checkingName = ""
            }
        }
    }

    fun deletePackage(file: File) {
        scope.launch {
            val deleted = withContext(Dispatchers.IO) { file.delete() }
            if (!deleted) {
                message = "删除失败：${file.name}"
                return@launch
            }
            packages = withContext(Dispatchers.IO) { listPackages() }
        }
    }

    fun dismissReport() {
        report = null
    }

    /** 把检查过的包解到加载器：`mods/<ModId>/`，并清掉上次清单里多的文件。 */
    fun installCheckedPackage() {
        val file = checkedPackage ?: run { message = "先检查一个模组包，再安装"; return }
        if (installing) return
        val name = report?.modName?.takeIf { it.isNotBlank() } ?: file.name
        // 进度和结果画在全局进度面板里；检查报告等面板关掉再弹出，失败时可以在报告里重试。
        val operation = Operations.start("安装「$name」") ?: return
        operation.status("正在写入加载器…")
        installing = true
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { repo.install(file) { line -> operation.log(line) } }
                val where = if (result.disabled) "disabled_mods" else "mods"
                operation.succeed(buildString {
                    append("已安装 ${result.modId} 到 $where：${result.files} 个文件")
                    if (result.removed > 0) append("，清理 ${result.removed} 个旧文件")
                    append("。完全重启游戏后生效。")
                })
                checkedPackage = null
                report = null
                refreshStatus()
                scanSafely()
            } catch (failure: Exception) {
                val reason = (failure.message ?: failure::class.java.simpleName).trimEnd('。', '.', ' ')
                operation.fail("安装到加载器失败：$reason。点「完成」后可以在检查报告里重试。")
            } finally {
                installing = false
            }
        }
    }

    /**
     * 启用/停用（串行队列 + 乐观更新）：
     *
     * 先把开关就地翻过去并作废旧的扫描票据，再由单协程串行搬移目录，避免快速连点多个模组或
     * 同一模组时发生 `mv` 与 `repo.scan()` 并发踩踏；全部完成后再统一校准一次。
     */
    fun setEnabled(entry: ModEntry, enabled: Boolean) {
        if (entry.name in pendingDeleteIds || loaderBusy || Operations.busy || batchModIds.isNotEmpty() || !scope.isActive) return
        val current = installed.firstOrNull { it.name == entry.name } ?: return
        if (current.enabled == enabled && !toggleQueue.hasQueued(entry.name)) return

        scanTicket++
        installed = installed.map {
            if (it.name == entry.name) it.copy(enabled = enabled, disabledFolder = !enabled) else it
        }
        toggleQueue.enqueue(current, enabled)
    }

    // ============================== 一次改多个 ==============================

    /** 现在能不能一次改多个模组。单个启停、删除倒计时和加载器操作都要先结束。 */
    val canChangeMany: Boolean
        get() = !loaderBusy && !Operations.busy && busyModIds.isEmpty() && pendingDeleteIds.isEmpty() && scope.isActive

    /**
     * 一次启停若干模组，再写入几份配置，最后重扫一遍。多选和套用方案都走这里。
     *
     * 单个失败不影响其余的。返回失败的那几个；现在不能改时返回 null，什么都没动。
     */
    internal suspend fun applyChanges(changes: List<Pair<ModEntry, Boolean>>, configs: List<Pair<ModEntry, String>> = emptyList()): List<ModChangeFailure>? {
        if (!canChangeMany) return null
        val target = changes.associate { (entry, enabled) -> entry.name to enabled }
        val before = installed
        scanTicket++
        batchModIds = target.keys + configs.map { it.first.name }
        installed = installed.map { entry -> target[entry.name]?.let { entry.copy(enabled = it, disabledFolder = !it) } ?: entry }
        try {
            val failures = withContext(Dispatchers.IO) {
                if (settings.workspace != container.workspace) throw CancellationException("工作区已切换")
                val stuck = repo.setEnabledAll(changes)
                val failed = stuck.map { it.entry.name }.toSet()
                stuck + configs.mapNotNull { (entry, text) ->
                    val disabled = target[entry.name]?.takeIf { entry.name !in failed }?.not() ?: entry.disabledFolder
                    runCatching { repo.writeConfig(entry.name, text, disabled) }.exceptionOrNull()
                        ?.let { ModChangeFailure(entry, "配置没有写入：${it.message ?: it::class.java.simpleName}") }
                }
            }
            return failures
        } catch (failure: Exception) {
            installed = before
            throw failure
        } finally {
            batchModIds = emptySet()
            if (scope.isActive) {
                scanSafely()
                refreshStatus()
            }
        }
    }

    /** 多选后的批量启停；已经是那个状态的跳过。 */
    fun setEnabledMany(entries: List<ModEntry>, enabled: Boolean) {
        val names = entries.map { it.name }.toSet()
        val changing = installed.filter { it.name in names && it.enabled != enabled }
        val verb = if (enabled) "启用" else "停用"
        if (changing.isEmpty()) {
            Snackbars.show("选中的模组都已经$verb")
            return
        }
        scope.launch {
            val failures = try {
                applyChanges(changing.map { it to enabled })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Snackbars.show("${verb}失败：${failure.message ?: failure::class.java.simpleName}")
                return@launch
            }
            if (failures == null) {
                Snackbars.show("请等待当前操作完成")
                return@launch
            }
            val failed = failures.map { it.entry.name }.toSet()
            val done = changing.filterNot { it.name in failed }.map { it.name }.toSet()
            if (failures.isNotEmpty()) message = failures.joinToString("\n", prefix = "有 ${failures.size} 个模组没有$verb：\n") { "${it.entry.shownName}：${it.reason}" }
            if (done.isNotEmpty()) Snackbars.show(
                "已$verb ${done.size} 个模组",
                actionLabel = "撤销",
                onAction = { setEnabledMany(installed.filter { it.name in done }, !enabled) },
            )
        }
    }

    /** 随应用附带的官方模组：由加载器更新，不在市场里。 */
    fun isBuiltIn(entry: ModEntry): Boolean = entry.name.lowercase() in container.builtInModIds

    fun clearMessage() {
        message = null
    }

    // ============================== 模组配置 ==============================

    /** 正在编辑配置的模组；null = 没开面板。 */
    var configEditor by mutableStateOf<ConfigEditorState?>(null)
        private set

    /** 正在删除的模组；非 null 时界面禁用删除按钮。 */
    var deletingModId by mutableStateOf<String?>(null)
        private set

    /** 已请求删除、等待撤销条结束或被撤销的模组 Id（demo-04 软删除离场）。 */
    var pendingDeleteIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 刚刚通过「撤销」回到列表的模组 Id，用于触发短促的恢复强调。 */
    var recentlyRestoredModId by mutableStateOf<String?>(null)
        private set

    /**
     * 原始文本的防抖校验任务。
     *
     * 整份配置（含四语言 `_comments`）每敲一个字解析一次既慢、又会让"不是合法 JSON"的提示
     * 闪个不停；停手 [CONFIG_PARSE_DEBOUNCE_MS] 之后再解析一次。
     */
    private var configTextJob: Job? = null

    /** 打开某个模组的配置面板。 */
    fun openConfig(entry: ModEntry) {
        if (entry.name in busyModIds || entry.name in pendingDeleteIds) {
            Snackbars.show("请等待模组操作完成")
            return
        }
        configTextJob?.cancel()
        val path = repo.configPath(entry.name, entry.disabledFolder)
        val loading = ConfigEditorState(
            entry = entry,
            modId = entry.name,
            title = entry.shownName,
            path = path,
            loading = true,
        )
        configEditor = loading
        scope.launch {
            val text = withContext(Dispatchers.IO) { repo.readConfig(entry.name, entry.disabledFolder) }
            val current = configEditor ?: return@launch
            if (current !== loading) return@launch
            if (text == null) {
                configEditor = current.copy(
                    loading = false,
                    error = "还没有配置文件。这个模组可能第一次运行游戏时才写出默认值；" +
                        "改不了就先启动一次游戏。",
                )
                return@launch
            }
            val parsed = withContext(Dispatchers.Default) {
                ModConfigText.parse(text, settings.language())
            }
            if (configEditor !== loading) return@launch
            configEditor = current.copy(
                loading = false,
                text = text,
                fields = parsed?.fields.orEmpty(),
                uneditable = parsed?.uneditable.orEmpty(),
                error = if (parsed == null) "配置不是合法 JSON，只能整段改文本。" else null,
                rawMode = parsed == null,
            )
        }
    }

    /** 有未保存的改动时，正在等用户确认的动作；null = 没有弹确认。 */
    var configPrompt by mutableStateOf<ConfigPrompt?>(null)
        private set

    /** 返回：没改动直接关，有改动先问。保存途中不响应，等结果出来再说。 */
    fun requestCloseConfig() = guardConfig(ConfigPrompt.CLOSE) { closeConfig() }

    /** 重新读取会用文件内容盖掉编辑中的文字，同样先问。 */
    fun requestReloadConfig() = guardConfig(ConfigPrompt.RELOAD) { openConfig(it.entry) }

    private fun guardConfig(prompt: ConfigPrompt, action: (ConfigEditorState) -> Unit) {
        val current = configEditor ?: return
        when {
            current.saving -> Unit
            current.dirty -> configPrompt = prompt
            else -> action(current)
        }
    }

    fun dismissConfigPrompt() {
        configPrompt = null
    }

    /** 确认丢掉改动，继续刚才的动作。 */
    fun discardConfigChanges() {
        val prompt = configPrompt ?: return
        configPrompt = null
        val current = configEditor ?: return
        if (current.saving) return
        when (prompt) {
            ConfigPrompt.CLOSE -> closeConfig()
            ConfigPrompt.RELOAD -> openConfig(current.entry)
        }
    }

    /** 确认里选「保存」：写成功才关闭，失败留在原页。 */
    fun saveAndCloseConfig() {
        configPrompt = null
        saveConfig(closeWhenSaved = true)
    }

    fun closeConfig() {
        configPrompt = null
        configTextJob?.cancel()
        configEditor = null
    }

    /** 从配置页删除正在看的模组。 */
    fun requestDeleteMod(entry: ModEntry) {
        if (configEditor?.entry != entry) {
            Snackbars.show("模组已变化，请重新打开配置")
            return
        }
        if (requestDeleteMods(listOf(entry))) closeConfig()
    }

    /** 只在当前工作区完整展示撤销条之后提交。离开工作区会取消等待。返回有没有开始。 */
    fun requestDeleteMods(entries: List<ModEntry>): Boolean {
        if (entries.isEmpty() || deletingModId != null || loaderBusy) return false
        if (entries.any { it.name in pendingDeleteIds || it.name in busyModIds }) return false
        if (entries.any { it !in installed }) {
            Snackbars.show("模组已变化，请重新选择")
            return false
        }
        val names = entries.map { it.name }.toSet()
        pendingDeleteIds = pendingDeleteIds + names
        scope.launch {
            try {
                val text = if (entries.size == 1) "已删除 ${entries.single().shownName}" else "已删除 ${entries.size} 个模组"
                if (Snackbars.awaitUndo(text) || settings.workspace != container.workspace || entries.any { it !in installed }) {
                    names.forEach(::undoDeleteMod)
                    return@launch
                }
                for (entry in entries) {
                    deletingModId = entry.name
                    val deleted = withContext(Dispatchers.IO) {
                        settings.workspace == container.workspace && repo.deleteMod(entry)
                    }
                    if (deleted) installed = installed.filterNot { it.name == entry.name }
                }
                refreshStatus()
                scanSafely()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Snackbars.show("删除失败：" + (failure.message ?: failure.toString()))
                scanSafely()
            } finally {
                pendingDeleteIds = pendingDeleteIds - names
                deletingModId = null
            }
        }
        return true
    }

    private fun undoDeleteMod(modId: String) {
        if (modId !in pendingDeleteIds) return
        pendingDeleteIds = pendingDeleteIds - modId
        recentlyRestoredModId = modId
        scope.launch {
            delay(750L)
            if (recentlyRestoredModId == modId) recentlyRestoredModId = null
        }
    }

    /** 文本编辑模式下的整段文本改动。 */
    fun updateConfigText(text: String) {
        val current = configEditor ?: return
        // 先落文本（输入框直接读它），解析与校验停手后再做。
        configEditor = current.copy(text = text, dirty = true)
        configTextJob?.cancel()
        configTextJob = scope.launch {
            delay(CONFIG_PARSE_DEBOUNCE_MS)
            val parsed = withContext(Dispatchers.Default) { ModConfigText.parse(text, settings.language()) }
            val live = configEditor ?: return@launch
            // 期间又改了或换了模组：这次结果作废。
            if (live.text != text || live.modId != current.modId) return@launch
            configEditor = live.copy(
                // 解析失败时保留上一次可用的字段，别让一个错字符把「表单模式」也锁掉。
                fields = parsed?.fields ?: live.fields,
                uneditable = parsed?.uneditable ?: live.uneditable,
                error = if (parsed == null) "现在不是合法 JSON，保存会被拒绝。" else null,
            )
        }
    }

    fun setConfigRawMode(raw: Boolean) {
        val current = configEditor ?: return
        configTextJob?.cancel()
        if (raw) {
            configEditor = current.copy(rawMode = true)
            return
        }
        // 回表单前必须按当前文本重新解析，否则表单显示的可能是防抖前那次编辑的旧值。
        val parsed = ModConfigText.parse(current.text, settings.language())
        configEditor = current.copy(
            rawMode = false,
            fields = parsed?.fields ?: current.fields,
            uneditable = parsed?.uneditable ?: current.uneditable,
            error = if (parsed == null) "现在不是合法 JSON，保存会被拒绝。" else null,
        )
    }

    /**
     * 表单里改一个字段：就地替换文本里的那个值，其余（注释、空行、键顺序）原样不动。
     */
    fun updateConfigField(field: ConfigField, newToken: String) {
        val current = configEditor ?: return
        if (newToken == field.token) return
        val patched = ModConfigText.patchValue(current.text, field.key, newToken)
        if (patched == null) {
            configEditor = current.copy(error = "改不动 ${field.key}：在文本里找不到它的值，请用文本编辑。")
            return
        }
        val parsed = ModConfigText.parse(patched, settings.language())
        configEditor = current.copy(
            text = patched,
            fields = parsed?.fields.orEmpty(),
            uneditable = parsed?.uneditable.orEmpty(),
            dirty = true,
            error = null,
        )
    }

    /** 保存到模组目录里的 `config.json`（停用模组写它当前所在的 `disabled_mods`）；加载器会热重载。 */
    fun saveConfig() = saveConfig(closeWhenSaved = false)

    private fun saveConfig(closeWhenSaved: Boolean) {
        val current = configEditor ?: return
        if (current.saving) return
        if (current.modId in busyModIds || current.modId in pendingDeleteIds) {
            Snackbars.show("请等待模组操作完成")
            return
        }
        // 保存时自己会校验，别让防抖任务稍后再把旧结论盖回来。
        configTextJob?.cancel()
        if (ModConfigText.parse(current.text, settings.language()) == null) {
            configEditor = current.copy(error = "不是合法 JSON，没保存。")
            // 从返回确认里保存时，页面可能正滚在下面，看不到顶部的错误条。
            if (closeWhenSaved) Snackbars.show("不是合法 JSON，没保存。")
            return
        }
        val saving = current.copy(saving = true)
        configEditor = saving
        scope.launch {
            try {
                withContext(Dispatchers.IO) { repo.writeConfig(current.modId, current.text, current.disabled) }
                if (configEditor === saving) {
                    if (closeWhenSaved) closeConfig()
                    else configEditor = saving.copy(saving = false, dirty = false, error = null)
                } else {
                    releaseSaving(current.modId)
                }
                Snackbars.show("${current.title} 配置已保存")
            } catch (failure: Exception) {
                val text = "保存失败：${failure.message ?: failure::class.java.simpleName}"
                if (configEditor === saving) configEditor = saving.copy(saving = false, error = text)
                else releaseSaving(current.modId)
                Snackbars.show(text)
            }
        }
    }

    /** 保存途中又改了字：新文字仍算未保存，只解除「保存中」，否则再也存不了、也退不出去。 */
    private fun releaseSaving(modId: String) {
        configEditor = configEditor?.let { if (it.modId == modId && it.saving) it.copy(saving = false) else it }
    }

    private fun listPackages(): List<DownloadedPackage> {
        val dir = settings.downloadsDir
        val files = dir.listFiles { file -> file.isFile && file.extension.equals("zip", ignoreCase = true) }
            ?: return emptyList()
        return files.sortedByDescending { it.lastModified() }.map { file ->
            DownloadedPackage(
                file = file,
                name = file.name,
                sizeBytes = file.length(),
                modifiedEpochMs = file.lastModified(),
            )
        }
    }

    private fun copyToCache(uri: Uri): File {
        val name = displayName(uri) ?: "picked-${System.currentTimeMillis()}.zip"
        val safeName = name.map { char ->
            if (char.isLetterOrDigit() || char == '-' || char == '_' || char == '.') char else '_'
        }.joinToString("")
        val targetDir = File(context.cacheDir, "picked").apply { mkdirs() }
        val target = File(targetDir, safeName.ifBlank { "picked.zip" })
        val resolver = context.contentResolver
        val input = resolver.openInputStream(uri) ?: throw ModPackageException("无法打开选中的文件。")
        input.use { source ->
            target.outputStream().use { sink ->
                val buffer = ByteArray(128 * 1024)
                var total = 0L
                while (true) {
                    val read = source.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_PICKED_BYTES) {
                        target.delete()
                        throw ModPackageException(
                            "选中的压缩包超过 ${MAX_PICKED_BYTES / 1024 / 1024} MB，已中止。",
                        )
                    }
                    sink.write(buffer, 0, read)
                }
            }
        }
        return target
    }

    private fun displayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        /** 从文件管理器选包时的复制上限，与模组包本身的上限一致。 */
        const val MAX_PICKED_BYTES = ModPackageInspector.MaxPackageFileBytes

        /** 原始 JSON 停止输入多久之后才解析校验。 */
        private const val CONFIG_PARSE_DEBOUNCE_MS = 300L
    }
}
