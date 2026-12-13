package com.hiynet.aspatoys.ui.components

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SnackbarsTest {
    @Test
    fun replacementCannotCommitDeleteAndLeavingWorkspaceCancelsIt() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val pending = async { Snackbars.awaitUndo("删除 A") }
            runCurrent()
            Snackbars.show("已切换")
            runCurrent()
            assertEquals("删除 A", Snackbars.host.currentSnackbarData?.visuals?.message)
            pending.cancelAndJoin()
            advanceTimeBy(4_000)
            assertEquals(true, pending.isCancelled)
            val next = async { Snackbars.awaitUndo("删除 B") }
            runCurrent()
            checkNotNull(Snackbars.host.currentSnackbarData).performAction()
            assertEquals(true, next.await())
            val timeout = async { Snackbars.awaitUndo("删除 C") }
            advanceTimeBy(4_000)
            assertEquals(false, timeout.await())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun onlyExplicitUndoInvokesTheAction() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            var actions = 0
            Snackbars.show("切换", "撤销") { actions++ }
            runCurrent()
            advanceTimeBy(4_000)
            assertEquals(0, actions)
            Snackbars.show("切换", "撤销") { actions++ }
            runCurrent()
            checkNotNull(Snackbars.host.currentSnackbarData).performAction()
            runCurrent()
            assertEquals(1, actions)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
