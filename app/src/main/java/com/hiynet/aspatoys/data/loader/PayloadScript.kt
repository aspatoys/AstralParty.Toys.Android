package com.hiynet.aspatoys.data.loader

import com.hiynet.aspatoys.installer.LoaderOwnership
import java.security.MessageDigest

/** Scripts run in a single privileged shell per phase. The tar never contains destination names. */
internal class PayloadScript(private val root: String, private val ids: LoaderOwnership.Ids?) {
    private fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    fun relative(path: String): String {
        require(path.startsWith("$root/")) { "文件越界：$path" }
        val name = path.removePrefix("$root/")
        require(name.split('/').all { it.isNotEmpty() && it != "." && it != ".." } &&
            name.none { it.isISOControl() || it == '\\' }) { "文件路径无效：$path" }
        return name
    }

    // /sdcard itself is an Android alias. Check every component below it, including a
    // dangling link, before creating directories or touching an existing installation.
    private fun guardRoot(): String = $$"""
        fail() { echo "Loader: $*" >&2; exit 1; }
        root=$${quote(root)}
        files=$${quote(root.substringBeforeLast('/'))}
        for p in /sdcard/Android /sdcard/Android/data $${quote(root.substringBeforeLast("/files/"))} "$files" "$root"; do
            [ ! -L "$p" ] || fail "symlink $p"
        done
    """.trimIndent()

    fun guard(): String = guardRoot() + "\n" + $$"""
        if [ -d "$root" ]; then
            links=$(find "$root" -type l -print) || fail "scan $root"
            [ -z "$links" ] || fail "symlink $links"
        fi
    """.trimIndent()

    fun prepare(existingOnly: Boolean = false): String {
        val setup = if (existingOnly) $$"""
            [ -f "$root/sdk/CesiumLoader.SDK.dll" ] || [ -f "$root/CesiumLoader.SDK.dll" ] || fail "请先安装 Android 加载器。"
            mkdir -p "$root/mods" "$root/disabled_mods" || fail mkdir
        """.trimIndent() else $$"""
            mkdir -p "$root/mods" "$root/logs" "$root/data" "$root/disabled_mods" "$root/skins" "$root/content-packs" "$root/sdk" "$root/bootstrap" || fail mkdir
            $${if (ids != null) $$"""
                chown $${ids.spec} "$files" && chown -R $${ids.spec} "$root" || fail chown
                owners=$(find "$root" -exec stat -c %u {} + 2>&1) || fail stat
                [ -n "$owners" ] && [ "$(stat -c %u "$files")" = $${ids.uid} ] || fail stat
                for u in $owners; do [ "$u" = $${ids.uid} ] || fail owner; done
            """.trimIndent() else $$"""
                find "$root" -type d -exec chmod a+rwx {} + 2>/dev/null || :
                find "$root" -type f -exec chmod a+rw {} + 2>/dev/null || :
            """.trimIndent()}
            for p in "$files" "$root"; do [ -r "$p" ] && [ -x "$p" ] || fail "$p"; done
        """.trimIndent()
        return guard() + "\n" + setup + "\n" + $$"""
            find "$root/mods" "$root/disabled_mods" -mindepth 1 -maxdepth 2 -type f -print0 || fail list
            printf '\000'
            find "$root/mods" "$root/disabled_mods" -mindepth 1 -maxdepth 2 -type d -print0 || fail list
        """.trimIndent()
    }

    /** All paths in the undo list come from the validated manifest, never from shell output.
     * The staged inode disappears on publication; its absence records a new file to remove.
     * A mirrored backup takes precedence, including when publication itself failed.
     */
    private fun transaction(paths: List<String>, legacy: List<String>): String {
        val undo = paths.asReversed().joinToString(" ", transform = ::quote)
        val old = legacy.asReversed().joinToString(" ", transform = ::quote)
        val backupDirs = (paths + legacy).map { it.substringBeforeLast('/') }.distinct()
            .joinToString(" ") { quote("backup/$it") }
        return $$"""
            tx=$(mktemp -d ./.toys-loader-update-XXXXXXXX) || fail mktemp
            stage=$tx/stage
            active=0
            attempted=0
            finish() {
                rc=$?
                trap - EXIT
                trap '' INT TERM HUP
                broken=0
                if [ "$active" = 1 ]; then
                    rc=1
                    n=$${paths.size}
                    for p in $${undo}; do
                        n=$((n-1))
                        [ "$n" -lt "$attempted" ] || continue
                        if [ -f "$tx/backup/$p" ]; then
                            mv -f "$tx/backup/$p" "$p" || broken=1
                        elif [ ! -f "$stage/$n" ]; then
                            rm -f "$p" || broken=1
                        fi
                    done
                    for p in $${old}; do
                        if [ -f "$tx/backup/$p" ]; then
                            mv -f "$tx/backup/$p" "$p" || broken=1
                        fi
                    done
                fi
                if [ "$broken" = 1 ]; then
                    echo "更新失败且部分回滚失败，请保留备份：$root/$tx" >&2
                    exit 1
                fi
                rm -rf "$tx"
                exit "$rc"
            }
            trap finish EXIT
            trap 'exit 1' INT TERM HUP
            mkdir "$stage" && (cd "$tx" && mkdir -p $${backupDirs}) || fail "mkdir transaction"
        """.trimIndent()
    }

    fun publish(files: Map<String, ByteArray>): String = generate(files.keys, files.values.map { bytes ->
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }, null)

    fun update(hashes: Map<String, String>, legacy: List<String>): String {
        require(hashes.keys.lastOrNull() == "$root/installed.json") { "安装记录必须最后发布" }
        require(hashes.values.all { it.matches(Regex("[0-9a-f]{64}")) })
        require(legacy.none { it in hashes })
        return generate(hashes.keys, hashes.values.toList(), legacy.map { "./" + relative(it) })
    }

    private fun generate(files: Set<String>, hashes: List<String>, legacy: List<String>?): String {
        require(files.isNotEmpty())
        val parents = linkedSetOf<String>()
        val paths = files.map { path ->
            var parent = "."
            val name = relative(path)
            for (part in name.split('/').dropLast(1)) {
                parent += "/$part"
                parents.add(parent)
            }
            "./$name"
        }
        legacy?.forEach { parents.add(it.substringBeforeLast('/')) }
        val targets = paths.joinToString(" ", transform = ::quote)
        val checks = hashes.mapIndexed { i, hash -> "match $hash ${quote(paths[i])}" }.joinToString("\n")
        val staged = paths.indices.joinToString(" ") { "\"\$stage/$it\"" }
        val directories = parents.joinToString(" ", transform = ::quote)
        val permission = if (ids == null) $$"""
            if [ "$kind" = dir ]; then chmod a+rwx "$@" 2>/dev/null || :
            else chmod a+rw "$@" 2>/dev/null || :; fi
        """ else $$"""
            chown $${ids.spec} "$@" || fail "chown $kind"
            stat -c %u "$@" > "$stage/owners" || fail "stat $kind"
            for p do
                read -r u && [ "$u" = $${ids.uid} ] || fail "owner $p"
            done < "$stage/owners"
        """
        val setup = if (legacy != null) transaction(paths, legacy) else $$"""
            stage=$(mktemp -d ./.cesium-stage.XXXXXXXX) || fail mktemp
            trap 'rm -rf "$stage"' EXIT
        """.trimIndent()
        val directoryAccess = when {
            legacy == null -> """access dir "$@" """
            ids != null -> $$"""access dir "$files" . $${directories}"""
            else -> "access dir . $directories"
        }
        val backupLegacy = if (legacy == null) "" else $$"""
            echo "READY $${paths.size}"
            active=1
            for p in $${legacy.joinToString(" ", transform = ::quote)}; do
                [ ! -L "$p" ] || fail "symlink $p"
                if [ -e "$p" ]; then
                    [ -f "$p" ] && mv "$p" "$tx/backup/$p" || fail "legacy $p"
                fi
            done
        """.trimIndent()
        val backupTarget = if (legacy != null) $$"""
                attempted=$((i+1))
                if [ -e "$p" ]; then
                    mv "$p" "$tx/backup/$p" || fail "backup $p"
                fi
        """.trimIndent() else $$"""
                case "$p" in
                    */config.json|*/mod.cfg|*.pre-panel)
                        if [ -f "$p" ]; then
                            echo "SKIP $i"
                            i=$((i+1))
                            continue
                        fi ;;
                esac
        """.trimIndent()
        // Publication checks the exact parent chains below instead of rescanning unrelated trees.
        val script = guardRoot() + "\n" + $$"""
            cd "$root" || fail cd
            $${setup}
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
                $${permission.trimIndent()}
                for p do
                    [ -r "$p" ] || fail "read $p"
                    if [ "$kind" = dir ]; then [ -x "$p" ] || fail "access $p"; fi
                done
            }
            set --
            for p in $${directories}; do
                [ ! -L "$p" ] || fail "symlink $p"
                if [ ! -d "$p" ]; then
                    mkdir "$p" || fail "mkdir $p"
                    set -- "$@" "$p"
                fi
                [ -r "$p" ] && [ -x "$p" ] || fail "directory $p"
            done
            $${directoryAccess}
            for p in $${targets}; do
                [ ! -L "$p" ] && { [ ! -e "$p" ] || [ -f "$p" ]; } || fail "target $p"
            done
            access file $${staged}
            match() {
                read -r digest rest && [ "$digest" = "$1" ] || fail "SHA-256 $2"
            }
            sha256sum $${staged} > "$stage/digests" || fail "hash staging"
            {
                $${checks}
            } < "$stage/digests"
            $${backupLegacy}
            i=0
            set --
            for p in $${targets}; do
                [ ! -L "$p" ] && { [ ! -e "$p" ] || [ -f "$p" ]; } || fail "target $p"
                $${backupTarget}
                mv -f "$stage/$i" "$p" || fail "mv $p"
                set -- "$@" "$p"
                echo "OK $i"
                i=$((i+1))
            done
            access file "$@"
            if [ "$#" -gt 0 ]; then
                sha256sum "$@" > "$stage/digests" || fail "hash published"
                match() {
                    [ -f "$stage/$i" ] || { read -r digest rest && [ "$digest" = "$1" ] || fail "SHA-256 $2"; }
                    i=$((i+1))
                }
                i=0
                {
                    $${checks}
                } < "$stage/digests"
            fi
            $${if (legacy != null) "active=0" else ":"}
        """.trimIndent()
        require(script.toByteArray().size < 120_000) { "投放清单过大" }
        return script
    }
}
