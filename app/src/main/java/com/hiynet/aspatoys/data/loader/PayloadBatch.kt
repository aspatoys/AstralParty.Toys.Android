package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ShizukuShell
import com.hiynet.cesiumloader.core.AndroidPaths
import java.io.File
import java.io.InputStream

/**
 * Only bundled writes are deferred. ModStateStore migrations (move, backup, merge) remain
 * synchronous, so they can verify the result before retiring a legacy DLL.
 */
internal class PayloadBatch(
    private val fs: LoaderFs,
    root: String,
    owner: LoaderOwnership,
    private val generation: () -> Long = { ShizukuShell.channelGeneration },
    exec: (String) -> String = { ShizukuShell.exec(it) },
    existingOnly: Boolean = false,
    private val send: (String, InputStream) -> String = ShizukuShell::writeBatch,
) : LoaderFs by fs {
    private val channel = generation()
    private val files = linkedMapOf<String, ByteArray>()
    private val snapshot = mutableMapOf<String, MutableList<String>>()
    private val directories = mutableSetOf<String>()
    private val script: PayloadScript

    init {
        val pkg = requireNotNull(AndroidPaths.gamePackageForPath(root))
        require(root == AndroidPaths.gameLoaderDir(pkg).invariantSeparatorsPath)
        // Identity belongs to this deployment only. Never reuse across installs or reconnects.
        val uid = checkNotNull(owner.channelUid()) { "无法读取提权通道身份" }
        val ids = if (uid == 0) checkNotNull(owner.ids()) { "无法读取游戏属主" } else null
        script = PayloadScript(root, ids)
        checkChannel()
        val listing = exec(script.prepare(existingOnly))
        checkChannel()
        // NUL-delimited paths, including directory entries, to depth 2. Missing paths in
        // this snapshot are authoritative only until a mutation touches their subtree.
        for (side in listOf("mods", "disabled_mods")) snapshot["$root/$side"] = mutableListOf()
        var directory = false
        for (path in listing.split('\u0000')) {
            if (path.isEmpty()) {
                directory = true
                continue
            }
            if (directory) directories.add(path)
            val parent = path.substringBeforeLast('/')
            snapshot.getOrPut(parent) { mutableListOf() }.add(path.substringAfterLast('/'))
            if (directory && (parent == "$root/mods" || parent == "$root/disabled_mods")) {
                snapshot.getOrPut(path) { mutableListOf() }
            }
        }
    }

    private fun checkChannel() = check(channel == generation()) { "提权通道已变化，请重新安装" }

    override fun exists(path: String): Boolean {
        if (path in files) return true
        val parent = path.substringBeforeLast('/')
        snapshot[parent]?.let { return path.substringAfterLast('/') in it }
        val grandParent = parent.substringBeforeLast('/')
        if (snapshot[grandParent]?.contains(parent.substringAfterLast('/')) == false) return false
        return fs.exists(path)
    }

    override fun listFiles(path: String): List<String> =
        snapshot[path]?.filterNot { "$path/$it" in directories } ?: fs.listFiles(path)

    private fun invalidate(path: String) {
        checkChannel()
        val parent = path.substringBeforeLast('/')
        snapshot.keys.removeAll { it == parent || it == path || it.startsWith("$path/") }
    }

    override fun move(from: String, to: String) {
        invalidate(from)
        invalidate(to)
        fs.move(from, to)
    }

    override fun delete(path: String) {
        invalidate(path)
        fs.delete(path)
    }

    override fun deleteFiles(paths: List<String>): Int {
        paths.forEach(::invalidate)
        return fs.deleteFiles(paths)
    }

    override fun makeDirectories(path: String) {
        invalidate(path)
        fs.makeDirectories(path)
    }

    override fun copyIn(localFile: File, remotePath: String) {
        invalidate(remotePath)
        fs.copyIn(localFile, remotePath)
    }

    override fun copyFiles(
        remoteDir: String,
        files: List<Pair<String, File>>,
        onProgress: (done: Int, total: Int) -> Unit,
    ) {
        invalidate(remoteDir)
        fs.copyFiles(remoteDir, files, onProgress)
    }

    override fun writeText(path: String, text: String) = enqueue(path, text.toByteArray())

    fun enqueue(path: String, bytes: ByteArray) {
        script.relative(path)
        require(bytes.isNotEmpty() && path !in files) { "内置文件为空或路径重复：$path" }
        files[path] = bytes
    }

    fun publish() {
        transfer(files.keys.toList(), script.publish(files), PayloadArchive.stream(files.values))
        files.clear()
    }

    fun update(payload: Map<String, File>, hashes: Map<String, String>, legacy: List<String>) {
        require(payload.keys.toList() == hashes.keys.toList())
        transfer(payload.keys.toList(), script.update(hashes, legacy), PayloadArchive.fileStream(payload.values))
    }

    private fun transfer(paths: List<String>, manifest: String, archive: InputStream) {
        checkChannel()
        val response = try {
            archive.use { send(manifest, it) }
        } catch (failure: IllegalStateException) {
            // Staged names are numeric. Translate tar/stat diagnostics back to asset paths.
            val index = stagedName.find(failure.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
            val path = index?.let { paths.getOrNull(it) } ?: throw failure
            throw IllegalStateException("文件投放失败：$path（${failure.message}）", failure)
        }
        checkChannel()
        verifyResults(paths, response.removePrefix("READY ${paths.size}\n"))
        snapshot.clear()
        directories.clear()
    }

    companion object {
        fun normalizeRoot(path: String): String =
            path.trimEnd('/').replaceFirst(Regex("^/storage/emulated/0/"), "/sdcard/")

        fun supports(root: String): Boolean {
            val pkg = AndroidPaths.gamePackageForPath(root) ?: return false
            return root == AndroidPaths.gameLoaderDir(pkg).invariantSeparatorsPath
        }

        fun existing(fs: ShizukuLoaderFs, root: String, progress: (String) -> Unit = {}): PayloadBatch =
            PayloadBatch(fs, root, LoaderOwnership.forPath(root), existingOnly = true) { script, stream ->
                var total = 0
                ShizukuShell.writeBatch(script, stream) { line ->
                    when {
                        line.startsWith("READY ") -> {
                            total = line.substringAfter(' ').toInt()
                            progress("正在备份旧版加载器…")
                        }
                        total > 0 && line.startsWith("OK ") -> {
                            val done = line.substringAfter(' ').toInt() + 1
                            if (done == total) progress("正在复核已发布文件…")
                            else if (done == 1 || done % 5 == 0) progress("正在更新加载器 $done / $total")
                        }
                    }
                }
            }
        private val stagedName = Regex("""(?:\.cesium-stage\.[A-Za-z0-9]+|\.toys-loader-update-[A-Za-z0-9]+/stage)/(\d+)""")

        internal fun verifyResults(paths: List<String>, response: String) {
            val lines = response.lineSequence().filter(String::isNotBlank).toList()
            for ((index, path) in paths.withIndex()) {
                val line = lines.getOrNull(index)
                val optional = path.substringAfterLast('/') in setOf("config.json", "mod.cfg") || path.endsWith(".pre-panel")
                check(line == "OK $index" || (optional && line == "SKIP $index")) {
                    "文件投放失败：$path（${line ?: "缺少回执"}）"
                }
            }
            check(lines.size == paths.size) { "投放回执异常" }
        }
    }
}
