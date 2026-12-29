package com.hiynet.aspatoys.data.market

import com.hiynet.aspatoys.core.Http
import com.hiynet.aspatoys.core.HttpCancellation
import com.hiynet.aspatoys.core.HttpCancelledException
import com.hiynet.aspatoys.core.HttpRequestException
import com.hiynet.aspatoys.core.HttpResource
import com.hiynet.aspatoys.core.HttpStatusException
import com.hiynet.aspatoys.core.long
import com.hiynet.aspatoys.core.objectArray
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.ceil

/**
 * 多线程 HTTP Range 分段下载引擎（与桌面版 `WorkshopDownloadEngine` 口径一致）：
 *
 * - 支持 `.part` + `.part.json` 本地断点续传；
 * - 首包以 `Range: bytes=0-524287` 探测：返回 200 时单流直写不浪费请求，返回 206 时消费首片并并发拉取剩余分片；
 * - 分片失败按指数退避自动重试（最多 3 次），支持 412/416/200 自动重置；
 * - 全部完成后全量校验 SHA-256 并原子替换目标文件。
 */
object RangeDownloader {
    const val DefaultThreads = 6
    const val MinThreads = 1
    const val MaxThreads = 16

    private const val InitialProbeChunkBytes = 512L * 1024
    private const val LargeChunkBytes = 4L * 1024 * 1024
    private const val LargePackageThreshold = 32L * 1024 * 1024
    private const val BufferBytes = 128 * 1024
    private const val MaxRetries = 3

    private data class Segment(
        val index: Int,
        val start: Long,
        val end: Long,
        @Volatile var downloaded: Long = 0L,
    ) {
        val length: Long get() = end - start + 1
    }

    private data class ResumeState(
        val url: String,
        val effectiveUrl: String,
        val totalBytes: Long,
        val expectedSha256: String,
        val etag: String,
        val segments: List<Segment>,
    ) {
        fun totalDownloaded(): Long = segments.sumOf { it.downloaded }
        fun isCompleted(): Boolean = segments.all { it.downloaded >= it.length }
    }

    private class RangeResetException : Exception()

    fun download(
        url: String,
        target: File,
        headers: Map<String, String>,
        expectedSha256: String?,
        maxPackageBytes: Long,
        maxThreads: Int = DefaultThreads,
        resumeCacheDir: File? = null,
        onProgress: (DownloadProgress) -> Unit = {},
        cancellation: HttpCancellation? = null,
    ): PackageDownloadResult {
        cancellation?.throwIfCancelled()
        val absolute = url.trim()
        if (absolute.isEmpty()) throw MarketException("缺少下载地址。")

        val threads = maxThreads.coerceIn(MinThreads, MaxThreads)
        val normalizedExpected = expectedSha256?.trim()?.lowercase().orEmpty()
        target.parentFile?.mkdirs()

        val cacheDir = (resumeCacheDir ?: File(target.parentFile, ".resume")).apply { mkdirs() }
        cleanupStale(cacheDir)

        val cacheKey = buildCacheKey(absolute, normalizedExpected)
        val partFile = File(cacheDir, "$cacheKey.part")
        val metaFile = File(cacheDir, "$cacheKey.part.json")

        // 0. 本地目标文件已完整存在且 SHA-256 匹配时直接复用，避免安装失败重试重复下载。
        if (normalizedExpected.isNotEmpty() && target.isFile) {
            val cachedSize = target.length()
            if (cachedSize in 1..maxPackageBytes) {
                val cachedSha = try {
                    sha256File(target, cancellation)
                } catch (cancelled: HttpCancelledException) {
                    throw cancelled
                } catch (_: IOException) {
                    ""
                }
                if (cachedSha.equals(normalizedExpected, ignoreCase = true)) {
                    runCatching {
                        metaFile.delete()
                        partFile.delete()
                    }
                    onProgress(
                        DownloadProgress(
                            receivedBytes = cachedSize,
                            totalBytes = cachedSize,
                            speedBytesPerSec = 0L,
                            activeThreads = 1,
                            resumed = false,
                        ),
                    )
                    return PackageDownloadResult(
                        filePath = target.path,
                        sha256 = cachedSha,
                        sizeBytes = cachedSize,
                        sha256Matches = true,
                        expectedSha256 = normalizedExpected,
                        fromCache = true,
                    )
                }
            }
        }

        // 1. 尝试断点续传
        val existing = tryLoadResume(partFile, metaFile, absolute, normalizedExpected, maxPackageBytes)
        if (existing != null) {
            try {
                return runMultiSegment(
                    originalUrl = absolute,
                    effectiveUrl = existing.effectiveUrl.ifBlank { absolute },
                    headers = headers,
                    target = target,
                    partFile = partFile,
                    metaFile = metaFile,
                    state = existing,
                    threads = threads,
                    resumed = true,
                    initialResource = null,
                    initialFrom = 0L,
                    initialTo = -1L,
                    expectedSha256 = normalizedExpected,
                    onProgress = onProgress,
                    cancellation = cancellation,
                )
            } catch (_: RangeResetException) {
                metaFile.delete()
                partFile.delete()
            }
        }

        // 2. 首包探针请求（threads > 1 时附带 Range）
        val probeHeaders = if (threads > 1) headers + ("Range" to "bytes=0-${InitialProbeChunkBytes - 1}") else headers
        val initial = openOrThrow(absolute, probeHeaders, cancellation)
        return try {
            val contentRange = parseContentRange(initial.contentRange)
            if (initial.statusCode == 206 && contentRange != null && contentRange.total > 0) {
                val totalBytes = contentRange.total
                if (totalBytes > maxPackageBytes) {
                    throw MarketException(
                        "安装包有 ${"%.1f".format(totalBytes / 1024.0 / 1024.0)} MB，超过 ${maxPackageBytes / 1024 / 1024} MB 上限。",
                    )
                }
                val effective = initial.finalUrl.ifBlank { absolute }
                val state = createInitialState(
                    url = absolute,
                    effectiveUrl = effective,
                    totalBytes = totalBytes,
                    expectedSha256 = normalizedExpected,
                    etag = initial.etag.orEmpty(),
                    threads = threads,
                )
                partFile.delete()
                RandomAccessFile(partFile, "rw").use { it.setLength(totalBytes) }
                saveStateAtomic(metaFile, state)

                runMultiSegment(
                    originalUrl = absolute,
                    effectiveUrl = effective,
                    headers = headers,
                    target = target,
                    partFile = partFile,
                    metaFile = metaFile,
                    state = state,
                    threads = threads,
                    resumed = false,
                    initialResource = initial,
                    initialFrom = contentRange.from,
                    initialTo = contentRange.to,
                    expectedSha256 = normalizedExpected,
                    onProgress = onProgress,
                    cancellation = cancellation,
                )
            } else {
                downloadSingleStream(
                    resource = initial,
                    target = target,
                    maxPackageBytes = maxPackageBytes,
                    expectedSha256 = normalizedExpected,
                    onProgress = onProgress,
                    cancellation = cancellation,
                )
            }
        } finally {
            initial.close()
        }
    }

    private fun runMultiSegment(
        originalUrl: String,
        effectiveUrl: String,
        headers: Map<String, String>,
        target: File,
        partFile: File,
        metaFile: File,
        state: ResumeState,
        threads: Int,
        resumed: Boolean,
        initialResource: HttpResource?,
        initialFrom: Long,
        initialTo: Long,
        expectedSha256: String,
        onProgress: (DownloadProgress) -> Unit,
        cancellation: HttpCancellation?,
    ): PackageDownloadResult {
        val stateLock = Any()
        val speed = SpeedTracker(state.totalBytes, state.totalDownloaded(), threads, resumed)
        val lastReportMs = AtomicLong(0L)
        val lastSaveMs = AtomicLong(System.currentTimeMillis())

        fun report(force: Boolean = false) {
            val now = System.currentTimeMillis()
            val prev = lastReportMs.get()
            if (!force && now - prev < 180L) return
            if (force || lastReportMs.compareAndSet(prev, now)) {
                onProgress(speed.snapshot())
            }
        }

        fun saveState(force: Boolean = false) {
            val now = System.currentTimeMillis()
            val prev = lastSaveMs.get()
            if (!force && now - prev < 1000L) return
            if (force || lastSaveMs.compareAndSet(prev, now)) {
                synchronized(stateLock) {
                    runCatching { saveStateAtomic(metaFile, state) }
                }
            }
        }

        report(force = true)

        RandomAccessFile(partFile, "rw").use { raf ->
            val channel = raf.channel
            try {
                // 先消费首包 0..initialTo
                if (initialResource != null && initialTo >= initialFrom) {
                    val buf = ByteArray(BufferBytes)
                    var writeOffset = initialFrom
                    val expectedEnd = initialTo + 1
                    while (writeOffset < expectedEnd) {
                        cancellation?.throwIfCancelled()
                        val read = initialResource.input.read(buf)
                        if (read <= 0) break
                        val toWrite = minOf(read.toLong(), expectedEnd - writeOffset).toInt()
                        writeFully(channel, buf, toWrite, writeOffset)
                        synchronized(stateLock) { markBytesDownloaded(state, writeOffset, toWrite) }
                        writeOffset += toWrite
                        speed.addBytes(toWrite.toLong())
                        report()
                        saveState()
                    }
                    saveState(force = true)
                }

                if (!state.isCompleted()) {
                    val pending = ConcurrentLinkedQueue(
                        state.segments.filter { it.downloaded < it.length }.sortedBy { it.index },
                    )
                    if (pending.isNotEmpty()) {
                        val workerCount = minOf(threads, pending.size).coerceIn(MinThreads, MaxThreads)
                        speed.updateActiveThreads(workerCount)
                        report(force = true)
                        val pool = Executors.newFixedThreadPool(workerCount)
                        val failure = AtomicReference<Throwable?>(null)
                        try {
                            val futures = List<Future<*>>(workerCount) {
                                pool.submit {
                                    val buf = ByteArray(BufferBytes)
                                    while (failure.get() == null) {
                                        val seg = pending.poll() ?: break
                                        try {
                                            downloadSegment(
                                                originalUrl = originalUrl,
                                                effectiveUrl = effectiveUrl,
                                                headers = headers,
                                                channel = channel,
                                                state = state,
                                                segment = seg,
                                                buffer = buf,
                                                stateLock = stateLock,
                                                speed = speed,
                                                onReport = { report(false) },
                                                onSave = { saveState(false) },
                                                cancellation = cancellation,
                                            )
                                        } catch (t: Throwable) {
                                            failure.compareAndSet(null, t)
                                            break
                                        }
                                    }
                                }
                            }
                            for (f in futures) {
                                try {
                                    f.get()
                                } catch (e: Exception) {
                                    failure.compareAndSet(null, e.cause ?: e)
                                }
                            }
                        } finally {
                            pool.shutdownNow()
                        }
                        failure.get()?.let { throw it }
                    }
                }
                channel.force(true)
            } catch (t: Throwable) {
                saveState(force = true)
                throw t
            }
        }

        // 全量 SHA-256 校验后原子落盘
        val sha = sha256File(partFile, cancellation)
        if (target.exists()) target.delete()
        if (!partFile.renameTo(target)) {
            partFile.copyTo(target, overwrite = true)
            partFile.delete()
        }
        metaFile.delete()

        onProgress(
            DownloadProgress(
                receivedBytes = state.totalBytes,
                totalBytes = state.totalBytes,
                speedBytesPerSec = speed.speedBytesPerSec(),
                activeThreads = speed.activeThreads,
                resumed = resumed,
            ),
        )
        return PackageDownloadResult(
            filePath = target.path,
            sha256 = sha,
            sizeBytes = state.totalBytes,
            sha256Matches = if (expectedSha256.isEmpty()) null else sha.equals(expectedSha256, ignoreCase = true),
            expectedSha256 = expectedSha256,
        )
    }

    private fun downloadSegment(
        originalUrl: String,
        effectiveUrl: String,
        headers: Map<String, String>,
        channel: FileChannel,
        state: ResumeState,
        segment: Segment,
        buffer: ByteArray,
        stateLock: Any,
        speed: SpeedTracker,
        onReport: () -> Unit,
        onSave: () -> Unit,
        cancellation: HttpCancellation?,
    ) {
        var targetUrl = effectiveUrl
        for (attempt in 0..MaxRetries) {
            cancellation?.throwIfCancelled()
            val (offsetStart, remainingStart) = synchronized(stateLock) {
                (segment.start + segment.downloaded) to (segment.length - segment.downloaded)
            }
            if (remainingStart <= 0L) return

            val reqHeaders = LinkedHashMap(headers).apply {
                put("Range", "bytes=$offsetStart-${segment.end}")
                if (state.etag.isNotBlank()) put("If-Range", state.etag)
            }
            try {
                val res = try {
                    Http.open(targetUrl, reqHeaders, connectTimeoutMs = 20_000, readTimeoutMs = 60_000, cancellation = cancellation)
                } catch (status: HttpStatusException) {
                    if (targetUrl != originalUrl && status.statusCode in setOf(401, 403, 410)) {
                        targetUrl = originalUrl
                        continue
                    }
                    if (status.statusCode in setOf(412, 416)) throw RangeResetException()
                    if ((status.statusCode == 429 || status.statusCode >= 500) && attempt < MaxRetries) {
                        Thread.sleep(350L shl attempt)
                        continue
                    }
                    throw mapStatusError(status)
                }

                res.use { resource ->
                    if (resource.statusCode == 200) throw RangeResetException()
                    var offset = offsetStart
                    var remaining = remainingStart
                    while (remaining > 0L) {
                        cancellation?.throwIfCancelled()
                        val read = resource.input.read(buffer)
                        if (read <= 0) break
                        val toWrite = minOf(read.toLong(), remaining).toInt()
                        writeFully(channel, buffer, toWrite, offset)
                        synchronized(stateLock) { segment.downloaded += toWrite }
                        offset += toWrite
                        remaining -= toWrite
                        speed.addBytes(toWrite.toLong())
                        onReport()
                        onSave()
                    }
                    if (remaining == 0L) {
                        onSave()
                        return
                    }
                    if (attempt < MaxRetries) {
                        Thread.sleep(300L shl attempt)
                        continue
                    }
                    throw MarketException("分片下载未完成：连接意外中断。")
                }
            } catch (cancelled: HttpCancelledException) {
                throw cancelled
            } catch (reset: RangeResetException) {
                throw reset
            } catch (err: IOException) {
                if (attempt < MaxRetries) {
                    Thread.sleep(400L shl attempt)
                    continue
                }
                throw MarketException(err.message ?: "分片下载失败。", err)
            }
        }
    }

    private fun downloadSingleStream(
        resource: HttpResource,
        target: File,
        maxPackageBytes: Long,
        expectedSha256: String,
        onProgress: (DownloadProgress) -> Unit,
        cancellation: HttpCancellation?,
    ): PackageDownloadResult {
        val total = resource.contentLength
        if (total != null && total > maxPackageBytes) {
            throw MarketException(
                "安装包有 ${"%.1f".format(total / 1024.0 / 1024.0)} MB，超过 ${maxPackageBytes / 1024 / 1024} MB 上限。",
            )
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val speed = SpeedTracker(total ?: 0L, 0L, initialThreads = 1, resumed = false)
        var received = 0L
        var written = false
        var lastReport = 0L
        try {
            resource.input.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(BufferBytes)
                    onProgress(DownloadProgress(0, total, 0, 1, false))
                    while (true) {
                        cancellation?.throwIfCancelled()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        received += read
                        if (received > maxPackageBytes) {
                            throw MarketException("下载超过 ${maxPackageBytes / 1024 / 1024} MB 上限，已中止。")
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        speed.addBytes(read.toLong())
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 180L) {
                            lastReport = now
                            onProgress(DownloadProgress(received, total, speed.speedBytesPerSec(), 1, false))
                        }
                    }
                    output.flush()
                    written = true
                }
            }
        } finally {
            if (!written) target.delete()
        }
        onProgress(DownloadProgress(received, total, speed.speedBytesPerSec(), 1, false))
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        return PackageDownloadResult(
            filePath = target.path,
            sha256 = sha,
            sizeBytes = received,
            sha256Matches = if (expectedSha256.isEmpty()) null else sha.equals(expectedSha256, ignoreCase = true),
            expectedSha256 = expectedSha256,
        )
    }

    // ============================== 辅助函数 ==============================

    private fun openOrThrow(url: String, headers: Map<String, String>, cancellation: HttpCancellation?): HttpResource =
        try {
            Http.open(url, headers, connectTimeoutMs = 20_000, readTimeoutMs = 60_000, cancellation = cancellation)
        } catch (error: HttpStatusException) {
            throw mapStatusError(error)
        } catch (cancelled: HttpCancelledException) {
            throw cancelled
        } catch (error: HttpRequestException) {
            throw MarketException(error.message ?: "无法连接下载地址。", error)
        }

    private fun mapStatusError(error: HttpStatusException): MarketException = MarketException(
        when (error.statusCode) {
            404 -> "下载地址返回 404：作者可能已删除这个版本。"
            503 -> "市场暂时关闭了接口，请稍后再试。"
            else -> "下载失败：${Http.statusMessage(error.statusCode)}"
        },
        error,
    )

    private fun writeFully(channel: FileChannel, bytes: ByteArray, length: Int, offset: Long) {
        val buf = ByteBuffer.wrap(bytes, 0, length)
        var pos = offset
        while (buf.hasRemaining()) {
            pos += channel.write(buf, pos)
        }
    }

    private data class ContentRange(val from: Long, val to: Long, val total: Long)

    private fun parseContentRange(header: String?): ContentRange? {
        if (header.isNullOrBlank()) return null
        val match = Regex("bytes\\s+(\\d+)-(\\d+)/(\\d+)", RegexOption.IGNORE_CASE).find(header.trim()) ?: return null
        val from = match.groupValues[1].toLongOrNull() ?: return null
        val to = match.groupValues[2].toLongOrNull() ?: return null
        val total = match.groupValues[3].toLongOrNull() ?: return null
        if (from < 0 || to < from || total <= to) return null
        return ContentRange(from, to, total)
    }

    private fun createInitialState(
        url: String,
        effectiveUrl: String,
        totalBytes: Long,
        expectedSha256: String,
        etag: String,
        threads: Int,
    ): ResumeState {
        val chunkSize = when {
            totalBytes <= InitialProbeChunkBytes || threads <= 1 -> totalBytes
            totalBytes <= LargePackageThreshold -> maxOf(
                InitialProbeChunkBytes,
                ceil(totalBytes / (threads * 2).toDouble()).toLong(),
            )
            else -> LargeChunkBytes
        }.coerceIn(InitialProbeChunkBytes, LargeChunkBytes)

        val segments = mutableListOf<Segment>()
        var cursor = 0L
        var idx = 0
        while (cursor < totalBytes) {
            val size = if (idx == 0 && totalBytes > InitialProbeChunkBytes) InitialProbeChunkBytes
            else minOf(chunkSize, totalBytes - cursor)
            val end = cursor + size - 1
            segments += Segment(idx++, cursor, end, 0L)
            cursor = end + 1
        }
        return ResumeState(url, effectiveUrl, totalBytes, expectedSha256, etag, segments)
    }

    private fun markBytesDownloaded(state: ResumeState, offset: Long, count: Int) {
        val endOffset = offset + count
        for (seg in state.segments) {
            if (seg.start > endOffset || seg.end < offset) continue
            val segExpectedEnd = minOf(seg.end + 1, endOffset)
            val covered = segExpectedEnd - seg.start
            if (covered > seg.downloaded && covered <= seg.length) {
                seg.downloaded = covered
            }
        }
    }

    private fun saveStateAtomic(metaFile: File, state: ResumeState) {
        val json = buildJsonObject {
            put("url", state.url)
            put("effectiveUrl", state.effectiveUrl)
            put("totalBytes", state.totalBytes)
            put("expectedSha256", state.expectedSha256)
            put("etag", state.etag)
            put("segments", buildJsonArray {
                for (s in state.segments) {
                    add(buildJsonObject {
                        put("index", s.index)
                        put("start", s.start)
                        put("end", s.end)
                        put("downloaded", s.downloaded)
                    })
                }
            })
        }.toString()
        val tmp = File(metaFile.path + ".tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (metaFile.exists()) metaFile.delete()
        tmp.renameTo(metaFile)
    }

    private fun tryLoadResume(
        partFile: File,
        metaFile: File,
        url: String,
        expectedSha256: String,
        maxPackageBytes: Long,
    ): ResumeState? {
        if (!partFile.isFile || !metaFile.isFile) return null
        return runCatching {
            val obj = parseJsonObjectOrNull(metaFile.readText(Charsets.UTF_8)) ?: return null
            val total = obj.long("totalBytes")
            if (total <= 0L || total > maxPackageBytes || partFile.length() != total) return null
            val savedSha = obj.string("expectedSha256")
            if (expectedSha256.isNotEmpty() && !savedSha.equals(expectedSha256, ignoreCase = true)) return null
            if (expectedSha256.isEmpty() && obj.string("url") != url) return null
            val segs = obj.objectArray("segments").map { s ->
                Segment(
                    index = s.long("index").toInt(),
                    start = s.long("start"),
                    end = s.long("end"),
                    downloaded = s.long("downloaded"),
                )
            }
            if (segs.isEmpty()) return null
            ResumeState(
                url = obj.string("url"),
                effectiveUrl = obj.string("effectiveUrl"),
                totalBytes = total,
                expectedSha256 = savedSha,
                etag = obj.string("etag"),
                segments = segs,
            )
        }.getOrNull()
    }

    private fun sha256File(file: File, cancellation: HttpCancellation?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BufferBytes)
            while (true) {
                cancellation?.throwIfCancelled()
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun buildCacheKey(url: String, normalizedSha: String): String {
        if (normalizedSha.isNotEmpty()) {
            return "sha-" + normalizedSha.filter { it.isLetterOrDigit() }.take(48)
        }
        val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return "url-" + hash.joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun cleanupStale(cacheDir: File) {
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        runCatching {
            cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.contains(".part") && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }

    private class SpeedTracker(
        private val totalBytes: Long,
        initialBytes: Long,
        initialThreads: Int,
        private val resumed: Boolean,
    ) {
        @Volatile
        var activeThreads: Int = initialThreads
            private set

        private val received = AtomicLong(initialBytes)
        private val windowLock = Any()
        private val window = ArrayDeque<Pair<Long, Long>>()
        private var windowBytes = 0L

        fun updateActiveThreads(count: Int) { activeThreads = count.coerceAtLeast(1) }

        fun addBytes(count: Long) {
            received.addAndGet(count)
            val now = System.currentTimeMillis()
            synchronized(windowLock) {
                window.addLast(now to count)
                windowBytes += count
                trimLocked(now)
            }
        }

        fun speedBytesPerSec(): Long {
            val now = System.currentTimeMillis()
            synchronized(windowLock) {
                trimLocked(now)
                if (window.isEmpty()) return 0L
                val elapsedMs = (now - window.first().first).coerceAtLeast(250L)
                return (windowBytes * 1000L) / elapsedMs
            }
        }

        fun snapshot(): DownloadProgress = DownloadProgress(
            receivedBytes = received.get(),
            totalBytes = totalBytes.takeIf { it > 0 },
            speedBytesPerSec = speedBytesPerSec(),
            activeThreads = activeThreads,
            resumed = resumed,
        )

        private fun trimLocked(now: Long) {
            val cutoff = now - 2500L
            while (window.isNotEmpty() && window.first().first < cutoff) {
                windowBytes -= window.removeFirst().second
            }
        }
    }
}
