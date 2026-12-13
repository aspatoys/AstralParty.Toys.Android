package com.hiynet.aspatoys.ui.mods

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import com.hiynet.aspatoys.data.mods.ModEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 串行化模组启停调度器：
 * - 同一时间最多只运行一条磁盘搬移任务，彻底避免多模组并发 `mv` / `chown` 与 `repo.scan()` 相互踩踏；
 * - 同一模组在等待或执行期间被反复连点时，按最新目标合并意图，并与刚落盘状态一致时跳过冗余搬移；
 * - 所有排队操作排空并防抖 [settleDelayMs] 后再统一回调 [onSettled] 对齐磁盘清单。
 */
internal class SerialModToggleCoordinator(
    private val scope: CoroutineScope,
    private val execute: suspend (ModEntry, Boolean) -> Unit,
    private val onSuccess: (ModEntry, Boolean) -> Unit,
    private val onFailure: (ModEntry, Boolean, Throwable) -> Unit,
    private val onBusyChanged: (Set<String>) -> Unit,
    private val onSettled: suspend () -> Unit,
    private val settleDelayMs: Long = 300L,
) {
    private val desiredEnabled = LinkedHashMap<String, Boolean>()
    // 保留最后一次确认落盘的记录，不能拿 UI 的乐观值回滚。
    private val confirmedEntries = mutableMapOf<String, ModEntry>()
    private var inFlightModId: String? = null
    private var inFlightTarget: Boolean = false
    private var workerJob: Job? = null
    private var settleJob: Job? = null

    val busyIds: Set<String>
        get() = buildSet {
            inFlightModId?.let(::add)
            addAll(desiredEnabled.keys)
        }

    fun targetOrInFlight(modId: String): Boolean? = when {
        modId in desiredEnabled -> desiredEnabled[modId]
        inFlightModId == modId -> inFlightTarget
        else -> null
    }

    fun hasQueued(modId: String): Boolean = modId in desiredEnabled

    fun enqueue(entry: ModEntry, targetEnabled: Boolean) {
        settleJob?.cancel()
        settleJob = null
        desiredEnabled[entry.name] = targetEnabled
        confirmedEntries.putIfAbsent(entry.name, entry)
        onBusyChanged(busyIds)
        ensureWorker()
    }

    fun cancelSettle() {
        settleJob?.cancel()
        settleJob = null
    }

    private fun ensureWorker() {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch {
            while (desiredEnabled.isNotEmpty()) {
                val first = desiredEnabled.entries.first()
                val modId = first.key
                val targetEnabled = first.value
                desiredEnabled.remove(modId)
                val entry = confirmedEntries.getValue(modId)
                inFlightModId = modId
                inFlightTarget = targetEnabled
                onBusyChanged(busyIds)
                try {
                    ensureActive()
                    execute(entry, targetEnabled)
                    confirmedEntries[modId] = entry.copy(enabled = targetEnabled, disabledFolder = !targetEnabled)
                    if (desiredEnabled[modId] == targetEnabled) {
                        desiredEnabled.remove(modId)
                    }
                    if (modId !in desiredEnabled && entry.enabled != targetEnabled) {
                        onSuccess(confirmedEntries.getValue(modId), targetEnabled)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    if (modId !in desiredEnabled) {
                        onFailure(entry, targetEnabled, failure)
                    }
                } finally {
                    if (modId !in desiredEnabled) confirmedEntries.remove(modId)
                    inFlightModId = null
                    onBusyChanged(busyIds)
                }
            }
            if (desiredEnabled.isEmpty() && inFlightModId == null) {
                settleJob?.cancel()
                settleJob = scope.launch {
                    delay(settleDelayMs)
                    if (desiredEnabled.isEmpty() && inFlightModId == null) {
                        onSettled()
                    }
                }
            }
        }
    }
}
