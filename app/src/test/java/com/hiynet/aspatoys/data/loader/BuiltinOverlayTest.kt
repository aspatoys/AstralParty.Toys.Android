package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.data.settings.ThemeMode
import org.junit.Assert.*
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class BuiltinOverlayTest {
    private val root = "/game/CesiumLoader"
    private val id = BuiltinOverlay.ID
    private val speedId = BuiltinOverlay.SPEED_ID
    private val cameraId = BuiltinOverlay.CAMERA_ID
    private val assets = mapOf(
        "cesium/CesiumLoader.Mobile.API.dll" to byteArrayOf(1, 2),
        "cesium/mods/$id/$id.dll" to byteArrayOf(3, 4),
        "cesium/mods/$id/$id.json" to "{}".toByteArray(),
        "cesium/mods/$id/licenses/MIT.txt" to "MIT".toByteArray(),
        "cesium/mods/$speedId/$speedId.dll" to byteArrayOf(5, 6),
        "cesium/mods/$speedId/$speedId.json" to "{\"version\":\"2.5.5-android-panel\"}".toByteArray(),
        "cesium/mods/$cameraId/$cameraId.dll" to byteArrayOf(11, 12),
        "cesium/mods/$cameraId/$cameraId.json" to "{\"version\":\"2.7.2-android-pinch\"}".toByteArray(),
        "cesium/mods/$cameraId/licenses/AGPL.txt" to "AGPL".toByteArray(),
    )
    private fun overlay(fs: InMemoryLoaderFs) = BuiltinOverlay(fs, { dir ->
        assets.keys.filter { it.startsWith("$dir/") }.map { it.removePrefix("$dir/").substringBefore('/') }.distinct()
    }, { assets.getValue(it) })

    private fun screenDll(types: String = "", version: String = "1.3.0") =
        "MZ\u0000CesiumOverlayMod\u0000ScreenKeyOptions\u0000$types\u0000".toByteArray() +
            byteArrayOf((version.length * 2 + 1).toByte()) + version.toByteArray(Charsets.UTF_16LE) + byteArrayOf(0)

    private fun repairer(fs: LoaderFs, replacement: ByteArray = screenDll()) =
        BuiltinOverlay(fs, { emptyList() }, { path ->
            assertEquals("cesium/mods/$id/$id.dll", path)
            replacement
        })

    @Test fun `repair replaces only broken same-version binaries in place and runs once`() {
        val fs = InMemoryLoaderFs()
        val active = "$root/mods/$id/$id.dll"
        val disabled = "$root/disabled_mods/$id.dll"
        fs.files[active] = screenDll("InvalidDataException")
        fs.files[disabled] = screenDll("StringInfo")
        val preserved = listOf("data/toys-keys.txt", "data/toys-overlay.txt", "mods/$id/config.json",
            "mods/$speedId/$speedId.dll", "mods/$cameraId/$cameraId.dll", "CesiumLoader.Mobile.API.dll")
        preserved.forEach { fs.files["$root/$it"] = "original".toByteArray() }
        val installer = repairer(fs)
        assertTrue(installer.repairScreenKeyRuntime(root))
        assertArrayEquals(screenDll(), fs.files[active])
        assertArrayEquals(screenDll(), fs.files[disabled])
        assertFalse(installer.repairScreenKeyRuntime(root))
        assertEquals(2, fs.writes)
        assertEquals(0, fs.moves + fs.deletes)
        preserved.forEach { assertEquals("original", fs.readText("$root/$it")) }
    }

    @Test fun `repair waits for access and never enables a disabled overlay`() {
        val fs = InMemoryLoaderFs()
        val installer = repairer(fs)
        assertFalse(installer.repairScreenKeyRuntime(root))
        val path = "$root/disabled_mods/$id/$id.dll"
        fs.files[path] = screenDll("StringInfo")
        fs.available = false
        assertFalse(installer.repairScreenKeyRuntime(root))
        assertEquals(0, fs.writes)
        fs.available = true
        assertTrue(installer.repairScreenKeyRuntime(root))
        assertEquals(setOf(path), fs.files.keys)
        assertEquals(BuiltinOverlay.State.DISABLED, installer.state(root))
    }

    @Test fun `repair leaves working newer and unrecognised builds alone`() {
        val fs = InMemoryLoaderFs()
        val path = "$root/mods/$id.dll"
        for (original in listOf(screenDll(), screenDll("StringInfo", "1.4.0"), screenDll("StringInfo", "1.3.0.1"),
            screenDll("StringInfo", "1.2.1"), "StringInfo".toByteArray())) {
            fs.files[path] = original
            assertFalse(repairer(fs).repairScreenKeyRuntime(root))
            assertArrayEquals(original, fs.files[path])
        }
        assertEquals(0, fs.writes)
    }

    @Test fun `bad asset or concurrent removal cannot overwrite the installed copy`() {
        val fs = InMemoryLoaderFs()
        val path = "$root/mods/$id/$id.dll"
        val old = screenDll("StringInfo")
        fs.files[path] = old
        for (asset in listOf(old, byteArrayOf())) {
            assertTrue(runCatching { repairer(fs, asset).repairScreenKeyRuntime(root) }.isFailure)
            assertArrayEquals(old, fs.files[path])
        }
        val moving = BuiltinOverlay(fs, { emptyList() }, { fs.files.remove(path); screenDll() })
        assertTrue(runCatching { moving.repairScreenKeyRuntime(root) }.isFailure)
        assertFalse(fs.exists(path))
        assertEquals(0, fs.writes)
    }

    @Test fun `only an older installed overlay is reported as outdated`() {
        fun entry(version: String, name: String = id) = ModEntry(name, "$name.dll", name, 1, 1, id = name, version = version)
        for (old in listOf("1.0.0", "1.2.0", "1.3.0", "")) {
            assertEquals(old, BuiltinOverlay.outdated(listOf(entry("9.0", "OtherMod"), entry(old)), "1.3.1")?.version)
        }
        for (current in listOf("1.3.1", "1.4.0", "1.10.0")) assertNull(BuiltinOverlay.outdated(listOf(entry(current)), "1.3.1"))
        assertNull("没装不算旧", BuiltinOverlay.outdated(listOf(entry("1.0.0", "OtherMod")), "1.3.1"))
        assertNull("读不到随包版本时不提示", BuiltinOverlay.outdated(listOf(entry("1.0.0")), ""))
    }

    @Test fun `bundled version comes from the packaged manifest`() {
        val overlay = BuiltinOverlay(InMemoryLoaderFs(), { emptyList() }) { path ->
            assertEquals("cesium/mods/$id/$id.json", path)
            """{"id": "$id", "version": "1.3.1"}""".toByteArray()
        }
        assertEquals("1.3.1", overlay.bundledVersion())
    }

    @Test fun `installs api assets and theme without changing sdk or player config`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/configs/SpeedHackMod.json"] = "player".toByteArray()
        overlay(fs).install(root, ThemeMode.LIGHT, true)
        assertArrayEquals(byteArrayOf(1, 2), fs.files["$root/CesiumLoader.Mobile.API.dll"])
        assertArrayEquals(byteArrayOf(3, 4), fs.files["$root/mods/$id/$id.dll"])
        assertEquals("MIT", fs.readText("$root/mods/$id/licenses/MIT.txt"))
        assertArrayEquals(byteArrayOf(11, 12), fs.files["$root/mods/$cameraId/$cameraId.dll"])
        assertEquals("AGPL", fs.readText("$root/mods/$cameraId/licenses/AGPL.txt"))
        assertEquals("light\nlight\n", fs.readText("$root/data/toys-appearance.txt"))
        assertArrayEquals(byteArrayOf(9), fs.files["$root/sdk/CesiumLoader.SDK.dll"])
        assertEquals("player", fs.readText("$root/configs/SpeedHackMod.json"))
    }

    @Test fun `updating preserves disabled state`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/disabled_mods/$id/$id.dll"] = byteArrayOf(0)
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertTrue(fs.exists("$root/disabled_mods/$id/$id.dll"))
        assertFalse(fs.exists("$root/mods/$id/$id.dll"))
        assertEquals("system\ndark\n", fs.readText("$root/data/toys-appearance.txt"))
    }

    @Test fun `missing loader refuses deployment before writing anything`() {
        val fs = InMemoryLoaderFs()
        assertTrue(runCatching { overlay(fs).install(root, ThemeMode.DARK, false) }.isFailure)
        assertTrue(fs.files.isEmpty())
    }

    @Test fun `game is stopped after the checks and before the first write`() {
        val fs = InMemoryLoaderFs()
        var stops = 0
        val stop = { stops++; assertFalse(fs.exists("$root/CesiumLoader.Mobile.API.dll")) }
        assertTrue(runCatching { overlay(fs).install(root, ThemeMode.DARK, false, beforeWrite = stop) }.isFailure)
        assertEquals(0, stops)
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        overlay(fs).install(root, ThemeMode.DARK, false, beforeWrite = stop)
        assertEquals(1, stops)
        assertTrue(fs.exists("$root/CesiumLoader.Mobile.API.dll"))
    }

    @Test fun `legacy direct installer dll is backed up and not loaded twice`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/disabled_mods/$id.dll"] = byteArrayOf(0)
        fs.directories.add("$root/mods/$id") // Old direct installer left config directories here.
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertFalse(fs.exists("$root/disabled_mods/$id.dll"))
        assertTrue(fs.exists("$root/disabled_mods/$id.dll.pre-toys"))
        assertArrayEquals(byteArrayOf(3, 4), fs.files["$root/disabled_mods/$id/$id.dll"])
        assertFalse(fs.exists("$root/mods/$id/$id.dll"))
    }

    @Test fun `theme sync skips absent mod or unavailable privilege and avoids duplicate writes`() {
        val fs = InMemoryLoaderFs()
        val overlay = overlay(fs)
        overlay.syncAppearance(root, ThemeMode.DARK, false)
        assertTrue(fs.files.isEmpty())
        fs.files["$root/mods/$id/$id.dll"] = byteArrayOf(3)
        fs.available = false
        overlay.syncAppearance(root, ThemeMode.DARK, false)
        assertFalse(fs.exists("$root/data/toys-appearance.txt"))
        fs.available = true
        overlay.syncAppearance(root, ThemeMode.SYSTEM, false)
        assertEquals("system\nlight\n", fs.readText("$root/data/toys-appearance.txt"))
        val writes = fs.writes
        overlay.syncAppearance(root, ThemeMode.SYSTEM, false)
        assertEquals(writes, fs.writes)
        overlay.syncAppearance(root, ThemeMode.DARK, false)
        assertEquals("dark\ndark\n", fs.readText("$root/data/toys-appearance.txt"))
    }

    @Test fun `installs all three mods and leaves the player configs untouched`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/configs/SpeedHackMod.json"] = "player-speed-10".toByteArray()
        fs.files["$root/configs/FreeCameraMod.json"] = "player-camera".toByteArray()
        overlay(fs).install(root, ThemeMode.DARK, true)
        assertArrayEquals(byteArrayOf(5, 6), fs.files["$root/mods/$speedId/$speedId.dll"])
        assertEquals(
            "{\"version\":\"2.5.5-android-panel\"}",
            fs.readText("$root/mods/$speedId/$speedId.json"),
        )
        assertArrayEquals(byteArrayOf(11, 12), fs.files["$root/mods/$cameraId/$cameraId.dll"])
        assertEquals(
            "{\"version\":\"2.7.2-android-pinch\"}",
            fs.readText("$root/mods/$cameraId/$cameraId.json"),
        )
        assertArrayEquals("player-speed-10".toByteArray(), fs.files["$root/configs/SpeedHackMod.json"])
        assertArrayEquals("player-camera".toByteArray(), fs.files["$root/configs/FreeCameraMod.json"])
    }

    @Test fun `updating a disabled camera keeps it disabled and preserves its config`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/disabled_mods/$cameraId/$cameraId.dll"] = byteArrayOf(0)
        fs.files["$root/configs/FreeCameraMod.json"] = "player-camera".toByteArray()
        overlay(fs).install(root, ThemeMode.LIGHT, true)
        assertArrayEquals(byteArrayOf(11, 12), fs.files["$root/disabled_mods/$cameraId/$cameraId.dll"])
        assertFalse(fs.exists("$root/mods/$cameraId/$cameraId.dll"))
        assertArrayEquals("player-camera".toByteArray(), fs.files["$root/configs/FreeCameraMod.json"])
    }

    @Test fun `old nested camera dll is backed up once as pre panel`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/mods/$cameraId/$cameraId.dll"] = byteArrayOf(7)
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertArrayEquals(byteArrayOf(7), fs.files["$root/mods/$cameraId/$cameraId.dll.pre-panel"])
        assertArrayEquals(byteArrayOf(11, 12), fs.files["$root/mods/$cameraId/$cameraId.dll"])
        // A second update must not overwrite the original backup.
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertArrayEquals(byteArrayOf(7), fs.files["$root/mods/$cameraId/$cameraId.dll.pre-panel"])
    }

    @Test fun `flat direct camera dll is moved out of the loader scan`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/mods/$cameraId.dll"] = byteArrayOf(8)
        overlay(fs).install(root, ThemeMode.DARK, true)
        assertFalse(fs.exists("$root/mods/$cameraId.dll"))
        assertArrayEquals(byteArrayOf(8), fs.files["$root/mods/$cameraId.dll.pre-toys"])
        assertArrayEquals(byteArrayOf(11, 12), fs.files["$root/mods/$cameraId/$cameraId.dll"])
        assertEquals(
            "{\"version\":\"2.7.2-android-pinch\"}",
            fs.readText("$root/mods/$cameraId/$cameraId.json"),
        )
    }

    @Test fun `flat direct disabled camera dll is moved out and stays disabled`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/disabled_mods/$cameraId.dll"] = byteArrayOf(8)
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertFalse(fs.exists("$root/disabled_mods/$cameraId.dll"))
        assertArrayEquals(byteArrayOf(8), fs.files["$root/disabled_mods/$cameraId.dll.pre-toys"])
        assertArrayEquals(byteArrayOf(11, 12), fs.files["$root/disabled_mods/$cameraId/$cameraId.dll"])
        assertFalse(fs.exists("$root/mods/$cameraId/$cameraId.dll"))
    }

    @Test fun `updating a disabled speed mod keeps it disabled`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/disabled_mods/$speedId/$speedId.dll"] = byteArrayOf(0)
        overlay(fs).install(root, ThemeMode.LIGHT, false)
        assertArrayEquals(byteArrayOf(5, 6), fs.files["$root/disabled_mods/$speedId/$speedId.dll"])
        assertFalse(fs.exists("$root/mods/$speedId/$speedId.dll"))
    }

    @Test fun `old nested speed dll is backed up once as pre panel`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/mods/$speedId/$speedId.dll"] = byteArrayOf(7)
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertArrayEquals(byteArrayOf(7), fs.files["$root/mods/$speedId/$speedId.dll.pre-panel"])
        assertArrayEquals(byteArrayOf(5, 6), fs.files["$root/mods/$speedId/$speedId.dll"])
        // A second update must not overwrite the original backup.
        overlay(fs).install(root, ThemeMode.SYSTEM, true)
        assertArrayEquals(byteArrayOf(7), fs.files["$root/mods/$speedId/$speedId.dll.pre-panel"])
    }

    @Test fun `flat direct speed dll is moved out of the loader scan`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/mods/$speedId.dll"] = byteArrayOf(8)
        overlay(fs).install(root, ThemeMode.DARK, true)
        assertFalse(fs.exists("$root/mods/$speedId.dll"))
        assertArrayEquals(byteArrayOf(8), fs.files["$root/mods/$speedId.dll.pre-toys"])
        assertArrayEquals(byteArrayOf(5, 6), fs.files["$root/mods/$speedId/$speedId.dll"])
    }

    @Test fun `missing speed asset refuses deployment before writing anything`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        val incomplete = BuiltinOverlay(fs, { dir ->
            if (dir == "cesium/mods/$speedId") listOf("SpeedHackMod.json")
            else assets.keys.filter { it.startsWith("$dir/") }
                .map { it.removePrefix("$dir/").substringBefore('/') }.distinct()
        }, { assets.getValue(it) })
        assertTrue(runCatching { incomplete.install(root, ThemeMode.DARK, true) }.isFailure)
        // Only the pre-existing SDK file: preflight must fail before any copy.
        assertEquals(1, fs.files.size)
        assertFalse(fs.exists("$root/CesiumLoader.Mobile.API.dll"))
        assertFalse(fs.exists("$root/mods/$id/$id.dll"))
    }


    @Test fun `theme sync appends material tokens after the two legacy lines`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/mods/$id/$id.dll"] = byteArrayOf(3)
        overlay(fs).syncAppearance(root, ThemeMode.SYSTEM, true) { "primary=#FFD0BCFF\n" }
        assertEquals("system\ndark\nprimary=#FFD0BCFF\n", fs.readText("$root/data/toys-appearance.txt"))
        // Tokens alone changing must still rewrite the file.
        overlay(fs).syncAppearance(root, ThemeMode.SYSTEM, true) { "primary=#FF6750A4\n" }
        assertEquals("system\ndark\nprimary=#FF6750A4\n", fs.readText("$root/data/toys-appearance.txt"))
    }

    @Test fun `without tokens the appearance file keeps its legacy two lines`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        overlay(fs).install(root, ThemeMode.LIGHT, true)
        assertEquals("light\nlight\n", fs.readText("$root/data/toys-appearance.txt"))
    }

    @Test fun `cleans up legacy CesiumAndroidApi dll when deploying mobile api`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/${BuiltinOverlay.LEGACY_API_DLL}"] = byteArrayOf(99)
        val outcome = overlay(fs).install(root, ThemeMode.DARK, true)
        assertTrue(outcome.cleanedLegacyApi)
        assertFalse(outcome.overlayDisabled)
        assertFalse(fs.exists("$root/${BuiltinOverlay.LEGACY_API_DLL}"))
        assertArrayEquals(byteArrayOf(1, 2), fs.files["$root/CesiumLoader.Mobile.API.dll"])
    }

    @Test fun `duplicate overlay in both mods and disabled_mods resolves to enabled`() {
        val fs = InMemoryLoaderFs()
        fs.files["$root/sdk/CesiumLoader.SDK.dll"] = byteArrayOf(9)
        fs.files["$root/mods/$id/$id.dll"] = byteArrayOf(7)
        fs.files["$root/disabled_mods/$id/$id.dll"] = byteArrayOf(8)
        val outcome = overlay(fs).install(root, ThemeMode.SYSTEM, false)
        assertFalse(outcome.overlayDisabled)
        assertArrayEquals(byteArrayOf(3, 4), fs.files["$root/mods/$id/$id.dll"])
        assertFalse(fs.exists("$root/disabled_mods/$id/$id.dll"))
        assertEquals(BuiltinOverlay.State.ENABLED, overlay(fs).state(root))
    }

    @Test fun `state and enableOverlay reflect and restore disabled overlay`() {
        val fs = InMemoryLoaderFs()
        val sut = overlay(fs)
        assertEquals(BuiltinOverlay.State.MISSING, sut.state(root))
        fs.files["$root/disabled_mods/$id/$id.dll"] = byteArrayOf(3, 4)
        assertEquals(BuiltinOverlay.State.DISABLED, sut.state(root))
        sut.enableOverlay(root)
        assertEquals(BuiltinOverlay.State.ENABLED, sut.state(root))
        assertTrue(fs.exists("$root/mods/$id/$id.dll"))
        assertFalse(fs.exists("$root/disabled_mods/$id/$id.dll"))
    }

}
