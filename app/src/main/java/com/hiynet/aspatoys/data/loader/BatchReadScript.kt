package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.ShizukuShell
import java.io.EOFException
import java.io.InputStream

/**
 * 分批通过 `tar -cf -` 管道从远端目录读取文件，避免导出或迁移数千文件时逐文件派生进程。
 */
internal object BatchReadScript {
    const val MaxFilesPerBatch = 300
    const val MaxScriptBytes = 90_000

    /** 按单批文件数与脚本文本上限切分相对路径列表。 */
    fun chunk(
        sourceDir: String,
        relativePaths: List<String>,
        maxFiles: Int = MaxFilesPerBatch,
        maxScriptBytes: Int = MaxScriptBytes,
    ): List<Pair<List<String>, String>> {
        if (relativePaths.isEmpty()) return emptyList()
        val batches = mutableListOf<Pair<List<String>, String>>()
        val current = mutableListOf<String>()

        fun flush() {
            if (current.isEmpty()) return
            val snapshot = current.toList()
            val script = build(sourceDir, snapshot)
            require(script.toByteArray().size <= maxScriptBytes) { "单批读取清单过大" }
            batches += snapshot to script
            current.clear()
        }

        for (raw in relativePaths) {
            val rel = BatchCopyScript.validateRelative(raw)
            if (current.size >= maxFiles) flush()
            current += rel

            val estimatedBytes = 512 + current.sumOf { it.toByteArray(Charsets.UTF_8).size * 2 + 16 }
            if (current.size > 1 && estimatedBytes >= maxScriptBytes * 3 / 4) {
                val testScript = build(sourceDir, current)
                if (testScript.toByteArray().size > maxScriptBytes) {
                    current.removeAt(current.lastIndex)
                    flush()
                    current += rel
                }
            }
        }
        flush()
        return batches
    }

    fun build(sourceDir: String, relativePaths: List<String>): String {
        require(relativePaths.isNotEmpty()) { "读取列表为空" }
        val normalized = sourceDir.trimEnd('/')
        require(normalized.isNotEmpty()) { "源目录无效" }
        val args = relativePaths.joinToString(" ") { ShizukuShell.quote("./${BatchCopyScript.validateRelative(it)}") }
        return $$"""
            fail() { echo "BatchRead: $*" >&2; exit 1; }
            src=$${ShizukuShell.quote(normalized)}
            [ -d "$src" ] && [ ! -L "$src" ] || fail "missing $src"
            cd "$src" || fail cd
            set -- $${args}
            for p do
                [ -f "$p" ] && [ ! -L "$p" ] || fail "missing $p"
            done
            tar -cf - "$@"
        """.trimIndent()
    }
}

/**
 * 极简 POSIX ustar / GNU LongLink / PAX tar 流式解析器，按条目回调流而不在内存中缓存整个归档。
 */
internal object TarStreamReader {
    private const val BlockSize = 512

    fun read(input: InputStream, onFile: (relativePath: String, size: Long, content: InputStream) -> Unit) {
        val header = ByteArray(BlockSize)
        var pendingLongName: String? = null
        var pendingPaxPath: String? = null
        var pendingPaxSize: Long? = null

        while (true) {
            val read = readFullyOrEof(input, header)
            if (read == 0) break
            if (read < BlockSize) throw EOFException("tar 头部不完整（仅读到 $read 字节）")
            if (header.all { it == 0.toByte() }) break

            val headerSize = parseSize(header, 124, 12)
            val typeFlag = header[156].toInt() and 0xFF
            val size = if (typeFlag == '0'.code || typeFlag == 0) (pendingPaxSize ?: headerSize) else headerSize
            require(size >= 0L) { "tar 条目大小无效：$size" }

            when (typeFlag) {
                'L'.code -> {
                    val raw = readExactBytes(input, size)
                    skipPadding(input, size)
                    pendingLongName = raw.toString(Charsets.UTF_8).trimEnd('\u0000')
                }

                'x'.code -> {
                    val raw = readExactBytes(input, size)
                    skipPadding(input, size)
                    val attrs = parsePaxAttributes(raw)
                    attrs["path"]?.let { pendingPaxPath = it }
                    attrs["size"]?.toLongOrNull()?.takeIf { it >= 0L }?.let { pendingPaxSize = it }
                }

                'g'.code -> {
                    // 全局 PAX 扩展头暂不覆盖条目路径/大小，安全跳过即可。
                    skipExact(input, size)
                    skipPadding(input, size)
                }

                '0'.code, 0 -> {
                    val rawName = pendingPaxPath ?: pendingLongName ?: parseUstarName(header)
                    pendingLongName = null
                    pendingPaxPath = null
                    pendingPaxSize = null
                    val clean = rawName.removePrefix("./").trimStart('/')
                    val bounded = BoundedInputStream(input, size)
                    onFile(clean, size, bounded)
                    bounded.drainRemaining()
                    skipPadding(input, size)
                }

                else -> {
                    pendingLongName = null
                    pendingPaxPath = null
                    pendingPaxSize = null
                    skipExact(input, size)
                    skipPadding(input, size)
                }
            }
        }
    }

    private fun parseUstarName(header: ByteArray): String {
        val name = readCString(header, 0, 100)
        val prefix = readCString(header, 345, 155)
        return if (prefix.isEmpty()) name else "$prefix/$name"
    }

    private fun readCString(buf: ByteArray, offset: Int, maxLen: Int): String {
        var end = offset
        val limit = offset + maxLen
        while (end < limit && buf[end] != 0.toByte()) end++
        return String(buf, offset, end - offset, Charsets.UTF_8)
    }

    private fun parseSize(buf: ByteArray, offset: Int, length: Int): Long {
        val first = buf[offset].toInt() and 0xFF
        if ((first and 0x80) != 0) {
            // GNU base-256 编码（大文件 > 8 GiB 或某些 GNU tar 版本）。
            var value = 0L
            for (i in 1 until length) {
                value = (value shl 8) or (buf[offset + i].toInt() and 0xFF).toLong()
            }
            return value
        }
        val text = readCString(buf, offset, length).trim()
        if (text.isEmpty()) return 0L
        return text.toLong(8)
    }

    private fun parsePaxAttributes(raw: ByteArray): Map<String, String> {
        val out = mutableMapOf<String, String>()
        var idx = 0
        while (idx < raw.size) {
            var space = idx
            while (space < raw.size && raw[space] != ' '.code.toByte()) space++
            if (space <= idx || space >= raw.size) break
            val recLen = String(raw, idx, space - idx, Charsets.US_ASCII).toIntOrNull() ?: break
            if (recLen <= 0 || idx + recLen > raw.size) break
            var end = idx + recLen
            if (end > space + 1 && raw[end - 1] == '\n'.code.toByte()) end--
            val record = String(raw, space + 1, end - (space + 1), Charsets.UTF_8)
            val eq = record.indexOf('=')
            if (eq > 0) {
                out[record.substring(0, eq)] = record.substring(eq + 1)
            }
            idx += recLen
        }
        return out
    }

    private fun readFullyOrEof(input: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = input.read(dest, total, dest.size - total)
            if (n < 0) return total
            total += n
        }
        return total
    }

    private fun readExactBytes(input: InputStream, size: Long): ByteArray {
        require(size <= 1024 * 1024) { "tar 元数据块过大：$size" }
        val buf = ByteArray(size.toInt())
        var offset = 0
        while (offset < buf.size) {
            val n = input.read(buf, offset, buf.size - offset)
            if (n < 0) throw EOFException("tar 数据提前结束")
            offset += n
        }
        return buf
    }

    private fun skipExact(input: InputStream, size: Long) {
        var remaining = size
        val scratch = ByteArray(8192)
        while (remaining > 0) {
            val n = input.read(scratch, 0, minOf(scratch.size.toLong(), remaining).toInt())
            if (n < 0) throw EOFException("tar 跳过数据提前结束")
            remaining -= n
        }
    }

    private fun skipPadding(input: InputStream, size: Long) {
        val pad = (BlockSize - (size % BlockSize)) % BlockSize
        if (pad > 0) skipExact(input, pad)
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long,
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val b = delegate.read()
            if (b < 0) throw EOFException("tar 文件内容提前结束")
            remaining--
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val n = delegate.read(b, off, toRead)
            if (n < 0) throw EOFException("tar 文件内容提前结束")
            remaining -= n
            return n
        }

        override fun close() {
            // 不关闭底层 tar 流，由外层 reader 统一消费剩余字节。
        }

        fun drainRemaining() {
            if (remaining <= 0L) return
            skipExact(delegate, remaining)
            remaining = 0L
        }
    }
}
