package com.hiynet.aspatoys.data.resources

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.hiynet.cesiumloader.core.AtomicFiles
import org.json.JSONObject
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal val bundleStem = Regex("[a-fA-F0-9]{32}")
internal data class ResourcePack(val id: String, val name: String, val bundles: List<File>)

/** Imported packs are private to the toolbox. Only validated target hashes become file names. */
internal class ResourcePacks(private val context: Context, private val library: File) {
    fun list(): List<ResourcePack> = library.listFiles().orEmpty()
        .filter { it.isDirectory && File(it, "name.txt").isFile && !it.name.startsWith('.') }
        .map { dir -> ResourcePack(dir.name, File(dir, "name.txt").readText(),
            dir.listFiles().orEmpty().filter { it.extension == "bundle" }.sortedBy { it.name }) }
        .sortedBy { it.name }

    private fun dir(id: String): File {
        require(Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}").matches(id)) { "资源 MOD 标识无效" }
        return File(library, id).also { require(File(it, "name.txt").isFile) { "资源 MOD 不存在，请刷新" } }
    }

    fun rename(id: String, name: String) {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 100 && clean.none { it < ' ' }) { "名称需为 1～100 个字符" }
        AtomicFiles.writeText(File(dir(id), "name.txt"), clean)
    }

    /** 从资源 MOD 里移除一个替换包；至少要留一个（全部不要时请删除整个 MOD）。 */
    fun removeBundle(id: String, fileName: String) {
        val folder = dir(id)
        require(bundleStem.matches(fileName.removeSuffix(".bundle")) && fileName.endsWith(".bundle")) { "替换包文件名无效" }
        val bundles = folder.listFiles().orEmpty().filter { it.extension == "bundle" }
        val target = bundles.firstOrNull { it.name == fileName } ?: error("替换包不存在，请刷新")
        require(bundles.size > 1) { "这是最后一个替换包，请直接删除整个资源 MOD" }
        check(target.delete()) { "无法删除 $fileName" }
    }

    fun delete(id: String) {
        val folder = dir(id)
        val trash = File(library, ".delete-$id")
        AtomicFiles.move(folder, trash)
        trash.deleteRecursively()
    }

    fun importPack(uri: Uri) {
        val resolver = context.contentResolver
        val label = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty().substringAfterLast('/')
        val id = UUID.randomUUID().toString()
        val stage = File(library, ".$id")
        check(stage.mkdirs()) { "无法创建导入目录" }
        try {
            val name = if (label.endsWith(".bundle", true)) {
                val stem = target(label)
                resolver.openInputStream(uri)?.use { store(it, stage, stem, MAX_PACK_BYTES) } ?: error("无法读取资源包")
                label
            } else {
                val archive = File(stage, "import.zip")
                resolver.openInputStream(uri)?.use { copyBounded(it, archive, MAX_PACK_BYTES) } ?: error("无法读取 ZIP")
                val zip = try {
                    ZipFile(archive)
                } catch (error: java.util.zip.ZipException) {
                    // Older Windows archives can store Chinese folder names in code page 936.
                    ZipFile(archive, charset("GBK"))
                }
                val title = zip.use { unpack(it, stage, label.substringBeforeLast('.')) }
                check(archive.delete())
                title
            }
            File(stage, "name.txt").writeText(name)
            AtomicFiles.move(stage, File(library, id))
        } finally { stage.deleteRecursively() }
    }

    private fun unpack(zip: ZipFile, stage: File, fallback: String): String {
        val entries = zip.entries().asSequence().filterNot { it.isDirectory }.toList()
        require(entries.map { it.name }.distinct().size == entries.size) { "ZIP 内存在同名文件" }
        val manifests = entries.filter { it.name.substringAfterLast('/').equals("prism-pack.json", true) }
        require(manifests.size <= 1) { "每个 ZIP 只能包含一份 prism-pack.json" }
        var name = fallback
        val manifest = manifests.firstOrNull()
        val replacements: List<Pair<String, ZipEntry>> = if (manifest == null) {
            entries.filter { it.name.endsWith(".bundle", true) || it.name.substringAfterLast('/') == "__data" }
                .map { entry ->
                    val stem = if (entry.name.endsWith("/__data"))
                        entry.name.removeSuffix("/__data").substringAfterLast('/') else entry.name.substringAfterLast('/')
                    target(stem) to entry
                }
        } else {
            require(manifest.size in 1..1_048_576L) { "资源 MOD 清单大小无效" }
            val meta = zip.getInputStream(manifest).bufferedReader().use { JSONObject(it.readText().removePrefix("\uFEFF")) }
            name = meta.field("name")?.toString()?.takeIf { it.isNotBlank() } ?: fallback
            require(meta.field("schemaVersion")?.toString() in listOf(null, "1")) { "不支持此清单版本" }
            val ops = meta.field("operations") as? org.json.JSONArray ?: error("清单缺少 operations")
            (0 until ops.length()).map { i ->
                val op = ops.getJSONObject(i)
                require(op.field("kind").toString().equals("replaceBundle", true)) { "目前仅支持 replaceBundle 整包替换" }
                val file = op.field("file") as? String ?: error("替换项缺少 file")
                val path = manifest.name.removeSuffix(manifest.name.substringAfterLast('/')) + file.replace('\\', '/')
                val entry = zip.getEntry(path)?.takeUnless { it.isDirectory } ?: error("包内缺少 $file")
                val hint = (op.field("match") as? JSONObject)?.field("bundleStem") ?: op.field("targetBundle")
                target(hint?.toString() ?: file.substringAfterLast('/')) to entry
            }
        }
        require(replacements.isNotEmpty()) { "ZIP 中没有可导入的资源替换包" }
        require(replacements.distinctBy { it.first }.size == replacements.size) { "同一 MOD 重复指定了目标包" }
        var remaining = MAX_PACK_BYTES
        for ((stem, entry) in replacements) {
            require(entry.size in 1..remaining) { "解压后的资源包超过 1 GiB，或文件为空" }
            remaining -= zip.getInputStream(entry).use { store(it, stage, stem, remaining) }
        }
        return name
    }

    private fun JSONObject.field(name: String): Any? = keys().asSequence()
        .firstOrNull { it.equals(name, true) }?.let { opt(it) }

    private fun target(value: String): String {
        val stem = value.lowercase().removeSuffix(".bundle")
        require(bundleStem.matches(stem)) { "目标须为原包的 32 位哈希：$value" }
        return stem
    }

    private fun store(input: InputStream, stage: File, stem: String, limit: Long): Long {
        val out = File(stage, "$stem.bundle")
        val count = copyBounded(input, out, limit)
        DataInputStream(out.inputStream()).use {
            val magic = ByteArray(8)
            it.readFully(magic)
            require(magic.contentEquals("UnityFS\u0000".toByteArray()) && it.readInt() in 6..8) {
                "$stem.bundle 不是受支持的 UnityFS 资源包"
            }
        }
        return count
    }

    private fun copyBounded(input: InputStream, file: File, limit: Long): Long {
        var count = 0L
        val buffer = ByteArray(64 * 1024)
        file.outputStream().use { output ->
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                count += n
                require(count <= limit) { "资源 MOD 超过 1 GiB" }
                output.write(buffer, 0, n)
            }
        }
        return count
    }

    private companion object { const val MAX_PACK_BYTES = 1024L * 1024 * 1024 }
}
