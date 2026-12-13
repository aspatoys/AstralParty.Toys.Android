package com.hiynet.aspatoys.data.account

import com.hiynet.aspatoys.core.int
import com.hiynet.aspatoys.core.long
import com.hiynet.aspatoys.core.parseJsonObjectOrNull
import com.hiynet.aspatoys.core.string
import com.hiynet.aspatoys.data.loader.LoaderFs
import java.util.Base64

/**
 * 读取与校验 `AccountCredentialMod` 导出的账号凭据（`<loaderRoot>/usercredentials/<uid>/account.json`）。
 *
 * 隐私红线：本类及所有异常消息绝不记录或输出 `connectRequestBase64`、`sid` 或 JSON 原文。
 */
object AccountCredentials {

    const val CredentialModId = "AccountCredentialMod"
    const val DirectoryName = "usercredentials"
    const val FileName = "account.json"

    private const val MaxCredentialBytes = 65_536L
    private val UidPattern = Regex("^[1-9][0-9]{0,18}$")
    private val HostPattern = Regex("^[A-Za-z0-9._:-]{1,255}$")
    private val AllowedRegions = setOf("", "china", "abroad")

    fun listSummaries(fs: LoaderFs, loaderRoot: String): List<AccountCredentialSummary> {
        val dir = "${loaderRoot.trimEnd('/')}/$DirectoryName"
        val uids = fs.listDirectories(dir)
            .filter { UidPattern.matches(it) }
            .mapNotNull { it.toLongOrNull() }
            .sorted()
        val now = System.currentTimeMillis() / 1000L
        return uids.mapNotNull { uid ->
            runCatching { read(fs, loaderRoot, uid).summary(now) }.getOrNull()
        }
    }

    fun read(fs: LoaderFs, loaderRoot: String, uid: Long): AccountCredential {
        val uidText = uid.toString()
        if (!UidPattern.matches(uidText)) {
            throw AccountQueryException("invalid_uid", "无效的玩家 UID。")
        }
        val path = "${loaderRoot.trimEnd('/')}/$DirectoryName/$uidText/$FileName"
        if (!fs.exists(path)) {
            throw AccountQueryException("credential_missing", "未找到该 UID 的账号凭据文件。")
        }
        val size = fs.fileSize(path)
        if (size <= 0L || size > MaxCredentialBytes) {
            throw AccountQueryException("credential_invalid", "账号凭据文件大小异常，请重新进游戏导出。")
        }
        val raw = fs.readText(path)
            ?: throw AccountQueryException("credential_unreadable", "无法读取账号凭据文件，请检查 Shizuku/Root 权限。")
        return parse(uid, raw)
    }

    fun delete(fs: LoaderFs, loaderRoot: String, uid: Long) {
        val uidText = uid.toString()
        if (!UidPattern.matches(uidText)) {
            throw AccountQueryException("invalid_uid", "无效的玩家 UID。")
        }
        val dir = "${loaderRoot.trimEnd('/')}/$DirectoryName/$uidText"
        if (fs.exists(dir)) {
            fs.delete(dir)
        }
    }

    internal fun parse(uid: Long, jsonText: String): AccountCredential {
        val root = parseJsonObjectOrNull(jsonText)
            ?: throw AccountQueryException("credential_invalid", "账号凭据 JSON 格式损坏。")
        val host = root.string("host").trim()
        val port = root.int("port")
        val regionRaw = root.string("region").trim().lowercase()
        val clientVersion = root.string("clientVersion").trim()
        val capturedUtc = root.string("capturedUtc").trim()
        val base64 = root.string("connectRequestBase64").trim()
        val v1 = root.int("protocolVersion1").coerceIn(0, 255)
        val v2 = root.int("protocolVersion2").coerceIn(0, 255)
        val v3 = root.int("protocolVersion3").coerceIn(0, 255)

        if (!HostPattern.matches(host) || port !in 1..65535) {
            throw AccountQueryException("credential_invalid", "凭据中的游戏服务器地址或端口无效。")
        }
        if (regionRaw !in AllowedRegions) {
            throw AccountQueryException("credential_invalid", "凭据中的区服标识不受支持。")
        }
        if (base64.isEmpty()) {
            throw AccountQueryException("credential_invalid", "凭据缺少登录握手载荷，请重新进游戏导出。")
        }
        val connectBytes = try {
            Base64.getDecoder().decode(base64)
        } catch (e: IllegalArgumentException) {
            throw AccountQueryException("credential_invalid", "凭据 Base64 编码无效。", cause = e)
        }
        if (connectBytes.isEmpty()) {
            throw AccountQueryException("credential_invalid", "凭据登录载荷为空。")
        }

        val inspection = inspectConnectRequest(connectBytes)
        val effectiveRegion = regionRaw.ifBlank { inspection.region }
        if (effectiveRegion != "china" && effectiveRegion != "abroad") {
            throw AccountQueryException(
                "unsupported_auth",
                "当前凭据的登录渠道不受支持（仅支持国服与国际服常规登录凭据）。",
            )
        }
        if (regionRaw.isNotEmpty() && inspection.region.isNotEmpty() && regionRaw != inspection.region) {
            throw AccountQueryException("credential_invalid", "凭据区服与登录载荷不一致，请重新进游戏导出。")
        }

        val jwtExp = inspection.sid?.let(::parseJwtExpiryEpochSec)
        return AccountCredential(
            uid = uid,
            region = effectiveRegion,
            host = host,
            port = port,
            clientVersion = clientVersion,
            capturedUtc = capturedUtc,
            connectRequestBytes = connectBytes,
            protocolVersion1 = v1,
            protocolVersion2 = v2,
            protocolVersion3 = v3,
            jwtExpiresAtEpochSec = jwtExp,
        )
    }

    internal data class ConnectInspection(
        val authType: Int,
        val region: String,
        val sid: String?,
        val hasDev: Boolean,
    )

    /**
     * 解析 `ConnectC2S` 校验认证渠道并提取 `sid` 用于国际服 JWT 过期预检：
     * - field 2: `AuthType` (0=Dev, 1=Steam, 2=TapTap, 3=Abroad, 4=China)
     * - field 4: `DevInfo`
     * - field 7: `AbroadInfo` (field 2 = Sid)
     * - field 8: `ChinaInfo` (field 4 = Sid)
     */
    internal fun inspectConnectRequest(bytes: ByteArray): ConnectInspection {
        val reader = ProtoReader(bytes)
        var authType = 0
        var hasDev = false
        var abroadSid: String? = null
        var chinaSid: String? = null
        try {
            while (reader.hasNext()) {
                val tag = reader.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                when {
                    field == 2 && wt == ProtoReader.WIRE_VARINT -> authType = reader.readInt32()
                    field == 4 && wt == ProtoReader.WIRE_LENGTH -> {
                        hasDev = true
                        reader.skip(wt)
                    }
                    field == 7 && wt == ProtoReader.WIRE_LENGTH -> {
                        val sub = reader.readSlice()
                        while (sub.hasNext()) {
                            val t = sub.nextTag() ?: break
                            val f = ProtoReader.fieldNumber(t)
                            val w = ProtoReader.wireType(t)
                            if (f == 2 && w == ProtoReader.WIRE_LENGTH) abroadSid = sub.readString()
                            else sub.skip(w)
                        }
                    }
                    field == 8 && wt == ProtoReader.WIRE_LENGTH -> {
                        val sub = reader.readSlice()
                        while (sub.hasNext()) {
                            val t = sub.nextTag() ?: break
                            val f = ProtoReader.fieldNumber(t)
                            val w = ProtoReader.wireType(t)
                            if (f == 4 && w == ProtoReader.WIRE_LENGTH) chinaSid = sub.readString()
                            else sub.skip(w)
                        }
                    }
                    else -> reader.skip(wt)
                }
            }
        } catch (e: Exception) {
            throw AccountQueryException("credential_invalid", "无法解析登录握手载荷，请重新进游戏导出。", cause = e)
        }
        if (hasDev) {
            throw AccountQueryException("unsupported_auth", "不支持开发登录凭据。")
        }
        return when (authType) {
            4 -> if (!chinaSid.isNullOrEmpty()) ConnectInspection(authType, "china", chinaSid, false)
            else throw AccountQueryException("credential_invalid", "国服登录凭据缺少会话信息。")
            3 -> if (!abroadSid.isNullOrEmpty()) ConnectInspection(authType, "abroad", abroadSid, false)
            else throw AccountQueryException("credential_invalid", "国际服登录凭据缺少 JWT 会话。")
            else -> throw AccountQueryException("unsupported_auth", "不支持当前登录认证类型（#$authType）。")
        }
    }

    /**
     * 解析国际服 HS256 JWT 的 `exp`（Unix 秒）；非 JWT 返回 null。
     */
    internal fun parseJwtExpiryEpochSec(token: String): Long? {
        val parts = token.split('.')
        if (parts.size != 3) return null
        val payloadPart = parts[1]
        if (payloadPart.isEmpty() || payloadPart.length > 4096) return null
        val json = runCatching {
            val decoded = Base64.getUrlDecoder().decode(payloadPart)
            String(decoded, Charsets.UTF_8)
        }.getOrNull() ?: return null
        val obj = parseJsonObjectOrNull(json) ?: return null
        val exp = obj.long("exp")
        return exp.takeIf { it in 1L..253402300799L }
    }
}
