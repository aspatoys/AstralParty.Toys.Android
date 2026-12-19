package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ProcessStreamWriter
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PayloadBatchTest {
    @get:Rule val temp = TemporaryFolder()
    private val root = "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader"

    @Test fun rejectsTraversalAndAmbiguousDestinations() {
        val script = PayloadScript(root, null)
        for (path in listOf("$root/../x", "$root/./x", "$root//x", "$root-sibling/x",
            "$root/x\nbad", "$root/x\\y", "$root/a\u0000b", "/data/x")) {
            assertThrows(IllegalArgumentException::class.java) { script.relative(path) }
        }
    }

    @Test fun validatesOrderedResultsAndNamesMissingFile() {
        val paths = listOf("first", "second/config.json")
        PayloadBatch.verifyResults(paths, "OK 0\nSKIP 1\n")
        assertThrows(IllegalStateException::class.java) { PayloadBatch.verifyResults(paths, "SKIP 0\nOK 1") }
        for (response in listOf("OK 0\n", "OK 0\nFAIL 1\n", "OK 0\nOK 0\n")) {
            val error = assertThrows(IllegalStateException::class.java) { PayloadBatch.verifyResults(paths, response) }
            assertTrue(error.message.orEmpty().contains("second"))
        }
    }

    @Test fun stagedFailureIdentifiesTheOriginalFile() {
        val batch = PayloadBatch(InMemoryLoaderFs(), root, LoaderOwnership(exec = { "2000" }),
            { 1L }, { "" }) { _, _ -> error("owner ./.cesium-stage.Abc12345/1") }
        batch.enqueue("$root/mods/A/a.dll", byteArrayOf(1))
        batch.enqueue("$root/mods/B/b.dll", byteArrayOf(2))
        val error = assertThrows(IllegalStateException::class.java) { batch.publish() }
        assertTrue(error.message.orEmpty().contains("mods/B/b.dll"))
    }

    @Test fun oneIdentityAndOneStreamFor85FilesOnBothChannels() {
        for (uid in listOf(0, 2000)) {
            val commands = mutableListOf<String>()
            val owner = LoaderOwnership(exec = { commands.add(it); if (it == "id -u") "$uid" else "10331 1078" })
            var epoch = 1L
            val batch = PayloadBatch(InMemoryLoaderFs(), root, owner, { epoch }, { commands.add(it); "" }) { script, input ->
                commands.add(script)
                assertEquals(uid == 0, script.contains("chown 10331:1078"))
                assertEquals(uid != 0, script.contains("chmod a+rw"))
                assertEquals(1, Regex("for p in './mods' './mods/X';").findAll(script).count())
                assertEquals(85 * 1024 + 1024, input.readBytes().size)
                (0 until 85).joinToString("\n") { "OK $it" }
            }
            repeat(85) { batch.enqueue("$root/mods/X/$it", byteArrayOf(1)) }
            batch.publish()
            assertEquals(if (uid == 0) 4 else 3, commands.size)
            batch.enqueue("$root/installed.json", byteArrayOf(1))
            epoch++
            assertThrows(IllegalStateException::class.java) { batch.publish() }
            assertEquals(if (uid == 0) 4 else 3, commands.size)
        }
    }

    @Test fun snapshotPreservesDisabledAndConfiguration() {
        val dir = "$root/disabled_mods/Example"
        val batch = PayloadBatch(InMemoryLoaderFs(), root, LoaderOwnership(exec = { "2000" }), { 1 },
            { "$dir/Example.dll\u0000$dir/config.json\u0000\u0000$dir\u0000" }) { script, _ ->
            assertTrue(script.contains("'./disabled_mods/Example/Example.dll'"))
            assertFalse(script.contains("'./disabled_mods/Example/config.json'"))
            "OK 0"
        }
        val deployer = BuiltinModDeployer(batch, { path ->
            when (path) {
                "cesium/mods" -> listOf("Example")
                "cesium/mods/Example" -> listOf("Example.dll", "config.json")
                else -> emptyList()
            }
        }, { byteArrayOf(1) })
        val outcome = deployer.deploy(root)
        assertEquals(1, outcome.files)
        assertEquals(listOf("Example"), outcome.disabled)
        batch.publish()
    }

    private fun shell(script: String): Process {
        val sh = listOf("/bin/sh", "C:/Program Files/Git/bin/bash.exe").map(::File).firstOrNull { it.isFile }
        assumeTrue("POSIX shell unavailable", sh != null)
        // Windows command-line parsing strips embedded quotes from bash -c arguments.
        val source = temp.newFile().apply { writeText(script + "\n") }
        return ProcessBuilder(sh!!.absolutePath, source.name).directory(temp.root).start()
    }

    @Test fun realShellPublishesBinaryEscapesPathsAndSkipsConfig() {
        val script = PayloadScript("./game/files/CesiumLoader", null)
        val base = File(temp.root, "game/files/CesiumLoader")
        val dir = File(base, "mods/a'b \$(touch INJECTED)")
        assertTrue(dir.mkdirs())
        File(dir, "config.json").writeText("player")
        val binary = ByteArray(129_537) { it.toByte() }
        val prefix = "./game/files/CesiumLoader/mods/a'b \$(touch INJECTED)"
        val files = linkedMapOf("$prefix/config.json" to "default".toByteArray(), "$prefix/mod.dll" to binary)
        val response = ProcessStreamWriter.writeBatch(shell(script.publish(files)), PayloadArchive.stream(files.values))
        assertEquals("SKIP 0\nOK 1", response.trim())
        assertArrayEquals(binary, File(dir, "mod.dll").readBytes())
        assertEquals("player", File(dir, "config.json").readText())
        assertFalse(File(base, "INJECTED").exists())
        assertFalse(base.listFiles()!!.any { it.name.startsWith(".cesium-stage") })
    }

    @Test fun prepareAndIndexOnlyBatchWorkInRealShell() {
        val path = "./game/files/CesiumLoader"
        val script = PayloadScript(path, null)
        val prepare = shell(script.prepare())
        val listing = prepare.inputStream.readBytes()
        val errors = prepare.errorStream.bufferedReader().readText()
        assertEquals(errors, 0, prepare.waitFor())
        assertArrayEquals(byteArrayOf(0), listing)
        val index = mapOf("$path/installed.json" to "{}".toByteArray())
        val result = ProcessStreamWriter.writeBatch(shell(script.publish(index)), PayloadArchive.stream(index.values))
        assertEquals("OK 0", result.trim())
        assertEquals("{}", File(temp.root, "$path/installed.json").readText())
    }

    @Test fun blocksLinksBeforeRecursiveOwnershipOrPublication() {
        val script = PayloadScript(root, LoaderOwnership.Ids(10331, 1078))
        val prepare = script.prepare()
        assertTrue(prepare.indexOf("find \"\$root\" -type l") in 0 until prepare.indexOf("chown -R"))
        assertFalse(prepare.contains("-exec sh"))
        val publish = script.publish(mapOf("$root/mods/X/x.dll" to byteArrayOf(1)))
        assertTrue(publish.indexOf("[ ! -L \"\$p\" ]") in 0 until publish.indexOf("mkdir \"\$p\""))
        assertTrue(publish.indexOf("fail \"target \$p\"") in 0 until publish.indexOf("mv -f"))
    }

    @Test fun badSecondDigestFailsBeforeAnyReplacement() {
        val script = PayloadScript("./game/files/CesiumLoader", null)
        val base = File(temp.root, "game/files/CesiumLoader")
        assertTrue(base.mkdirs())
        File(base, "first").writeText("before")
        val files = listOf("first", "second").associate { "./game/files/CesiumLoader/$it" to "after".toByteArray() }
        val process = shell(script.publish(files))
        val error = assertThrows(IllegalStateException::class.java) {
            ProcessStreamWriter.writeBatch(process,
                PayloadArchive.stream(listOf("after".toByteArray(), "wrong".toByteArray())))
        }
        assertTrue(error.message.orEmpty(), error.message.orEmpty().contains("second"))
        assertEquals("before", File(base, "first").readText())
        assertFalse(File(base, "second").exists())
    }

    @Test fun simulatedRootRejectsWrongStagedOwnerBeforeReplacement() {
        val path = "./game/files/CesiumLoader"
        val base = File(temp.root, path)
        assertTrue(base.mkdirs())
        val target = File(base, "existing")
        target.writeText("before")
        val files = mapOf("$path/existing" to "replacement".toByteArray())
        val script = PayloadScript(path, LoaderOwnership.Ids(10331, 1078)).publish(files)
        // Stub only the two privileged utilities. Exercise the real shell, tar and checks.
        val stubs = "chown() { [ \"\$1\" = 10331:1078 ]; }\nstat() { echo 0; }\n"
        val process = shell(stubs + script)
        val error = assertThrows(IllegalStateException::class.java) {
            ProcessStreamWriter.writeBatch(process, PayloadArchive.stream(files.values))
        }
        assertTrue(error.message.orEmpty(), error.message.orEmpty().contains("owner "))
        assertEquals("before", target.readText())
    }
}
