package com.hiynet.aspatoys.data.updates

import com.hiynet.aspatoys.core.HttpCancellation
import com.hiynet.aspatoys.core.HttpRequestException
import com.hiynet.aspatoys.core.HttpResource
import com.hiynet.aspatoys.core.HttpStatusException
import com.hiynet.aspatoys.data.updates.DownloadSource.CNB
import com.hiynet.aspatoys.data.updates.DownloadSource.CUSTOM
import com.hiynet.aspatoys.data.updates.DownloadSource.DIRECT
import com.hiynet.aspatoys.data.updates.DownloadSource.GHFAST
import com.hiynet.aspatoys.data.updates.DownloadSource.GH_PROXY
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DownloadSourcesTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val requested = CopyOnWriteArrayList<String>()

    @After fun tearDown() = main.close()

    private val manifest = """
        {"version":"4.6.1","releaseTag":"modloader-4.6.1","releaseNotes":"",
         "packages":{"loaderZip":{"fileName":"cesium-loader.zip","sha256":"${"a".repeat(64)}","size":10,
          "url":"https://github.com/higashitaniyume/CesiumLoader/releases/download/modloader-4.6.1/cesium-loader.zip"}}}
    """.trimIndent().toByteArray()

    /** 每读一次过去 [stepNanos] 的假网络；[size] 是文件大小。 */
    private class Body(private val head: ByteArray, private val size: Long, private val onRead: (Int) -> Unit = {}) : InputStream() {
        var sent = 0L
        override fun read(): Int = error("只按块读")
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (sent >= size) return -1
            val count = minOf(length.toLong(), size - sent).toInt()
            for (i in 0 until count) buffer[offset + i] = head.getOrElse((sent + i).toInt()) { 0 }
            sent += count
            onRead(count)
            return count
        }
    }

    private fun resource(body: InputStream) = HttpResource(200, null, null, body) {}
    private fun json(bytes: ByteArray = manifest) = resource(Body(bytes, bytes.size.toLong()))

    private fun host(url: String) = java.net.URI(url).host

    @Test fun `latency is the time to the response and uses the real manifest`() {
        var now = 0L
        val probe = SourceProbe("2.3.3", { now }) { url, headers, _ ->
            requested += url
            assertEquals("AstralParty Toys/2.3.3", headers["User-Agent"])
            now += 256_000_000
            json()
        }
        assertEquals(256, probe.latency(DIRECT, "", HttpCancellation()))
        probe.latency(CNB, "", HttpCancellation())
        probe.latency(CUSTOM, "hk.example.com", HttpCancellation())
        assertEquals(
            listOf(
                GitHubUpdates.LOADER_MANIFEST,
                "https://cnb.cool/aspatoys/CesiumLoader/-/releases/latest/download/version.json",
                "https://hk.example.com/" + GitHubUpdates.LOADER_MANIFEST,
            ),
            requested,
        )
    }

    @Test fun `a web page instead of the manifest does not count as reachable`() {
        val probe = SourceProbe("1", { 0 }) { _, _, _ -> json("<html>".toByteArray()) }
        val error = runCatching { probe.latency(GHFAST, "", HttpCancellation()) }.exceptionOrNull() as Exception
        assertEquals("内容不对", SourceProbe.describe(error))
        val speed = runCatching { probe.speed(GHFAST, "", HttpCancellation()) }.exceptionOrNull() as Exception
        assertEquals("内容不对", SourceProbe.describe(speed))
    }

    @Test fun `speed reads a small file to the end`() {
        var now = 0L
        val probe = SourceProbe("1", { now }) { _, _, _ -> resource(Body("PK".toByteArray(), 1_000_000) { now += it * 100L }) }
        // 每字节 100 纳秒，也就是每秒一千万字节。
        assertEquals(10_000_000, probe.speed(CNB, "", HttpCancellation()))
    }

    @Test fun `speed stops at the size and time limits`() {
        var now = 0L
        val large = Body("PK".toByteArray(), Long.MAX_VALUE) { now += 1_000 }
        SourceProbe("1", { now }) { _, _, _ -> resource(large) }.speed(CNB, "", HttpCancellation())
        assertEquals(SourceProbe.SpeedBytes, large.sent)

        now = 0
        val slow = Body("PK".toByteArray(), Long.MAX_VALUE) { now += 1_000_000_000 }
        SourceProbe("1", { now }) { _, _, _ -> resource(slow) }.speed(CNB, "", HttpCancellation())
        assertEquals(3 * 64 * 1024L, slow.sent)
    }

    @Test fun `failures are named briefly`() {
        assertEquals("超时", SourceProbe.describe(HttpRequestException("连接失败", SocketTimeoutException())))
        assertEquals("不可用（403）", SourceProbe.describe(HttpStatusException(403, "")))
        assertEquals("连不上", SourceProbe.describe(HttpRequestException("连接失败", java.net.UnknownHostException())))
    }

    @Test fun `unknown ids fall back like the url mapping does`() {
        assertEquals(GH_PROXY, DownloadSource.of("removed"))
        DownloadSource.entries.forEach { assertEquals(it, DownloadSource.of(it.id)) }
    }

    @Test fun `every mirror named after a host really uses that host`() {
        val named = DownloadSource.entries.filter { '.' in it.label }
        assertEquals(4, named.size)
        for (source in named) assertEquals("https://${source.label}/" + GitHubUpdates.LOADER_PACKAGE, GitHubUpdates.mirrorUrl(GitHubUpdates.LOADER_PACKAGE, source.id, ""))
    }

    private fun checker(limitMs: Long = 10_000, open: (String) -> HttpResource) =
        SourceChecker(CoroutineScope(main), SourceProbe("1") { url, _, _ -> requested += url; open(url) }, Dispatchers.IO, limitMs)

    /** 状态都在「主线程」上改，断言也在那里读。 */
    private fun <T> onMain(block: () -> T): T = runBlocking(main) { block() }
    private fun await(condition: () -> Boolean) = runBlocking { withTimeout(10_000) { while (!onMain(condition)) delay(5) } }

    @Test fun `every source gets a result and a broken one does not stop the rest`() {
        val inFlight = java.util.concurrent.atomic.AtomicInteger()
        val overlaps = java.util.concurrent.atomic.AtomicInteger()
        val checker = checker { url ->
            when {
                host(url) == "ghfast.top" -> throw HttpRequestException("连接失败")
                url.endsWith(".json") -> json()
                else -> {
                    if (inFlight.incrementAndGet() > 1) overlaps.incrementAndGet()
                    Thread.sleep(20)
                    HttpResource(200, null, null, Body("PK".toByteArray(), 100_000)) { inFlight.decrementAndGet() }
                }
            }
        }
        onMain { checker.start("") }
        await { !checker.running }
        onMain {
            val working = DownloadSource.entries - GHFAST - CUSTOM
            for (source in working) assertTrue("$source", checker[source]!!.let { it.latencyMs != null && it.bytesPerSecond != null })
            assertEquals(SourceCheck(error = "连不上"), checker[GHFAST])
            assertNull("没填自定义地址就不测", checker[CUSTOM])
            assertTrue(checker.fastest in working)
            assertNull(checker.measuring)
        }
        assertEquals("测速要一个一个来", 0, overlaps.get())
        assertFalse("连不上的源不再测速", requested.any { host(it) == "ghfast.top" && it.endsWith(".zip") })
    }

    @Test fun `a source that answers but cannot download keeps its latency`() {
        val checker = checker { url -> if (url.endsWith(".json")) json() else throw HttpRequestException("", SocketTimeoutException()) }
        onMain { checker.start("") }
        await { !checker.running }
        onMain {
            val check = checker[DIRECT]!!
            assertTrue(check.latencyMs != null)
            assertEquals("超时", check.error)
            assertNull(checker.fastest)
        }
    }

    @Test fun `a stuck source is given up on instead of holding the round`() {
        val release = CountDownLatch(1)
        val checker = checker(limitMs = 300) { url ->
            if (host(url) == "gh-proxy.com") release.await(20, TimeUnit.SECONDS)
            if (url.endsWith(".json")) json() else resource(Body("PK".toByteArray(), 10))
        }
        val start = System.nanoTime()
        onMain { checker.start("") }
        await { !checker.running }
        assertTrue("不等卡住的请求", System.nanoTime() - start < 5_000_000_000)
        onMain {
            assertEquals(SourceCheck(error = "超时"), checker[GH_PROXY])
            assertTrue(checker[CNB]?.bytesPerSecond != null)
        }
        release.countDown()
        Thread.sleep(50)
        onMain { assertEquals("迟到的结果不覆盖", SourceCheck(error = "超时"), checker[GH_PROXY]) }
    }

    @Test fun `stopping keeps what was measured and ignores late answers`() {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        val checker = checker { url ->
            if (url.endsWith(".json")) json() else {
                reached.countDown()
                release.await(10, TimeUnit.SECONDS)
                throw HttpRequestException("已断开")
            }
        }
        onMain { checker.start("") }
        assertTrue(reached.await(10, TimeUnit.SECONDS))
        onMain { checker.cancel() }
        onMain { assertFalse("立刻就能再点", checker.running) }
        release.countDown()
        Thread.sleep(100)
        onMain {
            assertNull(checker[CNB]!!.error)
            assertTrue(checker[CNB]!!.latencyMs != null)
            assertNull(checker.fastest)
        }
    }

    @Test fun `changing the custom address drops only its old result`() {
        val checker = checker { url -> if (url.endsWith(".json")) json() else resource(Body("PK".toByteArray(), 10)) }
        onMain { checker.start("https://mirror.example/") }
        await { !checker.running }
        onMain {
            assertTrue(checker[CUSTOM]?.bytesPerSecond != null)
            checker.customChanged()
            assertNull(checker[CUSTOM])
            assertTrue(checker[CNB]?.bytesPerSecond != null)
        }
    }
}
