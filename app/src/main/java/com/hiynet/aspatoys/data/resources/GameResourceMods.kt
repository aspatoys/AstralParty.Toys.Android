package com.hiynet.aspatoys.data.resources

import android.content.Context
import android.net.Uri
import com.hiynet.aspatoys.installer.LoaderBundleTransaction
import com.hiynet.aspatoys.installer.ShizukuBundleIo
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

internal data class CatalogSelection(val names: List<String>, val selected: String?)

/** Enablement is read from Unity's catalog rather than mirrored in a preference. */
internal class GameResourceMods(private val context: Context, private val pkg: String) {
    init { require(AndroidPaths.isValidPackageName(pkg)) }
    private val local = File(context.noBackupFilesDir, "resource-mods/$pkg")
    private val library = ResourcePacks(context, File(local, "packs"))
    private val converter = WindowsResourcePacks(context, pkg)
    private val io = ShizukuBundleIo(File(local, "journal"), pkg)
    private val directory = AndroidPaths.bundleCacheDir(pkg).parentFile!!.invariantSeparatorsPath
    private val storage = "$directory/aspatoys-resources"
    private val gameStorage = storage.replaceFirst("/sdcard", android.os.Environment.getExternalStorageDirectory().absolutePath)
    private val catalogName = Regex("""catalog_[a-zA-Z0-9_.-]+\.json""")

    fun packs() = synchronized(lock) { library.list() }
    fun importPack(uri: Uri) = synchronized(lock) { library.importPack(uri) }

    fun renamePack(id: String, name: String) = synchronized(lock) { library.rename(id, name) }

    /** 资源目录里启用了这个 MOD 的目录名（可能有多份目录）。 */
    fun enabledIn(modId: String): List<String> = synchronized(lock) {
        catalogs(null).names.filter { modId in active(it) }
    }

    /** 移除一个替换包。启用中的 MOD 先禁用，避免游戏里的替换与库里的内容对不上。 */
    fun removeBundle(id: String, fileName: String) = synchronized(lock) {
        val using = enabledIn(id)
        check(using.isEmpty()) { "这个资源 MOD 正在 ${using.joinToString("、")} 中启用，请先停用再移除替换包" }
        library.removeBundle(id, fileName)
        dropConversions(id)
    }

    /** 删除资源 MOD：先在所有启用它的资源目录里禁用（恢复原版资源），再删掉导入副本与转换缓存。 */
    fun deletePack(id: String, progress: (String) -> Unit) = synchronized(lock) {
        for (name in enabledIn(id)) {
            progress("正在 $name 中停用")
            setEnabled(name, id, false, progress)
        }
        library.delete(id)
        dropConversions(id)
    }

    private fun dropConversions(id: String) {
        File(context.cacheDir, "resource-conversions/$pkg").listFiles().orEmpty().forEach { revision ->
            File(revision, id).deleteRecursively()
            File(revision, ".$id").deleteRecursively()
        }
    }

    fun catalogs(preferred: String?): CatalogSelection {
        val names = ShizukuShell.exec("for f in ${q(directory)}/catalog_*.json; do [ -f \"\$f\" ] && basename \"\$f\"; done; true")
            .lineSequence().filter(catalogName::matches).sorted().toList()
        return CatalogSelection(names, preferred?.takeIf { it in names } ?: names.singleOrNull())
    }

    private fun path(name: String): String {
        require(catalogName.matches(name))
        return "$directory/$name"
    }

    private fun beforePrefix(name: String) = "$gameStorage/$name/"

    private data class Redirect(val baseHash: String, val modId: String, val target: String)
    private fun redirects(name: String, ids: List<String>): Map<Int, Redirect> {
        val prefix = beforePrefix(name)
        val result = mutableMapOf<Int, Redirect>()
        ids.forEachIndexed { i, value ->
            if (value.startsWith(prefix)) {
                val parts = value.removePrefix(prefix).split('/')
                require(parts.size == 3 && digestPattern.matches(parts[0]) && uuidPattern.matches(parts[1])
                    && parts[2].endsWith(".bundle") && bundleStem.matches(parts[2].removeSuffix(".bundle"))) {
                    "资源目录含有无效的工具箱路径"
                }
                result[i] = Redirect(parts[0], parts[1], parts[2].removeSuffix(".bundle"))
            }
        }
        return result
    }

    fun active(name: String): Set<String> = synchronized(lock) {
        val ids = parse(io.read(path(name))).ids()
        redirects(name, ids).values.mapTo(mutableSetOf()) { it.modId }
    }

    fun setEnabled(name: String, modId: String, enable: Boolean, progress: (String) -> Unit): Unit = synchronized(lock) {
        require(uuidPattern.matches(modId))
        val catalog = path(name)
        val current = io.read(catalog)
        val contents = parse(current)
        val ids = contents.ids().toMutableList()
        val active = redirects(name, ids)
        if (active.values.any { it.modId == modId } == enable) return@synchronized
        val currentHash = digest(current)
        val baseHashes = active.values.map { it.baseHash }.distinct()
        check(baseHashes.size <= 1) { "当前资源目录引用了多份原版备份" }
        val baseHash = baseHashes.singleOrNull() ?: currentHash
        val root = "$storage/$name"
        val snapshot = "$root/$baseHash.json"
        val base = if (active.isEmpty()) current else io.read(snapshot).also {
            check(digest(it) == baseHash) { "原版资源目录备份校验失败" }
        }
        val original = if (active.isEmpty()) contents else parse(base)
        val originals = original.ids().groupBy { targetOf(it) }
        if (enable) {
            val pack = library.list().single { it.id == modId }
            val occupied = active.values.mapTo(mutableSetOf()) { it.target }
            val positions = ids.indices.groupBy { targetOf(ids[it]) }
            val bundles = converter.prepare(pack, originals.keys, base, baseHash, progress)
            val matches = bundles.associateWith { file ->
                val stem = file.nameWithoutExtension
                check(stem !in occupied) { "$stem 已被其他资源 MOD 替换，请先停用冲突的那个" }
                val match = positions[stem]?.singleOrNull()
                check(match != null && originals[stem]?.singleOrNull() == ids[match]) {
                    "在 $name 中无法唯一定位 $stem.bundle，请选择与游戏版本匹配的 MOD"
                }
                match
            }
            require(matches.isNotEmpty()) { "资源 MOD 内没有替换包" }
            val bundleDir = "$root/$baseHash/$modId"
            // Only grant traversal on directories created for the toolbox's replacement bundles.
            prepareDirs(listOf(storage, root, "$root/$baseHash", bundleDir))
            if (active.isEmpty()) publishFile(snapshot, currentHash) { current.inputStream() }
            for ((file, index) in matches) {
                val bundle = "$bundleDir/${file.name}"
                publishFile(bundle, fileHash(file)) { file.inputStream() }
                ids[index] = "${beforePrefix(name)}$baseHash/$modId/${file.name}"
            }
        } else {
            for ((index, redirect) in active.filterValues { it.modId == modId }) {
                ids[index] = originals[redirect.target]?.singleOrNull()
                    ?: error("原版备份中缺少唯一的 ${redirect.target}.bundle")
            }
        }
        val updated = JsonObject(contents + ("m_InternalIds" to JsonArray(ids.map { JsonPrimitive(it) })))
        val next = if (updated == original) base else updated.toString().toByteArray()
        check(io.hash(catalog) == currentHash) { "游戏刚更新了资源目录，请刷新后重试" }
        io.stopGame()
        io.publishCatalog(catalog, next, currentHash)
        if (!enable) {
            val removed = active.values.filter { it.modId == modId }
            val dir = "$root/$baseHash/$modId"
            for (entry in removed) runCatching { ShizukuShell.exec("rm -f " + q("$dir/${entry.target}.bundle")) }
            runCatching { ShizukuShell.exec("rmdir " + q(dir)) }
            if (active.size == removed.size) {
                runCatching { ShizukuShell.exec("rm -f ${q(snapshot)} && rmdir ${q("$root/$baseHash")} ${q(root)}") }
            }
        }
    }

    private fun targetOf(id: String): String? {
        val file = id.substringAfterLast('/')
        return file.takeIf { it.endsWith(".bundle", true) }
            ?.substringBeforeLast('.')?.takeIf(bundleStem::matches)?.lowercase()
    }

    private fun parse(bytes: ByteArray) =
        Json.parseToJsonElement(bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")).jsonObject

    private fun JsonObject.ids() = getValue("m_InternalIds").jsonArray.map { it.jsonPrimitive.content }

    private fun prepareDirs(dirs: List<String>) {
        val paths = dirs.joinToString(" ", transform = ::q)
        ShizukuShell.exec("mkdir -p $paths && chmod a+rx $paths")
    }

    private fun publishFile(destination: String, hash: String, source: () -> InputStream) {
        val tmp = "$destination.${UUID.randomUUID()}.tmp"
        try {
            source().use { ShizukuShell.writeStream("cat > " + q(tmp), it) }
            check(io.hash(tmp) == hash) { "写入游戏目录后文件指纹不符" }
            ShizukuShell.exec("chmod a+r ${q(tmp)} && mv -f ${q(tmp)} ${q(destination)}")
        } finally { runCatching { ShizukuShell.exec("rm -f " + q(tmp)) } }
    }

    private fun q(value: String) = ShizukuShell.quote(value)
    private fun digest(bytes: ByteArray) = LoaderBundleTransaction.sha256(bytes)
    private fun fileHash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        file.inputStream().use { stream ->
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val lock = Any()
        val uuidPattern = Regex("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}")
        val digestPattern = Regex("[a-f0-9]{64}")
    }
}
