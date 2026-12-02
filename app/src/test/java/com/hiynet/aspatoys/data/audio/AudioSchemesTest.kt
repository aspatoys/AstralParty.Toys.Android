package com.hiynet.aspatoys.data.audio

import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.flag
import com.hiynet.aspatoys.data.custom.text
import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class AudioSchemesTest {
    private val root = "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader"
    private val temp: File = Files.createTempDirectory("audio-test").toFile()

    private fun fs() = InMemoryLoaderFs().apply {
        files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1)
        files["$root/mods/AudioSkinMod/AudioSkinMod.dll"] = byteArrayOf(1)
        files["$root/mods/AudioSkinMod/AudioSkinMod.json"] = """{"id":"AudioSkinMod","version":"1.1.0"}""".toByteArray()
        files["$root/mods/AudioSkinMod/config.json"] = """
            {
              // 总开关
              "enabled": false,
              "activeScheme": "default",
              "sfxVolume": 1.0,
              "_comments": { "activeScheme": { "zh-Hans": "说明" } }
            }
        """.trimIndent().toByteArray()
        files.keys.toList().forEach { makeDirectories(it.substringBeforeLast('/')) }
    }

    private fun wav(name: String = "a.wav"): File = File(temp, name).apply {
        writeBytes(WavTranscoder.header(4, 44100, 1) + byteArrayOf(0, 0, 0, 0))
    }

    @Test
    fun profilesCreateDefaultAndReadSettings() {
        val fs = fs()
        val repo = AudioSchemes(fs, temp)
        val profiles = repo.profiles(root)
        assertEquals(listOf("default"), profiles.map { it.id })
        assertTrue(profiles.single().active)
        val settings = repo.settings(root)
        assertFalse(settings.enabled)
        assertTrue(settings.mod.installed && settings.mod.enabled)
        assertEquals("1.1.0", settings.mod.version)
    }

    @Test
    fun setActivePatchesConfigAndKeepsComments() {
        val fs = fs()
        val repo = AudioSchemes(fs, temp)
        repo.create(root, "mine", "我的音效", "me", "")
        repo.setActive(root, "mine")
        val text = fs.readText("$root/mods/AudioSkinMod/config.json")!!
        assertTrue(text.contains("// 总开关"))
        assertTrue(text.contains("_comments"))
        val config = CustomJson.parse(text)!!
        assertEquals("mine", config.text("activeScheme"))
        assertTrue(config.flag("enabled", false))
    }

    @Test
    fun replaceMuteRevertKeepManifestAndFilesConsistent() {
        val fs = fs()
        val repo = AudioSchemes(fs, temp)
        repo.create(root, "mine", "我的音效", "", "")
        repo.replace(root, "mine", 1, "UI_Common_Click01", wav(), "click.mp3", 0.8f)
        var scheme = repo.load(root, "mine")
        val rule = scheme.rules.single()
        assertEquals("replace", rule.action)
        assertEquals("1_click.wav", rule.file)
        assertNotNull(fs.files["$root/audio-schemes/mine/1_click.wav"])
        // Win 版写法：PascalCase。
        assertTrue(fs.readText("$root/audio-schemes/mine/audio-scheme.json")!!.contains("\"ConfigId\": 1"))

        repo.setMute(root, "mine", 1, "UI_Common_Click01", true)
        scheme = repo.load(root, "mine")
        assertEquals("mute", scheme.rules.single().action)
        assertNull("被静音规则替代的音频应删除", fs.files["$root/audio-schemes/mine/1_click.wav"])

        repo.revert(root, "mine", 1, "")
        assertTrue(repo.load(root, "mine").rules.isEmpty())
    }

    @Test
    fun defaultSchemeIsReadOnly() {
        val repo = AudioSchemes(fs(), temp)
        repo.profiles(root)
        val error = runCatching { repo.replace(root, "default", 1, "x", wav(), "x.wav", 1f) }.exceptionOrNull()
        assertNotNull(error)
    }

    @Test
    fun exportThenImportRoundTripsAndRenamesOnConflict() {
        val fs = fs()
        val repo = AudioSchemes(fs, temp)
        repo.create(root, "mine", "我的音效", "me", "desc")
        repo.replace(root, "mine", 5, "BGM_Login", wav(), "bgm.ogg", 1f)
        val zip = File(temp, "mine.zip")
        repo.exportZip(root, "mine", zip)
        ZipFile(zip).use { assertEquals(setOf("audio-scheme.json", "5_bgm.wav"), it.entries().toList().map { e -> e.name }.toSet()) }

        val id = repo.importZip(root, zip, "mine.zip")
        assertEquals("mine_1", id)
        val imported = repo.load(root, id)
        assertEquals("我的音效", imported.name)
        assertEquals(1, imported.rules.size)
        assertNotNull(fs.files["$root/audio-schemes/mine_1/5_bgm.wav"])
    }

    @Test
    fun importsLegacyFolderZipWithCamelCaseManifest() {
        val fs = fs()
        val repo = AudioSchemes(fs, temp)
        val zip = File(temp, "分享.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("分享/scheme.json"))
            out.write("""{"name":"别人的","rules":[{"configId":7,"eventName":"E","action":"MUTE"}]}""".toByteArray()); out.closeEntry()
            out.putNextEntry(ZipEntry("分享/sub/ignored.wav")); out.write(byteArrayOf(1)); out.closeEntry()
        }
        val id = repo.importZip(root, zip, "分享.zip")
        assertEquals("分享", id)
        val scheme = repo.load(root, id)
        assertEquals("别人的", scheme.name)
        assertEquals("mute", scheme.rules.single().action)
        assertTrue(fs.files.keys.none { it.contains("ignored") })
    }

    @Test
    fun plainWavDetection() {
        assertTrue(WavTranscoder.isPlainWav(WavTranscoder.header(10, 48000, 2)))
        assertFalse(WavTranscoder.isPlainWav("ID3....".toByteArray() + ByteArray(40)))
    }
}
