package com.hiynet.aspatoys.ui.mods

import com.hiynet.aspatoys.data.mods.ModEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ModToggleQueueTest {
    private fun mod(id: String, enabled: Boolean = true) = ModEntry(
        name = id,
        fileName = "$id.dll",
        directoryName = id,
        sizeBytes = 100L,
        modifiedEpochMs = 0L,
        enabled = enabled,
        disabledFolder = !enabled,
    )

    @Test
    fun rapidMultiModTogglesExecuteStrictlySeriallyAndSettleOnce() = runTest {
        val state = mutableMapOf("A" to true, "B" to true, "C" to false)
        var running = 0
        var maxConcurrency = 0
        val executed = mutableListOf<Pair<String, Boolean>>()
        val gates = mutableMapOf<Pair<String, Boolean>, CompletableDeferred<Unit>>()
        var settleCount = 0

        val queue = SerialModToggleCoordinator(
            scope = this,
            execute = { entry, target ->
                running++
                if (running > maxConcurrency) maxConcurrency = running
                executed += entry.name to target
                gates.getOrPut(entry.name to target) { CompletableDeferred() }.await()
                state[entry.name] = target
                running--
            },
            onSuccess = { _, _ -> },
            onFailure = { _, _, _ -> },
            onBusyChanged = {},
            onSettled = { settleCount++ },
            settleDelayMs = 300L,
        )

        val gateA = CompletableDeferred<Unit>().also { gates["A" to false] = it }
        val gateB = CompletableDeferred<Unit>().also { gates["B" to false] = it }
        val gateC = CompletableDeferred<Unit>().also { gates["C" to true] = it }

        queue.enqueue(mod("A", true), false)
        runCurrent()
        assertEquals(listOf("A" to false), executed)
        assertEquals(setOf("A"), queue.busyIds)

        // While A is in flight, toggle B and C rapidly.
        queue.enqueue(mod("B", true), false)
        queue.enqueue(mod("C", false), true)
        runCurrent()
        assertEquals(setOf("A", "B", "C"), queue.busyIds)
        assertEquals(1, executed.size) // B & C wait in queue

        gateA.complete(Unit)
        runCurrent()
        assertEquals(listOf("A" to false, "B" to false), executed)
        assertEquals(0, settleCount)

        gateB.complete(Unit)
        runCurrent()
        assertEquals(listOf("A" to false, "B" to false, "C" to true), executed)
        assertEquals(0, settleCount)

        gateC.complete(Unit)
        runCurrent()
        assertTrue(queue.busyIds.isEmpty())
        assertEquals(0, settleCount) // Debounced

        advanceTimeBy(300L)
        advanceUntilIdle()
        assertEquals(1, maxConcurrency)
        assertEquals(1, settleCount)
        assertEquals(mapOf("A" to false, "B" to false, "C" to true), state)
    }

    @Test
    fun rapidSameModTogglesCoalesceRedundantDiskOpAndPreserveFinalIntent() = runTest {
        val executed = mutableListOf<Boolean>()
        val succeeded = mutableListOf<Boolean>()
        val firstGate = CompletableDeferred<Unit>()

        val queue = SerialModToggleCoordinator(
            scope = this,
            execute = { _, target ->
                executed += target
                if (executed.size == 1) firstGate.await()
            },
            onSuccess = { _, target -> succeeded += target },
            onFailure = { _, _, _ -> },
            onBusyChanged = {},
            onSettled = {},
            settleDelayMs = 100L,
        )

        val a = mod("A", enabled = true)
        queue.enqueue(a, false)
        runCurrent()
        // While A -> false is running, user rapidly flips ON then back OFF.
        queue.enqueue(a.copy(disabledFolder = true), true)
        queue.enqueue(a.copy(disabledFolder = false), false)
        runCurrent()
        assertFalse(queue.hasQueued("A") && queue.targetOrInFlight("A") == true)
        assertEquals(false, queue.targetOrInFlight("A"))

        firstGate.complete(Unit)
        advanceUntilIdle()

        // First op already wrote false, coalesced final false skips redundant move.
        assertEquals(listOf(false), executed)
        assertEquals(listOf(false), succeeded)
    }

    @Test
    fun twoFailedTogglesRestoreTheLastConfirmedState() = runTest {
        val gate = CompletableDeferred<Unit>()
        val rollbacks = mutableListOf<Boolean>()
        val queue = SerialModToggleCoordinator(
            scope = this,
            execute = { _, _ -> gate.await(); error("disk busy") },
            onSuccess = { _, _ -> error("unexpected success") },
            onFailure = { entry, _, _ -> rollbacks += entry.enabled },
            onBusyChanged = {},
            onSettled = {},
        )
        queue.enqueue(mod("A", true), false)
        runCurrent()
        queue.enqueue(mod("A", false), true)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(true), rollbacks)
    }

    @Test
    fun failureRollsBackOnlyFailedModWhileKeepingSubsequentModSuccess() = runTest {
        val uiState = mutableMapOf("A" to true, "B" to true)
        val failures = mutableListOf<String>()

        val queue = SerialModToggleCoordinator(
            scope = this,
            execute = { entry, _ ->
                if (entry.name == "A") error("disk busy")
            },
            onSuccess = { entry, target -> uiState[entry.name] = target },
            onFailure = { entry, _, _ ->
                failures += entry.name
                uiState[entry.name] = entry.enabled
            },
            onBusyChanged = {},
            onSettled = {},
        )

        // Optimistic updates
        uiState["A"] = false
        queue.enqueue(mod("A", true), false)
        uiState["B"] = false
        queue.enqueue(mod("B", true), false)

        advanceUntilIdle()

        assertEquals(listOf("A"), failures)
        assertEquals(true, uiState["A"])   // Rolled back
        assertEquals(false, uiState["B"])  // Preserved
    }
}
