package com.hiynet.aspatoys.data.characters

import com.hiynet.aspatoys.data.custom.CustomJson
import com.hiynet.aspatoys.data.custom.flag
import com.hiynet.aspatoys.data.custom.text
import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class CharacterSkinsTest {
    private val root = "/game/CesiumLoader"
    private val temp: File = Files.createTempDirectory("char-test").toFile()

    private fun fs() = InMemoryLoaderFs().apply {
        files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(1)
        files["$root/mods/CharacterSkinMod/CharacterSkinMod.dll"] = byteArrayOf(1)
        files["$root/mods/CharacterSkinMod/config.json"] = """{"Enabled":false,"ActiveSchemeId":"","ActivePackages":["old"],"_comments":{"Enabled":{"zh-Hans":"总开关"}}}""".toByteArray()
        files.keys.toList().forEach { makeDirectories(it.substringBeforeLast('/')) }
    }

    private fun png() = File(temp, "img-${System.nanoTime()}.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }

    @Test
    fun officialRuleSchemeActivatesAndKeepsComments() {
        val fs = fs()
        val repo = CharacterSkins(fs, temp)
        val scheme = repo.createScheme(root, "我的搭配")
        repo.upsertRule(root, scheme.id, CharacterBinding("rule-a", 101, 0, 100101003, ""))
        repo.setActive(root, scheme.id)
        val config = CustomJson.parse(fs.readText("$root/mods/CharacterSkinMod/config.json"))!!
        assertEquals(scheme.id, config.text("ActiveSchemeId"))
        assertTrue(config.flag("Enabled", false))
        assertTrue(fs.readText("$root/mods/CharacterSkinMod/config.json")!!.contains("_comments"))
        assertTrue(fs.readText("$root/mods/CharacterSkinMod/config.json")!!.contains("\"ActivePackages\": []"))
        assertEquals(1, repo.loadScheme(root, scheme.id).rules.size)
    }

    @Test
    fun duplicateTargetsAndSourcelessRulesAreRejected() {
        val repo = CharacterSkins(fs(), temp)
        val scheme = repo.createScheme(root, "s")
        repo.upsertRule(root, scheme.id, CharacterBinding("rule-a", 101, 0, 100101003, ""))
        assertNotNull(runCatching { repo.upsertRule(root, scheme.id, CharacterBinding("rule-b", 101, 0, 100101002, "")) }.exceptionOrNull())
        assertNotNull(runCatching { repo.upsertRule(root, scheme.id, CharacterBinding("rule-c", 102, 0, 0, "")) }.exceptionOrNull())
    }

    @Test
    fun packageEditingReplacesFilesAndCleansUp() {
        val fs = fs()
        val repo = CharacterSkins(fs, temp)
        val pkg = repo.createPackage(root, 101, 0, "测试包")
        repo.setImage(root, pkg.id, "ProfilePhoto", png())
        val first = repo.loadPackage(root, pkg.id).images.getValue("ProfilePhoto")
        assertNotNull(fs.files["$root/character-skins/${pkg.id}/$first"])
        repo.setImage(root, pkg.id, "ProfilePhoto", png())
        val second = repo.loadPackage(root, pkg.id).images.getValue("ProfilePhoto")
        assertNull("旧图应删除", fs.files["$root/character-skins/${pkg.id}/$first"])
        assertNotNull(fs.files["$root/character-skins/${pkg.id}/$second"])

        repo.setFrames(root, pkg.id, "Idle", listOf(png(), png()), 12f, true)
        val idle = repo.loadPackage(root, pkg.id).animations.getValue("Idle")
        assertEquals(2, idle.frames.size)
        repo.setText(root, pkg.id, "Name", "新名字")
        assertEquals("新名字", repo.loadPackage(root, pkg.id).texts["Name"])
        repo.clearAction(root, pkg.id, "Idle")
        assertTrue(fs.files.keys.none { it.contains("/animations/") })
        // 清单统一 PascalCase
        assertTrue(fs.readText("$root/character-skins/${pkg.id}/character-skin.json")!!.contains("\"HeroId\": 101"))
    }

    @Test
    fun sharedTextConflictsAcrossRulesAreRejected() {
        val repo = CharacterSkins(fs(), temp)
        val scheme = repo.createScheme(root, "s")
        val a = repo.createPackage(root, 101, 100101001, "a")
        val b = repo.createPackage(root, 101, 100101002, "b")
        repo.setText(root, a.id, "Name", "甲")
        repo.setText(root, b.id, "Name", "乙")
        repo.upsertRule(root, scheme.id, CharacterBinding("rule-a", 101, 100101001, 0, a.id))
        val error = runCatching { repo.upsertRule(root, scheme.id, CharacterBinding("rule-b", 101, 100101002, 0, b.id)) }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error!!.message!!.contains("冲突"))
    }

    @Test
    fun schemeZipRoundTripsIntoAnotherDevice() {
        val fs = fs()
        val repo = CharacterSkins(fs, temp)
        val scheme = repo.createScheme(root, "分享")
        val pkg = repo.createPackage(root, 101, 0, "包")
        repo.setImage(root, pkg.id, "Character", png())
        repo.upsertRule(root, scheme.id, CharacterBinding("rule-a", 101, 0, 0, pkg.id))
        val zip = File(temp, "scheme.zip")
        repo.exportScheme(root, scheme.id, zip)
        ZipFile(zip).use { archive ->
            val names = archive.entries().toList().map { it.name }
            assertTrue("character-scheme.json" in names)
            assertTrue(names.any { it.startsWith("packages/${pkg.id}/images/") })
        }

        val other = fs()
        val otherRepo = CharacterSkins(other, temp)
        val id = otherRepo.importScheme(root, zip)
        assertEquals(scheme.id, id)
        assertEquals(pkg.id, otherRepo.loadScheme(root, id).rules.single().customPackageId)
        assertEquals(1, otherRepo.loadPackage(root, pkg.id).images.size)
        // 再导入一次：同名方案拒绝
        assertNotNull(runCatching { otherRepo.importScheme(root, zip) }.exceptionOrNull())
    }

    @Test
    fun importPackageZipAddsOrRebindsRule() {
        val fs = fs()
        val repo = CharacterSkins(fs, temp)
        val scheme = repo.createScheme(root, "s")
        repo.upsertRule(root, scheme.id, CharacterBinding("rule-a", 103, 100103002, 100103003, ""))
        val zip = File(temp, "pkg.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("wrap/character-skin.json"))
            out.write("""{"schemaVersion":1,"id":"shared_pkg","name":"分享包","heroId":103,"skinItemId":100103002,"images":{"Character":"images/c.png"}}""".toByteArray()); out.closeEntry()
            out.putNextEntry(ZipEntry("wrap/images/c.png")); out.write(byteArrayOf(1, 2)); out.closeEntry()
        }
        assertEquals("shared_pkg", repo.importPackage(root, scheme.id, zip))
        val rule = repo.loadScheme(root, scheme.id).rules.single()
        assertEquals("rule-a", rule.id)
        assertEquals("shared_pkg", rule.customPackageId)
        assertEquals(100103003, rule.officialSourceSkinItemId)
        assertNotNull(fs.files["$root/character-skins/shared_pkg/images/c.png"])
    }

    @Test
    fun referencedPackagesCannotBeDeleted() {
        val repo = CharacterSkins(fs(), temp)
        val scheme = repo.createScheme(root, "s")
        val pkg = repo.createPackage(root, 101, 0, "包")
        repo.upsertRule(root, scheme.id, CharacterBinding("rule-a", 101, 0, 0, pkg.id))
        assertNotNull(runCatching { repo.deletePackage(root, pkg.id) }.exceptionOrNull())
        repo.removeRule(root, scheme.id, "rule-a")
        repo.deletePackage(root, pkg.id)
        assertTrue(repo.packages(root).isEmpty())
    }

    @Test
    fun bundledCatalogParses() {
        val file = listOf(File("src/main/assets/characters/catalog.json"), File("app/src/main/assets/characters/catalog.json")).first { it.isFile }
        val catalog = CharacterCatalog.parse(file.readText())
        assertTrue(catalog.heroes.size >= 30)
        val size = catalog.slotSize(101, 100101002, "ProfilePhoto")
        assertEquals(220, size?.width)
        assertEquals("帕露南", catalog.heroName(101))
    }
}
