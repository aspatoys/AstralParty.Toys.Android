package com.hiynet.aspatoys.ui.mods

import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.loader.LoaderRepo
import com.hiynet.aspatoys.data.loader.ModMove
import com.hiynet.aspatoys.data.mods.ModLayout
import com.hiynet.aspatoys.data.profiles.ModProfileStore
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.FakeAppContext
import com.hiynet.aspatoys.ui.profiles.ModProfilesController
import com.hiynet.aspatoys.ui.profiles.ProfileStep
import java.io.File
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 批量启停、存方案、切换和退回，文件都落在内存版加载器目录里。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModBatchChangeTest {
    @get:Rule val temporary = TemporaryFolder()

    /** 批量搬移照真实现的规矩做；[stuck] 里的模组怎么都搬不动。 */
    private class BatchFs(val memory: InMemoryLoaderFs = InMemoryLoaderFs()) : LoaderFs by memory {
        val stuck = mutableSetOf<String>()
        var batches = 0
        // 在 Windows 上跑测试时，布局给出的是反斜杠路径。
        private fun p(path: String) = path.replace('\\', '/')
        override fun exists(path: String) = memory.exists(p(path))
        override fun readText(path: String) = memory.readText(p(path))
        override fun readBytes(path: String) = memory.readBytes(p(path))
        override fun writeText(path: String, text: String) = memory.writeText(p(path), text)
        override fun fileSize(path: String) = memory.fileSize(p(path))
        override fun fileStats(path: String) = memory.fileSize(p(path)) to 0L
        override fun listFiles(path: String) = memory.listFiles(p(path))
        override fun listDirectories(path: String) = memory.listDirectories(p(path))
        override fun makeDirectories(path: String) = memory.makeDirectories(p(path))
        override fun delete(path: String) = memory.delete(p(path))
        override fun scanSubdirectories(dir: String, fileName: String) = memory.scanSubdirectories(p(dir), fileName)
        override fun move(from: String, to: String) {
            check(stuck.none { p(from).endsWith("/$it") }) { "目录被占用" }
            memory.move(p(from), p(to))
        }
        override fun moveMods(root: String, moves: List<ModMove>): Set<String> {
            batches++
            val root = p(root)
            return moves.filter { it.folder !in stuck }.onEach { move ->
                val (from, to) = if (move.enable) "disabled_mods" to "mods" else "mods" to "disabled_mods"
                memory.move("$root/$from/${move.folder}", "$root/$to/${move.folder}")
            }.map { it.folder }.toSet()
        }
    }

    private val fs = BatchFs()
    private lateinit var root: String

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun put(name: String, enabled: Boolean, config: String? = null) {
        val dir = "$root/${if (enabled) "mods" else "disabled_mods"}/$name"
        fs.memory.writeText("$dir/$name.dll", "dll")
        config?.let { fs.memory.writeText("$dir/config.json", it) }
    }

    private fun text(path: String) = fs.memory.readText("$root/$path")
    private suspend fun until(condition: () -> Boolean) = withTimeout(10_000) { while (!condition()) delay(5) }

    private fun session(block: suspend CoroutineScope.(ModsController, ModProfilesController, ModProfileStore) -> Unit) = runBlocking {
        val context = FakeAppContext(temporary.root)
        root = File(temporary.root, "loader").absolutePath.replace('\\', '/')
        put("A", true, "{\"a\": 1}"); put("B", true, "{\"b\": 1}"); put("C", false)
        // 写入前会核对工作区没有切换过，所以设置里的目录要和容器一致。
        val settings = AppSettings(context).apply { loaderRootPath = root }
        val container = AppContainer(context, settings)
        val repo = LoaderRepo({ ModLayout(File(root)) }, temporary.root, fs)
        val mods = ModsController(container, this, context, repo)
        val store = ModProfileStore(temporary.root.resolve("state/profiles.json"))
        val profiles = ModProfilesController(container, this, mods, repo, store)
        mods.refresh()
        until { mods.installed.size == 3 && !mods.scanning }
        block(mods, profiles, store)
        coroutineContext.cancelChildren()
    }

    private fun ModsController.states() = installed.associate { it.name to it.enabled }

    @Test
    fun severalModsSwitchInOneBatch() = session { mods, _, _ ->
        mods.setEnabledMany(mods.installed, false)
        until { mods.busyModIds.isEmpty() && mods.states().values.none { it } }
        assertEquals(1, fs.batches)
        assertEquals("{\"a\": 1}", text("disabled_mods/A/config.json"))
        assertNull(mods.message)
        // 已经都停用了：不再动文件。
        mods.setEnabledMany(mods.installed, false)
        assertEquals(1, fs.batches)
    }

    @Test
    fun oneStuckModDoesNotStopTheOthersAndIsNamed() = session { mods, _, _ ->
        fs.stuck += "A"
        mods.setEnabledMany(mods.installed, false)
        // 提示文字在重扫之后才写，只等开关状态会偶尔早一步。
        until { mods.busyModIds.isEmpty() && mods.message != null }
        assertEquals(mapOf("A" to true, "B" to false, "C" to false), mods.states())
        assertTrue(mods.message.orEmpty().contains("A：目录被占用"))
    }

    @Test
    fun switchingRestoresStatesAndConfigsAndCanBeUndone() = session { mods, profiles, store ->
        until { profiles.step == null }
        profiles.save("日常", includeConfigs = true)
        until { profiles.library.active == "日常" && !profiles.working }

        // 之后换了一套开关，也改了 B 的配置。
        mods.setEnabledMany(mods.installed.filter { it.name == "A" }, false)
        until { mods.busyModIds.isEmpty() && mods.states()["A"] == false }
        fs.memory.writeText("$root/mods/B/config.json", "{\"b\": 2}")
        fs.memory.writeText("$root/disabled_mods/A/config.json", "{\"a\": 9}")
        assertTrue(profiles.activeChanged)

        profiles.review(profiles.library.profiles.single())
        until { (profiles.step as? ProfileStep.Review)?.plan != null }
        val plan = (profiles.step as ProfileStep.Review).plan!!
        assertEquals(listOf("A"), plan.enable.map { it.name })
        assertEquals(setOf("A", "B"), plan.configs.map { it.first.name }.toSet())
        profiles.apply(withConfigs = true)
        until { profiles.step == null && !profiles.working }
        assertEquals(mapOf("A" to true, "B" to true, "C" to false), mods.states())
        assertEquals("{\"a\": 1}", text("mods/A/config.json"))
        assertEquals("{\"b\": 1}", text("mods/B/config.json"))
        assertFalse(profiles.activeChanged)

        // 退回：开关和被改写的配置都回到切换前。
        val previous = store.load().previous!!
        profiles.review(previous)
        until { (profiles.step as? ProfileStep.Review)?.plan != null }
        profiles.apply(withConfigs = true)
        until { profiles.step == null && !profiles.working }
        assertEquals(false, mods.states()["A"])
        assertEquals("{\"a\": 9}", text("disabled_mods/A/config.json"))
        assertEquals("{\"b\": 2}", text("mods/B/config.json"))
        assertEquals("", profiles.library.active)
    }

    @Test
    fun aPartlyFailedSwitchSaysWhatIsLeft() = session { mods, profiles, _ ->
        profiles.save("全开关", includeConfigs = false)
        until { profiles.library.profiles.size == 1 && !profiles.working }
        mods.setEnabledMany(mods.installed.filter { it.enabled }, false)
        until { mods.busyModIds.isEmpty() && mods.states().values.none { it } }
        fs.stuck += "A"
        profiles.review(profiles.library.profiles.single())
        until { (profiles.step as? ProfileStep.Review)?.plan != null }
        assertTrue((profiles.step as ProfileStep.Review).plan!!.configs.isEmpty())
        profiles.apply(withConfigs = true)
        until { !profiles.working }
        assertTrue(profiles.error.orEmpty().contains("A：目录被占用"))
        // 面板留在原地，只剩没改成的那个。
        assertEquals(listOf("A"), (profiles.step as ProfileStep.Review).plan!!.enable.map { it.name })
        assertEquals(true, mods.states()["B"])
    }
}
