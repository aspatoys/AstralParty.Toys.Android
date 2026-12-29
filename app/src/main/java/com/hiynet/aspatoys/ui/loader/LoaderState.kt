package com.hiynet.aspatoys.ui.loader

import com.hiynet.aspatoys.installer.LoaderInstaller

internal enum class LoaderBadge(val label: String, val good: Boolean = false, val bad: Boolean = false) {
    READY("就绪", good = true),
    CHECKING("检测中"),
    DISABLED("已禁用"),
    REINJECT("需要重新注入", bad = true),
    UNAUTHORIZED("未授权", bad = true),
    MISSING("载荷缺失", bad = true),
    UNKNOWN("状态未知"),
    UNINSTALLED("未安装"),
}

internal fun loaderBadge(status: LoaderInstaller.Status?): LoaderBadge = when {
    status == null -> LoaderBadge.CHECKING
    status.note == StatusReadFailed -> LoaderBadge.UNKNOWN
    !status.shizukuGranted -> LoaderBadge.UNAUTHORIZED
    status.injected && !status.loaderPayload -> LoaderBadge.MISSING
    // 缓存带入口但本机没有恢复记录：游戏照常加载，重新注入也不会改变什么。
    status.entryPresent -> LoaderBadge.READY
    status.needsReinject -> LoaderBadge.REINJECT
    !status.supportedVersion -> LoaderBadge.UNKNOWN
    status.loaderPayload -> LoaderBadge.DISABLED
    else -> LoaderBadge.UNINSTALLED
}

/** 概览页那句状态和主按钮：用户现在卡在哪一步，下一步点什么。 */
internal data class OverviewStep(
    val kind: Kind,
    val title: String,
    val detail: String,
    val action: String,
) {
    enum class Kind { CHECKING, START_WIRELESS, START_SHIZUKU, AUTHORIZE, OPEN_GAME_ONCE, INSTALL, REINJECT, ENABLE, READY, RECHECK }

    /** 需要用户处理：头像上方弹出感叹号。 */
    val needsAttention: Boolean get() = kind != Kind.READY && kind != Kind.CHECKING

    /** 主按钮不是「启动游戏」、但游戏照样能打开时，另外给一个入口。 */
    val canPlayAnyway: Boolean get() = kind == Kind.ENABLE || kind == Kind.REINJECT || kind == Kind.RECHECK
}

/** 从加载器状态推出下一步。只看状态，不碰界面，方便单测。 */
internal fun overviewStep(
    status: LoaderInstaller.Status?,
    rootMode: Boolean,
    enabledMods: Int,
    rootError: String? = null,
    wirelessMode: Boolean = false,
    wirelessPaired: Boolean = false,
    wirelessError: String? = null,
): OverviewStep {
    fun step(kind: OverviewStep.Kind, title: String, detail: String, action: String) = OverviewStep(kind, title, detail, action)
    val badge = loaderBadge(status)
    return when {
        status == null -> step(OverviewStep.Kind.CHECKING, "正在检查", "正在读取加载器状态。", "启动游戏")
        badge == LoaderBadge.UNAUTHORIZED && rootMode -> step(
            OverviewStep.Kind.AUTHORIZE, "没拿到 Root", rootError ?: "在授权弹窗里允许，或者改用内置无线调试 / Shizuku。", "重新检测 Root",
        )
        badge == LoaderBadge.UNAUTHORIZED && wirelessMode -> step(
            OverviewStep.Kind.START_WIRELESS,
            if (wirelessPaired) "内置服务\n没在运行" else "配对\n无线调试",
            wirelessError ?: if (wirelessPaired) {
                "一键连接系统无线调试即可启动，无需额外安装 Shizuku。"
            } else {
                "通过本机无线调试配对一次，后续自动授权，无需安装 Shizuku。"
            },
            if (wirelessPaired) "启动内置服务" else "配对无线调试",
        )
        badge == LoaderBadge.UNAUTHORIZED && !status.shizukuAlive -> step(
            OverviewStep.Kind.START_SHIZUKU, "Shizuku\n没在运行", "打开 Shizuku 启动服务，再回来授权。", "打开 Shizuku",
        )
        badge == LoaderBadge.UNAUTHORIZED -> step(
            OverviewStep.Kind.AUTHORIZE, "先授权\nShizuku", "授权后才能读写游戏目录。", "授权 Shizuku",
        )
        badge == LoaderBadge.READY -> step(
            OverviewStep.Kind.READY,
            "可以开玩了",
            if (enabledMods > 0) "$enabledMods 个模组会随游戏启动。" else "加载器已就绪，还没有启用模组。",
            "启动游戏",
        )
        badge == LoaderBadge.MISSING -> step(
            OverviewStep.Kind.INSTALL, "加载器文件\n不完整", "重新安装就能补齐，模组配置会保留。会先自动关闭游戏。", "安装内置加载器",
        )
        badge == LoaderBadge.REINJECT -> step(
            OverviewStep.Kind.REINJECT, "游戏更新了\n需要重新注入", "当前缓存里没有加载器，模组和配置都在。会先自动关闭游戏。", "注入游戏",
        )
        badge == LoaderBadge.DISABLED -> step(
            OverviewStep.Kind.ENABLE, "加载器已停用", "现在按原版运行，模组和配置都在。", "启用加载器",
        )
        // 授权了却找不到缓存包：游戏还没下载过资源。
        status.shizukuGranted && status.bundlePath == null && status.note != StatusReadFailed -> step(
            OverviewStep.Kind.OPEN_GAME_ONCE, "先打开一次\n游戏", "还没找到游戏资源。进到主界面后，再回来安装加载器。", "启动游戏",
        )
        // 缓存版本不认识不影响安装，安装时会在本机检查。
        status.shizukuGranted && status.bundlePath != null && !status.loaderPayload -> step(
            OverviewStep.Kind.INSTALL, "还没装加载器", "装好后模组才会生效。会先自动关闭游戏。", "安装内置加载器",
        )
        else -> step(
            OverviewStep.Kind.RECHECK, "读不到\n加载器状态", status.note.ifBlank { "重新检测一次，或到加载器页导出诊断日志。" }, "重新检测",
        )
    }
}

/** [LoaderInstaller.status] 抛异常时，模组控制器写进 `note` 的固定文字。 */
internal const val StatusReadFailed = "状态读取失败"
