package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.data.mods.ModLayout
import com.hiynet.aspatoys.installer.LoaderOwnership
import com.hiynet.aspatoys.installer.ShizukuShell

/** 一个模组目录要搬去哪边：[enable] 为 true 时从 `disabled_mods` 搬到 `mods`，否则反过来。 */
data class ModMove(val folder: String, val modId: String, val enable: Boolean)

/**
 * 一条 shell 里搬多个模组目录。
 *
 * 逐个走 [ModStateStore] 时，一个模组要二三十次提权命令，手机上切换十几个模组得等很久。
 * 这里只收最普通的情况：来源目录里有主体 DLL、目标位置完全不存在、两边都没有旧的平铺 DLL、
 * 途中没有符号链接。其余一律不碰，留给 [ModStateStore] 整理。
 *
 * 属主和权限的处理与 [LoaderOwnership.requireOwned] 相同：能 `chown` 就改回游戏并逐个核对，
 * 不能时放开读写位再确认读得到；没通过就不搬。
 */
internal object ModMoveScript {
    const val MaxBatch = 60

    fun build(root: String, moves: List<ModMove>, ids: LoaderOwnership.Ids?): String = buildString {
        appendLine("cd ${ShizukuShell.quote(root)} || exit 0")
        appendLine(access(ids))
        appendLine(
            $$"""
            shift_mod() {
                [ ! -L "$2" ] && [ -d "$2/$4" ] && [ ! -L "$2/$4" ] && [ -f "$2/$4/$5.dll" ] && [ ! -L "$2/$4/$5.dll" ] || return 0
                [ ! -L "$3" ] && [ -d "$3" ] && [ ! -e "$3/$4" ] && [ ! -L "$3/$4" ] || return 0
                [ ! -e "$2/$5.dll" ] && [ ! -e "$3/$5.dll" ] || return 0
                access "$2/$4" || return 0
                mv "$2/$4" "$3/$4" 2>/dev/null || return 0
                [ ! -e "$2/$4" ] && [ -r "$3/$4/$5.dll" ] && echo "OK $1"
                return 0
            }
            """.trimIndent(),
        )
        appendLine("mkdir -p ${ModLayout.MODS_FOLDER} ${ModLayout.DISABLED_MODS_FOLDER} 2>/dev/null; access ${ModLayout.MODS_FOLDER} top; access ${ModLayout.DISABLED_MODS_FOLDER} top")
        moves.forEachIndexed { index, move ->
            if (!isPlainName(move.folder) || !isPlainName(move.modId)) return@forEachIndexed
            val (from, to) = if (move.enable) ModLayout.DISABLED_MODS_FOLDER to ModLayout.MODS_FOLDER else ModLayout.MODS_FOLDER to ModLayout.DISABLED_MODS_FOLDER
            appendLine("shift_mod $index $from $to ${ShizukuShell.quote(move.folder)} ${ShizukuShell.quote(move.modId)}")
        }
        append("true")
    }

    private fun access(ids: LoaderOwnership.Ids?): String = if (ids != null) $$"""
        access() {
            if [ "$2" = top ]; then chown $${ids.spec} "$1" 2>/dev/null; return 0; fi
            chown -R $${ids.spec} "$1" 2>/dev/null || return 1
            owners=$(find "$1" -exec stat -c %u {} + 2>/dev/null) || return 1
            [ -n "$owners" ] || return 1
            for u in $owners; do [ "$u" = $${ids.uid} ] || return 1; done
        }
    """.trimIndent() else $$"""
        access() {
            if [ "$2" = top ]; then chmod a+rwx "$1" 2>/dev/null; return 0; fi
            find "$1" -type d -exec chmod a+rwx {} + 2>/dev/null
            find "$1" -type f -exec chmod a+rw {} + 2>/dev/null
            [ -r "$1" ] && [ -x "$1" ]
        }
    """.trimIndent()

    /** 只收单段名字；带分隔符、控制字符或点开头的名字都不进脚本。 */
    private fun isPlainName(name: String): Boolean =
        name.isNotBlank() && !name.startsWith('.') && name.none { it == '/' || it == '\\' || it == ':' || it.isISOControl() }

    /** 只认明确回了 OK 的；输出缺失、乱序或多余的行都当作没搬。 */
    fun parse(moves: List<ModMove>, output: String?): Set<String> = output.orEmpty().lineSequence()
        .mapNotNull { it.trim().removePrefix("OK ").takeIf { rest -> it.startsWith("OK ") && rest.isNotEmpty() }?.toIntOrNull() }
        .mapNotNull { moves.getOrNull(it)?.folder }
        .toSet()
}
