package com.hiynet.aspatoys.data.updates

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.hiynet.aspatoys.core.Http
import com.hiynet.aspatoys.core.HttpCancellation
import com.hiynet.aspatoys.core.HttpResource
import com.hiynet.aspatoys.core.HttpStatusException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.withTimeoutOrNull

/** 应用和加载器更新共用的下载源；[id] 是存在设置里的值，也是 [GitHubUpdates.mirrorUrl] 认的类型。 */
enum class DownloadSource(val id: String, val label: String, val note: String? = null) {
    CNB("cnb", "CNB 镜像", "国内访问快，推荐。"),
    DIRECT("direct", "GitHub 直连"),
    GH_PROXY("gh-proxy", "gh-proxy.com"),
    GH_PROXY_HK("gh-proxy-hk", "hk.gh-proxy.com"),
    GH_PROXY_EDGEONE("gh-proxy-edgeone", "edgeone.gh-proxy.com"),
    GHFAST("ghfast", "ghfast.top"),
    CUSTOM("custom", "自定义镜像");

    companion object {
        /** 不认识的值按 gh-proxy 处理，和 [GitHubUpdates.mirrorUrl] 一致。 */
        fun of(id: String): DownloadSource = entries.firstOrNull { it.id == id } ?: GH_PROXY
    }
}

/** 一个源的检测结果。[latencyMs] 是从发出请求到收到响应的时间；[error] 不为空就是这个源现在用不了，可能是连不上，也可能连上了但下载不动。 */
data class SourceCheck(val latencyMs: Long? = null, val bytesPerSecond: Long? = null, val error: String? = null)

/**
 * 测一个下载源：请求的就是更新时真正要下载的清单和加载器包，所以能测通就能用来更新。
 *
 * 内容也要对得上：有的镜像挂了会返回 200 加一张网页，那不算通。
 */
class SourceProbe(
    version: String,
    private val nanoTime: () -> Long = System::nanoTime,
    private val open: (String, Map<String, String>, HttpCancellation) -> HttpResource = { url, headers, cancel ->
        Http.open(url, headers, connectTimeoutMs = TimeoutMs, readTimeoutMs = TimeoutMs, cancellation = cancel, requireHttps = true)
    },
) {
    private val headers = mapOf("User-Agent" to Http.userAgent(version))

    /** 毫秒。 */
    fun latency(source: DownloadSource, custom: String, cancel: HttpCancellation): Long {
        val url = GitHubUpdates.mirrorUrl(GitHubUpdates.LOADER_MANIFEST, source.id, custom)
        val start = nanoTime()
        return open(url, headers, cancel).use { response ->
            val elapsed = (nanoTime() - start) / 1_000_000
            val body = ByteArrayOutputStream()
            read(response, cancel) { buffer, count ->
                body.write(buffer, 0, count)
                body.size() < ManifestLimit
            }
            GitHubUpdates.parseManifest(body.toByteArray().toString(Charsets.UTF_8), GitHubUpdates.LOADER_REPO, loader = true)
            elapsed
        }
    }

    /** 每秒字节数：下够 [SpeedBytes] 或者下满 [SpeedNanos] 就停，不把文件存下来。 */
    fun speed(source: DownloadSource, custom: String, cancel: HttpCancellation): Long {
        val url = GitHubUpdates.mirrorUrl(GitHubUpdates.LOADER_PACKAGE, source.id, custom)
        return open(url, headers, cancel).use { response ->
            val start = nanoTime()
            var received = 0L
            read(response, cancel) { buffer, count ->
                if (received == 0L) check(buffer[0] == 'P'.code.toByte()) { "不是 zip 文件" }
                received += count
                received < SpeedBytes && nanoTime() - start < SpeedNanos
            }
            check(received > 0) { "没有内容" }
            received * 1_000_000_000 / (nanoTime() - start).coerceAtLeast(1_000_000)
        }
    }

    private inline fun read(response: HttpResource, cancel: HttpCancellation, more: (ByteArray, Int) -> Boolean) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            cancel.throwIfCancelled()
            val count = response.input.read(buffer)
            if (count < 0) return
            if (count > 0 && !more(buffer, count)) return
        }
    }

    companion object {
        private const val TimeoutMs = 6_000
        private const val ManifestLimit = 256 * 1024
        const val SpeedBytes = 4L * 1024 * 1024
        const val SpeedNanos = 3_000_000_000L

        /** 写在那一行里的原因，越短越好。 */
        fun describe(error: Exception): String = when {
            generateSequence<Throwable>(error) { it.cause }.any { it is SocketTimeoutException } -> "超时"
            error is HttpStatusException -> "不可用（${error.statusCode}）"
            error is IOException -> "连不上"
            else -> "内容不对"
        }
    }
}

/**
 * 检测全部下载源，结果留到应用退出，离开页面再回来还在。
 *
 * 延迟同时测；速度一个一个测，同时下载会互相抢带宽，测出来的都偏低。
 * 每一项最多等 [limitMs]：连接、跳转、读取各有自己的超时，加起来可能很久，不能让一个坏掉的源拖住整轮。
 */
class SourceChecker(
    private val scope: CoroutineScope,
    private val probe: SourceProbe,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val limitMs: Long = 8_000,
) {
    private val checks = mutableStateMapOf<DownloadSource, SourceCheck>()

    /** 这一轮发出去的请求；停掉时一起断开。 */
    private var active by mutableStateOf<MutableList<HttpCancellation>?>(null)

    val running: Boolean get() = active != null

    /** 正在测速度的源；还在测延迟时为空。 */
    var measuring by mutableStateOf<DownloadSource?>(null)
        private set

    val tested: Boolean get() = checks.isNotEmpty()
    val fastest: DownloadSource? get() = checks.entries.filter { it.value.bytesPerSecond != null }.maxByOrNull { it.value.bytesPerSecond ?: 0 }?.key

    operator fun get(source: DownloadSource): SourceCheck? = checks[source]

    /** [custom] 是自定义镜像的地址，没填就不测那一项。 */
    fun start(custom: String) {
        if (running) return
        val round = mutableListOf<HttpCancellation>()
        active = round
        checks.clear()

        suspend fun record(source: DownloadSource, before: SourceCheck = SourceCheck(), measure: (HttpCancellation) -> SourceCheck) {
            val request = HttpCancellation().also(round::add)
            // 不等它自己结束：卡在建立连接时断不开，只能不管它，过一会儿自己会超时。
            val work = scope.async(io) {
                try { measure(request) } catch (error: Exception) { before.copy(error = SourceProbe.describe(error)) }
            }
            val result = withTimeoutOrNull(limitMs) { work.await() } ?: before.copy(error = "超时").also { drop(listOf(request)) }
            // 已经停掉的那一轮，断开连接造成的失败不算数。
            if (active === round) checks[source] = result
        }

        scope.launch {
            try {
                val sources = DownloadSource.entries.filter { it != DownloadSource.CUSTOM || custom.isNotBlank() }
                coroutineScope {
                    sources.forEach { source -> launch { record(source) { SourceCheck(latencyMs = probe.latency(source, custom, it)) } } }
                }
                for (source in sources) {
                    if (active !== round) break
                    val reached = checks[source]?.takeIf { it.error == null } ?: continue
                    measuring = source
                    record(source, reached) { reached.copy(bytesPerSecond = probe.speed(source, custom, it)) }
                }
            } finally {
                if (active === round) finish()
            }
        }
    }

    /** 停下来，已经测到的结果留着。 */
    fun cancel() {
        val round = active ?: return
        finish()
        drop(round.toList())
    }

    /** 断开连接也算网络操作，不能在主线程做。 */
    private fun drop(requests: List<HttpCancellation>) { scope.launch(io) { requests.forEach(HttpCancellation::cancel) } }

    /** 自定义地址换了，旧地址的结果不再有意义。 */
    fun customChanged() {
        cancel()
        checks.remove(DownloadSource.CUSTOM)
    }

    private fun finish() {
        active = null
        measuring = null
    }
}
