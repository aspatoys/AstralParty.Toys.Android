package com.hiynet.aspatoys.runtime

import com.hiynet.aspatoys.installer.OfflineAssemblyPatcher
import com.hiynet.aspatoys.installer.UnsupportedRuntimeEdit
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class AndroidNativeRuntimeTest {
    @get:Rule val temp = TemporaryFolder()

    private val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    private fun writeScript(name: String, winBody: String, unixBody: String): File {
        val file = if (isWindows) {
            File(temp.root, "$name.cmd").apply {
                writeText("@echo off\r\n$winBody\r\n", Charsets.UTF_8)
            }
        } else {
            File(temp.root, "$name.sh").apply {
                writeText("#!/bin/sh\n$unixBody\n", Charsets.UTF_8)
            }
        }
        assertTrue(file.setExecutable(true))
        return file
    }

    @Test
    fun versionParsesJsonAndCleansWorkDir() {
        val workRoot = temp.newFolder("work-version")
        val bin = writeScript(
            "ok-version",
            winBody = "echo {\"protocol\":1,\"name\":\"AspaToys.Runtime\",\"dotnet\":\"11.0\",\"capabilities\":[\"assembly-patch\"]}",
            unixBody = "printf '{\"protocol\":1,\"name\":\"AspaToys.Runtime\",\"dotnet\":\"11.0\",\"capabilities\":[\"assembly-patch\"]}\\n'",
        )
        val runtime = AndroidNativeRuntime({ bin }, workRoot)

        val info = runtime.version()
        assertEquals(1, info["protocol"]?.jsonPrimitive?.int)
        assertEquals("AspaToys.Runtime", info["name"]?.jsonPrimitive?.content)
        assertEquals(0, workRoot.listFiles().orEmpty().size)
    }

    @Test
    fun exitCode2MapsToUnsupportedRuntimeEdit() {
        val workRoot = temp.newFolder("work-unsupported")
        val bin = writeScript(
            "unsupported",
            winBody = "echo unsupported-assembly 1>&2\r\nexit /b 2",
            unixBody = "echo 'unsupported-assembly' >&2\nexit 2",
        )
        val runtime = AndroidNativeRuntime({ bin }, workRoot)
        val patcher = OfflineAssemblyPatcher(runtime, "com.feimo.astralparty", assertBackgroundThread = {})

        val error = assertThrows(UnsupportedRuntimeEdit::class.java) {
            patcher.patch(byteArrayOf(1, 2, 3, 4))
        }
        assertTrue(error.message.orEmpty().contains("unsupported-assembly"))
        assertEquals(0, workRoot.listFiles().orEmpty().size)
    }

    @Test
    fun exitCode1MapsToIllegalStateException() {
        val workRoot = temp.newFolder("work-fail")
        val bin = writeScript(
            "fail",
            winBody = "echo broken-input 1>&2\r\nexit /b 1",
            unixBody = "echo 'broken-input' >&2\nexit 1",
        )
        val runtime = AndroidNativeRuntime({ bin }, workRoot)
        val patcher = OfflineAssemblyPatcher(runtime, "com.feimo.astralparty", assertBackgroundThread = {})

        val error = assertThrows(IllegalStateException::class.java) {
            patcher.patch(byteArrayOf(1, 2, 3, 4))
        }
        assertFalse(error is UnsupportedRuntimeEdit)
        assertTrue(error.message.orEmpty().contains("broken-input"))
    }

    @Test
    fun patchWritesOutputAndReadsBackBytes() {
        val workRoot = temp.newFolder("work-patch")
        val bin = writeScript(
            "patch-echo",
            // args: assembly patch --in <in> --out <out> --package <pkg>
            winBody = "copy /Y \"%~4\" \"%~6\" >NUL\r\necho {\"bytes\":4,\"assetHooks\":true}",
            unixBody = "cp \"\$4\" \"\$6\"\nprintf '{\"bytes\":4,\"assetHooks\":true}\\n'",
        )
        val runtime = AndroidNativeRuntime({ bin }, workRoot)
        val patcher = OfflineAssemblyPatcher(runtime, "com.feimo.astralparty", assertBackgroundThread = {})

        val input = byteArrayOf(10, 20, 30, 40)
        val result = patcher.patch(input)
        assertArrayEquals(input, result)
        assertEquals(0, workRoot.listFiles().orEmpty().size)
    }

    @Test
    fun convertResourceRunsResolveThenConvertAndCleansUp() {
        val workRoot = temp.newFolder("work-convert")
        val bin = writeScript(
            "convert-flow",
            winBody = """
                if "%~2"=="resolve" (
                  echo {"hash":"0123456789abcdef0123456789abcdef","bundle":"hero_pack","location":"apk"}
                  exit /b 0
                )
                if "%~2"=="convert" (
                  copy /Y "%~6" "%~8" >NUL
                  echo {"bytes":5}
                  exit /b 0
                )
                exit /b 64
            """.trimIndent().replace("\n", "\r\n"),
            unixBody = """
                if [ "${'$'}2" = "resolve" ]; then
                  printf '{"hash":"0123456789abcdef0123456789abcdef","bundle":"hero_pack","location":"apk"}\n'
                  exit 0
                fi
                if [ "${'$'}2" = "convert" ]; then
                  cp "${'$'}6" "${'$'}8"
                  printf '{"bytes":5}\n'
                  exit 0
                fi
                exit 64
            """.trimIndent(),
        )
        val runtime = AndroidNativeRuntime({ bin }, workRoot)
        val patcher = OfflineAssemblyPatcher(runtime, "com.feimo.astralparty", assertBackgroundThread = {})

        val source = File(temp.root, "win.bundle").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val output = File(temp.root, "android.bundle")
        var observedArgs: Triple<String, String, Boolean>? = null

        val hash = patcher.convertResource(
            OfflineAssemblyPatcher.ResourceInput(
                source = source,
                catalog = "{}".toByteArray(),
                output = output,
                original = { h, b, apk ->
                    observedArgs = Triple(h, b, apk)
                    ByteArrayInputStream(byteArrayOf(5, 6, 7, 8, 9))
                },
            )
        )

        assertEquals("0123456789abcdef0123456789abcdef", hash)
        assertEquals(Triple("0123456789abcdef0123456789abcdef", "hero_pack", true), observedArgs)
        assertArrayEquals(byteArrayOf(5, 6, 7, 8, 9), output.readBytes())
        assertEquals(0, workRoot.listFiles().orEmpty().size)
    }

    @Test
    fun missingExecutableThrowsDescriptiveError() {
        val workRoot = temp.newFolder("work-missing")
        val runtime = AndroidNativeRuntime({ File(temp.root, "nonexistent") }, workRoot)
        assertThrows(IllegalStateException::class.java) {
            runtime.version()
        }
    }
}
