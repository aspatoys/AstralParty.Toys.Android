package com.hiynet.aspatoys.data.updates

import com.hiynet.aspatoys.data.loader.BuiltinOverlay
import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import com.hiynet.aspatoys.data.loader.LoaderFs
import com.hiynet.aspatoys.data.settings.AppSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 更新 / 导入在写第一个文件之前先停游戏，而且停的是任务开始时的目标。 */
class LoaderPublisherTest {
    @get:Rule val temporary = TemporaryFolder()

    private val events = mutableListOf<String>()
    private val memory = InMemoryLoaderFs()
    private val fs = object : LoaderFs by memory {
        override fun writeText(path: String, text: String) { events += "write"; memory.writeText(path, text) }
        override fun copyIn(localFile: File, remotePath: String) { events += "write"; memory.copyIn(localFile, remotePath) }
        override fun move(from: String, to: String) { events += "write"; memory.move(from, to) }
        override fun delete(path: String) { events += "write"; memory.delete(path) }
        override fun makeDirectories(path: String) { events += "write"; memory.makeDirectories(path) }
    }

    private fun workspace(pkg: String) = AppSettings.Workspace(pkg, "/sdcard/Android/data/$pkg/files/CesiumLoader")
    private val started = workspace("com.feimo.astralparty")
    private val other = workspace("com.example.other")

    @Before
    fun seedInstalledLoaders() {
        for (target in listOf(started, other)) {
            memory.files["${target.loaderRootPath}/sdk/CesiumLoader.SDK.dll"] = "old".toByteArray()
        }
    }

    private fun pkg(): ManagedLoaderUpdate.Package {
        fun file(name: String) = temporary.newFile(name).apply { writeText("new") }
        return ManagedLoaderUpdate.Package(
            version = "9.9.9",
            files = mapOf(
                "sdk/CesiumLoader.SDK.dll" to file("sdk.dll"),
                "mods/ExampleMod/ExampleMod.dll" to file("mod.dll"),
            ),
            mods = listOf("ExampleMod"),
        )
    }

    private fun bootstrap() = temporary.newFile("bootstrap.dll").apply { writeText("boot") }

    private fun sdk(target: AppSettings.Workspace) =
        memory.files["${target.loaderRootPath}/sdk/CesiumLoader.SDK.dll"]?.toString(Charsets.UTF_8)

    private fun publisher(target: AppSettings.Workspace, stop: (String) -> Unit) =
        LoaderPublisher(target, fs, stopGame = stop, syncOverlay = { root, _ ->
            events += "overlay $root"
            BuiltinOverlay.Outcome(overlayDisabled = false, cleanedLegacyApi = false)
        })

    @Test
    fun stopsTheTargetCapturedAtStartBeforeTheFirstWrite() {
        var selected = started
        val publisher = publisher(selected) { events += "stop $it" }
        selected = other // 下载途中用户切换了目标

        publisher.publish(pkg(), bootstrap()) {}

        assertEquals("stop ${started.gamePackage}", events.first())
        assertEquals("只停一次，同步悬浮窗时不重复停", 1, events.count { it.startsWith("stop") })
        assertTrue(events.indexOf("write") > 0)
        assertEquals("overlay ${started.loaderRootPath}", events.single { it.startsWith("overlay") })
        assertEquals("new", sdk(started))
        assertEquals("old", sdk(selected))
    }

    @Test
    fun failingToStopIsLoggedAndDoesNotBlockTheUpdate() {
        val log = mutableListOf<String>()
        publisher(started) { error("shell 断开") }.publish(pkg(), bootstrap(), step = log::add)
        assertTrue(log.first().let { "没能自动关闭游戏" in it && "shell 断开" in it })
        assertEquals("new", sdk(started))
    }
}
