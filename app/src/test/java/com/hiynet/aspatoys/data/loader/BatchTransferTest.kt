package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ProcessStreamWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BatchTransferTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun shell(script: String): Process {
        val sh = listOf("/bin/sh", "C:/Program Files/Git/bin/bash.exe").map(::File).firstOrNull { it.isFile }
        assumeTrue("POSIX shell unavailable", sh != null)
        val source = temp.newFile().apply { writeText(script + "\n") }
        return ProcessBuilder(sh!!.absolutePath, source.name).directory(temp.root).start()
    }

    @Test
    fun copyFilesUsesChunkedBatchesForBothShizukuAndRoot() {
        val src = temp.newFolder("pack-src")
        val pairs = (0 until 450).map { i ->
            val rel = "assets/frames/f_%04d.bin".format(i)
            val file = File(src, rel).apply {
                parentFile?.mkdirs()
                writeBytes(byteArrayOf((i and 0xFF).toByte(), ((i shr 8) and 0xFF).toByte(), 0x5A))
            }
            rel to file
        }

        for (uid in listOf(0, 2000)) {
            val execCalls = mutableListOf<String>()
            val batchCalls = mutableListOf<String>()
            val progressTicks = mutableListOf<Pair<Int, Int>>()
            val owner = LoaderOwnership(exec = { cmd ->
                execCalls += cmd
                when {
                    cmd == "id -u" -> "$uid"
                    cmd.startsWith("stat -c '%u %g'") -> "10331 1078"
                    cmd.startsWith("stat -c %u") -> "10331"
                    cmd.startsWith("if [ -d ") -> "accessible"
                    else -> ""
                }
            })
            val fs = ShizukuLoaderFs(
                owner = owner,
                exec = { cmd -> execCalls += cmd; "" },
                writeBatch = { script, input, _, onLine ->
                    batchCalls += script
                    assertEquals(uid == 0, script.contains("chown 10331:1078"))
                    assertEquals(uid != 0, script.contains("chmod a+rw"))
                    assertTrue("script must stay below MAX_ARG_STRLEN", script.toByteArray().size <= BatchCopyScript.MaxScriptBytes)
                    input.readBytes()
                    assertTrue(script.contains("echo \"OK \$i\""))
                    val targets = Regex("""match [0-9a-f]{64} """).findAll(script).count()
                    buildString {
                        for (i in 0 until targets) {
                            val line = "OK $i"
                            onLine(line)
                            appendLine(line)
                        }
                    }
                },
                generation = { 1L },
            )

            fs.copyFiles(
                "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/.stage-test",
                pairs,
            ) { done, total -> progressTicks += done to total }

            // 450 files with MaxFilesPerBatch=200 => 3 tar batches instead of ~12,000+ forks!
            assertEquals("450 files must split into 3 batches", 3, batchCalls.size)
            assertEquals(450 to 450, progressTicks.last())
            assertTrue("progress should be throttled cleanly", progressTicks.size < 100)
        }
    }

    @Test
    fun copyFilesAbortsWhenChannelGenerationChangesBetweenBatches() {
        val src = temp.newFolder("gen-src")
        val pairs = (0 until 210).map { i ->
            val rel = "f$i.txt"
            val file = File(src, rel).apply { writeText("v$i") }
            rel to file
        }
        var gen = 1L
        var batchesRun = 0
        val owner = LoaderOwnership(exec = { cmd ->
            when {
                cmd == "id -u" -> "2000"
                cmd.startsWith("if [ -d ") -> "accessible"
                else -> ""
            }
        })
        val fs = ShizukuLoaderFs(
            owner = owner,
            exec = { "" },
            writeBatch = { script, input, _, _ ->
                batchesRun++
                input.readBytes()
                gen++ // simulate Shizuku disconnect during batch 1
                val targets = Regex("""match [0-9a-f]{64} """).findAll(script).count()
                (0 until targets).joinToString("\n") { "OK $it" }
            },
            generation = { gen },
        )
        val err = assertThrows(IllegalStateException::class.java) {
            fs.copyFiles("/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/.stage-gen", pairs)
        }
        assertEquals(1, batchesRun)
        assertTrue(err.message.orEmpty().contains("提权通道已断开"))
    }

    @Test
    fun batchCopyAndBatchReadRoundTripInRealPosixShellWithSpecialAndLongUtf8Names() {
        val src = temp.newFolder("real-src")
        val dest = temp.newFolder("real-dest")
        val longChinese = "assets/角色皮肤_丛雨幼刀/动画散帧序列_超长路径测试_" + "甲乙丙丁".repeat(12) + "/帧_0001.bin"
        val filesMap = linkedMapOf(
            "manifest.json" to """{"Format":"1.0","Id":"Test.Pack"}""".toByteArray(),
            "empty.dat" to ByteArray(0),
            "assets/a'b \$(touch PWNED)/card.png" to ByteArray(65_537) { (it * 31).toByte() },
            longChinese to ByteArray(4099) { (it xor 0xA5).toByte() },
        )
        val entries = filesMap.map { (rel, bytes) ->
            val f = File(src, rel).apply { parentFile?.mkdirs(); writeBytes(bytes) }
            BatchCopyScript.Entry(rel, f, BatchCopyScript.sha256Hex(f))
        }

        // Write via BatchCopyScript in real shell
        val writeScript = BatchCopyScript.build("./real-dest", entries, ids = null, allowWorldChmod = false)
        val response = ProcessStreamWriter.writeBatch(
            shell(writeScript),
            PayloadArchive.fileStream(entries.map { it.file }, PayloadArchive.MaxTarFileBytes),
        )
        BatchCopyScript.verifyResults(entries, response)
        assertFalse("shell metacharacters must not execute", File(dest, "PWNED").exists())
        assertFalse("temp batch stage must be cleaned", dest.listFiles().orEmpty().any { it.name.startsWith(".cesium-batch") })
        for ((rel, expected) in filesMap) {
            assertArrayEquals("written mismatch: $rel", expected, File(dest, rel).readBytes())
        }

        // Read back via BatchReadScript + TarStreamReader in real shell
        val readScript = BatchReadScript.build("./real-dest", filesMap.keys.toList())
        val readBack = linkedMapOf<String, ByteArray>()
        ProcessStreamWriter.readStream(shell(readScript)) { tarStream ->
            TarStreamReader.read(tarStream) { rel, size, content ->
                val data = content.readBytes()
                assertEquals("tar reported size must match for $rel", size, data.size.toLong())
                readBack[rel] = data
            }
        }
        assertEquals(filesMap.keys, readBack.keys)
        for ((rel, expected) in filesMap) {
            assertArrayEquals("read mismatch: $rel", expected, readBack.getValue(rel))
        }
    }

    @Test
    fun batchCopyBadDigestFailsBeforePublishingAndTranslatesStagedPath() {
        val src = temp.newFolder("bad-src")
        val dest = temp.newFolder("bad-dest")
        val f1 = File(src, "a.bin").apply { writeText("good") }
        val f2 = File(src, "b.bin").apply { writeText("expected") }
        val entries = listOf(
            BatchCopyScript.Entry("a.bin", f1, BatchCopyScript.sha256Hex(f1)),
            BatchCopyScript.Entry("b.bin", f2, BatchCopyScript.sha256Hex(f2)),
        )
        val script = BatchCopyScript.build("./bad-dest", entries, ids = null, allowWorldChmod = false)
        val rawErr = assertThrows(IllegalStateException::class.java) {
            ProcessStreamWriter.writeBatch(
                shell(script),
                PayloadArchive.stream(listOf("good".toByteArray(), "tampered".toByteArray())),
            )
        }
        val translated = BatchCopyScript.translateFailure(entries, rawErr)
        assertTrue(translated.message.orEmpty().contains("b.bin"))
        assertFalse("must not publish any file on staging digest mismatch", File(dest, "a.bin").exists())
        assertFalse(File(dest, "b.bin").exists())
    }

    @Test
    fun batchCopySimulatedRootEnforcesOwnershipCheck() {
        val src = temp.newFolder("root-src")
        val dest = temp.newFolder("root-dest")
        val f = File(src, "x.png").apply { writeText("data") }
        val entries = listOf(BatchCopyScript.Entry("x.png", f, BatchCopyScript.sha256Hex(f)))
        val script = BatchCopyScript.build("./root-dest", entries, ids = LoaderOwnership.Ids(10331, 1078), allowWorldChmod = false)
        val stubs = "chown() { [ \"\$1\" = 10331:1078 ]; }\nstat() { echo 0; }\n"
        val err = assertThrows(IllegalStateException::class.java) {
            ProcessStreamWriter.writeBatch(shell(stubs + script), PayloadArchive.fileStream(listOf(f)))
        }
        assertTrue(err.message.orEmpty().contains("owner "))
        assertFalse(File(dest, "x.png").exists())
    }

    @Test
    fun chunkingRespectsMaxScriptBytesWithVeryLongPaths() {
        val src = temp.newFolder("long-src")
        val entries = (0 until 120).map { i ->
            val rel = "assets/" + "长目录名".repeat(15) + "/item_$i.png"
            val f = File(src, "f$i.png").apply { writeBytes(byteArrayOf(1)) }
            BatchCopyScript.Entry(rel, f, BatchCopyScript.sha256Hex(f))
        }
        val chunks = BatchCopyScript.chunk(
            "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/content-packs/.stage-long",
            entries,
            ids = null,
            allowWorldChmod = true,
            maxScriptBytes = 20_000,
        )
        assertTrue("long paths should split into multiple chunks", chunks.size > 1)
        assertEquals(120, chunks.sumOf { it.first.size })
        for ((_, script) in chunks) {
            assertTrue(script.toByteArray().size <= 20_000)
        }
    }

    @Test
    fun listTreeFilesSkipsDotEntriesAndSortsInRealShell() {
        val dir = temp.newFolder("tree-src")
        File(dir, ".hidden").writeText("skip")
        File(dir, ".dotdir/a.txt").apply { parentFile?.mkdirs(); writeText("skip") }
        File(dir, "z.txt").writeText("1")
        File(dir, "assets/b.png").apply { parentFile?.mkdirs(); writeText("2") }
        val fs = ShizukuLoaderFs(exec = { script ->
            val p = shell(script)
            val out = p.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            assertEquals(0, p.waitFor())
            out
        })
        assertEquals(listOf("assets/b.png", "z.txt"), fs.listTreeFiles("./tree-src", skipDotEntries = true))
        assertEquals(listOf(".dotdir/a.txt", ".hidden", "assets/b.png", "z.txt"), fs.listTreeFiles("./tree-src", skipDotEntries = false))
    }

    @Test
    fun deleteFilesBatchesRemovalsAndHandlesSpecialNamesInRealShell() {
        val root = temp.newFolder("del-src")
        val keep = File(root, "keep.txt").apply { writeText("keep") }
        val f1 = File(root, "a'b \$(touch PWNED).txt").apply { writeText("1") }
        val f2 = File(root, "old dir/nested.dat").apply { parentFile?.mkdirs(); writeText("2") }
        val missing = File(root, "does-not-exist.txt")

        var execCalls = 0
        val fs = ShizukuLoaderFs(exec = { script ->
            execCalls++
            val p = shell(script)
            val out = p.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            assertEquals(0, p.waitFor())
            out
        })

        val removed = fs.deleteFiles(
            listOf(
                f1.path.replace('\\', '/'),
                f1.path.replace('\\', '/'),
                f2.parentFile!!.path.replace('\\', '/'),
                missing.path.replace('\\', '/'),
            ),
        )

        assertEquals(2, removed)
        assertEquals(1, execCalls)
        assertFalse(f1.exists())
        assertFalse(f2.parentFile!!.exists())
        assertFalse("shell metacharacters must not execute", File(temp.root, "PWNED").exists())
        assertTrue(keep.exists())
    }

    @Test
    fun deleteFilesChunksLargeListsBelowMaxScriptBytes() {
        val many = (0 until 450).map { i -> "/sdcard/Android/data/com.feimo.astralparty/files/CesiumLoader/mods/Demo/f_$i.bin" }
        val chunks = BatchDeleteScript.chunk(many)
        assertEquals(3, chunks.size)
        assertTrue(chunks.all { it.toByteArray(Charsets.UTF_8).size <= BatchDeleteScript.MaxScriptBytes })

        val longPaths = (0 until 120).map { i -> "/tmp/" + "长目录名".repeat(15) + "/item_$i.png" }
        val longChunks = BatchDeleteScript.chunk(longPaths, maxScriptBytes = 10_000)
        assertTrue(longChunks.size > 1)
        assertTrue(longChunks.all { it.toByteArray(Charsets.UTF_8).size <= 10_000 })
    }
}
