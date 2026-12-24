package com.hiynet.aspatoys.data.market

import java.io.File
import java.net.URLDecoder
import java.security.MessageDigest

/**
 * 贴纸目录和图片的磁盘缓存（`cache/market/stickers/<市场地址>/`），可以随时整个删掉。
 *
 * 每个市场地址各用一个子目录：换了地址就不会读到另一个市场的目录或同名图片。
 */
class StickerStore(private val directory: File) {

    /** 上次成功下载的目录，离线时用。 */
    fun cachedCatalog(baseUrl: String): StickerCatalog? = try {
        catalogFile(baseUrl).takeIf { it.isFile }?.readText()?.let(StickerCatalog::parse)
    } catch (_: Exception) {
        null
    }

    /** 从市场拉取目录并落盘；写盘失败不影响这次使用。 */
    fun fetchCatalog(client: MarketClient, baseUrl: String): StickerCatalog {
        val json = client.stickerCatalogJson(baseUrl)
        val catalog = StickerCatalog.parse(json) ?: throw MarketException("读取贴纸目录失败：市场返回了空目录。")
        runCatching { writeAtomic(catalogFile(baseUrl), json.toByteArray()) }
        return catalog
    }

    /** 已经下载好的图片；没有返回 null。 */
    fun cached(baseUrl: String, imageUrl: String): File? =
        fileFor(baseUrl, imageUrl)?.takeIf { it.isFile && it.length() > 0 }

    /** 确保图片在本地；地址不对或下载失败返回 null，下次还能再试。 */
    fun ensure(client: MarketClient, baseUrl: String, imageUrl: String): File? {
        val file = fileFor(baseUrl, imageUrl) ?: return null
        if (file.isFile && file.length() > 0) return file
        return file.takeIf { client.downloadSticker(MarketClient.resolveUrl(baseUrl, imageUrl), it) }
    }

    /** 图片在缓存里的位置；[imageUrl] 不是贴纸地址，或者想跳出缓存目录时返回 null。 */
    internal fun fileFor(baseUrl: String, imageUrl: String): File? {
        val root = marketDir(baseUrl)
        val file = File(root, relativePath(imageUrl) ?: return null)
        return file.takeIf { it.canonicalPath.startsWith(root.canonicalPath + File.separator) }
    }

    private fun catalogFile(baseUrl: String) = File(marketDir(baseUrl), "catalog.json")

    private fun marketDir(baseUrl: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(MarketClient.normalizeBaseUrl(baseUrl).lowercase().toByteArray())
        return File(directory, hash.take(6).joinToString("") { "%02x".format(it) })
    }

    companion object {
        private const val Marker = "/stickers/"
        private val Forbidden = "<>:\"/\\|?*%".toSet()

        /**
         * 从 `/stickers/101/xxx.webp` 得到缓存里的相对路径 `101/xxx.webp`，识别不了的返回 null。
         * 逐段解码后再检查，`%2e%2e`、反斜杠这类写法也跳不出去。
         */
        internal fun relativePath(imageUrl: String): String? {
            val path = "/" + imageUrl.trim().substringBefore('?').substringBefore('#').trimStart('/')
            val index = path.indexOf(Marker, ignoreCase = true)
            if (index < 0) return null
            val segments = path.substring(index + Marker.length).split('/').map { segment ->
                val name = try {
                    // URLDecoder 会把加号当空格，先保护起来。
                    URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8")
                } catch (_: IllegalArgumentException) {
                    return null
                }
                if (name.isBlank() || name.trimEnd('.', ' ') != name || name.length > 128) return null
                if (name.any { it in Forbidden || it.isISOControl() }) return null
                name
            }
            return segments.joinToString("/").takeIf { it.endsWith(".webp", ignoreCase = true) }
        }

        /** 先写临时文件再改名：中途断掉不会留下半张图。 */
        internal fun writeAtomic(target: File, bytes: ByteArray): Boolean {
            val directory = target.parentFile ?: return false
            directory.mkdirs()
            val part = File.createTempFile(target.name.take(40).padEnd(3, '_'), ".part", directory)
            try {
                part.writeBytes(bytes)
                if (part.renameTo(target)) return true
                // Windows（单元测试）不允许改名覆盖已有文件。
                return target.delete() && part.renameTo(target)
            } finally {
                part.delete()
            }
        }
    }
}
