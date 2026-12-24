package com.hiynet.aspatoys.installer

/** 关闭游戏进程。写加载器文件或缓存包之前都走这里，避免游戏正占着旧文件。 */
internal object GameProcess {
    fun stop(gamePackage: String) {
        ShizukuShell.exec("am force-stop " + ShizukuShell.quote(gamePackage))
    }

    /** 只写加载器文件的流程用：停不掉不拦后面的写入，但必须让用户在日志里看到。 */
    fun stopOrLog(log: (String) -> Unit, stop: () -> Unit) {
        runCatching(stop)
            .onSuccess { log("已自动关闭游戏") }
            .onFailure { log("没能自动关闭游戏，请手动退出后再打开：${it.message ?: it}") }
    }
}
