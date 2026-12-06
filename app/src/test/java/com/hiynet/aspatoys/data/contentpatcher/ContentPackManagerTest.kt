package com.hiynet.aspatoys.data.contentpatcher

import com.hiynet.aspatoys.data.loader.InMemoryLoaderFs
import com.hiynet.aspatoys.data.loader.LegacyModMigration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ContentPackManagerTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun seedLoader(fs: InMemoryLoaderFs, root: String) {
        fs.makeDirectories("$root/sdk")
        fs.writeText("$root/sdk/CesiumLoader.SDK.dll", "sdk")
        fs.makeDirectories("$root/mods/ContentPatcherMod")
        fs.writeText("$root/mods/ContentPatcherMod/ContentPatcherMod.dll", "cp")
        fs.makeDirectories("$root/mods/CardSkinMod")
        fs.writeText("$root/mods/CardSkinMod/CardSkinMod.dll", "legacy-card")
        fs.writeText("$root/mods/CardSkinMod/config.json", """{"Enabled":true,"ActiveSkin":"default"}""")
        fs.makeDirectories("$root/mods/AudioSkinMod")
        fs.writeText("$root/mods/AudioSkinMod/AudioSkinMod.dll", "legacy-audio")
    }

    @Test
    fun importsLegacyCardZipWithPngAndUsmAndDisablesLegacyMods() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)

        val zip = File(temp.root, "legacy-cards.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("AstralParty_ModLoader/skins/default/skin.json"))
            out.write("""{"name":"默认卡面","author":"AstralParty"}""".toByteArray())
            out.closeEntry()
            out.putNextEntry(ZipEntry("AstralParty_ModLoader/skins/default/UT_HandCard_10001.png"))
            out.write(byteArrayOf(1, 2, 3, 4))
            out.closeEntry()
            out.putNextEntry(ZipEntry("AstralParty_ModLoader/skins/default/VCard_10002.usm"))
            out.write(byteArrayOf(5, 6, 7, 8))
            out.closeEntry()
        }

        val mgr = ContentPackManager(fs, File(temp.root, "work"))
        val summary = mgr.importZip(root, zip, nameHint = "default")

        assertEquals("Cards.default", summary.id)
        assertEquals("默认卡面", summary.name)
        assertEquals(2, summary.totalRules)
        assertEquals(2, summary.cardRules)
        assertTrue(summary.enabled)

        val (_, doc) = mgr.loadPack(root, summary.folderName)
        assertTrue(doc.changes.any { it.target == "Texture:UT_HandCard_10001" && it.fromFile == "assets/cards/UT_HandCard_10001.png" })
        assertTrue(doc.changes.any { it.target == "CardVideo:10002" && it.fromFile == "assets/videos/VCard_10002.usm" })

        // Legacy mods must be disabled while keeping their config intact
        assertFalse(fs.exists("$root/mods/CardSkinMod/CardSkinMod.dll"))
        assertTrue(fs.exists("$root/disabled_mods/CardSkinMod/CardSkinMod.dll"))
        assertTrue(fs.exists("$root/disabled_mods/CardSkinMod/config.json"))
        assertFalse(fs.exists("$root/mods/AudioSkinMod/AudioSkinMod.dll"))
        assertTrue(fs.exists("$root/disabled_mods/AudioSkinMod/AudioSkinMod.dll"))
        assertTrue(LegacyModMigration.activeLegacyMods(fs, root).isEmpty())
    }

    @Test
    fun togglesPackEnablementAndRulesAndExportsZip() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)

        val zip = File(temp.root, "dynamic.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("Hiynet.DynamicCardsTest/manifest.json"))
            out.write("""{"Format":"1.0","Id":"Hiynet.DynamicCardsTest","Name":"Dynamic Test","Version":"1.0.0"}""".toByteArray())
            out.closeEntry()
            out.putNextEntry(ZipEntry("Hiynet.DynamicCardsTest/content.json"))
            out.write("""{"Format":"1.0","Changes":[{"Action":"Load","Target":"CardVideo:10001","FromFile":"assets/videos/VCard_10001.usm","Enabled":true}]}""".toByteArray())
            out.closeEntry()
            out.putNextEntry(ZipEntry("Hiynet.DynamicCardsTest/assets/videos/VCard_10001.usm"))
            out.write("CRID-TEST".toByteArray())
            out.closeEntry()
        }

        val mgr = ContentPackManager(fs, File(temp.root, "work"))
        val imported = mgr.importZip(root, zip)
        assertEquals("Hiynet.DynamicCardsTest", imported.id)
        assertEquals(1, imported.totalRules)

        mgr.setPackEnabled(root, imported.id, false)
        assertFalse(mgr.listPacks(root).single().enabled)

        mgr.setPackEnabled(root, imported.id, true)
        assertTrue(mgr.listPacks(root).single().enabled)

        val toggledDoc = mgr.setRuleEnabled(root, imported.folderName, 0, false)
        assertFalse(toggledDoc.changes.single().enabled)

        val exported = File(temp.root, "exported.zip")
        mgr.exportZip(root, imported.folderName, exported)
        assertTrue(exported.isFile && exported.length() > 0)
    }
}
