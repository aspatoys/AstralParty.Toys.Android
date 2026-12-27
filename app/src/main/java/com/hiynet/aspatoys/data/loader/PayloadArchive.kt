package com.hiynet.aspatoys.data.loader

import java.io.File
import java.io.InputStream
import java.io.SequenceInputStream

/** Minimal POSIX tar stream. Only generated decimal names, no paths or links from assets. */
internal object PayloadArchive {
    const val DefaultMaxFileBytes = 128L * 1024 * 1024
    const val MaxTarFileBytes = 1024L * 1024 * 1024

    fun stream(files: Collection<ByteArray>, maxFileBytes: Long = DefaultMaxFileBytes): InputStream =
        stream(files.asSequence().map { bytes -> bytes.size.toLong() to { bytes.inputStream() } }, maxFileBytes)

    /** Open only the current file. A release or content pack may expand beyond 1 GiB. */
    fun fileStream(files: Collection<File>, maxFileBytes: Long = DefaultMaxFileBytes): InputStream =
        stream(files.asSequence().map { file -> file.length() to { file.inputStream() } }, maxFileBytes)

    private fun stream(files: Sequence<Pair<Long, () -> InputStream>>, maxFileBytes: Long): InputStream {
        val blocks = sequence {
            for ((index, entry) in files.withIndex()) {
                val (size, open) = entry
                require(size in 0..maxFileBytes) { "投放文件大小异常" }
                yield(header(index, size).inputStream())
                yield(open())
                val padding = ((512 - size % 512) % 512).toInt()
                if (padding > 0) yield(ByteArray(padding).inputStream())
            }
            yield(ByteArray(1024).inputStream())
        }
        return SequenceInputStream(object : java.util.Enumeration<InputStream> {
            private val iterator = blocks.iterator()
            override fun hasMoreElements() = iterator.hasNext()
            override fun nextElement() = iterator.next()
        })
    }

    private fun header(index: Int, size: Long): ByteArray {
        val header = ByteArray(512)
        fun field(offset: Int, text: String) { text.toByteArray().copyInto(header, offset) }
        field(0, index.toString())
        field(100, "0000600")
        field(108, "0000000")
        field(116, "0000000")
        field(124, size.toString(8).padStart(11, '0'))
        field(136, "00000000000")
        field(148, "        ")
        field(156, "0")
        field(257, "ustar")
        field(263, "00")
        val sum = header.sumOf { it.toInt() and 255 }
        field(148, sum.toString(8).padStart(6, '0') + "\u0000 ")
        return header
    }
}
