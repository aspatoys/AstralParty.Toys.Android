package com.hiynet.aspatoys.installer

import com.hiynet.cesiumloader.core.AndroidPaths

/**
 * 把加载器文件的属主改回游戏。
 *
 * 游戏的私有目录 `/sdcard/Android/data/<游戏包名>` 在模拟存储上按 **uid** 判权。
 * 加载器目录实际是 `drwxr-s--- u0_a331 ext_data_rw`：组只有 rx（没有 w），
 * 所以能进去读，但**建不了新文件**。而 `chmod` 在这个挂载点上一律返回
 * `Operation not permitted` —— 唯一能改的只有 `chown`，且只有 uid 0 能做。
 *
 * 为什么必须做这件事：注入进程序集的 `<Module>.cctor` 会
 * `File.ReadAllBytes(bootstrap)`，一旦属主是 root 而游戏是 `u0_a331`，这里就抛
 * `UnauthorizedAccessException`，又被 cctor 的 try/catch 吞掉 —— 表现为
 * 「装好了、游戏能开、就是没模组、一行日志都没有」。
 *
 * 能力判定不看用户选的模式，而看通道真正的 uid：用 root 启动的 Shizuku，
 * `newProcess` 跑在 uid 0，同样能 chown；用 adb 启动的 Shizuku 是 2000，做不到。
 */
class LoaderOwnership(
    private val gamePackage: String = LoaderInstaller.GAME_PACKAGE,
    private val exec: (String) -> String = { ShizukuShell.exec(it) },
) {

    /** 游戏在存储上的 uid / gid（gid 通常是 1078 = `ext_data_rw`）。 */
    data class Ids(val uid: Int, val gid: Int) {
        val spec: String get() = "$uid:$gid"
    }

    /** 最近一次失败原因；成功时为空。 */
    @Volatile
    var lastError: String? = null
        private set

    /** 提权通道自己的 uid：0 = 能 chown，2000 = 只能写有权限的地方。 */
    fun channelUid(): Int? {
        val value = runCatching { exec("id -u").trim().toIntOrNull() }.getOrNull()
        return value
    }

    /**
     * 读取提权通道 uid；若通道已断开或无权限则直接抛出明确错误，不再静默回落成非 Root 路径校验。
     */
    internal fun requireChannelUid(): Int {
        val raw = try {
            exec("id -u").trim()
        } catch (error: Throwable) {
            throw IllegalStateException(formatChannelFailure(error), error)
        }
        return raw.toIntOrNull()
            ?: throw IllegalStateException("无法读取提权通道身份（返回：${raw.ifEmpty { "空" }}），请检查 Shizuku 或 Root 状态")
    }

    /** 这个通道能不能改属主。 */
    fun isSupported(): Boolean = channelUid() == 0

    /**
     * 读游戏 uid / gid。
     *
     * 直接从游戏的数据目录上取，不写死 —— uid 是装应用时分配的，换机器、重装都会变。
     * 取不到就返回 null，让调用方跳过而不是猜一个值去 chown。
     */
    fun ids(): Ids? {
        val output = runCatching { exec("stat -c '%u %g' " + ShizukuShell.quote(dataDir())) }.getOrNull()
        val parts = output?.trim()?.split(Regex("\\s+")).orEmpty()
        val uid = parts.getOrNull(0)?.toIntOrNull()
        val gid = parts.getOrNull(1)?.toIntOrNull()
        if (uid == null || uid % 100000 !in 10000..19999 || gid == null || gid < 0) {
            lastError = "读不到游戏 uid（$gamePackage）"
            return null
        }
        return Ids(uid, gid)
    }

    /** 把单个路径（文件或目录）的属主改回游戏。通道做不到时静默跳过。 */
    fun adopt(path: String): Boolean = adopt(listOf(path), recursive = false)

    /** 递归改整个目录树；加载器部署完之后用它兜底（也修掉旧版本留下的 root 文件）。 */
    fun adoptTree(root: String): Boolean = adopt(listOf(root), recursive = true)

    private fun adopt(paths: List<String>, recursive: Boolean, resolvedIds: Ids? = null): Boolean {
        if (paths.isEmpty()) return false
        val ids = resolvedIds ?: run {
            if (!isSupported()) return false
            ids() ?: return false
        }
        val command = buildString {
            append("chown ")
            if (recursive) append("-R ")
            append(ids.spec).append(' ')
            append(paths.joinToString(" ") { ShizukuShell.quote(it) })
        }
        return try {
            exec(command)
            lastError = null
            true
        } catch (error: Throwable) {
            // 保留诊断；写入调用方必须通过 requireOwned 阻止误报成功。
            // 这里刻意不调 android.util.Log —— 纯逻辑要能在 JVM 单测里跑。
            lastError = "${error.message ?: error} ← $command"
            false
        }
    }

    /**
     * 装完自检：这些路径的属主是否都等于游戏 uid。
     *
     * 只有这里发现问题才值得让用户看见 —— 属主不对等于加载器永远静默失效，
     * 与其让他反复点安装，不如直接说清楚要 root。
     *
     * @return 有问题时返回一句可读的说明；全部正常返回 null。
     */
    fun verify(paths: List<String>): String? {
        val uid = try {
            exec("id -u").trim().toIntOrNull()
        } catch (error: Throwable) {
            return formatChannelFailure(error)
        }
        if (uid != 0) return verifyAccess(paths)
        val ids = ids() ?: return "读不到游戏 uid，无法确认加载器可读"
        return verifyOwnedBy(paths, ids)
    }

    private fun verifyOwnedBy(paths: List<String>, ids: Ids): String? {
        val bad = mutableListOf<String>()
        for (path in paths) {
            val owner = runCatching { exec("stat -c %u " + ShizukuShell.quote(path)).trim().toIntOrNull() }
                .getOrNull() ?: return "无法确认文件属主（$path），文件缺失或权限不足；未通过安装校验"
            if (owner != ids.uid) bad += path
        }
        if (bad.isEmpty()) return null
        val sample = bad.first()
        val tail = if (bad.size > 1) " 等 ${bad.size} 个文件" else ""
        return "加载器文件属主不是游戏（$sample$tail），游戏会读不到；" +
            "需要 root 或 root 启动的 Shizuku 才能修好"
    }

    private fun dataDir(): String = "/sdcard/Android/data/$gamePackage"

    private fun normalizePath(path: String): String =
        path.replaceFirst(Regex("^/storage/emulated/0(?=/|$)"), "/sdcard").trimEnd('/')

    private fun loaderRootDir(): String = "${dataDir()}/files/CesiumLoader"

    internal fun isInsideLoaderRoot(path: String): Boolean {
        val normalized = normalizePath(path)
        val root = loaderRootDir()
        return normalized == root || normalized.startsWith("$root/")
    }

    /**
     * 在非 Root Shizuku（uid 2000）模式下为 `CesiumLoader/` 下的 shell 属主目录/文件放开 `other` 权限位。
     *
     * 部分 Android 15/16 设备（如直通 f2fs 挂载 `Android/data`）按 POSIX DAC 校验：
     * 普通游戏进程不在 `ext_data_rw (1078)` 组内，面对 `2000:1078 2770/660`（`other=0`）
     * 会返回 `EACCES`，导致游戏端 `File.ReadAllBytes` 抛出 `DirectoryNotFoundException`。
     * `shell` 对自己创建的目录与文件具备 `chmod` 权限，放开为 `a+rwx`（目录，保留 setgid 位即 `2777`）
     * 与 `a+rw`（文件，即 `666`）后，游戏即可读取加载器/模组并写入日志与配置。
     *
     * 仅作用于 `CesiumLoader/` 内部路径，不触碰游戏私有根目录或 Addressables 缓存；
     * 若存储层拒绝 `chmod` 则静默跳过，兼容依赖 FUSE 代理的设备。
     */
    private fun grantGameAccess(paths: List<String>, recursive: Boolean) {
        val targets = paths.map(::normalizePath).filter(::isInsideLoaderRoot).distinct()
        if (targets.isEmpty()) return
        val quoted = targets.joinToString(" ") { ShizukuShell.quote(it) }
        val command = if (recursive) {
            "find $quoted -type d -exec chmod a+rwx {} + 2>/dev/null; " +
                "find $quoted -type f -exec chmod a+rw {} + 2>/dev/null; true"
        } else {
            "for p in $quoted; do " +
                "if [ -d \"\$p\" ]; then chmod a+rwx \"\$p\" 2>/dev/null; " +
                "elif [ -f \"\$p\" ]; then chmod a+rw \"\$p\" 2>/dev/null; fi; " +
                "done; true"
        }
        runCatching { exec(command) }
    }

    /**
     * 检查路径对游戏进程是否具备可读/遍历权限位：
     * - 属主等于游戏 UID → true；
     * - 否则目录需具备 `other` 的 `r+x`（八进制 5），文件需具备 `other` 的 `r`（八进制 4）。
     * 无法读取元信息时返回 null（不误报）。
     */
    fun hasGameAccessPermission(path: String): Boolean? {
        val quoted = ShizukuShell.quote(normalizePath(path))
        val raw = runCatching {
            exec("if [ -d $quoted ]; then printf 'd '; else printf 'f '; fi; stat -c '%u %a' $quoted 2>/dev/null")
        }.getOrNull()?.trim().orEmpty()
        val parts = raw.split(Regex("\\s+"))
        if (parts.size < 3) return null
        val isDir = parts[0] == "d"
        val uid = parts[1].toIntOrNull() ?: return null
        val mode = parts[2].toIntOrNull(8) ?: return null
        val gameUid = ids()?.uid
        if (gameUid != null && uid == gameUid) return true
        val requiredOtherBits = if (isDir) 5 else 4
        return (mode and requiredOtherBits) == requiredOtherBits
    }

    /** Repair before publication, then verify even when the transport cannot chown. */
    fun requireOwned(path: String, recursive: Boolean = false) {
        requirePaths(listOf(path), recursive)
    }

    private fun requirePaths(paths: List<String>, recursive: Boolean = false) {
        val uid = requireChannelUid()
        if (uid != 0) {
            grantGameAccess(paths, recursive)
            val problem = verifyAccess(paths)
            check(problem == null) { problem!! }
            // Storage ACL/FUSE access cannot be inferred from st_uid. Actual writes and
            // content hashes are checked by the transport; game readability needs a boot log.
            return
        }
        val expectedIds = checkNotNull(ids()) { "读不到游戏 uid" }
        check(adopt(paths, recursive, expectedIds)) {
            "文件属主修复失败：${lastError ?: paths.first()}"
        }
        val problem = verifyOwnedBy(paths, expectedIds)
        check(problem == null) { problem!! }
        if (recursive) {
            // 批量调用 stat（-exec ... +），避免大目录递归校验时逐文件派生上千次 sh 子进程。
            val owners = exec("find " + paths.joinToString(" ") { ShizukuShell.quote(it) } + " -exec stat -c %u {} +")
                .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            check(owners.isNotEmpty() && owners.all { it.toIntOrNull() == expectedIds.uid }) {
                "加载器目录仍有属主异常，未通过安装校验：${paths.first()}"
            }
        }
    }

    private fun verifyAccess(paths: List<String>): String? {
        for (path in paths) {
            val quoted = ShizukuShell.quote(path)
            val result = try {
                // 探测命令尾部补 `; true`，区分「路径确实不可访问（退出码 0、输出为空）」与「提权通道本身断开（抛异常）」。
                exec("if [ -d $quoted ]; then test -r $quoted && test -x $quoted; else test -f $quoted && test -r $quoted; fi && echo accessible; true")
                    .trim()
            } catch (error: Throwable) {
                return formatChannelFailure(error)
            }
            if (result != "accessible") return "Shizuku 无法访问路径：$path；请检查授权及系统存储限制"
        }
        return null
    }

    private fun formatChannelFailure(error: Throwable): String {
        val raw = generateSequence(error) { it.cause }
            .mapNotNull { it.message?.trim()?.takeIf(String::isNotEmpty) }
            .firstOrNull()
            ?: error.javaClass.simpleName
        return "提权通道已断开或不可用（$raw），请重新启动 Shizuku 或检查授权后重试"
    }

    /** mkdir -p may create several ancestors. Repair only this game's files hierarchy. */
    fun requireDirectories(path: String) {
        val normalized = path.replaceFirst(Regex("^/storage/emulated/0(?=/|$)"), "/sdcard").trimEnd('/')
        val base = dataDir() + "/files"
        if (normalized == base || normalized.startsWith("$base/")) {
            require(normalized.split('/').none { it == "." || it == ".." }) { "目录路径无效" }
            var current = base
            val parents = mutableListOf(current)
            for (part in normalized.removePrefix(base).split('/').filter { it.isNotEmpty() }) {
                current += "/$part"
                parents += current
            }
            requirePaths(parents)
        } else {
            requireOwned(path)
        }
    }

    /** Clear diagnostics on channel changes. Identities are always read afresh, including reconnects. */
    fun reset() {
        lastError = null
    }

    companion object {
        /** 全进程共用诊断实例，不缓存 uid，防止服务重连后身份过期。 */
        val default: LoaderOwnership by lazy { LoaderOwnership() }

        fun forPath(path: String): LoaderOwnership =
            AndroidPaths.gamePackageForPath(path)?.takeUnless { it == LoaderInstaller.GAME_PACKAGE }
                ?.let { LoaderOwnership(it) } ?: default
    }
}
