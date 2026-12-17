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

    @Test
    fun createsAndEditsCardSkinRulesAndCleansUpAssets() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)
        val mgr = ContentPackManager(fs, File(temp.root, "work"))

        val created = mgr.createPack(
            root = root,
            id = "Cards.MySkin",
            name = "我的卡面皮肤",
            author = "Tester",
            description = "自建卡面测试",
            version = "1.2.0",
            license = "CC-BY-NC-4.0",
        )
        assertEquals("Cards.MySkin", created.id)
        assertEquals("我的卡面皮肤", created.name)
        assertEquals("1.2.0", created.version)
        assertEquals("CC-BY-NC-4.0", created.license)

        val updatedMeta = mgr.updateManifest(root, created.folderName, "改名卡面", "Author2", "1.3.0", "新简介", "MIT")
        assertEquals("改名卡面", updatedMeta.name)
        assertEquals("MIT", updatedMeta.license)

        val png = File(temp.root, "card.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)) }
        val doc1 = mgr.setCardImage(root, created.folderName, "10001", png, "png")
        assertEquals(1, doc1.changes.size)
        assertEquals("Texture:UT_HandCard_10001", doc1.changes.single().target)
        assertEquals("assets/cards/UT_HandCard_10001.png", doc1.changes.single().fromFile)
        assertTrue(fs.exists("$root/content-packs/Cards.MySkin/assets/cards/UT_HandCard_10001.png"))

        // Reject invalid .usm header
        val badUsm = File(temp.root, "bad.usm").apply { writeBytes(ByteArray(128) { 0x41 }) }
        var rejected = false
        try {
            mgr.setCardVideo(root, created.folderName, 10002, badUsm, fullCard = false)
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue(rejected)

        // Valid CRID header .usm
        val goodUsm = File(temp.root, "good.usm").apply {
            val bytes = ByteArray(128)
            "CRID".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
            writeBytes(bytes)
        }
        val doc2 = mgr.setCardVideo(root, created.folderName, 10002, goodUsm, fullCard = false)
        assertTrue(doc2.changes.any { it.target == "CardVideo:10002" && !it.fullCard && it.fromFile == "assets/videos/VCard_10002.usm" })

        val doc3 = mgr.setCardVideoMode(root, created.folderName, 10002, fullCard = true)
        assertTrue(doc3.changes.any { it.target == "CardVideoFull:10002" && it.fullCard })
        assertFalse(doc3.changes.any { it.target == "CardVideo:10002" })

        val summary = mgr.listPacks(root).single { it.folderName == created.folderName }
        assertEquals(2, summary.cardRules)

        // Remove card 10001 -> removes rule and unreferenced PNG
        val doc4 = mgr.removeCardRule(root, created.folderName, "UT_HandCard_10001", 10001)
        assertEquals(1, doc4.changes.size)
        assertFalse(fs.exists("$root/content-packs/Cards.MySkin/assets/cards/UT_HandCard_10001.png"))
        assertTrue(fs.exists("$root/content-packs/Cards.MySkin/assets/videos/VCard_10002.usm"))
    }

    @Test
    fun createsAndEditsAudioSkinRulesIncludingMuteMetaAndCleanup() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)
        val mgr = ContentPackManager(fs, File(temp.root, "work"))

        val created = mgr.createPack(root, "Audio.MyBgm", "我的音效包")
        val wav = File(temp.root, "click.wav").apply { writeBytes("RIFFxxxxWAVEfmt ".toByteArray()) }

        // Replace SFX
        val doc1 = mgr.setAudioReplacement(
            root = root,
            folderName = created.folderName,
            configId = 1,
            eventName = "UI_Common_Click01",
            localWavFile = wav,
            sourceName = "click.wav",
            channel = "Sfx",
            volume = 1.25f,
            loop = false,
            muteOnly = false,
        )
        assertEquals(2, doc1.changes.size)
        assertTrue(doc1.changes.any { it.target == "Audio:1" && it.fromFile == "assets/audio/1_click.wav" && it.volume == 1.25f && it.loop == null })
        assertTrue(doc1.changes.any { it.target == "Audio:UI_Common_Click01" && it.fromFile == "assets/audio/1_click.wav" })
        assertTrue(fs.exists("$root/content-packs/Audio.MyBgm/assets/audio/1_click.wav"))

        // Update meta to BGM with loop = true
        val doc2 = mgr.updateAudioMeta(root, created.folderName, 1, "UI_Common_Click01", channel = "Bgm", volume = 0.8f, loop = true)
        assertTrue(doc2.changes.all { it.channel == "Bgm" && it.volume == 0.8f && it.loop == true })

        // Mute same audio -> removes old wav since no rule references it
        val doc3 = mgr.setAudioReplacement(
            root = root,
            folderName = created.folderName,
            configId = 1,
            eventName = "UI_Common_Click01",
            muteOnly = true,
            channel = "Bgm",
            volume = 0.8f,
            loop = true,
        )
        assertEquals(2, doc3.changes.size)
        assertTrue(doc3.changes.all { it.fromFile.isEmpty() })
        assertFalse(fs.exists("$root/content-packs/Audio.MyBgm/assets/audio/1_click.wav"))

        // Remove audio rule completely
        val doc4 = mgr.removeAudioRule(root, created.folderName, 1, "UI_Common_Click01")
        assertTrue(doc4.changes.isEmpty())
    }

    @Test
    fun preservesDynamicTokensAndDesktopExtraFieldsWhenEditingPack() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)
        val mgr = ContentPackManager(fs, File(temp.root, "work"))

        val dir = "$root/content-packs/Mixed.Pack"
        fs.makeDirectories("$dir/assets/frames")
        fs.writeText("$dir/assets/frames/f0.png", "frame0")
        fs.writeText(
            "$dir/manifest.json",
            """{"Format":"1.0","Id":"Mixed.Pack","Name":"Mixed","Version":"1.0.0"}""",
        )
        fs.writeText(
            "$dir/content.json",
            """
            {
              "Format": "1.0",
              "DynamicTokens": [{"Name": "Theme", "Value": "Dark"}],
              "Changes": [
                {
                  "Action": "EditImage",
                  "Target": "Texture:UT_Hero_101",
                  "FromFile": "assets/overlay.png",
                  "PatchMode": "Overlay",
                  "FromArea": {"X": 0, "Y": 0, "Width": 64, "Height": 64},
                  "ToArea": {"X": 10, "Y": 20, "Width": 64, "Height": 64}
                },
                {
                  "Action": "Load",
                  "Target": "CharacterAnim:101/Idle",
                  "Frames": ["assets/frames/f0.png"],
                  "PivotX": 0.5,
                  "PivotY": 0.1
                }
              ]
            }
            """.trimIndent(),
        )

        val png = File(temp.root, "card.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        mgr.setCardImage(root, "Mixed.Pack", "UT_HandCard_10001", png, "png")

        val rawSaved = fs.readText("$dir/content.json")!!
        assertTrue(rawSaved.contains("\"DynamicTokens\""))
        assertTrue(rawSaved.contains("\"Theme\""))
        assertTrue(rawSaved.contains("\"PatchMode\""))
        assertTrue(rawSaved.contains("\"FromArea\""))
        assertTrue(rawSaved.contains("\"ToArea\""))
        assertTrue(rawSaved.contains("\"Frames\""))
        assertTrue(rawSaved.contains("\"PivotX\""))

        // Clamping 0 volume to MinAudioVolume so AudioApplier doesn't fall back to 1.0f
        val wav = File(temp.root, "s.wav").apply { writeBytes("RIFFxxxxWAVEfmt ".toByteArray()) }
        val doc = mgr.setAudioReplacement(root, "Mixed.Pack", 1, "UI_Common_Click01", wav, "s.wav", "Sfx", 0f, false, false)
        assertEquals(ContentPackManager.MinAudioVolume, doc.changes.first { it.target == "Audio:1" }.volume)
    }

    @Test
    fun replacingDynamicCardWithStaticImageRemovesCardVideoAndCleansUpUsm() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)
        val mgr = ContentPackManager(fs, File(temp.root, "work"))
        val created = mgr.createPack(root, "Cards.Switch", "切换测试")

        val goodUsm = File(temp.root, "card.usm").apply {
            val bytes = ByteArray(128)
            "CRID".toByteArray(Charsets.US_ASCII).copyInto(bytes, 0)
            writeBytes(bytes)
        }
        mgr.setCardVideo(root, created.folderName, 10002, goodUsm, fullCard = true)
        assertTrue(fs.exists("$root/content-packs/Cards.Switch/assets/videos/VCard_10002.usm"))

        val png = File(temp.root, "static.png").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val doc = mgr.setCardImage(root, created.folderName, "UT_HandCard_10002", png, "png")

        assertEquals(1, doc.changes.size)
        assertEquals("Texture:UT_HandCard_10002", doc.changes.single().target)
        assertFalse(fs.exists("$root/content-packs/Cards.Switch/assets/videos/VCard_10002.usm"))
        assertTrue(fs.exists("$root/content-packs/Cards.Switch/assets/cards/UT_HandCard_10002.png"))
    }

    @Test
    fun replacingAndRemovingSfwCardCleansUpLegacyCardSfwRule() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)
        val mgr = ContentPackManager(fs, File(temp.root, "work"))

        val dir = "$root/content-packs/Cards.Sfw"
        fs.makeDirectories("$dir/assets/cards")
        fs.writeText("$dir/assets/cards/old_sfw.png", "old")
        fs.writeText("$dir/assets/cards/old_sfw2.png", "old2")
        fs.writeText("$dir/manifest.json", """{"Format":"1.0","Id":"Cards.Sfw","Name":"SFW","Version":"1.0.0"}""")
        fs.writeText(
            "$dir/content.json",
            """
            {
              "Format": "1.0",
              "Changes": [
                {"Action": "Load", "Target": "CardSfw:10005", "FromFile": "assets/cards/old_sfw.png", "Enabled": true},
                {"Action": "Load", "Target": "CardSfw:10006", "FromFile": "assets/cards/old_sfw2.png", "Enabled": true}
              ]
            }
            """.trimIndent(),
        )

        val png = File(temp.root, "new_sfw.png").apply { writeBytes(byteArrayOf(9, 8, 7)) }
        val doc1 = mgr.setCardImage(root, "Cards.Sfw", "10005_sfw", png, "png")
        assertTrue(doc1.changes.any { it.target == "Texture:UT_HandCard_10005_sfw" })
        assertFalse(doc1.changes.any { it.target.equals("CardSfw:10005", true) })
        assertFalse(fs.exists("$dir/assets/cards/old_sfw.png"))

        // Removing with cardId = 0 must still infer SFW ID from assetKey and remove CardSfw:10006
        val doc2 = mgr.removeCardRule(root, "Cards.Sfw", "UT_HandCard_10006_sfw", cardId = 0)
        assertFalse(doc2.changes.any { it.target.equals("CardSfw:10006", true) })
        assertFalse(fs.exists("$dir/assets/cards/old_sfw2.png"))
    }

    @Test
    fun customAudioEventsAndChineseFilenamesDoNotCollideOnDisk() {
        val fs = InMemoryLoaderFs()
        val root = "/loader"
        seedLoader(fs, root)
        val mgr = ContentPackManager(fs, File(temp.root, "work"))
        val created = mgr.createPack(root, "Audio.Custom", "自定义音效")
        val wav = File(temp.root, "s.wav").apply { writeBytes("RIFFxxxxWAVEfmt ".toByteArray()) }

        val doc1 = mgr.setAudioReplacement(
            root = root,
            folderName = created.folderName,
            configId = 0,
            eventName = "UI_CustomA",
            localWavFile = wav,
            sourceName = "点击.mp3",
            channel = "Sfx",
            volume = 1f,
            loop = false,
            muteOnly = false,
        )
        val doc2 = mgr.setAudioReplacement(
            root = root,
            folderName = created.folderName,
            configId = 0,
            eventName = "UI_CustomB",
            localWavFile = wav,
            sourceName = "点击.mp3",
            channel = "Bgm",
            volume = 0.7f,
            loop = true,
            muteOnly = false,
        )

        val fileA = doc1.changes.single { it.target == "Audio:UI_CustomA" }.fromFile
        val fileB = doc2.changes.single { it.target == "Audio:UI_CustomB" }.fromFile
        assertEquals("assets/audio/UI_CustomA.wav", fileA)
        assertEquals("assets/audio/UI_CustomB.wav", fileB)
        assertTrue(fs.exists("$root/content-packs/Audio.Custom/$fileA"))
        assertTrue(fs.exists("$root/content-packs/Audio.Custom/$fileB"))

        val (manifest, docNow) = mgr.loadPack(root, created.folderName)
        val summaryFromHelper = ContentPackManager.summarizePack(created.folderName, manifest, docNow, mgr.settings(root))
        val summaryFromList = mgr.listPacks(root).single { it.folderName == created.folderName }
        assertEquals(summaryFromList, summaryFromHelper)
        assertEquals(2, summaryFromHelper.audioRules)
    }
}
