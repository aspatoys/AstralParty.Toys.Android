package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.ShizukuShell

/** 扫到的一个模组：主体 DLL 在哪边、多大、什么时候改的，和它的 sidecar 原文。 */
data class ScannedMod(
    /** 模组文件夹名；旧的平铺 DLL 为 null。 */
    val folder: String?,
    val fileName: String,
    val disabled: Boolean,
    val sizeBytes: Long,
    val modifiedEpochMs: Long,
    val sidecar: String?,
)

/**
 * 一条 shell 扫完 `mods` 和 `disabled_mods`。
 *
 * 逐个问「有没有 DLL、多大、sidecar 写了什么」时，每个模组要四五次提权命令，
 * 装了三十个模组刷新一次就是上百次；这里只走一次。
 */
internal object ModScanScript {
    /** 记录之间用 RS 隔开。最后一条是 `E`：没读到它说明输出不完整，整份作废。 */
    private const val Record = '\u001E'

    fun build(modsRoot: String, disabledRoot: String): String = $$"""
        one() {
            printf '\036%s%s\n' "$1" "$2"
            stat -c '%s %Y' "$3" 2>/dev/null || echo '0 0'
            [ -f "$4" ] && cat "$4" 2>/dev/null
            printf '\n'
        }
        scan() {
            cd "$1" 2>/dev/null || return 0
            for d in */; do
                d=${d%/}
                [ ! -L "$d" ] && [ -f "$d/$d.dll" ] || continue
                one "$2" "$d" "$d/$d.dll" "$d/$d.json"
            done
            for f in *.dll *.DLL; do
                [ -f "$f" ] || continue
                one "$3" "$f" "$f" "${f%.*}.json"
            done
        }
        (scan $${ShizukuShell.quote(modsRoot)} M m)
        (scan $${ShizukuShell.quote(disabledRoot)} D d)
        printf '\036E'
    """.trimIndent()

    fun parse(output: String?): List<ScannedMod>? {
        val records = output?.split(Record) ?: return null
        if (records.last().trim() != "E") return null
        return records.dropLast(1).filter { it.isNotEmpty() }.map { record ->
            val name = record.substring(1).substringBefore('\n')
            val rest = record.substringAfter('\n', "")
            val stats = rest.substringBefore('\n').trim().split(' ')
            val nested = record[0].isUpperCase()
            ScannedMod(
                folder = name.takeIf { nested },
                fileName = if (nested) "$name.dll" else name,
                disabled = record[0].lowercaseChar() == 'd',
                sizeBytes = stats.getOrNull(0)?.toLongOrNull() ?: 0L,
                modifiedEpochMs = (stats.getOrNull(1)?.toLongOrNull() ?: 0L) * 1000L,
                sidecar = rest.substringAfter('\n', "").removeSuffix("\n").takeIf { it.isNotBlank() },
            )
        }
    }
}
