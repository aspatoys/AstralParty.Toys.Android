package com.hiynet.aspatoys.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/** HTTP 状态码不是 2xx 时抛出，调用方据此给出用户可读的说明。 */
class HttpStatusException(val statusCode: Int, message: String) : IOException(message)

/**
 * 极小的 HTTP 客户端：GET + 手动跟随重定向 + 流式读取，另有一个只发一次的 JSON POST。
 *
 * 为什么不用 OkHttp：市场只有一个客户端的少量 GET，自己写可以零依赖、且同一份代码能在
 * JVM 单元测试里直接跑（测试用本地 ServerSocket 起一个假市场）。
 */
object Http {
    /** 市场请求的 User-Agent：Forge 用它统计客户端版本，格式与桌面版一致。 */
    fun userAgent(versionName: String): String = "AstralParty Toys/$versionName"

    /**
     * 打开一个 GET 请求；跟随最多 [maxRedirects] 次重定向（市场包会 302 到作者托管的地址）。
     *
     * [sameHostOnly] 用于带身份的请求：重定向到别的主机（或从 HTTPS 降到 HTTP）就停下，不把请求头带过去。
     * 传 [jsonBody] 时改发 POST，用 [postJson]。
     */
    fun open(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 20_000,
        maxRedirects: Int = 8,
        cancellation: HttpCancellation? = null,
        requireHttps: Boolean = false,
        sameHostOnly: Boolean = false,
        jsonBody: ByteArray? = null,
    ): HttpResource {
        var current = url
        repeat(maxRedirects + 1) { attempt ->
            cancellation?.throwIfCancelled()
            require(!requireHttps || URL(current).protocol == "https") { "更新连接不允许降级为 HTTP。" }
            val connection = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = if (jsonBody == null) "GET" else "POST"
                instanceFollowRedirects = false
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept-Encoding", "identity")
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
                if (jsonBody != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    // 定长直写：系统在连接断开时不会偷偷重发一次 POST。
                    setFixedLengthStreamingMode(jsonBody.size)
                }
            }
            try {
                connection.connect()
                if (jsonBody != null) connection.outputStream.use { it.write(jsonBody) }
            } catch (error: IOException) {
                connection.disconnect()
                throw HttpRequestException("连接失败：${error.message ?: error.javaClass.simpleName}", error)
            }
            cancellation?.bind(connection)
            val code = try {
                connection.responseCode
            } catch (timeout: SocketTimeoutException) {
                connection.disconnect()
                throw HttpRequestException("连接超时：请检查网络或市场地址。", timeout)
            }

            if (code in 300..399 && attempt < maxRedirects) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw HttpStatusException(code, "服务端返回了 $code 但没有给出跳转地址。")
                }
                val next = URL(URL(current), location)
                if (sameHostOnly && !staysOnHost(URL(current), next)) {
                    throw HttpRequestException("服务器要把请求转到别的网站，已停止。")
                }
                // 301 / 302 / 303 会把 POST 变成 GET，跟过去也没有意义；只有 307 / 308 保留原请求。
                if (jsonBody != null && code != 307 && code != 308) throw HttpStatusException(code, statusMessage(code))
                current = next.toString()
                return@repeat
            }

            if (code !in 200..299) {
                connection.disconnect()
                throw HttpStatusException(code, statusMessage(code))
            }

            val stream = try {
                connection.inputStream
            } catch (error: IOException) {
                connection.disconnect()
                throw HttpRequestException("读取响应失败：${error.message}", error)
            }
            val length = connection.contentLengthLong.takeIf { it > 0 }
            return HttpResource(
                statusCode = code,
                contentLength = length,
                contentType = connection.contentType,
                input = stream,
                finalUrl = current,
                contentRange = connection.getHeaderField("Content-Range"),
                etag = connection.getHeaderField("ETag"),
                lastModified = connection.getHeaderField("Last-Modified"),
                acceptRanges = connection.getHeaderField("Accept-Ranges"),
            ) {
                cancellation?.unbind(connection)
                connection.disconnect()
            }
        }

        throw HttpRequestException("重定向次数过多（超过 $maxRedirects 次）。")
    }

    /** 同一主机、同一端口；只允许 HTTP 升到 HTTPS（两边都用默认端口）。 */
    private fun staysOnHost(from: URL, to: URL): Boolean {
        fun port(url: URL) = if (url.port == -1) url.defaultPort else url.port
        if (!from.host.equals(to.host, ignoreCase = true)) return false
        if (from.protocol == to.protocol) return port(from) == port(to)
        return from.protocol == "http" && to.protocol == "https" && port(from) == 80 && port(to) == 443
    }

    /** 发一个 JSON POST 并读回文本。不自动重试，也不跟到别的主机。 */
    fun postJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 20_000,
        maxBytes: Int = Int.MAX_VALUE,
    ): String = open(
        url, headers, connectTimeoutMs, readTimeoutMs, sameHostOnly = true, jsonBody = json.toByteArray(Charsets.UTF_8),
    ).use { String(readAll(it, maxBytes, null), Charsets.UTF_8) }

    /** 一次性读取整个响应体（用于 JSON 与封面，条数少、体积有上限）。超过 [maxBytes] 就中止。 */
    fun getBytes(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 20_000,
        cancellation: HttpCancellation? = null,
        maxBytes: Int = Int.MAX_VALUE,
        sameHostOnly: Boolean = false,
    ): ByteArray = open(
        url, headers, connectTimeoutMs, readTimeoutMs, cancellation = cancellation, sameHostOnly = sameHostOnly,
    ).use { readAll(it, maxBytes, cancellation) }

    private fun readAll(resource: HttpResource, maxBytes: Int, cancellation: HttpCancellation?): ByteArray {
        val tooLarge = { HttpRequestException("服务器返回的内容太大，已停止读取。") }
        if ((resource.contentLength ?: 0) > maxBytes) throw tooLarge()
        val buffer = ByteArray(64 * 1024)
        val output = java.io.ByteArrayOutputStream()
        while (true) {
            cancellation?.throwIfCancelled()
            val count = resource.input.read(buffer)
            if (count <= 0) break
            if (output.size() + count > maxBytes) throw tooLarge()
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    /** 读取文本响应（UTF-8；市场接口都是 UTF-8 JSON）。 */
    fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        connectTimeoutMs: Int = 15_000,
        readTimeoutMs: Int = 20_000,
        cancellation: HttpCancellation? = null,
        maxBytes: Int = Int.MAX_VALUE,
        sameHostOnly: Boolean = false,
    ): String = String(
        getBytes(url, headers, connectTimeoutMs, readTimeoutMs, cancellation, maxBytes, sameHostOnly), Charsets.UTF_8,
    )

    internal fun statusMessage(code: Int): String = when (code) {
        404 -> "服务器上找不到这个资源（HTTP 404）。"
        410 -> "该资源已被移除（HTTP 410）。"
        503 -> "服务暂时不可用（HTTP 503），请稍后再试。"
        else -> "请求失败：HTTP $code"
    }
}

/** 一个已建立连接的响应；[close] 会断开连接（取消下载就是靠它立刻停止阻塞的 read）。 */
class HttpResource(
    val statusCode: Int,
    val contentLength: Long?,
    val contentType: String?,
    val input: InputStream,
    val finalUrl: String = "",
    val contentRange: String? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val acceptRanges: String? = null,
    private val onClose: () -> Unit,
) : Closeable {
    override fun close() {
        try {
            input.close()
        } catch (_: IOException) {
            // 关闭失败不影响调用方
        }
        onClose()
    }
}

/** 网络层错误（连接失败、读取中断等），文案已经是用户可读的中文。 */
class HttpRequestException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * 下载取消把手：设置取消标志并断开所有活跃连接，让阻塞中的 [InputStream.read] 立刻返回。
 * 支持多线程并发 Range 下载同时中断多个连接。
 */
class HttpCancellation {
    @Volatile
    var isCancelled: Boolean = false
        private set

    private val connections = java.util.concurrent.CopyOnWriteArraySet<HttpURLConnection>()

    fun cancel() {
        isCancelled = true
        for (conn in connections) {
            runCatching { conn.disconnect() }
        }
        connections.clear()
    }

    fun throwIfCancelled() {
        if (isCancelled) throw HttpCancelledException()
    }

    internal fun bind(current: HttpURLConnection) {
        connections.add(current)
        if (isCancelled) {
            runCatching { current.disconnect() }
            connections.remove(current)
        }
    }

    internal fun unbind(current: HttpURLConnection) {
        connections.remove(current)
    }
}

/** 用户主动取消下载；上层把它显示成「已取消」而不是错误。 */
class HttpCancelledException : IOException("已取消。")
