package com.hiynet.aspatoys.installer

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

object ProcessStreamWriter {
    fun write(process: Process, source: InputStream) {
        transfer(process, source, timeoutSeconds = 15, captureOutput = false)
    }

    internal fun writeBatch(
        process: Process,
        source: InputStream,
        timeoutSeconds: Long = 120,
        onLine: (String) -> Unit = {},
    ): String = transfer(process, source, timeoutSeconds = timeoutSeconds, captureOutput = true, onLine = onLine)

    /**
     * 流式读取子进程标准输出（例如 `tar -cf -` 批量拉取），同步在守护线程中排空 stderr 防止阻塞。
     */
    internal fun readStream(
        process: Process,
        timeoutSeconds: Long = 120,
        onStream: (InputStream) -> Unit,
    ) {
        val errors = StringBuffer()
        val stderr = Thread {
            runCatching {
                process.errorStream.bufferedReader().use { reader ->
                    val buffer = CharArray(2048)
                    while (true) {
                        val count = reader.read(buffer)
                        if (count < 0) break
                        synchronized(errors) {
                            val remaining = 8192 - errors.length
                            if (remaining > 0) errors.append(buffer, 0, minOf(count, remaining))
                        }
                    }
                }
            }
        }.apply { isDaemon = true; start() }

        var failure: Throwable? = null
        try {
            BufferedInputStream(process.inputStream, 64 * 1024).use { onStream(it) }
        } catch (error: Throwable) {
            failure = error
            runCatching { process.destroy() }
        }

        val completed = CountDownLatch(1)
        val exit = AtomicReference<Int?>()
        val waitFailure = AtomicReference<Throwable?>()
        Thread {
            try { exit.set(process.waitFor()) }
            catch (error: Exception) { waitFailure.set(error) }
            finally { completed.countDown() }
        }.apply { isDaemon = true; start() }

        val finished = completed.await(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            runCatching { process.destroy() }
            runCatching { process.errorStream.close(); process.inputStream.close() }
        }
        stderr.join(2000)

        val code = if (!finished) "超时" else exit.get()?.toString() ?: "等待失败"
        if (failure != null || !finished || code != "0") {
            throw IllegalStateException(
                "读取通道失败（退出码 $code）：" +
                    errors.toString().trim().ifEmpty { "远端未返回错误输出" } +
                    (failure?.let { "；读取：${it.message ?: it.javaClass.simpleName}" } ?: "") +
                    (waitFailure.get()?.let { "；等待进程：${it.message}" } ?: ""),
                failure ?: waitFailure.get(),
            )
        }
    }

    private fun transfer(process: Process, source: InputStream, timeoutSeconds: Long, captureOutput: Boolean,
                         onLine: (String) -> Unit = {}): String {
        val errors = StringBuffer()
        val output = StringBuffer()
        fun drain(input: InputStream, target: StringBuffer) = Thread {
            runCatching { input.bufferedReader().use { reader ->
                if (captureOutput && target === output) {
                    // Only the trusted batch protocol writes stdout. UI failures must not close the pipe.
                    reader.forEachLine { line ->
                        if (output.length < 8192) output.appendLine(line)
                        runCatching { onLine(line) }
                    }
                    return@use
                }
                val buffer = CharArray(2048)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    if (captureOutput || target === errors) synchronized(target) {
                        val remaining = 8192 - target.length
                        if (remaining > 0) target.append(buffer, 0, minOf(count, remaining))
                    }
                }
            } }
        }.apply { isDaemon = true; start() }
        val stderr = drain(process.errorStream, errors)
        val stdout = drain(process.inputStream, output)
        var failure: Throwable? = null
        try {
            BufferedOutputStream(process.outputStream, 64 * 1024).use { out ->
                source.copyTo(out, 64 * 1024)
                out.flush()
            }
        }
        catch (error: Exception) { failure = error }
        // Let an early-exiting child report why it closed stdin before destroying it.
        // ShizukuRemoteProcess implements waitFor(), but its timed API has a different name.
        // Android's inherited timed wait polls exitValue(), whose Binder exception can escape.
        val completed = CountDownLatch(1)
        val exit = AtomicReference<Int?>()
        val waitFailure = AtomicReference<Throwable?>()
        Thread {
            try { exit.set(process.waitFor()) }
            catch (error: Exception) { waitFailure.set(error) }
            finally { completed.countDown() }
        }.apply { isDaemon = true; start() }
        val finished = completed.await(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            runCatching { process.destroy() }
            runCatching { process.errorStream.close(); process.inputStream.close() }
        }
        stderr.join(2000); stdout.join(2000)
        val code = if (!finished) "超时" else exit.get()?.toString() ?: "等待失败"
        if (failure != null || !finished || code != "0") {
            val progress = if (captureOutput) output.lines().lastOrNull { it.isNotBlank() } else null
            throw IllegalStateException("写入通道失败（退出码 $code）：" +
                errors.toString().trim().ifEmpty { "远端未返回错误输出" } +
                (progress?.let { "；最后回执：$it" } ?: "") +
                (failure?.let { "；传输：${it.message}" } ?: "") +
                (waitFailure.get()?.let { "；等待进程：${it.message}" } ?: ""), failure ?: waitFailure.get())
        }
        return output.toString()
    }
}
