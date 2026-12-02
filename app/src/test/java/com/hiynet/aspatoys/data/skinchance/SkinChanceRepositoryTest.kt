package com.hiynet.aspatoys.data.skinchance

import com.hiynet.aspatoys.data.characters.CharacterCatalog
import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.integer
import com.hiynet.aspatoys.data.custom.list
import com.hiynet.aspatoys.data.custom.text
import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SkinChanceRepositoryTest {
    private val root = "/game/CesiumLoader"
    private val skins = "$root/mods/SkinChanceMod/skins"
    private val catalog = CharacterCatalog(
        listOf(CharacterCatalog.Hero(117, "茉莉")),
        listOf(
            CharacterCatalog.Skin(117, 100117001, "初始皮肤-茉莉", true, emptyMap()),
            CharacterCatalog.Skin(117, 100117006, "钢羽森姬-茉莉", false, emptyMap()),
        ),
    )

    private fun fs() = InMemoryLoaderFs().apply {
        files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1)
        files["$root/mods/SkinChanceMod/SkinChanceMod.dll"] = byteArrayOf(1)
        files["$root/mods/SkinChanceMod/SkinChanceMod.json"] = """{"version":"1.3.5"}""".toByteArray()
        files["$skins/100117006_钢羽森姬-茉莉/config.json"] = """
            {"itemId":100117006,"name":"100117006_钢羽森姬-茉莉","stages":[
              {"hpPercent":100,"image":"0"},{"hpPercent":60,"image":"1"},{"hpPercent":25,"image":"2.png"}]}
        """.trimIndent().toByteArray()
        files["$skins/100117006_钢羽森姬-茉莉/1.png"] = byteArrayOf(1)
        files["$skins/999_自建/config.json"] = "{ broken".toByteArray()
        files.keys.toList().forEach { makeDirectories(it.substringBeforeLast('/')) }
    }

    @Test
    fun stateMergesCatalogFoldersAndBrokenConfigs() {
        val repo = SkinChanceRepository(fs()) { catalog }
        val state = repo.state(root)
        assertEquals(3, state.skins.size)
        val styled = state.skins.first { it.itemId == 100117006L }
        assertEquals("茉莉", styled.heroName)
        assertEquals(1, styled.configured)
        assertEquals(1, styled.missing)
        val untouched = state.skins.first { it.itemId == 100117001L }
        assertFalse(untouched.folderExists)
        assertEquals("100117001_初始皮肤-茉莉", untouched.folder)
        assertTrue(state.skins.first { it.folder == "999_自建" }.error.isNotEmpty())
        assertEquals(1, state.configuredCount)
    }

    @Test
    fun editingAnUncreatedSkinWritesDefaultConfigWithoutComments() {
        val fs = fs()
        val repo = SkinChanceRepository(fs) { catalog }
        repo.updateStage(root, "100117001_初始皮肤-茉莉", 1, 50, 1.2, 10.0, -5.0)
        val text = fs.readText("$skins/100117001_初始皮肤-茉莉/config.json")!!
        assertFalse(text.contains("//"))
        val config = CustomJson.parse(text)!!
        assertEquals(100117001L, config.integer("itemId"))
        val stage = config.list("stages")[1] as JsonObject
        assertEquals(50L, stage.integer("hpPercent"))
        assertEquals("0", stage.text("image"))
    }

    @Test
    fun duplicateThresholdsAreRejected() {
        val repo = SkinChanceRepository(fs()) { catalog }
        val error = runCatching { repo.updateStage(root, "100117006_钢羽森姬-茉莉", 1, 100, null, null, null) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("重复"))
    }

    @Test
    fun setStageImageCopiesPngAndPointsStageAtIt() {
        val fs = fs()
        val repo = SkinChanceRepository(fs) { catalog }
        val png = File(Files.createTempDirectory("sc").toFile(), "x.png").apply { writeBytes(byteArrayOf(9, 9)) }
        repo.setStageImage(root, "100117006_钢羽森姬-茉莉", 2, png)
        val skin = repo.skin(root, "100117006_钢羽森姬-茉莉")
        val stage = skin.stages[2]
        assertTrue(stage.image.startsWith("toys-"))
        assertTrue(stage.hasImage)
        assertNotNull(repo.readImage(root, skin.folder, stage.image))
        // "1" 按模组规则补成 1.png
        assertNotNull(repo.readImage(root, skin.folder, "1"))
    }

    @Test
    fun rootOptionsPatchExistingConfig() {
        val fs = fs()
        fs.files["$root/mods/SkinChanceMod/config.json"] = """{"enabled":true,"hideFightVideo":true,"reloadSeconds":2.0,"editKey":"F12","other":1}""".toByteArray()
        val repo = SkinChanceRepository(fs) { catalog }
        repo.saveRoot(root, SkinChanceRepository.RootOptions(enabled = false, hideFightVideo = false, reloadSeconds = 5, editKey = ""))
        val config = CustomJson.parse(fs.readText("$root/mods/SkinChanceMod/config.json"))!!
        assertEquals("None", config.text("editKey"))
        assertEquals(5L, config.integer("reloadSeconds"))
        assertEquals(1L, config.integer("other"))
    }

    @Test
    fun folderNameMatchesWinNaming() {
        assertEquals("100117006_钢羽森姬-茉莉", SkinChanceRepository.folderName(100117006, "钢羽森姬-茉莉"))
        assertEquals("5_a_b", SkinChanceRepository.folderName(5, "a/b"))
        assertEquals("7", SkinChanceRepository.folderName(7, " "))
    }
}
