package com.hiynet.aspatoys.runtime

import android.content.Context
import com.hiynet.aspatoys.installer.UnsupportedRuntimeEdit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.concurrent.TimeUnit

internal data class ResolvedResource(
    val hash: String,
    val bundle: String,
    val fromApk: Boolean,
)

/**
 * Invokes the bundled .NET NativeAOT executable (`libaspatoysrt.so`) as an isolated child process.
 * No ART/JNI signal interference and all peak memory is reclaimed immediately on process exit.
 */
internal class AndroidNativeRuntime(
    private val executableProvider: () -> File,
    private val workRoot: File,
) {
    constructor(context: Context) : this(
        executableProvider = { File(context.applicationInfo.nativeLibraryDir, BINARY_NAME) },
        workRoot = File(context.cacheDir, "aspatoys-runtime"),
    )

    fun version(timeoutSeconds: Long = 15): JsonObject =
        withWorkDir { dir -> parseObject(execute(dir, listOf("version"), timeoutSeconds)) }

    fun patchAssembly(
        input: ByteArray,
        gamePackage: String,
        reference: Boolean,
        timeoutSeconds: Long = 120,
    ): ByteArray = withWorkDir { dir ->
        val inputFile = File(dir, "input.dll").apply { writeBytes(input) }
        val outputFile = File(dir, "output.dll")
        val args = buildList {
            add("assembly")
            add("patch")
            add("--in"); add(inputFile.absolutePath)
            add("--out"); add(outputFile.absolutePath)
            add("--package"); add(gamePackage)
            if (reference) add("--reference")
        }
        execute(dir, args, timeoutSeconds)
        check(outputFile.isFile && outputFile.length() > 0L) { "本地运行时未产出程序集文件" }
        outputFile.readBytes()
    }

    fun resolveResource(
        source: File,
        catalog: ByteArray,
        timeoutSeconds: Long = 120,
    ): ResolvedResource = withWorkDir { dir ->
        val catalogFile = File(dir, "catalog.json").apply { writeBytes(catalog) }
        val args = listOf(
            "resource", "resolve",
            "--in", source.absolutePath,
            "--catalog", catalogFile.absolutePath,
        )
        val json = parseObject(execute(dir, args, timeoutSeconds))
        ResolvedResource(
            hash = json.requireString("hash"),
            bundle = json.requireString("bundle"),
            fromApk = json.requireString("location") == "apk",
        )
    }

    fun convertResource(
        source: File,
        original: File,
        output: File,
        timeoutSeconds: Long = 900,
    ): Long = withWorkDir { dir ->
        val args = listOf(
            "resource", "convert",
            "--in", source.absolutePath,
            "--original", original.absolutePath,
            "--out", output.absolutePath,
        )
        val json = parseObject(execute(dir, args, timeoutSeconds))
        json.requireLong("bytes")
    }

    internal fun <T> withWorkDir(block: (File) -> T): T {
        val dir = File(workRoot, UUID.randomUUID().toString())
        check(dir.mkdirs()) { "无法创建运行时临时目录：${dir.absolutePath}" }
        return try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    internal fun execute(workDir: File, args: List<String>, timeoutSeconds: Long): String {
        val bin = executableProvider()
        check(bin.isFile) { "缺少本地运行时组件（$BINARY_NAME），当前设备架构可能不受支持。" }
        check(bin.canExecute()) { "本地运行时组件不可执行：${bin.absolutePath}" }

        val process = try {
            ProcessBuilder(listOf(bin.absolutePath) + args)
                .directory(workDir)
                .redirectErrorStream(false)
                .start()
        } catch (error: Exception) {
            throw IllegalStateException("无法启动本地运行时组件：${error.message}", error)
        }

        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        val outThread = drainAsync(process.inputStream, stdoutBuf, MAX_CAPTURE_BYTES)
        val errThread = drainAsync(process.errorStream, stderrBuf, MAX_CAPTURE_BYTES)

        val finished = try {
            process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        } catch (error: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw IllegalStateException("本地运行时执行被中断", error)
        }

        if (!finished) {
            process.destroyForcibly()
            runCatching { outThread.join(1_000) }
            runCatching { errThread.join(1_000) }
            throw IllegalStateException("本地运行时执行超时（${timeoutSeconds}s）")
        }

        outThread.join(5_000)
        errThread.join(5_000)

        val stdout = stdoutBuf.toString(Charsets.UTF_8.name()).trim()
        val stderr = stderrBuf.toString(Charsets.UTF_8.name()).trim()
        return when (val exitCode = process.exitValue()) {
            EXIT_OK -> stdout
            EXIT_UNSUPPORTED_RUNTIME -> throw UnsupportedRuntimeEdit(
                stderr.ifBlank { "当前游戏程序集暂不支持离线编辑" }
            )
            else -> throw IllegalStateException(
                stderr.ifBlank { "本地运行时执行失败（退出码 $exitCode）" }
            )
        }
    }

    private fun drainAsync(stream: InputStream, sink: ByteArrayOutputStream, maxBytes: Int): Thread =
        Thread {
            stream.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    val keep = minOf(read, maxBytes - total)
                    if (keep > 0) {
                        sink.write(buffer, 0, keep)
                        total += keep
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }

    private fun parseObject(raw: String): JsonObject =
        Json.parseToJsonElement(raw).jsonObject

    private fun JsonObject.requireString(key: String): String =
        this[key]?.jsonPrimitive?.content ?: throw IllegalStateException("本地运行时返回缺少字段：$key")

    private fun JsonObject.requireLong(key: String): Long =
        this[key]?.jsonPrimitive?.long ?: throw IllegalStateException("本地运行时返回缺少数值字段：$key")

    companion object {
        const val BINARY_NAME = "libaspatoysrt.so"
        const val EXIT_OK = 0
        const val EXIT_UNSUPPORTED_RUNTIME = 2
        private const val MAX_CAPTURE_BYTES = 64 * 1024
    }
}
