package com.hiynet.aspatoys.ui.profiles

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.BuildConfig
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.loader.LoaderRepo
import com.hiynet.aspatoys.data.profiles.ModProfile
import com.hiynet.aspatoys.data.profiles.ModProfileLibrary
import com.hiynet.aspatoys.data.profiles.ModProfileMod
import com.hiynet.aspatoys.data.profiles.ModProfilePackage
import com.hiynet.aspatoys.data.profiles.ModProfilePlan
import com.hiynet.aspatoys.data.profiles.ModProfileStore
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.mods.ModsController
import java.io.File
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 方案面板现在停在哪一步。 */
sealed interface ProfileStep {
    data object Library : ProfileStep

    /** 看切换会改什么；[plan] 为 null 时正在对比。 */
    data class Review(val profile: ModProfile, val plan: ModProfilePlan? = null) : ProfileStep

    /** 起名字：[renaming] 为 null 时是存一套新的。 */
    data class Naming(val renaming: String? = null) : ProfileStep
}

/**
 * 模组方案：把现在的开关和配置存下来，以后一键切回来。
 *
 * 方案存在应用自己的数据里，和 Win 版一样全局共用，卸载加载器不会跟着丢。
 */
class ModProfilesController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val mods: ModsController,
    private val repo: LoaderRepo = container.loader,
    private val store: ModProfileStore = ModProfileStore(File(container.context.filesDir, "state/mod-profiles.json")),
) {
    var library by mutableStateOf(ModProfileLibrary())
        private set

    /** 面板停在哪一步；null = 没打开。 */
    var step by mutableStateOf<ProfileStep?>(null)
        private set

    var working by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** 打开面板时停的那一步：从概览直接点某个方案进来的，按返回就关掉，不绕去列表。 */
    private var entry: ProfileStep? = null

    val active: ModProfile? get() = library.find(library.active)

    /** 正在用的方案，存下来之后又手动开关过模组。 */
    val activeChanged: Boolean get() = active?.matches(mods.installed) == false

    /** 有加载器、读得到模组时才能用方案。 */
    val available: Boolean get() = mods.loaderStatus?.let { it.shizukuGranted && it.loaderPayload } == true && mods.installed.isNotEmpty()

    init {
        scope.launch { library = withContext(Dispatchers.IO) { store.load() } }
    }

    fun open(at: ProfileStep = ProfileStep.Library) {
        error = null
        entry = at
        step = at
    }

    fun close() {
        if (working) return
        step = null
        error = null
    }

    fun back() {
        if (working) return
        error = null
        step = if (step == ProfileStep.Library || entry != ProfileStep.Library) null else ProfileStep.Library
    }

    /** 从列表点某一套：先对比出会改什么，确认后才动。[direct] 表示从概览直接点进来。 */
    fun review(profile: ModProfile, direct: Boolean = false) {
        val target = ProfileStep.Review(profile)
        error = null
        if (direct) entry = target
        step = target
        scope.launch {
            val plan = attempt("没有对比出来") { ModProfilePlan.of(profile, mods.installed, withContext(Dispatchers.IO) { repo.readConfigs() }) }
            if (step === target) step = target.copy(plan = plan)
        }
    }

    fun naming(renaming: String? = null) {
        error = null
        step = ProfileStep.Naming(renaming)
    }

    /** 把现在的状态存成新方案，或者覆盖已有的那一套。 */
    fun save(name: String, includeConfigs: Boolean, note: String = "") = work("没有存下来") {
        val saved = library.find(name)
        val profile = capture(name.trim(), includeConfigs).copy(note = saved?.note ?: note, createdAt = saved?.createdAt?.ifBlank { null } ?: now())
        update { it.put(profile).copy(active = profile.name) }
        step = null
        Snackbars.show(if (saved == null) "已存为「${profile.name}」" else "「${profile.name}」已更新成现在的状态")
    }

    fun rename(name: String, next: String) = work("没有改名") {
        update { it.rename(name, next.trim(), now()) }
        step = ProfileStep.Library
    }

    fun delete(profile: ModProfile) = work("没有删除") {
        val before = library
        update { it.remove(profile.name) }
        step = null
        Snackbars.show("已删除方案「${profile.name}」", actionLabel = "撤销") {
            // 只把删掉的那套放回原位，之后新存的不受影响。
            work("没有恢复") {
                update { now ->
                    if (now.find(profile.name) != null) now
                    else now.copy(
                        profiles = now.profiles.toMutableList().also { list -> list.add(before.profiles.indexOf(profile).coerceIn(0, list.size), profile) },
                        active = now.active.ifEmpty { before.active },
                    )
                }
            }
        }
    }

    /** 改名时检查：不合规则、或者和另一套重名。 */
    fun nameProblem(name: String, renaming: String?): String? = ModProfile.nameProblem(name)
        ?: "已经有一套叫「${name.trim()}」了。".takeIf { library.find(name) != null && !name.trim().equals(renaming, ignoreCase = true) }

    fun suggestedName(): String = library.freeName("方案 ${library.profiles.size + 1}")

    /** 切换到面板里正在看的那一套。 */
    fun apply(withConfigs: Boolean) {
        val plan = (step as? ProfileStep.Review)?.plan ?: return
        work("没有切换") {
            // 退回「切换前的状态」时没有对应的方案，不标成正在用。
            switchTo(if (withConfigs) plan else plan.copy(configs = emptyList()), activeAfter = library.find(plan.profile.name)?.name.orEmpty())
        }
    }

    private suspend fun switchTo(plan: ModProfilePlan, activeAfter: String, undoing: Boolean = false) {
        val changes = plan.enable.map { it to true } + plan.disable.map { it to false }
        // 退回时只需要还原动过的配置；没动过的不记，免得盖掉之后的修改。
        val rewritten = plan.configs.map { it.first.name.lowercase() }.toSet()
        val current = if (rewritten.isEmpty()) emptyMap() else withContext(Dispatchers.IO) { repo.readConfigs() }
        val before = ModProfile(
            name = PreviousName,
            createdAt = now(),
            updatedAt = now(),
            mods = mods.installed.map { entry -> ModProfileMod.of(entry, current[entry.name.lowercase()].takeIf { entry.name.lowercase() in rewritten }) },
        )
        val oldActive = library.active
        val failures = mods.applyChanges(changes, plan.configs) ?: error("还有别的操作在进行，等它结束再切换。")
        update { it.copy(active = if (failures.isEmpty()) activeAfter else it.active, previous = before) }
        if (failures.isNotEmpty()) {
            // 成功的那些已经改了，重新对比，面板里只剩还没改成的。
            (step as? ProfileStep.Review)?.let { step = it.copy(plan = ModProfilePlan.of(plan.profile, mods.installed, repoConfigs())) }
            error(failures.joinToString("\n", prefix = "有 ${failures.size} 处没有改成：\n") { "${it.entry.shownName}：${it.reason}" })
        }
        step = null
        if (undoing) Snackbars.show("已退回切换前的状态")
        else Snackbars.show("已切换到「${plan.profile.name}」，重启游戏后生效", actionLabel = "撤销") {
            work("没有退回") { switchTo(ModProfilePlan.of(before, mods.installed, repoConfigs()), activeAfter = oldActive, undoing = true) }
        }
    }

    private suspend fun repoConfigs() = withContext(Dispatchers.IO) { repo.readConfigs() }

    // ============================== 导入导出 ==============================

    fun fileName(profile: ModProfile): String = profile.name.replace(' ', '_') + "." + ModProfilePackage.Extension

    fun export(profile: ModProfile, target: Uri) = work("没有导出") {
        withContext(Dispatchers.IO) {
            val output = container.context.contentResolver.openOutputStream(target, "wt") ?: error("打不开选的位置。")
            output.use {
                ModProfilePackage.write(profile, mods.installed, container.builtInModIds, BuildConfig.VERSION_NAME, mods.installedSdkVersion, it)
            }
        }
        Snackbars.show("已导出「${profile.name}」，只含开关和配置，不含模组")
    }

    fun import(source: Uri) = work("没有导入") {
        val read = withContext(Dispatchers.IO) {
            val input = container.context.contentResolver.openInputStream(source) ?: error("打不开选的文件。")
            input.use(ModProfilePackage::read)
        }
        val name = library.freeName(ModProfile.cleanName(read.name, "导入的方案"))
        val profile = read.copy(name = name, updatedAt = now(), createdAt = read.createdAt.ifBlank { now() })
        update { it.put(profile) }
        // 导入只是存下来；直接接着看切换过去会改什么。
        review(profile)
    }

    // ============================== 内部 ==============================

    private suspend fun capture(name: String, includeConfigs: Boolean): ModProfile {
        check(mods.installed.isNotEmpty()) { "还没有读到模组。先在概览页授权并装好加载器。" }
        val configs = if (includeConfigs) repoConfigs() else emptyMap()
        return ModProfile(
            name = name,
            createdAt = now(),
            updatedAt = now(),
            includesConfigs = includeConfigs,
            mods = mods.installed.map { ModProfileMod.of(it, configs[it.name.lowercase()]) },
        )
    }

    private suspend fun update(change: (ModProfileLibrary) -> ModProfileLibrary) {
        val next = change(library)
        withContext(Dispatchers.IO) { store.save(next) }
        library = next
    }

    private fun work(what: String, block: suspend () -> Unit) {
        if (working) return
        working = true
        error = null
        scope.launch {
            try {
                attempt(what) { block() }
            } finally {
                working = false
            }
        }
    }

    /** 失败写进 [error]；面板没开着时改用底部提示。 */
    private suspend fun <T> attempt(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        val text = "$what：${failure.message ?: failure::class.java.simpleName}"
        if (step != null) error = text else Snackbars.show(text)
        null
    }

    private fun now(): String = Instant.now().toString()

    private companion object {
        const val PreviousName = "切换前的状态"
    }
}
