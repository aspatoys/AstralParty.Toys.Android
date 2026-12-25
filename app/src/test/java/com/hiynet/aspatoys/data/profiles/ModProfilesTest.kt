package com.hiynet.aspatoys.data.profiles

import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.data.mods.ModEntry
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModProfilesTest {
    @get:Rule val temp = TemporaryFolder()

    private fun entry(name: String, enabled: Boolean) =
        ModEntry(name, "$name.dll", name, 1, 1, id = "id.$name", version = "1.0", enabled = enabled, disabledFolder = !enabled)

    private val bom = "\uFEFF"
    private val profile = ModProfile(
        "排位", mods = listOf(
            ModProfileMod("A", enabled = true, config = "{\"a\": 1}"),
            ModProfileMod("b", enabled = false, config = "{\"b\": 1.0}", configHasBom = true),
            ModProfileMod("C", enabled = true),
            ModProfileMod("Gone", enabled = true),
        ),
    )

    @Test
    fun planListsOnlyWhatChanges() {
        val installed = listOf(entry("A", false), entry("B", true), entry("C", true), entry("New", true))
        val plan = ModProfilePlan.of(profile, installed, mapOf("a" to "{\"a\": 1}", "b" to "{\"b\": 1.0}"))
        assertEquals(listOf("A"), plan.enable.map { it.name })
        assertEquals(listOf("B"), plan.disable.map { it.name })
        // A 一样不用写；B 少了 BOM，要按原样写回；C 存的时候没有配置，不动现在的。
        assertEquals(listOf("B" to bom + "{\"b\": 1.0}"), plan.configs.map { it.first.name to it.second })
        assertEquals(listOf("Gone"), plan.missing)
        assertFalse(plan.isEmpty)
        assertFalse(profile.matches(installed))
        assertTrue(profile.matches(listOf(entry("A", true), entry("B", false), entry("New", false))))
        assertTrue(ModProfilePlan.of(profile.copy(includesConfigs = false), installed, emptyMap()).configs.isEmpty())
    }

    @Test
    fun capturedConfigsComeBackByteForByte() {
        val raw = bom + "{\n  // 注释\n  \"x\": 1.0\n}\r\n"
        val mod = ModProfileMod.of(entry("A", true), raw)
        assertTrue(mod.configHasBom)
        val back = ModProfile.parse(ModProfile("p", mods = listOf(mod)).toJson())!!.mods.single()
        assertEquals(raw, back.configText)
        assertNull(ModProfileMod.of(entry("A", true), null).configText)
    }

    @Test
    fun storeSurvivesARestartAndADamagedFile() {
        val file = temp.root.resolve("state/mod-profiles.json")
        val library = ModProfileLibrary().put(profile).copy(active = "排位", previous = profile.copy(name = "切换前"))
        ModProfileStore(file).save(library)
        assertEquals(library, ModProfileStore(file).load())
        ModProfileStore(file).save(library.put(ModProfile("第二套")))
        file.writeText("{ 半截")
        assertEquals(library, ModProfileStore(file).load())
        // 坏掉的主文件不能盖掉好的备份。
        ModProfileStore(file).save(library.remove("排位"))
        file.writeText("")
        assertEquals(library, ModProfileStore(file).load())
        assertEquals(ModProfileLibrary(), ModProfileStore(temp.root.resolve("none.json")).load())
    }

    @Test
    fun libraryKeepsNamesUniqueAndActiveInStep() {
        var library = ModProfileLibrary().put(ModProfile("日常")).put(ModProfile("Rank")).copy(active = "日常")
        assertEquals("日常 2", library.freeName("日常"))
        assertEquals(32, library.put(ModProfile("长".repeat(32))).freeName("长".repeat(32)).length)
        library = library.put(ModProfile("rank", note = "new"))
        assertEquals(listOf("日常", "rank"), library.profiles.map { it.name })
        library = library.rename("日常", "周末", "t")
        assertEquals("周末", library.active)
        assertEquals("", library.remove("周末").active)
    }

    @Test
    fun namesFollowTheWindowsRules() {
        assertNull(ModProfile.nameProblem(" 排位 1_a-b "))
        assertNotNull(ModProfile.nameProblem("  "))
        assertNotNull(ModProfile.nameProblem("a/b"))
        assertNotNull(ModProfile.nameProblem("长".repeat(33)))
        assertEquals("ab 排位", ModProfile.cleanName("a/b  排位!", "导入"))
        assertEquals("导入", ModProfile.cleanName("///", "导入"))
    }

    @Test
    fun packageKeepsEverythingWindowsNeeds() {
        val loader = buildJsonObject { put("speedhackBaseSpeed", 2.0) }
        val output = ByteArrayOutputStream()
        ModProfilePackage.write(profile.copy(loader = loader), listOf(entry("A", true)), setOf("a"), "2.4.0", "3.1.1", output)
        val names = mutableListOf<String>()
        var manifest = ""
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.forEach {
                names += it.name
                if (it.name == "mp-manifest.json") manifest = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertEquals(listOf("mp-manifest.json", "profile.json"), names)
        assertEquals("astralparty-toys-mod-profile", parseJsonObjectOrNull(manifest)!!.string("format"))
        val back = ModProfilePackage.read(ByteArrayInputStream(output.toByteArray()))
        assertEquals(profile.copy(loader = loader), back)
        assertEquals(JsonPrimitive(2.0), back.loader!!["speedhackBaseSpeed"])
    }

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> files.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() } }
    }.toByteArray()

    @Test
    fun readsAPackageFromTheDesktopAndExplainsWrongFiles() {
        val desktop = """{ "name": "电脑", "capturedFrom": "D:\\Game", "includesConfigs": true, "includesLoader": true,
            "mods": [ { "name": "TurnClockMod", "enabled": true, "config": "{}", "configHasBom": false }, { "name": "turnclockmod", "enabled": false } ],
            "loader": { "logLevel": "inherit" } }"""
        val read = ModProfilePackage.read(ByteArrayInputStream(zip("mods/A/A.dll" to "x", "mods/A/profile.json" to "{}", "profile.json" to desktop)))
        assertEquals("电脑", read.name)
        assertEquals(listOf("TurnClockMod"), read.mods.map { it.name })
        fun message(bytes: ByteArray) = assertThrows(IllegalArgumentException::class.java) { ModProfilePackage.read(ByteArrayInputStream(bytes)) }.message.orEmpty()
        assertTrue(message(zip("A/A.dll" to "x")).startsWith("这是模组包"))
        assertTrue(message(zip("readme.txt" to "x")).startsWith("这不是方案包"))
        assertTrue(message("not a zip".toByteArray()).startsWith("这不是方案包"))
        assertTrue(message(zip("profile.json" to "[]")).startsWith("方案包里的内容读不出来"))
    }
}
