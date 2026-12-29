package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ShizukuShell

/**
 * 加载器目录的读写能力。
 *
 * 加载器根目录在**游戏的私有目录**里（`/sdcard/Android/data/<游戏包名>/files/CesiumLoader`），
 * 普通应用直接碰不到 —— 所以真实实现只能经 Shizuku 以 `shell` 身份执行命令。
 * 抽成接口是为了让单元测试可以用内存实现，也让「以后要不要支持 root」不影响上层。
 */
interface LoaderFs {

    fun isAvailable(): Boolean

    fun listDirectories(path: String): List<String>

    fun listFiles(path: String): List<String>

    fun exists(path: String): Boolean

    fun readText(path: String): String?

    fun writeText(path: String, text: String)

    fun readBytes(path: String): ByteArray?

    fun move(from: String, to: String)

    fun delete(path: String)

    /**
     * 批量删除若干路径；返回实际存在并被删除的数量。
     * 默认实现逐路径调用 [exists] + [delete]；[ShizukuLoaderFs] 会合并成少量 shell 调用。
     */
    fun deleteFiles(paths: List<String>): Int {
        var removed = 0
        for (path in paths.distinct()) {
            if (!exists(path)) continue
            delete(path)
            removed++
        }
        return removed
    }

    fun makeDirectories(path: String)

    /** 文件字节数；读不到时返回 0（不猜）。 */
    fun fileSize(path: String): Long

    /** 文件最后修改时间（毫秒时间戳）；读不到时返回 0（不猜）。 */
    fun fileModifiedEpochMs(path: String): Long = 0L

    /** 一次读取文件字节数与最后修改时间（毫秒）；默认回退为两次调用。 */
    fun fileStats(path: String): Pair<Long, Long> = fileSize(path) to fileModifiedEpochMs(path)

    /** 把本地文件复制到设备路径（`cat local > remote`）。 */
    fun copyIn(localFile: java.io.File, remotePath: String)

    /**
     * 批量把若干本地文件写入远端目录 [remoteDir]（键为相对路径，值须为存在的本地文件）。
     *
     * 默认实现逐文件调用 [makeDirectories] + [copyIn] + [fileSize]（供内存测试替身复用）；
     * [ShizukuLoaderFs] 会合并为少量 `tar` 管道批处理，Root 与 Shizuku 通道均生效。
     */
    fun copyFiles(
        remoteDir: String,
        files: List<Pair<String, java.io.File>>,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ) {
        if (files.isEmpty()) return
        makeDirectories(remoteDir)
        val createdDirs = hashSetOf(remoteDir)
        files.forEachIndexed { idx, (rawRel, file) ->
            val rel = BatchCopyScript.validateRelative(rawRel)
            val remote = "$remoteDir/$rel"
            val parent = remote.substringBeforeLast('/')
            if (createdDirs.add(parent)) makeDirectories(parent)
            copyIn(file, remote)
            check(fileSize(remote) == file.length()) { "文件写入不完整：$rel" }
            onProgress(idx + 1, files.size)
        }
    }

    /**
     * 递归列出 [dir] 下所有文件的相对路径（已按字典序排序）。
     * 默认实现递归调用 [listFiles]/[listDirectories]；[ShizukuLoaderFs] 用单次 `find` 完成。
     */
    fun listTreeFiles(dir: String, skipDotEntries: Boolean = true): List<String> {
        val out = mutableListOf<String>()
        fun walk(current: String, prefix: String) {
            for (name in listFiles(current).sorted()) {
                if (skipDotEntries && name.startsWith('.')) continue
                out += if (prefix.isEmpty()) name else "$prefix/$name"
            }
            for (sub in listDirectories(current).sorted()) {
                if (skipDotEntries && sub.startsWith('.')) continue
                val nextPrefix = if (prefix.isEmpty()) sub else "$prefix/$sub"
                walk("$current/$sub", nextPrefix)
            }
        }
        walk(dir.trimEnd('/'), "")
        return out
    }

    /**
     * 批量从远端目录 [remoteDir] 按相对路径读取文件内容并回调流。
     * 默认实现逐文件调用 [readBytes]；[ShizukuLoaderFs] 用分批 `tar -cf -` 管道流式读取。
     */
    fun readFiles(
        remoteDir: String,
        relativePaths: List<String>,
        onEntry: (relativePath: String, size: Long, content: java.io.InputStream) -> Unit,
    ) {
        val base = remoteDir.trimEnd('/')
        for (rawRel in relativePaths) {
            val rel = BatchCopyScript.validateRelative(rawRel)
            val bytes = readBytes("$base/$rel") ?: error("无法读取：$rel")
            bytes.inputStream().use { onEntry(rel, bytes.size.toLong(), it) }
        }
    }

    /** 最近一次失败原因；成功时为空。界面用它说明「为什么读不到」。 */
    val lastError: String?

    /**
     * 一次读出 [dir] 下每个子目录的文件名与其中 [fileName] 的内容（没有该文件时为 null）。
     *
     * 默认实现逐个调用；Shizuku 实现合并成一条 shell，几百个皮肤目录也只走一次提权通道。
     */
    fun scanSubdirectories(dir: String, fileName: String): List<SubdirectoryScan> =
        listDirectories(dir).filterNot { it.startsWith('.') }.map { name ->
            val files = listFiles("$dir/$name")
            SubdirectoryScan(name, files, if (fileName in files) readText("$dir/$name/$fileName") else null)
        }

    /** 一次扫完两个模组目录；返回 null 时由调用方逐个目录地扫。 */
    fun scanMods(modsRoot: String, disabledRoot: String): List<ScannedMod>? = null

    /**
     * 把若干模组目录在 `mods` 和 `disabled_mods` 之间整体搬过去，返回搬好的那几个的 [ModMove.folder]。
     *
     * 只处理没有重复副本、没有旧平铺文件的普通情况；没返回的由调用方逐个走 [ModStateStore]。
     * 默认实现什么都不做，Shizuku 实现合并成一条 shell。
     */
    fun moveMods(root: String, moves: List<ModMove>): Set<String> = emptySet()
}

/** [LoaderFs.scanSubdirectories] 的一项：子目录名、顶层文件名、指定文件的内容。 */
data class SubdirectoryScan(val name: String, val files: List<String>, val content: String?)

/** 经 Shizuku 或 Root 执行 shell 的实现；所有路径都按单引号字面量转义。 */
class ShizukuLoaderFs(
    private val owner: LoaderOwnership? = null,
    private val exec: (String) -> String = { ShizukuShell.exec(it) },
    private val writeStream: (String, java.io.InputStream) -> Unit = { command, source -> ShizukuShell.writeStream(command, source) },
    private val writeBatch: (String, java.io.InputStream, Long, (String) -> Unit) -> String = { script, source, timeout, onLine ->
        ShizukuShell.writeBatch(script, source, timeout, onLine)
    },
    private val readStream: (String, Long, (java.io.InputStream) -> Unit) -> Unit = { script, timeout, onStream ->
        ShizukuShell.readStream(script, timeout, onStream)
    },
    private val generation: () -> Long = { ShizukuShell.channelGeneration },
) : LoaderFs {

    override fun isAvailable(): Boolean = ShizukuShell.isServiceAlive() && ShizukuShell.hasPermission()

    override fun listDirectories(path: String): List<String> =
        lines("ls -p " + q(path) + " 2>/dev/null | grep '/$' | sed 's#/$##'; true")

    override fun listFiles(path: String): List<String> =
        lines("ls -p " + q(path) + " 2>/dev/null | grep -v '/$'; true")

    /** 路径不存在是常态（扫 disabled_mods、找 sidecar 都会问），结尾补 `; true` 别让它变成「命令失败」。 */
    override fun exists(path: String): Boolean =
        run("test -e " + q(path) + " && echo yes; true")?.trim() == "yes"

    /** 读不到（不存在、无权限）就返回 null；这类失败不该污染 [lastError]。 */
    override fun readText(path: String): String? = run("cat " + q(path) + " 2>/dev/null; true")

    override fun writeText(path: String, text: String) {
        // 走标准输入，不落中转文件：加载器目录在游戏私有目录里，中转文件放哪都可能读不到。
        text.byteInputStream(Charsets.UTF_8).use { writeAtomic(path, it) }
    }

    override fun readBytes(path: String): ByteArray? =
        runCatching { ShizukuShell.execBytes("cat " + q(path) + " 2>/dev/null; true") }.getOrNull()

    override fun move(from: String, to: String) {
        (owner ?: LoaderOwnership.forPath(to)).requireOwned(from, recursive = true)
        exec("mv " + q(from) + " " + q(to))
    }

    override fun delete(path: String) {
        ShizukuShell.exec("rm -rf " + q(path))
    }

    override fun deleteFiles(paths: List<String>): Int {
        if (paths.isEmpty()) return 0
        val normalized = paths.map { normalize(it) }.distinct()
        var removed = 0
        for (script in BatchDeleteScript.chunk(normalized)) {
            removed += exec(script).trim().toIntOrNull()
                ?: throw IllegalStateException("批量删除回执异常")
        }
        return removed
    }

    override fun makeDirectories(path: String) {
        exec("mkdir -p " + q(path))
        // root 建的目录属主是 root，游戏连遍历都不行；建完立刻改回游戏 uid。
        (owner ?: LoaderOwnership.forPath(path)).requireDirectories(path)
    }

    /** 文件字节数；读不到时返回 0（不猜）。 */
    override fun fileSize(path: String): Long =
        run("stat -c %s " + q(path) + " 2>/dev/null; true")?.trim()?.toLongOrNull() ?: 0L

    /** 文件最后修改时间（毫秒时间戳）；读不到时返回 0（不猜）。 */
    override fun fileModifiedEpochMs(path: String): Long =
        run("stat -c %Y " + q(path) + " 2>/dev/null; true")?.trim()?.toLongOrNull()?.let { it * 1000L } ?: 0L

    /** 合并为一次 `stat -c '%s %Y'`，避免多一倍 shell 往返。 */
    override fun fileStats(path: String): Pair<Long, Long> {
        val raw = run("stat -c '%s %Y' " + q(path) + " 2>/dev/null; true")?.trim().orEmpty()
        val parts = raw.split(Regex("\\s+"))
        if (parts.size < 2) return fileSize(path) to 0L
        val size = parts[0].toLongOrNull() ?: 0L
        val mtimeSec = parts[1].toLongOrNull() ?: 0L
        return size to (mtimeSec * 1000L)
    }

    override fun scanSubdirectories(dir: String, fileName: String): List<SubdirectoryScan> {
        // \u001E 作记录分隔：D=目录名，F=文件名，C=其后直到下一个分隔符的是文件内容。
        val script = "cd " + q(dir) + " 2>/dev/null || exit 0; for d in */; do d=\${d%/}; [ -d \"\$d\" ] || continue; " +
            "case \"\$d\" in .*) continue;; esac; printf '\\036D%s\\n' \"\$d\"; " +
            "for f in \"\$d\"/*; do [ -f \"\$f\" ] && printf '\\036F%s\\n' \"\${f##*/}\"; done; " +
            "if [ -f \"\$d/\"" + ShizukuShell.quote(fileName) + " ]; then printf '\\036C'; cat \"\$d/\"" + ShizukuShell.quote(fileName) + "; printf '\\n'; fi; done; true"
        val output = run(script) ?: return emptyList()
        val result = mutableListOf<SubdirectoryScan>()
        var name: String? = null
        var files = mutableListOf<String>()
        var content: String? = null
        fun flush() { name?.let { result += SubdirectoryScan(it, files, content) } }
        for (record in output.split('\u001E')) {
            if (record.isEmpty()) continue
            when (record[0]) {
                'D' -> { flush(); name = record.substring(1).trimEnd('\n'); files = mutableListOf(); content = null }
                'F' -> files += record.substring(1).trimEnd('\n')
                'C' -> content = record.substring(1).removeSuffix("\n")
            }
        }
        flush()
        return result
    }

    override fun scanMods(modsRoot: String, disabledRoot: String): List<ScannedMod>? =
        ModScanScript.parse(run(ModScanScript.build(normalize(modsRoot), normalize(disabledRoot))))

    override fun moveMods(root: String, moves: List<ModMove>): Set<String> {
        if (moves.isEmpty()) return emptySet()
        val target = owner ?: LoaderOwnership.forPath(root)
        // 能改属主时必须先知道游戏的 uid，读不到就交给逐个处理的那条路去报错。
        val ids = if (target.isSupported()) target.ids() ?: return emptySet() else null
        return moves.chunked(ModMoveScript.MaxBatch).flatMapTo(mutableSetOf()) { batch ->
            ModMoveScript.parse(batch, run(ModMoveScript.build(normalize(root), batch, ids)))
        }
    }

    override fun copyIn(localFile: java.io.File, remotePath: String) {
        // 同上：字节从本进程的标准输入推过去，不依赖 shell 能不能读到本地文件。
        localFile.inputStream().buffered().use { writeAtomic(remotePath, it) }
    }

    override fun copyFiles(
        remoteDir: String,
        files: List<Pair<String, java.io.File>>,
        onProgress: (done: Int, total: Int) -> Unit,
    ) {
        if (files.isEmpty()) return
        val normalizedDir = normalize(remoteDir).trimEnd('/')
        val seen = hashSetOf<String>()
        val entries = files.map { (rawRel, file) ->
            val rel = BatchCopyScript.validateRelative(rawRel)
            require(file.isFile) { "找不到待写入文件：${file.name}" }
            require(seen.add(rel)) { "待写入列表存在重复路径：$rel" }
            BatchCopyScript.Entry(rel, file, BatchCopyScript.sha256Hex(file))
        }

        val startGen = generation()
        val targetOwner = owner ?: LoaderOwnership.forPath(normalizedDir)
        val uid = targetOwner.requireChannelUid()
        val ids = if (uid == 0) checkNotNull(targetOwner.ids()) { "读不到游戏 uid，无法确认属主" } else null
        val allowWorldChmod = ids == null && targetOwner.isInsideLoaderRoot(normalizedDir)

        makeDirectories(normalizedDir)
        val batches = BatchCopyScript.chunk(normalizedDir, entries, ids, allowWorldChmod)
        val total = entries.size
        var completedBase = 0
        var lastReported = 0

        for ((batch, script) in batches) {
            check(generation() == startGen) { "提权通道已断开或变化，请重新启动 Shizuku 后重试" }
            val batchBytes = batch.sumOf { it.file.length() }
            val timeoutSeconds = maxOf(120L, batchBytes / (1024L * 1024L) * 2L + 60L)
            var batchDone = 0
            val response = try {
                PayloadArchive.fileStream(batch.map { it.file }, PayloadArchive.MaxTarFileBytes).use { stream ->
                    writeBatch(script, stream, timeoutSeconds) { line ->
                        if (line.startsWith("OK ")) {
                            batchDone++
                            val done = completedBase + batchDone
                            if (done == 1 || done == total || done - lastReported >= 16) {
                                lastReported = done
                                onProgress(done, total)
                            }
                        }
                    }
                }
            } catch (failure: IllegalStateException) {
                throw BatchCopyScript.translateFailure(batch, failure)
            }
            check(generation() == startGen) { "提权通道已断开或变化，请重新启动 Shizuku 后重试" }
            BatchCopyScript.verifyResults(batch, response)
            completedBase += batch.size
            if (completedBase > lastReported) {
                lastReported = completedBase
                onProgress(completedBase, total)
            }
        }
    }

    override fun listTreeFiles(dir: String, skipDotEntries: Boolean): List<String> {
        val normalized = normalize(dir).trimEnd('/')
        val script = "cd " + ShizukuShell.quote(normalized) +
            " 2>/dev/null || exit 0; find . -type f -print0 2>/dev/null; true"
        val raw = try {
            val out = exec(script)
            lastError = null
            out
        } catch (error: Throwable) {
            lastError = "${error.message ?: error} ← $script"
            return emptyList()
        }
        return raw.split('\u0000')
            .asSequence()
            .map { it.removePrefix("./").trimStart('/') }
            .filter { it.isNotEmpty() }
            .filter { path -> !skipDotEntries || path.split('/').none { it.startsWith('.') } }
            .sorted()
            .toList()
    }

    override fun readFiles(
        remoteDir: String,
        relativePaths: List<String>,
        onEntry: (relativePath: String, size: Long, content: java.io.InputStream) -> Unit,
    ) {
        if (relativePaths.isEmpty()) return
        val normalized = normalize(remoteDir).trimEnd('/')
        val batches = BatchReadScript.chunk(normalized, relativePaths)
        for ((batchPaths, script) in batches) {
            val remaining = batchPaths.toMutableSet()
            readStream(script, 180L) { tarStream ->
                TarStreamReader.read(tarStream) { rel, size, content ->
                    if (remaining.remove(rel)) {
                        onEntry(rel, size, content)
                    }
                }
            }
            check(remaining.isEmpty()) { "批量读取缺少文件：${remaining.first()}" }
        }
    }

    /**
     * 先写 `<path>.cesium-tmp` 再 `mv` 覆盖目标。
     *
     * `cat > path` 会**先创建/截断目标**再开始读输入，中途失败就留下一个 0 字节的假文件 ——
     * 模组 DLL 变成 0 字节后加载器照样会去加载它，然后每局报一次错。中转文件名带 `.cesium-tmp`
     * 后缀，不会和真实文件重名，失败时也不会污染目标。
     *
     * 代价是 `mv -f` 换成新 inode，属主变成执行者（Root 模式下就是 root），游戏就读不到了，
     * 暂存文件必须先修正并验证属主，再替换旧文件。shell(2000) 不能 chown，
     * 仅当挂载层已将文件归属游戏时才允许发布，否则保留旧文件并明确报错。
     */
    private fun writeAtomic(remotePath: String, source: java.io.InputStream) {
        val targetOwner = owner ?: LoaderOwnership.forPath(remotePath)
        val temp = "$remotePath.cesium-tmp"
        try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            writeStream("cat > " + q(temp), java.security.DigestInputStream(source, digest))
            val expected = digest.digest().joinToString("") { "%02x".format(it) }
            fun verifyHash(path: String) {
                val actual = exec("sha256sum " + q(path)).trim().substringBefore(' ').lowercase()
                check(actual == expected) { "文件写入校验失败：$path" }
            }
            verifyHash(temp)
            targetOwner.requireDirectories(remotePath.substringBeforeLast('/'))
            targetOwner.requireOwned(temp)
            exec("mv -f " + q(temp) + " " + q(remotePath))
            targetOwner.requireOwned(remotePath)
            verifyHash(remotePath)
        } catch (error: Throwable) {
            runCatching { exec("rm -f " + q(temp)) }
            throw error
        }
    }

    override var lastError: String? = null
        private set

    /**
     * 统一成 `/sdcard/...`：`Environment.getExternalStorageDirectory()` 给的是
     * `/storage/emulated/0/...`，两者指向同一处，但 shell 侧走 `/sdcard` 更稳。
     */
    private fun q(path: String): String = ShizukuShell.quote(normalize(path))

    private fun normalize(path: String): String = when {
        path.startsWith("/storage/emulated/0/") -> "/sdcard/" + path.removePrefix("/storage/emulated/0/")
        path == "/storage/emulated/0" -> "/sdcard"
        else -> path
    }

    private fun lines(script: String): List<String> {
        val output = run(script)
        val list = output?.lineSequence()?.map { it.trim() }?.filter { it.isNotEmpty() }?.toList().orEmpty()
        if (list.isEmpty()) {
            // 空结果也记一笔：区分「真的没有」和「命令跑空」。
            android.util.Log.i("CesiumLoaderFs", "empty ← $script")
        }
        return list
    }

    /**
     * 统一执行入口：失败时记下原因并写一条 logcat（`adb logcat -s CesiumLoaderFs` 就能看到，
     * 不用靠界面提示来猜）。成功时把上一次的错误清掉 —— 否则一次偶发失败会让界面永远挂着红条。
     */
    private fun run(script: String): String? {
        if (!isAvailable()) {
            lastError = "提权不可用（${ShizukuShell.modeName()}：服务 ${ShizukuShell.isServiceAlive()}，权限 ${ShizukuShell.hasPermission()}）"
            android.util.Log.w("CesiumLoaderFs", lastError!!)
            return null
        }
        return try {
            val output = ShizukuShell.exec(script)
            lastError = null
            output
        } catch (error: Throwable) {
            lastError = "${error.message ?: error} ← $script"
            android.util.Log.w("CesiumLoaderFs", lastError!!)
            null
        }
    }
}

/** 分批合并 `rm -rf`，避免升级清理大量旧文件时逐文件派生进程。 */
internal object BatchDeleteScript {
    const val MaxFilesPerBatch = 200
    const val MaxScriptBytes = 90_000

    fun chunk(
        paths: List<String>,
        maxFiles: Int = MaxFilesPerBatch,
        maxScriptBytes: Int = MaxScriptBytes,
    ): List<String> {
        if (paths.isEmpty()) return emptyList()
        val scripts = mutableListOf<String>()
        val current = mutableListOf<String>()

        fun flush() {
            if (current.isEmpty()) return
            val script = build(current)
            require(script.toByteArray(Charsets.UTF_8).size <= maxScriptBytes) { "单批删除清单过大" }
            scripts += script
            current.clear()
        }

        for (path in paths.distinct()) {
            if (current.size >= maxFiles) flush()
            current += path
            val estimatedBytes = 256 + current.sumOf { it.toByteArray(Charsets.UTF_8).size * 2 + 8 }
            if (current.size > 1 && estimatedBytes >= maxScriptBytes * 3 / 4) {
                if (build(current).toByteArray(Charsets.UTF_8).size > maxScriptBytes) {
                    current.removeAt(current.lastIndex)
                    flush()
                    current += path
                }
            }
        }
        flush()
        return scripts
    }

    fun build(paths: List<String>): String {
        require(paths.isNotEmpty()) { "删除列表为空" }
        val args = paths.joinToString(" ") { ShizukuShell.quote(it) }
        return """
            n=0
            set -- $args
            for p do
                if [ -e "${'$'}p" ] || [ -L "${'$'}p" ]; then
                    rm -rf -- "${'$'}p" || exit 1
                    n=${'$'}((n+1))
                fi
            done
            printf '%s\n' "${'$'}n"
        """.trimIndent()
    }
}
