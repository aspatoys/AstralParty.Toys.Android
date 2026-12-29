package com.hiynet.aspatoys.data.market

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class RangeDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun downloadsMultiThreadedWithRangeAndVerifiesSha256() {
        val payload = ByteArray(1_600_000) { (it * 31 + 7).toByte() }
        val expectedSha = sha256(payload)
        val rangeRequests = AtomicInteger(0)

        val server = ServerSocket(0)
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        val reqLine = reader.readLine() ?: return@use
                        var rangeHeader: String? = null
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Range:", true)) rangeHeader = line.substringAfter(':').trim()
                        }
                        val out = s.getOutputStream()
                        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                            rangeRequests.incrementAndGet()
                            val parts = rangeHeader.removePrefix("bytes=").split('-')
                            val start = parts[0].toInt()
                            val end = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toInt()?.coerceAtMost(payload.lastIndex)
                                ?: payload.lastIndex
                            val len = end - start + 1
                            val head = "HTTP/1.1 206 Partial Content\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "ETag: \"test-etag\"\r\n" +
                                "Content-Range: bytes $start-$end/${payload.size}\r\n" +
                                "Content-Length: $len\r\n" +
                                "Connection: close\r\n\r\n"
                            out.write(head.toByteArray())
                            out.write(payload, start, len)
                        } else {
                            val head = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                            out.write(head.toByteArray())
                            out.write(payload)
                        }
                        out.flush()
                    }
                }
            }
        }

        try {
            val target = File(temp.root, "pack.zip")
            val result = RangeDownloader.download(
                url = "http://127.0.0.1:${server.localPort}/pack.zip",
                target = target,
                headers = mapOf("User-Agent" to "Test/1.0"),
                expectedSha256 = expectedSha,
                maxPackageBytes = 10L * 1024 * 1024,
                maxThreads = 4,
                resumeCacheDir = File(temp.root, "resume"),
            )

            assertEquals(expectedSha, result.sha256)
            assertEquals(true, result.sha256Matches)
            assertEquals(payload.size.toLong(), result.sizeBytes)
            assertArrayEquals(payload, target.readBytes())
            assertTrue("expected multiple Range requests, got ${rangeRequests.get()}", rangeRequests.get() >= 2)
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    @Test
    fun fallsBackToSingleStreamWhenServerIgnoresRange() {
        val payload = ByteArray(128_000) { (it % 251).toByte() }
        val expectedSha = sha256(payload)
        val server = ServerSocket(0)
        val worker = thread(isDaemon = true) {
            val socket = runCatching { server.accept() }.getOrNull() ?: return@thread
            socket.use { s ->
                val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val out = s.getOutputStream()
                val head = "HTTP/1.1 200 OK\r\nContent-Length: ${payload.size}\r\nConnection: close\r\n\r\n"
                out.write(head.toByteArray())
                out.write(payload)
                out.flush()
            }
        }

        try {
            val target = File(temp.root, "single.zip")
            val result = RangeDownloader.download(
                url = "http://127.0.0.1:${server.localPort}/single.zip",
                target = target,
                headers = emptyMap(),
                expectedSha256 = expectedSha,
                maxPackageBytes = 10L * 1024 * 1024,
                maxThreads = 6,
                resumeCacheDir = File(temp.root, "resume-single"),
            )
            assertEquals(expectedSha, result.sha256)
            assertEquals(true, result.sha256Matches)
            assertArrayEquals(payload, target.readBytes())
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    @Test
    fun reusesVerifiedLocalCacheWithoutNetworkRequests() {
        val payload = ByteArray(64_000) { (it * 13 + 3).toByte() }
        val expectedSha = sha256(payload)
        val requests = AtomicInteger(0)
        val server = ServerSocket(0)
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                requests.incrementAndGet()
                socket.close()
            }
        }

        try {
            val target = File(temp.root, "cached.zip").apply { writeBytes(payload) }
            val resumeDir = File(temp.root, "resume-cached").apply { mkdirs() }
            val cacheKey = "sha-" + expectedSha.take(48)
            val stalePart = File(resumeDir, "$cacheKey.part").apply { writeText("stale") }
            val staleMeta = File(resumeDir, "$cacheKey.part.json").apply { writeText("{}") }
            var reportedPercent: Int? = null

            val result = RangeDownloader.download(
                url = "http://127.0.0.1:${server.localPort}/cached.zip",
                target = target,
                headers = emptyMap(),
                expectedSha256 = expectedSha,
                maxPackageBytes = 10L * 1024 * 1024,
                resumeCacheDir = resumeDir,
                onProgress = { reportedPercent = it.percent },
            )

            assertTrue("Should reuse verified cached file", result.fromCache)
            assertEquals(true, result.sha256Matches)
            assertEquals(expectedSha, result.sha256)
            assertEquals(payload.size.toLong(), result.sizeBytes)
            assertEquals(100, reportedPercent)
            assertEquals("Must not hit the network on verified cache hit", 0, requests.get())
            assertTrue("Stale part file should be cleaned on cache hit", !stalePart.exists())
            assertTrue("Stale meta file should be cleaned on cache hit", !staleMeta.exists())
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    @Test
    fun redownloadsWhenCachedHashMismatchesOrExpectedShaIsBlank() {
        val fresh = ByteArray(16_000) { (it * 7 + 1).toByte() }
        val freshSha = sha256(fresh)
        val requests = AtomicInteger(0)
        val server = ServerSocket(0)
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                requests.incrementAndGet()
                thread(isDaemon = true) {
                    socket.use { s ->
                        val reader = BufferedReader(InputStreamReader(s.getInputStream()))
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                        val out = s.getOutputStream()
                        val head = "HTTP/1.1 200 OK\r\nContent-Length: ${fresh.size}\r\nConnection: close\r\n\r\n"
                        out.write(head.toByteArray())
                        out.write(fresh)
                        out.flush()
                    }
                }
            }
        }

        try {
            val target = File(temp.root, "mismatch.zip").apply { writeText("corrupted-old-bytes") }
            val mismatchResult = RangeDownloader.download(
                url = "http://127.0.0.1:${server.localPort}/mismatch.zip",
                target = target,
                headers = emptyMap(),
                expectedSha256 = freshSha,
                maxPackageBytes = 10L * 1024 * 1024,
                resumeCacheDir = File(temp.root, "resume-mismatch"),
            )
            assertTrue("Mismatched cache must not be reused", !mismatchResult.fromCache)
            assertEquals(true, mismatchResult.sha256Matches)
            assertArrayEquals(fresh, target.readBytes())
            assertEquals(1, requests.get())

            val blankShaResult = RangeDownloader.download(
                url = "http://127.0.0.1:${server.localPort}/mismatch.zip",
                target = target,
                headers = emptyMap(),
                expectedSha256 = "",
                maxPackageBytes = 10L * 1024 * 1024,
                resumeCacheDir = File(temp.root, "resume-mismatch"),
            )
            assertTrue("Blank expected SHA-256 must not reuse cache", !blankShaResult.fromCache)
            assertEquals(null, blankShaResult.sha256Matches)
            assertEquals(2, requests.get())
        } finally {
            server.close()
            worker.join(2000)
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
