package com.hiynet.aspatoys.core

import java.io.ByteArrayOutputStream
import java.net.URI

/**
 * 解析后的 `aspatoys://` 协议目标。
 *
 * 收到外部协议链接时只切到市场并打开对应详情页，由用户确认后才下载安装，
 * 绝不因为外部网页点一下就静默下载或安装。
 */
sealed interface AspatoysLink {
    data class InstallMod(val modId: String, val version: String? = null) : AspatoysLink
    data class InstallResource(val resourceId: String, val version: String? = null) : AspatoysLink
    data class Invalid(val rawUrl: String) : AspatoysLink
}

/**
 * 网页唤起安卓版 Toys 的 `aspatoys://` 协议解析与生成，以及对外打开网页的来源标识。
 *
 * 与桌面版 `AspatoysProtocol` 口径保持一致：
 * - 模组：`aspatoys://install-mod?id=<id>[&version=<ver>]`、
 *   `aspatoys://install-mod/<id>[?version=<ver>]`、
 *   `aspatoys://install/<id>[?version=<ver>]`、
 *   `aspatoys:///install-mod?id=<id>[&version=<ver>]`
 * - 资源：`aspatoys://install-resource?id=<id>[&version=<ver>]`、
 *   `aspatoys://install-resource/<id>[?version=<ver>]`、
 *   `aspatoys:///install-resource?id=<id>[&version=<ver>]`
 */
object AspatoysProtocol {
    const val Scheme = "aspatoys"
    const val InternalHost = "app.aspatoys.hiynet.localhost"
    const val InternalOrigin = "https://app.aspatoys.hiynet.localhost"
    const val FromParameter = "from"
    const val InstallModHost = "install-mod"
    const val InstallResourceHost = "install-resource"

    private const val MaxModIdLength = 128
    private const val MaxResourceIdLength = 64
    private const val MaxVersionLength = 64

    /** 是否是 `aspatoys:` 协议链接（不保证动作或参数合法，仅判断协议头）。 */
    fun isProtocolUrl(input: String?): Boolean {
        val trimmed = input?.trim() ?: return false
        return trimmed.length > Scheme.length + 1 && trimmed.startsWith("$Scheme:", ignoreCase = true)
    }

    /**
     * 解析 `aspatoys://` 协议链接。
     *
     * - 非 `aspatoys:` 链接返回 `null`；
     * - 合法模组/资源链接分别返回 [AspatoysLink.InstallMod] / [AspatoysLink.InstallResource]；
     * - 协议头是 `aspatoys:` 但动作、ID 或版本号不合法时返回 [AspatoysLink.Invalid]，便于界面给出明确提示。
     */
    fun parse(input: String?): AspatoysLink? {
        if (!isProtocolUrl(input)) return null
        val trimmed = input!!.trim()
        return parseInstallMod(trimmed)
            ?: parseInstallResource(trimmed)
            ?: AspatoysLink.Invalid(trimmed)
    }

    /** 解析安装模组链接；格式、ID 或版本不合法时返回 `null`。 */
    fun parseInstallMod(input: String?): AspatoysLink.InstallMod? {
        val (modId, version) = parseInstallTarget(
            input = input,
            actionHost = InstallModHost,
            allowShorthandInstall = true,
            maxIdLength = MaxModIdLength,
            rejectLeadingDot = false,
        ) ?: return null
        return AspatoysLink.InstallMod(modId, version)
    }

    /** 解析安装资源链接；格式、ID 或版本不合法时返回 `null`。 */
    fun parseInstallResource(input: String?): AspatoysLink.InstallResource? {
        val (resourceId, version) = parseInstallTarget(
            input = input,
            actionHost = InstallResourceHost,
            allowShorthandInstall = false,
            maxIdLength = MaxResourceIdLength,
            rejectLeadingDot = true,
        ) ?: return null
        return AspatoysLink.InstallResource(resourceId, version)
    }

    /** 生成标准模组安装链接：`aspatoys://install-mod?id=…&version=…`。 */
    fun buildInstallModUrl(modId: String, version: String? = null): String =
        buildInstallUrl(InstallModHost, modId, version)

    /** 生成标准资源安装链接：`aspatoys://install-resource?id=…&version=…`。 */
    fun buildInstallResourceUrl(resourceId: String, version: String? = null): String =
        buildInstallUrl(InstallResourceHost, resourceId, version)

    /**
     * 给对外打开的 http(s) 链接带上工具箱来源标识（`?from=app.aspatoys.hiynet.localhost`）。
     * 已有同名参数、本身是内部域名、或不是 http(s) 时原样返回。
     */
    fun withInternalOrigin(url: String?): String? {
        if (url.isNullOrBlank()) return url
        val trimmed = url.trim()
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return url
        }
        val scheme = uri.scheme ?: return url
        if (!scheme.equals("http", ignoreCase = true) && !scheme.equals("https", ignoreCase = true)) return url
        val host = uri.host
        if (host.isNullOrBlank() || host.equals(InternalHost, ignoreCase = true)) return url

        val query = parseQuery(uri.rawQuery) ?: return url
        if (query.containsKey(FromParameter)) return url

        val fragmentIndex = trimmed.indexOf('#')
        val withoutFragment = if (fragmentIndex >= 0) trimmed.substring(0, fragmentIndex) else trimmed
        val fragment = if (fragmentIndex >= 0) trimmed.substring(fragmentIndex) else ""
        val separator = when {
            '?' !in withoutFragment -> "?"
            withoutFragment.endsWith("?") || withoutFragment.endsWith("&") -> ""
            else -> "&"
        }
        return "$withoutFragment$separator$FromParameter=$InternalHost$fragment"
    }

    private fun parseInstallTarget(
        input: String?,
        actionHost: String,
        allowShorthandInstall: Boolean,
        maxIdLength: Int,
        rejectLeadingDot: Boolean,
    ): Pair<String, String?>? {
        val trimmed = input?.trim() ?: return null
        if (trimmed.isEmpty()) return null
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals(Scheme, ignoreCase = true)) return null
        if (uri.isOpaque) return null
        if (uri.rawUserInfo != null || uri.port != -1) return null

        val rawAuthority = uri.rawAuthority.orEmpty()
        val host = uri.host.orEmpty()
        if (rawAuthority.isNotEmpty() && host.isEmpty()) return null

        val rawPath = uri.rawPath.orEmpty().trim('/')
        val segments = if (rawPath.isEmpty()) {
            emptyList()
        } else {
            val decoded = mutableListOf<String>()
            for (part in rawPath.split('/')) {
                if (part.isEmpty()) continue
                decoded += percentDecode(part) ?: return null
            }
            decoded
        }

        val query = parseQuery(uri.rawQuery) ?: return null
        val idFromQuery = query["id"]

        val targetId = when {
            host.equals(actionHost, ignoreCase = true) -> {
                val id = if (!idFromQuery.isNullOrBlank()) idFromQuery else segments.firstOrNull()
                if (!isValidTargetId(id, maxIdLength, rejectLeadingDot)) return null
                id!!.trim()
            }

            allowShorthandInstall && host.equals("install", ignoreCase = true) -> {
                val id = segments.firstOrNull() ?: idFromQuery
                if (!isValidTargetId(id, maxIdLength, rejectLeadingDot)) return null
                id!!.trim()
            }

            rawAuthority.isEmpty() && segments.isNotEmpty() && segments[0].equals(actionHost, ignoreCase = true) -> {
                val id = if (!idFromQuery.isNullOrBlank()) idFromQuery else segments.getOrNull(1)
                if (!isValidTargetId(id, maxIdLength, rejectLeadingDot)) return null
                id!!.trim()
            }

            else -> return null
        }

        var version: String? = null
        if (query.containsKey("version")) {
            val requestedVersion = query["version"]
            if (requestedVersion.isNullOrBlank() || !isValidVersion(requestedVersion)) return null
            version = requestedVersion.trim()
        }

        return targetId to version
    }

    private fun buildInstallUrl(actionHost: String, id: String, version: String?): String = buildString {
        append(Scheme)
        append("://")
        append(actionHost)
        append("?id=")
        append(percentEncode(id.trim()))
        if (!version.isNullOrBlank()) {
            append("&version=")
            append(percentEncode(version.trim()))
        }
    }

    private fun parseQuery(rawQuery: String?): Map<String, String>? {
        val text = rawQuery?.removePrefix("?").orEmpty()
        if (text.isEmpty()) return emptyMap()
        val result = linkedMapOf<String, String>()
        for (pair in text.split('&')) {
            if (pair.isEmpty()) continue
            val equals = pair.indexOf('=')
            val rawKey = if (equals >= 0) pair.substring(0, equals) else pair
            val rawValue = if (equals >= 0) pair.substring(equals + 1) else ""
            val key = percentDecode(rawKey)?.lowercase() ?: return null
            val value = percentDecode(rawValue) ?: return null
            result[key] = value
        }
        return result
    }

    /** 模组/资源 ID 只认字母、数字和 `_ - .`，挡掉路径分隔、空格和控制字符。 */
    private fun isValidTargetId(value: String?, maxLength: Int, rejectLeadingDot: Boolean): Boolean {
        if (value.isNullOrBlank()) return false
        val id = value.trim()
        if (id.length > maxLength || id == "." || id == "..") return false
        if (rejectLeadingDot && id.startsWith('.')) return false
        return id.all { ch -> ch.isLetterOrDigit() || ch == '_' || ch == '-' || ch == '.' }
    }

    /** 版本只认字母、数字和 `. - _ +`（如 `1.2.0`、`1.0.0-beta.1`、`1.0.0+build1`）。 */
    private fun isValidVersion(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        val version = value.trim()
        if (version.length > MaxVersionLength) return false
        return version.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '-' || ch == '_' || ch == '+' }
    }

    /**
     * 按 RFC 3986 仅解码 `%XX` 字节序列，不把 `+` 当作空格（避免破坏 `1.0.0+build1` 版本号）。
     * 遇到残缺或非法 `%` 转义时返回 `null`。
     */
    private fun percentDecode(input: String): String? {
        if ('%' !in input) return input
        val out = ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%') {
                if (i + 2 >= input.length) return null
                val hi = hexValue(input[i + 1])
                val lo = hexValue(input[i + 2])
                if (hi < 0 || lo < 0) return null
                out.write((hi shl 4) or lo)
                i += 3
            } else {
                val bytes = ch.toString().toByteArray(Charsets.UTF_8)
                out.write(bytes)
                i++
            }
        }
        return out.toByteArray().toString(Charsets.UTF_8)
    }

    /** 按 RFC 3986 对非保留字符进行 UTF-8 百分号编码（与 C# `Uri.EscapeDataString` 一致）。 */
    private fun percentEncode(input: String): String {
        val bytes = input.toByteArray(Charsets.UTF_8)
        val out = StringBuilder(bytes.size)
        for (b in bytes) {
            val code = b.toInt() and 0xff
            val unreserved = (code in 'A'.code..'Z'.code) ||
                (code in 'a'.code..'z'.code) ||
                (code in '0'.code..'9'.code) ||
                code == '-'.code || code == '_'.code || code == '.'.code || code == '~'.code
            if (unreserved) {
                out.append(code.toChar())
            } else {
                out.append('%')
                out.append(HexDigits[code ushr 4])
                out.append(HexDigits[code and 0x0f])
            }
        }
        return out.toString()
    }

    private fun hexValue(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    private val HexDigits = "0123456789ABCDEF".toCharArray()
}
