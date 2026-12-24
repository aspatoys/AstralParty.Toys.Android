package com.hiynet.aspatoys.ui.mods

import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.loader.LoaderRepo
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.mods.ModLayout
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.FakeAppContext
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 有未保存改动时的返回、重新读取与保存。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModConfigEditingTest {
    @get:Rule val temporary = TemporaryFolder()

    /** 可以让写入失败，或者卡在半路。 */
    private class ConfigFs(val memory: InMemoryLoaderFs = InMemoryLoaderFs()) : LoaderFs by memory {
        var failWrites = false
        var gate: CountDownLatch? = null
        override fun writeText(path: String, text: String) = write { memory.writeText(path, text) }
        override fun copyIn(localFile: File, remotePath: String) = write { memory.copyIn(localFile, remotePath) }
        private fun write(action: () -> Unit) {
            gate?.await(10, TimeUnit.SECONDS)
            check(!failWrites) { "磁盘满了" }
            action()
        }
    }

    private val fs = ConfigFs()
    private val entry = ModEntry(name = "FontMod", fileName = "FontMod.dll", directoryName = "FontMod", sizeBytes = 1, modifiedEpochMs = 0)

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun editing(block: suspend CoroutineScope.(ModsController, String) -> Unit) = runBlocking {
        val context = FakeAppContext(temporary.root)
        val root = temporary.root.resolve("loader").path
        val container = AppContainer(context, AppSettings(context), AppSettings.Workspace(AppSettings.GamePackage, root))
        val repo = LoaderRepo({ ModLayout(File(root)) }, temporary.root, fs)
        val path = repo.configPath("FontMod")
        fs.memory.files[path] = """{"size": 1}""".toByteArray()
        val controller = ModsController(container, this, context, repo)
        controller.openConfig(entry)
        until { controller.configEditor?.loading == false }
        block(controller, path)
        coroutineContext.cancelChildren()
    }

    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(5) }

    private fun saved(path: String) = fs.memory.files[path]?.toString(Charsets.UTF_8)

    @Test
    fun cleanConfigClosesWithoutAsking() = editing { mods, _ ->
        mods.requestCloseConfig()
        assertNull(mods.configPrompt)
        assertNull(mods.configEditor)
    }

    @Test
    fun dirtyConfigAsksAndKeepsTheTextWhenEditingContinues() = editing { mods, path ->
        mods.updateConfigText("""{"size": 2}""")
        mods.requestCloseConfig()
        assertEquals(ConfigPrompt.CLOSE, mods.configPrompt)
        mods.dismissConfigPrompt()
        assertNull(mods.configPrompt)
        assertEquals("""{"size": 2}""", mods.configEditor?.text)
        assertEquals("""{"size": 1}""", saved(path))
    }

    @Test
    fun discardingClosesWithoutWriting() = editing { mods, path ->
        mods.updateConfigText("""{"size": 2}""")
        mods.requestCloseConfig()
        mods.discardConfigChanges()
        assertNull(mods.configEditor)
        assertEquals("""{"size": 1}""", saved(path))
    }

    @Test
    fun savingFromThePromptClosesOnlyAfterTheWriteSucceeds() = editing { mods, path ->
        val gate = CountDownLatch(1).also { fs.gate = it }
        mods.updateConfigText("""{"size": 2}""")
        mods.requestCloseConfig()
        mods.saveAndCloseConfig()
        assertNull(mods.configPrompt)
        assertTrue(mods.configEditor!!.saving)
        // 保存途中再按返回、再点重新读取都不起作用。
        mods.requestCloseConfig()
        mods.requestReloadConfig()
        assertNull(mods.configPrompt)
        assertNotNull(mods.configEditor)
        gate.countDown()
        until { mods.configEditor == null }
        assertEquals("""{"size": 2}""", saved(path))
    }

    @Test
    fun invalidJsonStaysOnThePageWithTheText() = editing { mods, path ->
        mods.updateConfigText("{oops")
        mods.requestCloseConfig()
        mods.saveAndCloseConfig()
        val state = mods.configEditor!!
        assertEquals("{oops", state.text)
        assertTrue(state.dirty)
        assertFalse(state.saving)
        assertEquals("不是合法 JSON，没保存。", state.error)
        assertEquals("""{"size": 1}""", saved(path))
    }

    @Test
    fun failedWriteStaysOnThePageWithTheText() = editing { mods, path ->
        fs.failWrites = true
        mods.updateConfigText("""{"size": 2}""")
        mods.requestCloseConfig()
        mods.saveAndCloseConfig()
        until { mods.configEditor?.saving == false }
        val state = mods.configEditor!!
        assertEquals("""{"size": 2}""", state.text)
        assertTrue(state.dirty)
        assertTrue(state.error!!.startsWith("保存失败："))
        assertEquals("""{"size": 1}""", saved(path))
    }

    @Test
    fun textTypedDuringTheSaveIsNeitherLostNorStuck() = editing { mods, path ->
        val gate = CountDownLatch(1).also { fs.gate = it }
        mods.updateConfigText("""{"size": 2}""")
        mods.requestCloseConfig()
        mods.saveAndCloseConfig()
        mods.updateConfigText("""{"size": 3}""")
        gate.countDown()
        until { mods.configEditor?.saving == false }
        assertEquals("""{"size": 3}""", mods.configEditor?.text)
        assertTrue(mods.configEditor!!.dirty)
        assertEquals("""{"size": 2}""", saved(path))
    }

    @Test
    fun reloadingAsksFirstThenReadsTheFileAgain() = editing { mods, _ ->
        mods.updateConfigText("""{"size": 2}""")
        mods.requestReloadConfig()
        assertEquals(ConfigPrompt.RELOAD, mods.configPrompt)
        assertEquals("""{"size": 2}""", mods.configEditor?.text)
        mods.discardConfigChanges()
        until { mods.configEditor?.loading == false }
        assertEquals("""{"size": 1}""", mods.configEditor?.text)
        assertFalse(mods.configEditor!!.dirty)
    }
}
