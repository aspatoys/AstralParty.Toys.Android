package com.hiynet.aspatoys.ui.customize

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.SystemFonts
import android.graphics.text.TextRunShaper
import android.net.Uri
import android.os.Build
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.DigestInputStream
import android.provider.OpenableColumns

private val importedName = Regex("[0-9a-f]{64}[.](ttf|ttc|otf)")

internal fun importedFontFile(directory: File, source: String): File {
    require(importedName.matches(source)) { "无效的导入字体文件名" }
    val file = File(directory.canonicalFile, source)
    require(file.canonicalFile == file && (!file.exists() || file.isFile)) { "无效的导入字体文件" }
    return file
}

internal data class PhoneFace(
    val id: String, val name: String, val aliases: String, val font: Font,
    val preview: Typeface, val chinese: Boolean, val imported: Boolean,
)

internal class PhoneFonts(private val app: Context) {
    private val imports = File(app.filesDir, "font-imports")

    private val importNames = app.getSharedPreferences("font-import-names", Context.MODE_PRIVATE)

    fun catalog(): List<PhoneFace> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
        val entries = linkedMapOf<String, PhoneFace>()
        fun add(font: Font, source: String, imported: Boolean) {
            val index = font.ttcIndex
            val id = "$source#$index"
            if (id in entries) return
            // P1 selects a file and TTC face. Preview its default variation instance too.
            val face = if (font.axes.isNullOrEmpty()) font else
                Font.Builder(font.buffer.duplicate()).setTtcIndex(index).build()
            val names = faceNames(face.buffer, index)
            val filename = if (imported) importNames.getString(source, source).orEmpty() else font.file?.name.orEmpty()
            val name = names.firstOrNull() ?: filename.ifBlank { "字体 $index" }
            val family = FontFamily.Builder(face).build()
            val typeface = Typeface.CustomFallbackBuilder(family).setStyle(face.style).build()
            val paint = Paint().apply { this.typeface = typeface; textSize = 32f }
            val sample = "星引擎派对简体中文"
            val covered = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val glyphs = TextRunShaper.shapeTextRun(sample, 0, sample.length, 0, sample.length, 0f, 0f, false, paint)
                glyphs.glyphCount() > 0 && (0 until glyphs.glyphCount()).all {
                    val actual = glyphs.getFont(it)
                    glyphs.getGlyphId(it) != 0 && actual.sourceIdentifier == face.sourceIdentifier && actual.ttcIndex == index
                }
            } else {
                // Android 10/11 无法区分系统回退字形，保留预览和导入，停用精确筛选。
                false
            }
            entries[id] = PhoneFace(id, name, (names + filename).joinToString(" "), face, typeface, covered, imported)
        }
        for (file in imports.listFiles().orEmpty().filter { it.extension in extensions }) {
            runCatching {
                val first = Font.Builder(file).build()
                for (i in 0 until count(first.buffer)) runCatching {
                    add(if (i == 0) first else Font.Builder(file).setTtcIndex(i).build(), file.name, true)
                }
            }
        }
        for (font in SystemFonts.getAvailableFonts()) runCatching {
            val source = font.file?.absolutePath ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "system-${font.sourceIdentifier}"
            } else return@runCatching
            add(font, source, false)
        }
        return entries.values.sortedWith(compareByDescending<PhoneFace> { it.imported }.thenBy { it.name }.thenBy { it.id })
    }

    fun importFile(uri: Uri): String {
        imports.mkdirs()
        val temp = File.createTempFile("import-", ".tmp", imports)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = app.contentResolver.openInputStream(uri) ?: error("无法打开所选字体")
            DigestInputStream(input, digest).use { source ->
                temp.outputStream().use { dest ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = source.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= 128L * 1024 * 1024) { "字体超过 128 MB" }
                        dest.write(buffer, 0, n)
                    }
                }
            }
            val font = Font.Builder(temp).build()
            val ext = extension(font.buffer)
            count(font.buffer)
            val target = File(imports, hex(digest.digest()) + "." + ext)
            check(target.isFile || temp.renameTo(target)) { "保存字体失败" }
            val label = runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull().orEmpty().take(160).ifBlank { target.name }
            importNames.edit().putString(target.name, label).apply()
            return target.name
        } finally { temp.delete() }
    }

    /**
     * 删除导入的字体文件（[sources] 为字面 id 里 `#` 前的文件名）。只动工具箱私有目录；
     * 已应用到游戏的字体在字体模组目录里另有一份按哈希命名的副本，不受影响。
     */
    fun deleteImports(sources: Collection<String>) {
        // 整批校验后再开始删除。部分失败时也要清掉已删除文件的显示名。
        val files = sources.distinct().map { importedFontFile(imports, it) }
        val editor = importNames.edit()
        try {
            for (file in files) {
                check(!file.exists() || file.delete()) { "删除 ${importNames.getString(file.name, file.name)} 失败" }
                editor.remove(file.name)
            }
        } finally {
            editor.apply()
        }
    }

    companion object {
        private val extensions = setOf("ttf", "ttc", "otf")
        private fun bytes(buffer: ByteBuffer) = buffer.duplicate().order(ByteOrder.BIG_ENDIAN)
        private fun count(buffer: ByteBuffer): Int {
            val b = bytes(buffer)
            return if (b.getInt(0) == 0x74746366) b.getInt(8).also { require(it in 1..256) } else 1
        }
        fun extension(buffer: ByteBuffer) = when (bytes(buffer).getInt(0)) {
            0x74746366 -> "ttc"
            0x4f54544f -> "otf"
            0x00010000, 0x74727565 -> "ttf"
            else -> error("请选择 TTF、OTF 或 TTC 字库")
        }
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        // Prefer localized full names. Keep English family and PostScript names searchable.
        internal fun faceNames(buffer: ByteBuffer, index: Int): List<String> = runCatching {
            val b = bytes(buffer)
            fun u16(at: Int) = b.getShort(at).toInt() and 65535
            val start = if (b.getInt(0) == 0x74746366) b.getInt(12 + index * 4) else 0
            val table = (0 until u16(start + 4)).map { start + 12 + 16 * it }
                .first { b.getInt(it) == 0x6e616d65 }
            val name = b.getInt(table + 8)
            val tableSize = b.getInt(table + 12)
            require(name >= 0 && tableSize in 6..(b.limit() - name))
            val records = u16(name + 2)
            require(6 + 12 * records <= tableSize)
            val strings = name + u16(name + 4)
            (0 until records).mapNotNull {
                val row = name + 6 + 12 * it
                val platform = u16(row)
                val lang = u16(row + 4)
                val field = u16(row + 6)
                if (platform !in listOf(0, 3) || field !in listOf(1, 4, 6, 16)) return@mapNotNull null
                val len = u16(row + 8)
                if (len !in 2..1024) return@mapNotNull null
                val data = ByteArray(len)
                val offset = strings.toLong() + u16(row + 10)
                if (offset + len > name.toLong() + tableSize) return@mapNotNull null
                b.position(offset.toInt())
                b.get(data)
                val priority = (if ((lang and 1023) == 4) 0 else 4) + listOf(4, 16, 1, 6).indexOf(field)
                priority to String(data, Charsets.UTF_16BE).trim()
            }.sortedBy { it.first }.map { it.second }.filter { it.isNotBlank() }.distinct()
        }.getOrDefault(emptyList())
    }
}
