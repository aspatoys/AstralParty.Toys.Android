package com.hiynet.aspatoys.data.market

import com.hiynet.aspatoys.core.Http
import com.hiynet.aspatoys.core.HttpCancellation
import com.hiynet.aspatoys.core.HttpCancelledException
import com.hiynet.aspatoys.core.HttpRequestException
import com.hiynet.aspatoys.core.HttpStatusException
import com.hiynet.aspatoys.core.boolean
import com.hiynet.aspatoys.core.int
import com.hiynet.aspatoys.core.long
import com.hiynet.aspatoys.core.nullableString
import com.hiynet.aspatoys.core.objectArray
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.core.stringArray
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * 市场客户端：拉目录、拉详情、下载模组包（边下边算 SHA-256）、缓存封面。
 *
 * 所有网络访问都在这里，界面只拿到整理好的模型。刻意做成阻塞调用：上层用
 * `Dispatchers.IO` 包起来，JVM 单元测试可以直接对着本地假市场跑。
 */
class MarketClient(private val userAgent: String) {

    /** 拉取模组目录。 */
    fun list(
        baseUrl: String,
        language: String,
        query: String?,
        tag: String?,
        sort: String,
        page: Int,
        pageSize: Int,
        cancellation: HttpCancellation? = null,
    ): MarketPage {
        val url = buildString {
            append(normalizeBaseUrl(baseUrl))
            append("/api/mods?lang=").append(encode(language))
            append("&sort=").append(encode(sort))
            append("&page=").append(page.coerceAtLeast(1))
            append("&pageSize=").append(pageSize.coerceIn(1, 60))
            if (!query.isNullOrBlank()) append("&query=").append(encode(query.trim()))
            if (!tag.isNullOrBlank()) append("&tag=").append(encode(tag.trim()))
        }
        val root = requestJson(url, "读取模组目录", cancellation)
        return MarketPage(
            apiVersion = root.int("apiVersion"),
            generatedAt = root.string("generatedAt"),
            total = root.int("total"),
            page = root.int("page").takeIf { it > 0 } ?: page,
            pageSize = root.int("pageSize").takeIf { it > 0 } ?: pageSize,
            tags = root.stringArray("tags"),
            items = root.objectArray("items").map(::readSummary),
        )
    }

    /** 拉取单个模组的详情（含版本列表、README、许可证）。 */
    fun detail(
        baseUrl: String,
        id: String,
        language: String,
        cancellation: HttpCancellation? = null,
    ): MarketModDetail {
        if (id.isBlank()) throw MarketException("缺少模组 ID。")
        val url = "${normalizeBaseUrl(baseUrl)}/api/mods/${encode(id)}?lang=${encode(language)}"
        val root = requestJson(url, "读取模组详情", cancellation)
        return MarketModDetail(
            id = root.string("id"),
            name = root.string("name"),
            summary = root.string("summary"),
            description = root.string("description"),
            author = root.string("author"),
            tags = root.stringArray("tags"),
            repositoryUrl = root.string("repositoryUrl"),
            license = root.string("license"),
            licenseText = root.string("licenseText"),
            readme = root.string("readme"),
            coverUrl = root.nullableString("coverUrl")?.takeIf { it.isNotBlank() },
            featured = root.boolean("featured"),
            createdAt = root.string("createdAt"),
            updatedAt = root.string("updatedAt"),
            latestVersion = root.string("latestVersion"),
            downloads = root.long("downloads"),
            versions = root.objectArray("versions").map { version ->
                MarketModVersion(
                    version = version.string("version"),
                    downloadUrl = version.string("downloadUrl"),
                    sourceUrl = version.string("sourceUrl"),
                    hosted = version.boolean("hosted"),
                    sha256 = version.string("sha256"),
                    sizeBytes = version.long("sizeBytes"),
                    sdkVersion = version.string("sdkVersion"),
                    permissions = version.int("permissions"),
                    dependencies = version.objectArray("dependencies").map { dependency ->
                        MarketDependency(
                            id = dependency.string("id"),
                            minVersion = dependency.nullableString("minVersion") ?: "",
                        )
                    },
                    changelog = version.string("changelog"),
                    publishedAt = version.string("publishedAt"),
                    verifiedAt = version.string("verifiedAt"),
                    downloads = version.long("downloads"),
                    platforms = com.hiynet.aspatoys.data.mods.ModPlatforms.normalize(version.stringArray("platforms")),
                )
            },
        )
    }

    /** 拉取资源市场目录（`/api/resources`）。 */
    fun listResources(
        baseUrl: String,
        language: String,
        type: String? = null,
        query: String? = null,
        tag: String? = null,
        rating: String? = null,
        sort: String = "updated",
        page: Int = 1,
        pageSize: Int = 24,
        cancellation: HttpCancellation? = null,
    ): ResourcePage {
        val url = buildString {
            append(normalizeBaseUrl(baseUrl))
            append("/api/resources?lang=").append(encode(language))
            append("&sort=").append(encode(sort.ifBlank { "updated" }))
            append("&page=").append(page.coerceAtLeast(1))
            append("&pageSize=").append(pageSize.coerceIn(1, 60))
            if (!type.isNullOrBlank()) append("&type=").append(encode(type.trim()))
            if (!query.isNullOrBlank()) append("&query=").append(encode(query.trim()))
            if (!tag.isNullOrBlank()) append("&tag=").append(encode(tag.trim()))
            if (!rating.isNullOrBlank()) append("&rating=").append(encode(rating.trim()))
        }
        val root = requestJson(url, "读取资源市场目录", cancellation)
        return ResourcePage(
            apiVersion = root.int("apiVersion"),
            generatedAt = root.string("generatedAt"),
            total = root.int("total"),
            page = root.int("page").takeIf { it > 0 } ?: page,
            pageSize = root.int("pageSize").takeIf { it > 0 } ?: pageSize,
            tags = root.stringArray("tags"),
            types = root.objectArray("types").map(::readResourceType),
            items = root.objectArray("items").map(::readResourceSummary),
        )
    }

    /** 拉取单个资源的详情（`/api/resources/{id}`）。 */
    fun resourceDetail(
        baseUrl: String,
        id: String,
        language: String,
        cancellation: HttpCancellation? = null,
    ): ResourceDetail {
        if (id.isBlank()) throw MarketException("缺少资源 ID。")
        val url = "${normalizeBaseUrl(baseUrl)}/api/resources/${encode(id)}?lang=${encode(language)}"
        val root = requestJson(url, "读取资源详情", cancellation)
        return ResourceDetail(
            id = root.string("id"),
            type = root.string("type"),
            typeName = root.string("typeName"),
            name = root.string("name"),
            summary = root.string("summary"),
            description = root.string("description"),
            author = root.string("author"),
            tags = root.stringArray("tags"),
            contentRating = root.string("contentRating").ifBlank { "general" },
            repositoryUrl = root.string("repositoryUrl"),
            license = root.string("license"),
            licenseText = root.string("licenseText"),
            readme = root.string("readme"),
            credits = root.objectArray("credits").map { c ->
                ResourceCredit(
                    role = c.string("role"),
                    name = c.string("name"),
                    url = c.string("url"),
                    note = c.string("note"),
                )
            },
            coverUrl = root.nullableString("coverUrl")?.takeIf { it.isNotBlank() },
            previews = root.objectArray("previews").map { p ->
                ResourcePreview(
                    sha256 = p.string("sha256"),
                    url = p.string("url"),
                    width = p.int("width"),
                    height = p.int("height"),
                    caption = p.string("caption"),
                )
            },
            featured = root.boolean("featured"),
            createdAt = root.string("createdAt"),
            updatedAt = root.string("updatedAt"),
            latestVersion = root.string("latestVersion"),
            downloads = root.long("downloads"),
            versions = root.objectArray("versions").map { v ->
                ResourceVersion(
                    version = v.string("version"),
                    downloadUrl = v.string("downloadUrl"),
                    sourceUrl = v.string("sourceUrl"),
                    hosted = v.boolean("hosted"),
                    sha256 = v.string("sha256"),
                    sizeBytes = v.long("sizeBytes"),
                    unpackedBytes = v.long("unpackedBytes"),
                    fileCount = v.int("fileCount"),
                    gameVersion = v.string("gameVersion"),
                    platforms = com.hiynet.aspatoys.data.mods.ModPlatforms.normalize(v.stringArray("platforms")),
                    modDependencies = v.objectArray("modDependencies").map { d ->
                        MarketDependency(d.string("id"), d.nullableString("minVersion") ?: "")
                    },
                    resourceDependencies = v.objectArray("resourceDependencies").map { d ->
                        MarketDependency(d.string("id"), d.nullableString("minVersion") ?: "")
                    },
                    changelog = v.string("changelog"),
                    publishedAt = v.string("publishedAt"),
                    verifiedAt = v.string("verifiedAt"),
                    downloads = v.long("downloads"),
                )
            },
        )
    }

    /**
     * 下载模组/资源包到 [target]：支持 HTTP Range 多线程并发分段与断点续传，
     * 不支持 Range 的服务端自动回退到单流直写；完成后校验全量 SHA-256。
     *
     * @param expectedSha256 市场登记的哈希；为空表示不校验（结果里的 sha256Matches 为 null）。
     * @return 落盘结果；哈希不一致不会抛异常，由调用方决定是否拒绝安装。
     */
    fun downloadPackage(
        url: String,
        target: File,
        expectedSha256: String?,
        onProgress: (DownloadProgress) -> Unit = {},
        cancellation: HttpCancellation? = null,
        maxPackageBytes: Long = MaxPackageBytes,
        maxThreads: Int = RangeDownloader.DefaultThreads,
        resumeCacheDir: File? = null,
    ): PackageDownloadResult = RangeDownloader.download(
        url = url,
        target = target,
        headers = headers(),
        expectedSha256 = expectedSha256,
        maxPackageBytes = maxPackageBytes,
        maxThreads = maxThreads,
        resumeCacheDir = resumeCacheDir,
        onProgress = onProgress,
        cancellation = cancellation,
    )

    /**
     * 缓存封面到 [target]；只接受真正的 WebP（反向代理的错误页也可能返回 200）。
     *
     * @return 成功返回 true，失败（网络、格式、大小）返回 false —— 封面只是装饰，不打断列表。
     */
    fun downloadCover(url: String, target: File, cancellation: HttpCancellation? = null): Boolean {
        return try {
            val bytes = Http.getBytes(url, headers(), cancellation = cancellation)
            if (bytes.isEmpty() || bytes.size > MaxCoverBytes) return false
            if (!isWebp(bytes)) return false
            target.parentFile?.mkdirs()
            val part = File(target.path + ".part")
            part.writeBytes(bytes)
            if (target.exists()) target.delete()
            part.renameTo(target)
        } catch (_: Exception) {
            false
        }
    }

    // ============================== 贴纸回应 ==============================

    /** 贴纸目录的原始 JSON（`/api/stickers`），由 [StickerStore] 解析并落盘。目录是公开的，不带身份。 */
    fun stickerCatalogJson(baseUrl: String): String = stickerCall("读取贴纸目录") {
        Http.getText("${normalizeBaseUrl(baseUrl)}/api/stickers", headers(), maxBytes = MaxStickerJsonBytes, sameHostOnly = true)
    }

    /** 一批条目的回应计数，最多 [StickerKind.MaxBatch] 个；带上 [voterId]，`mine` 才准。 */
    fun stickerCounts(baseUrl: String, kind: StickerKind, ids: List<String>, voterId: String): List<StickerState> {
        val wanted = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.take(StickerKind.MaxBatch)
        if (wanted.isEmpty()) return emptyList()
        val url = "${normalizeBaseUrl(baseUrl)}/api/${kind.path}?${kind.idsParameter}=${encode(wanted.joinToString(","))}"
        val root = stickerJson("读取贴纸回应") {
            Http.getText(url, headers() + (VoterHeader to voterId), maxBytes = MaxStickerJsonBytes, sameHostOnly = true)
        }
        return root.objectArray("items").map { StickerState.parse(it, kind) }.filter { it.id.isNotBlank() }
    }

    /** 点一次加，再点一次取消；返回这个条目的最新计数。只发一次，失败不重试。 */
    fun toggleSticker(baseUrl: String, kind: StickerKind, id: String, stickerId: String, voterId: String): StickerState {
        val url = "${normalizeBaseUrl(baseUrl)}/api/${kind.path}/${encodePathSegment(id)}/reactions"
        val body = kotlinx.serialization.json.JsonObject(
            mapOf("stickerId" to kotlinx.serialization.json.JsonPrimitive(stickerId)),
        ).toString()
        val root = stickerJson("贴纸回应") {
            Http.postJson(url, body, headers() + (VoterHeader to voterId), maxBytes = MaxStickerJsonBytes)
        }
        if ("stickers" !in root) throw MarketException("贴纸回应失败：市场返回了看不懂的数据。")
        return StickerState.parse(root, kind).copy(id = id)
    }

    /** 下载一张贴纸图；只收 [MaxStickerBytes] 以内的 WebP。先写临时文件再改名，失败返回 false。 */
    fun downloadSticker(url: String, target: File): Boolean = try {
        val bytes = Http.getBytes(url, headers(), connectTimeoutMs = 10_000, readTimeoutMs = 10_000, maxBytes = MaxStickerBytes)
        isWebp(bytes) && StickerStore.writeAtomic(target, bytes)
    } catch (_: Exception) {
        false
    }

    private fun stickerJson(action: String, call: () -> String): kotlinx.serialization.json.JsonObject =
        parseJsonObjectOrNull(stickerCall(action, call)) ?: throw MarketException("${action}失败：市场返回了看不懂的数据。")

    private fun stickerCall(action: String, call: () -> String): String = try {
        call()
    } catch (error: HttpStatusException) {
        throw MarketException(
            when (error.statusCode) {
                404 -> "${action}失败：市场里找不到它。"
                429 -> "点得太快了，过一会儿再试。"
                503 -> "${action}失败：市场暂时关闭了接口，请稍后再试。"
                else -> "${action}失败：${Http.statusMessage(error.statusCode)}"
            },
            error,
        )
    } catch (error: HttpRequestException) {
        throw MarketException(error.message ?: "${action}失败：无法连接市场。", error)
    } catch (error: java.io.IOException) {
        throw MarketException("${action}失败：和市场的连接断了，请检查网络。", error)
    }

    // ============================== 辅助 ==============================

    private fun headers(): Map<String, String> = mapOf(
        "User-Agent" to userAgent,
        "Accept" to "application/json",
    )

    private fun requestJson(url: String, action: String, cancellation: HttpCancellation?): kotlinx.serialization.json.JsonObject {
        val text = try {
            Http.getText(url, headers(), connectTimeoutMs = 20_000, readTimeoutMs = 20_000, cancellation = cancellation)
        } catch (cancelled: HttpCancelledException) {
            throw cancelled
        } catch (error: HttpStatusException) {
            throw MarketException(
                when (error.statusCode) {
                    404 -> "${action}失败：市场里没有这个模组。"
                    503 -> "${action}失败：市场暂时关闭了接口，请稍后再试。"
                    else -> "${action}失败：${Http.statusMessage(error.statusCode)}"
                },
                error,
            )
        } catch (error: HttpRequestException) {
            throw MarketException(error.message ?: "${action}失败：无法连接市场。", error)
        }
        return parseJsonObjectOrNull(text) ?: throw MarketException("${action}时返回了无法解析的数据。")
    }

    private fun readSummary(root: kotlinx.serialization.json.JsonObject): MarketModSummary = MarketModSummary(
        id = root.string("id"),
        name = root.string("name"),
        summary = root.string("summary"),
        author = root.string("author"),
        tags = root.stringArray("tags"),
        coverUrl = root.nullableString("coverUrl")?.takeIf { it.isNotBlank() },
        latestVersion = root.string("latestVersion"),
        sdkVersion = root.string("sdkVersion"),
        sizeBytes = root.long("sizeBytes"),
        sha256 = root.string("sha256"),
        downloadUrl = root.string("downloadUrl"),
        updatedAt = root.string("updatedAt"),
        downloads = root.long("downloads"),
        downloads7Days = root.long("downloads7Days"),
        downloads30Days = root.long("downloads30Days"),
        featured = root.boolean("featured"),
        platforms = com.hiynet.aspatoys.data.mods.ModPlatforms.normalize(root.stringArray("platforms")),
    )

    private fun readResourceType(root: kotlinx.serialization.json.JsonObject): ResourceTypeItem = ResourceTypeItem(
        type = root.string("type"),
        displayName = root.string("displayName"),
        description = root.string("description"),
        enabled = root.boolean("enabled"),
        maxPackageBytes = root.long("maxPackageBytes"),
        maxFiles = root.int("maxFiles"),
    )

    private fun readResourceSummary(root: kotlinx.serialization.json.JsonObject): ResourceSummary = ResourceSummary(
        id = root.string("id"),
        type = root.string("type"),
        typeName = root.string("typeName"),
        name = root.string("name"),
        summary = root.string("summary"),
        author = root.string("author"),
        tags = root.stringArray("tags"),
        contentRating = root.string("contentRating").ifBlank { "general" },
        coverUrl = root.nullableString("coverUrl")?.takeIf { it.isNotBlank() },
        previewCount = root.int("previewCount"),
        latestVersion = root.string("latestVersion"),
        gameVersion = root.string("gameVersion"),
        platforms = com.hiynet.aspatoys.data.mods.ModPlatforms.normalize(root.stringArray("platforms")),
        sizeBytes = root.long("sizeBytes"),
        fileCount = root.int("fileCount"),
        hosted = root.boolean("hosted"),
        sha256 = root.string("sha256"),
        downloadUrl = root.string("downloadUrl"),
        updatedAt = root.string("updatedAt"),
        downloads = root.long("downloads"),
        featured = root.boolean("featured"),
    )

    companion object {
        /** 默认市场地址；可在设置里改成别的部署地址。 */
        const val DefaultBaseUrl = "https://forge.hiynet.com"

        /** 单张封面上限，与 Forge 的管理端限制一致。 */
        const val MaxCoverBytes = 8 * 1024 * 1024

        /** 单张贴纸上限，与桌面版一致。 */
        const val MaxStickerBytes = 2 * 1024 * 1024

        /** 贴纸目录、计数这类 JSON 的上限；目前目录约 85 KB。 */
        private const val MaxStickerJsonBytes = 8 * 1024 * 1024

        /** 匿名身份请求头，与网页版、桌面版一致。只用于贴纸计数和回应。 */
        const val VoterHeader = "x-forge-voter"

        /** 单个模组包上限：与桌面版一致，1024 MB。 */
        const val MaxPackageBytes = 1024L * 1024 * 1024

        /** 单个资源模组包上限：与桌面版一致，2 GB。 */
        const val MaxResourcePackageBytes = 2L * 1024 * 1024 * 1024

        /** 规范化用户填写的市场地址；非法输入回退到默认地址。 */
        fun normalizeBaseUrl(value: String?): String {
            val text = (value ?: "").trim().trimEnd('/')
            if (text.isEmpty()) return DefaultBaseUrl
            return try {
                val uri = java.net.URI(text)
                if (uri.scheme != "http" && uri.scheme != "https") DefaultBaseUrl
                else if (uri.host.isNullOrBlank()) DefaultBaseUrl
                else text
            } catch (_: Exception) {
                DefaultBaseUrl
            }
        }

        /** 把目录里的相对下载/封面地址拼成绝对地址；已经是绝对地址就原样返回。 */
        fun resolveUrl(baseUrl: String, url: String?): String {
            if (url.isNullOrBlank()) return ""
            if (url.startsWith("http", ignoreCase = true)) return url
            return "${normalizeBaseUrl(baseUrl)}/${url.trimStart('/')}"
        }

        /** SemVer 风格比较（最多三段数字）；无法解析的段按 0 处理。 */
        fun compareVersions(left: String?, right: String?): Int =
            com.hiynet.aspatoys.data.mods.SdkVersions.compare(left, right)

        fun isWebp(bytes: ByteArray): Boolean =
            bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
                bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
                bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()

        /** 拼接模组详情网页地址，用于在系统浏览器打开查看评论与完整说明。 */
        fun modWebUrl(baseUrl: String, id: String): String =
            "${normalizeBaseUrl(baseUrl)}/mods/${encodePathSegment(id)}"

        /** 拼接资源详情网页地址，用于在系统浏览器打开查看预览与评论。 */
        fun resourceWebUrl(baseUrl: String, id: String): String =
            "${normalizeBaseUrl(baseUrl)}/resources/${encodePathSegment(id)}"

        private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

        private fun encodePathSegment(value: String): String =
            URLEncoder.encode(value.trim(), "UTF-8").replace("+", "%20")
    }
}
