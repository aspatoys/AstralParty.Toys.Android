package com.hiynet.aspatoys.installer

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * 轻量解析 Unity Addressables `catalog_*.json`，精确定位 `AstralParty.Runtime.dll`
 * 当前生效的 `<hash>.bundle` 内容哈希。
 *
 * 与桌面端 `AstralParty.Toys.Mobile.Bundles.AddressablesCatalog` 同结构，但采用流式字段提取，
 * 避免把 ~9 MB 的 catalog 整棵解析成 JSON DOM。
 */
internal class AddressablesCatalog private constructor(
    val buildResultHash: String,
    private val keys: List<Any?>,
    private val buckets: Map<Int, IntArray>,
    private val entries: List<IntArray>,
) {
    /** 返回承载 [assetKey] 的 bundle 哈希（去掉 `.bundle` 后缀）；找不到返回 null。 */
    fun bundleHashFor(assetKey: String = RUNTIME_ASSET_KEY): String? {
        for (i in keys.indices) {
            if (keys[i] != assetKey) continue
            val entryIndexes = buckets[i] ?: continue
            for (entryIndex in entryIndexes) {
                if (entryIndex !in entries.indices) continue
                val dependency = entries[entryIndex][2]
                if (dependency !in keys.indices) continue
                val name = keys[dependency] as? String ?: continue
                if (name.endsWith(".bundle")) {
                    val hash = name.removeSuffix(".bundle")
                    if (HASH_32.matches(hash)) return hash.lowercase()
                }
            }
        }
        return null
    }

    companion object {
        const val RUNTIME_ASSET_KEY = "AstralParty.Runtime.dll"
        private val HASH_32 = Regex("[a-fA-F0-9]{32}")

        fun parse(utf8Json: ByteArray): AddressablesCatalog {
            val text = utf8Json.toString(Charsets.UTF_8)
            val buildHash = extractJsonString(text, "m_BuildResultHash").orEmpty()
            val keyData = decodeBase64Field(text, "m_KeyDataString")
            val bucketData = decodeBase64Field(text, "m_BucketDataString")
            val entryData = decodeBase64Field(text, "m_EntryDataString")

            val keys = ArrayList<Any?>()
            val buckets = HashMap<Int, IntArray>()
            val bucketCount = readI32(bucketData, 0)
            var cursor = 4
            for (i in 0 until bucketCount) {
                if (cursor + 8 > bucketData.size) break
                val offset = readI32(bucketData, cursor)
                cursor += 4
                val count = readI32(bucketData, cursor).coerceAtLeast(0)
                cursor += 4
                val safeCount = minOf(count, (bucketData.size - cursor) / 4)
                val indexes = IntArray(safeCount)
                for (j in 0 until safeCount) {
                    indexes[j] = readI32(bucketData, cursor)
                    cursor += 4
                }
                buckets[i] = indexes
                keys.add(if (offset in keyData.indices) readObject(keyData, offset) else null)
            }

            val entries = ArrayList<IntArray>()
            val totalEntries = readI32(entryData, 0)
            cursor = 4
            for (i in 0 until totalEntries) {
                if (cursor + 28 > entryData.size) break
                val row = IntArray(7)
                for (j in 0 until 7) {
                    row[j] = readI32(entryData, cursor)
                    cursor += 4
                }
                entries.add(row)
            }

            return AddressablesCatalog(buildHash, keys, buckets, entries)
        }

        private fun decodeBase64Field(json: String, field: String): ByteArray {
            val raw = extractJsonString(json, field) ?: return ByteArray(0)
            if (raw.isEmpty()) return ByteArray(0)
            return Base64.getMimeDecoder().decode(raw)
        }

        /** 按属性名提取 JSON 字符串值（支持转义），避免为 9 MB catalog 构建完整 DOM。 */
        internal fun extractJsonString(json: String, field: String): String? {
            val token = "\"$field\""
            var searchFrom = 0
            while (searchFrom < json.length) {
                val idx = json.indexOf(token, searchFrom)
                if (idx < 0) return null
                var p = idx + token.length
                while (p < json.length && json[p].isWhitespace()) p++
                if (p < json.length && json[p] == ':') {
                    p++
                    while (p < json.length && json[p].isWhitespace()) p++
                    if (p < json.length && json[p] == '"') {
                        p++
                        val sb = StringBuilder()
                        while (p < json.length) {
                            val c = json[p++]
                            if (c == '"') return sb.toString()
                            if (c == '\\' && p < json.length) {
                                when (val esc = json[p++]) {
                                    '"', '\\', '/' -> sb.append(esc)
                                    'b' -> sb.append('\b')
                                    'f' -> sb.append('\u000C')
                                    'n' -> sb.append('\n')
                                    'r' -> sb.append('\r')
                                    't' -> sb.append('\t')
                                    'u' -> if (p + 4 <= json.length) {
                                        val hex = json.substring(p, p + 4)
                                        hex.toIntOrNull(16)?.let { sb.append(it.toChar()) }
                                        p += 4
                                    }
                                    else -> sb.append(esc)
                                }
                            } else {
                                sb.append(c)
                            }
                        }
                        return null
                    }
                }
                searchFrom = idx + token.length
            }
            return null
        }

        private fun readI32(data: ByteArray, offset: Int): Int {
            if (offset < 0 || offset + 4 > data.size) return 0
            return ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).int
        }

        private fun readObject(data: ByteArray, offset: Int): Any? {
            if (offset !in data.indices) return null
            var pos = offset
            val kind = data[pos++].toInt() and 0xFF
            return when (kind) {
                0 -> {
                    val length = readI32(data, pos)
                    val start = pos + 4
                    if (length < 0 || start + length > data.size) null
                    else String(data, start, length, Charsets.US_ASCII)
                }
                1 -> {
                    val length = readI32(data, pos)
                    val start = pos + 4
                    val byteLen = length * 2
                    if (length < 0 || byteLen < 0 || start + byteLen > data.size) null
                    else String(data, start, byteLen, Charsets.UTF_16LE)
                }
                2 -> if (pos + 2 <= data.size) ByteBuffer.wrap(data, pos, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF else null
                3 -> if (pos + 4 <= data.size) readI32(data, pos).toLong() and 0xFFFFFFFFL else null
                4 -> if (pos + 4 <= data.size) readI32(data, pos) else null
                5 -> if (pos + 16 <= data.size) {
                    "Hash128:" + data.copyOfRange(pos, pos + 16).joinToString("") { "%02x".format(it) }
                } else null
                else -> null
            }
        }
    }
}
