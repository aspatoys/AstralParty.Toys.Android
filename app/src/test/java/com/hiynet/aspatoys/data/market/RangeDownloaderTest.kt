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

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
