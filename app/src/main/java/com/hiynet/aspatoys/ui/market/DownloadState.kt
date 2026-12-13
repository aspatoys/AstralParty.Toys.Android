package com.hiynet.aspatoys.ui.market

/** 市场下载的阶段性状态：准备 → 下载 → 校验哈希 → 预检压缩包 → 写入加载器。 */
data class DownloadState(
    val modId: String,
    val modName: String,
    val version: String,
    val phase: Phase,
    val received: Long,
    val total: Long?,
    val percent: Int?,
) {
    enum class Phase { PREPARE, DOWNLOAD, VERIFY, INSPECT, INSTALL }

    val phaseText: String
        get() = when (phase) {
            Phase.PREPARE -> "正在准备下载…"
            Phase.DOWNLOAD -> "正在下载"
            Phase.VERIFY -> "正在校验 SHA-256…"
            Phase.INSPECT -> "正在检查压缩包…"
            Phase.INSTALL -> "正在写入加载器…"
        }

    /** 下载按钮上的简短阶段文字（按钮放不下 [phaseText] 那么长）。 */
    val buttonText: String
        get() = when (phase) {
            Phase.PREPARE -> "准备中…"
            Phase.DOWNLOAD -> "下载中…"
            Phase.VERIFY -> "校验中…"
            Phase.INSPECT -> "检查中…"
            Phase.INSTALL -> "安装中…"
        }

    /** 写加载器时不能中断（shell 命令已经发出去了），界面据此隐藏「取消」。 */
    val cancellable: Boolean get() = phase != Phase.INSTALL

    /** 进度条比例；总量未知时按不确定进度（返回 null）。 */
    val fraction: Float?
        get() = percent?.let { it / 100f }
}

/**
 * 一次刚完成的安装。只是给界面的动效信号（封面飞进底部导航，demo-15），不参与安装流程。
 *
 * [cardKey] 是卡片的共享元素身份（`mod:<id>` / `res:<id>`），[coverKey] 是封面缓存键；
 * [resource] 为 true 时落到「自定义」（资源包在那里管理），否则落到「模组」。
 * [at] 用 `SystemClock.uptimeMillis()`，界面据此丢掉页面不在时发生的旧信号。
 */
data class InstallLanding(
    val serial: Long,
    val cardKey: String,
    val coverKey: String,
    val title: String,
    val resource: Boolean,
    val at: Long,
)

/** 一次失败的下载 / 安装：界面据此让对应卡片横向告警抖一下（demo-06）。[serial] 每次递增，连续失败也会再抖。 */
data class InstallFailure(val serial: Long, val cardKey: String)
