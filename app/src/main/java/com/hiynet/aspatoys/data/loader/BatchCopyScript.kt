package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ShizukuShell
import java.io.File
import java.security.MessageDigest

/**
 * 分批通过 `tar -xf -` 管道把本地文件写入远端目录（同时适配 Root 与 Shizuku 通道）。
 *
 * 与 [PayloadScript] 采用相同的安全边界：tar 流中只包含数字编号（`0`、`1`…），绝不携带目标路径或链接；
 * 全部目标路径、目录创建、符号链接检查、SHA-256 校验与属主/权限处理均由经单引号转义的脚本控制。
 * 按单批文件数、总字节数与脚本长度切分，既将数千文件级内容包的上十万次 shell 派生压到几十次，
 * 又保证单条 `sh -c` 远低于 Linux `MAX_ARG_STRLEN`（128 KiB）。
 */
internal object BatchCopyScript {
    const val MaxFilesPerBatch = 200
    const val MaxBytesPerBatch = 64L * 1024 * 1024
    const val MaxScriptBytes = 90_000

    private val stagedName = Regex("""\.cesium-batch\.[A-Za-z0-9]+/(\d+)""")

    data class Entry(
        val relativePath: String,
        val file: File,
        val sha256: String,
    )

    fun validateRelative(path: String): String {
        val clean = path.replace('\\', '/').trim('/')
        require(
            clean.isNotEmpty() &&
                !path.contains('\\') &&
                clean.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
                clean.none { it.isISOControl() },
        ) { "文件路径无效：$path" }
        return clean
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 把待写文件切成若干满足文件数、字节数与脚本文本上限的批次。 */
    fun chunk(
        destDir: String,
        entries: List<Entry>,
        ids: LoaderOwnership.Ids?,
        allowWorldChmod: Boolean,
        maxFiles: Int = MaxFilesPerBatch,
        maxBytes: Long = MaxBytesPerBatch,
        maxScriptBytes: Int = MaxScriptBytes,
    ): List<Pair<List<Entry>, String>> {
        if (entries.isEmpty()) return emptyList()
        val batches = mutableListOf<Pair<List<Entry>, String>>()
        val current = mutableListOf<Entry>()
        var currentBytes = 0L

        fun flush() {
            if (current.isEmpty()) return
            val snapshot = current.toList()
            val script = build(destDir, snapshot, ids, allowWorldChmod)
            require(script.toByteArray().size <= maxScriptBytes) { "单批投放清单过大" }
            batches += snapshot to script
            current.clear()
            currentBytes = 0L
        }

        for (entry in entries) {
            val size = entry.file.length()
            val wouldExceedLimits = current.isNotEmpty() &&
                (current.size >= maxFiles || currentBytes + size > maxBytes)
            if (wouldExceedLimits) flush()

            current += entry
            currentBytes += size

            // 按 UTF-8 真实字节数估算（含单引号转义余量），接近上限即精确测算脚本长度。
            val estimatedBytes = 2560 + current.sumOf { it.relativePath.toByteArray(Charsets.UTF_8).size * 3 + 220 }
            if (current.size > 1 && estimatedBytes >= maxScriptBytes * 3 / 4) {
                val testScript = build(destDir, current, ids, allowWorldChmod)
                if (testScript.toByteArray().size > maxScriptBytes) {
                    current.removeAt(current.lastIndex)
                    currentBytes -= size
                    flush()
                    current += entry
                    currentBytes = size
                }
            }
        }
        flush()
        return batches
    }

    fun build(
        destDir: String,
        items: List<Entry>,
        ids: LoaderOwnership.Ids?,
        allowWorldChmod: Boolean,
    ): String {
        require(items.isNotEmpty()) { "批次文件为空" }
        val normalizedDest = destDir.trimEnd('/')
        require(normalizedDest.isNotEmpty()) { "目标目录无效" }

        val parents = linkedSetOf<String>()
        val targets = items.map { item ->
            val rel = validateRelative(item.relativePath)
            var parent = "."
            for (part in rel.split('/').dropLast(1)) {
                parent += "/$part"
                parents += parent
            }
            "./$rel"
        }

        val ancestors = buildAncestors(normalizedDest)
        val ancestorList = ancestors.joinToString(" ", transform = ShizukuShell::quote)
        val stagedArgs = items.indices.joinToString(" ") { "\"\$stage/$it\"" }
        val targetArgs = targets.joinToString(" ", transform = ShizukuShell::quote)
        val parentArgs = parents.joinToString(" ", transform = ShizukuShell::quote)
        val checks = items.mapIndexed { i, item -> "match ${item.sha256} ${ShizukuShell.quote(targets[i])}" }
            .joinToString("\n")

        val permission = when {
            ids != null -> $$"""
                chown $${ids.spec} "$@" || fail "chown $kind"
                stat -c %u "$@" > "$stage/owners" || fail "stat $kind"
                for p do
                    read -r u && [ "$u" = $${ids.uid} ] || fail "owner $p"
                done < "$stage/owners"
            """.trimIndent()

            allowWorldChmod -> $$"""
                if [ "$kind" = dir ]; then chmod a+rwx "$@" 2>/dev/null || :
                else chmod a+rw "$@" 2>/dev/null || :; fi
            """.trimIndent()

            else -> ":"
        }

        val createParentsBlock = if (parents.isEmpty()) "" else $$"""
            set --
            for p in $${parentArgs}; do
                [ ! -L "$p" ] || fail "symlink $p"
                if [ ! -d "$p" ]; then
                    mkdir "$p" || fail "mkdir $p"
                    set -- "$@" "$p"
                fi
                [ -r "$p" ] && [ -x "$p" ] || fail "directory $p"
            done
            access dir "$@"
        """.trimIndent()

        return $$"""
            fail() { echo "BatchCopy: $*" >&2; exit 1; }
            dest=$${ShizukuShell.quote(normalizedDest)}
            for p in $${ancestorList}; do
                [ ! -L "$p" ] || fail "symlink $p"
            done
            [ -d "$dest" ] && [ ! -L "$dest" ] || fail "missing $dest"
            cd "$dest" || fail cd
            stage=$(mktemp -d ./.cesium-batch.XXXXXXXX) || fail mktemp
            trap 'rm -rf "$stage"' EXIT
            tar -xf - -C "$stage" || fail tar
            access() {
                kind=$1
                shift
                [ "$#" -gt 0 ] || return 0
                for p do
                    [ ! -L "$p" ] || fail "symlink $p"
                    if [ "$kind" = dir ]; then [ -d "$p" ] || fail "$p"
                    else [ -f "$p" ] || fail "$p"; fi
                done
                $${permission}
                for p do
                    [ -r "$p" ] || fail "read $p"
                    if [ "$kind" = dir ]; then [ -x "$p" ] || fail "access $p"; fi
                done
            }
            match() {
                read -r digest rest && [ "$digest" = "$1" ] || fail "SHA-256 $2"
            }
            verify_hashes() {
                {
                    $${checks}
                } < "$stage/digests"
            }
            sha256sum $${stagedArgs} > "$stage/digests" || fail "hash staging"
            verify_hashes
            $${createParentsBlock}
            set -- $${targetArgs}
            for p do
                [ ! -L "$p" ] && { [ ! -e "$p" ] || [ -f "$p" ]; } || fail "target $p"
            done
            access file $${stagedArgs}
            i=0
            for p do
                mv -f "$stage/$i" "$p" || fail "mv $p"
                echo "OK $i"
                i=$((i+1))
            done
            access file "$@"
            sha256sum "$@" > "$stage/digests" || fail "hash published"
            verify_hashes
        """.trimIndent()
    }

    fun verifyResults(items: List<Entry>, response: String) {
        val lines = response.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        for ((index, item) in items.withIndex()) {
            val line = lines.getOrNull(index)
            check(line == "OK $index") {
                "文件写入失败：${item.relativePath}（${line ?: "缺少回执"}）"
            }
        }
        check(lines.size == items.size) { "批量写入回执数量异常（预期 ${items.size}，实际 ${lines.size}）" }
    }

    fun translateFailure(items: List<Entry>, failure: IllegalStateException): IllegalStateException {
        val index = stagedName.find(failure.message.orEmpty())?.groupValues?.get(1)?.toIntOrNull()
        val path = index?.let { items.getOrNull(it)?.relativePath } ?: return failure
        return IllegalStateException("文件写入失败：$path（${failure.message}）", failure)
    }

    private fun buildAncestors(destDir: String): List<String> {
        val prefix = "/sdcard/Android/data/"
        if (!destDir.startsWith(prefix)) return listOf(destDir)
        val out = mutableListOf("/sdcard/Android", "/sdcard/Android/data")
        var current = "/sdcard/Android/data"
        for (part in destDir.removePrefix(prefix).split('/').filter { it.isNotEmpty() }) {
            current += "/$part"
            out += current
        }
        return out
    }
}
