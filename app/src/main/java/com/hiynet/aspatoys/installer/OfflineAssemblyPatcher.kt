package com.hiynet.aspatoys.installer

import android.content.Context
import android.os.Looper
import com.hiynet.aspatoys.runtime.AndroidNativeRuntime
import java.io.File
import java.io.InputStream

/** Runs the bundled AspaToys.Runtime NativeAOT executable (`libaspatoysrt.so`), without executing game IL. */
internal class OfflineAssemblyPatcher(
    private val runtime: AndroidNativeRuntime,
    private val gamePackage: String,
    private val assertBackgroundThread: () -> Unit = { check(Looper.myLooper() != Looper.getMainLooper()) },
) {
    constructor(context: Context, gamePackage: String) : this(
        runtime = AndroidNativeRuntime(context),
        gamePackage = gamePackage,
    )

    fun patch(input: ByteArray): ByteArray = edit(input, reference = false)

    fun patchReference(input: ByteArray): ByteArray = edit(input, reference = true)

    private fun edit(input: ByteArray, reference: Boolean): ByteArray {
        assertBackgroundThread()
        require(input.size in 1..MAX_ASSEMBLY_SIZE) { "游戏程序集大小超出编辑范围" }
        val output = runtime.patchAssembly(input, gamePackage, reference, PATCH_TIMEOUT_SECONDS)
        require(output.size in 1..MAX_ASSEMBLY_SIZE) { "转换输出大小超出限制" }
        return output
    }

    class ResourceInput(
        val source: File,
        val catalog: ByteArray,
        val output: File,
        val original: (String, String, Boolean) -> InputStream,
    )

    fun convertResource(resourceInput: ResourceInput): String {
        assertBackgroundThread()
        val resolved = runtime.resolveResource(resourceInput.source, resourceInput.catalog, PATCH_TIMEOUT_SECONDS)
        runtime.withWorkDir { dir ->
            val originalFile = File(dir, "original.bundle")
            resourceInput.original(resolved.hash, resolved.bundle, resolved.fromApk).use { input ->
                originalFile.outputStream().use { out -> input.copyTo(out) }
            }
            val writtenBytes = runtime.convertResource(
                source = resourceInput.source,
                original = originalFile,
                output = resourceInput.output,
                timeoutSeconds = CONVERT_TIMEOUT_SECONDS,
            )
            require(writtenBytes in 1..MAX_RESOURCE_OUTPUT_SIZE && resourceInput.output.isFile) {
                "转换输出大小超出限制"
            }
        }
        return resolved.hash
    }

    private companion object {
        const val MAX_ASSEMBLY_SIZE = 32 * 1024 * 1024
        const val MAX_RESOURCE_OUTPUT_SIZE = 256L * 1024 * 1024
        const val PATCH_TIMEOUT_SECONDS = 120L
        const val CONVERT_TIMEOUT_SECONDS = 900L
    }
}
