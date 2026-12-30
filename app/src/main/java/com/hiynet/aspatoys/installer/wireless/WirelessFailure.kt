package com.hiynet.aspatoys.installer.wireless

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException

/** 和系统 adbd 打交道走到了哪一步；同样是「连接被断开」，发生在不同阶段含义完全不同。 */
internal enum class AdbStage {
    /** 连配对端口。 */
    PAIR_CONNECT,

    /** 配对端口上的 TLS 握手。 */
    PAIR_TLS,

    /** 导出 TLS 密钥材料，系统组件不支持时失败在这里。 */
    PAIR_KEYS,

    /** 用配对码交换密钥，码不对时对端直接断开。 */
    PAIR_CODE,

    /** 连无线调试端口。 */
    CONNECT,

    /** 对端校验我们的密钥。 */
    AUTH,

    /** 已连上，正在跑启动脚本。 */
    SHELL,
}

internal class AdbStageException(val stage: AdbStage, cause: Throwable) :
    IOException(cause.message?.takeIf { it.isNotBlank() } ?: cause.javaClass.simpleName, cause)

/** 已经知道原因的失败，不需要再从异常里猜。 */
internal class WirelessException(val kind: WirelessFailureKind, detail: String = kind.name) : IllegalStateException(detail)

/** 给 [block] 里抛出的异常标上阶段；里层已经标过的保持原样。 */
internal inline fun <T> adbStage(stage: AdbStage, block: () -> T): T = try {
    block()
} catch (error: AdbStageException) {
    throw error
} catch (error: WirelessException) {
    throw error
} catch (error: Exception) {
    throw AdbStageException(stage, error)
}

/** 错误卡片上那个按钮做什么。 */
internal enum class WirelessRecovery(val label: String) {
    RETRY("再试一次"),
    REENTER_CODE("重新填配对码"),
    ENTER_PORT("自己填端口"),
    OPEN_WIRELESS_DEBUGGING("打开无线调试"),
    RESET_PAIRING("重新配对"),
    CONNECT_WIFI("去连 Wi-Fi"),
    SWITCH_CHANNEL("改用其他方式"),
}

/** 用户会遇到的每一种失败：发生了什么、怎么办、一键恢复做什么。 */
internal enum class WirelessFailureKind(val title: String, val message: String, val recovery: WirelessRecovery) {
    CODE_INCOMPLETE(
        "配对码要填满 6 位数字", "看一下「使用配对码配对设备」窗口里的那 6 位数字。", WirelessRecovery.REENTER_CODE,
    ),
    CODE_REJECTED(
        "配对码不对，或者已经过期", "配对码每次打开都会变。看清窗口里现在显示的 6 位数字，再填一次。", WirelessRecovery.REENTER_CODE,
    ),
    PAIR_PORT_INVALID(
        "端口没填对", "端口是「IP 地址和端口」里冒号后面的那几位数字。", WirelessRecovery.REENTER_CODE,
    ),
    PAIR_PORT_WRONG(
        "端口填成别处的了", "要填配对码窗口里冒号后面的数字，不是外面那一页的，两个不一样。", WirelessRecovery.REENTER_CODE,
    ),
    PAIR_WINDOW_CLOSED(
        "配对码窗口好像关掉了", "那个窗口要一直开着。重新点一次「使用配对码配对设备」，再填新的配对码。", WirelessRecovery.OPEN_WIRELESS_DEBUGGING,
    ),
    AUTH_REJECTED(
        "手机不认之前的配对了", "可能是撤销过调试授权，或者换过手机。重新配对一次就好，模组和配置都不受影响。", WirelessRecovery.RESET_PAIRING,
    ),
    DEBUGGING_OFF(
        "无线调试还没打开", "打开「无线调试」开关就行，不用再填配对码，这边会自动接上。", WirelessRecovery.OPEN_WIRELESS_DEBUGGING,
    ),
    DEBUGGING_UNREACHABLE(
        "连不上无线调试", "开关可能被系统自动关掉了。重新打开一次，这边会自动接上。", WirelessRecovery.OPEN_WIRELESS_DEBUGGING,
    ),
    PORT_NOT_FOUND(
        "没自动找到端口", "有些手机不会把端口告诉应用。看一眼「无线调试」页，把端口填进应用里就行。", WirelessRecovery.ENTER_PORT,
    ),
    PORT_INVALID(
        "端口没填对", "端口是「无线调试」页里「IP 地址和端口」冒号后面的那几位数字。", WirelessRecovery.ENTER_PORT,
    ),
    AUTO_ENABLE_BLOCKED(
        "系统没让自动打开无线调试", "手动打开一次开关就行，这边会自动接上。", WirelessRecovery.OPEN_WIRELESS_DEBUGGING,
    ),
    NO_WIFI(
        "还没连上 Wi-Fi", "请先连上 Wi-Fi，再用无线调试启动内置授权。", WirelessRecovery.CONNECT_WIFI,
    ),
    TIMEOUT(
        "手机没有及时回应", "让无线调试保持打开，再试一次。", WirelessRecovery.RETRY,
    ),
    SERVICE_START(
        "授权服务没能启动", "多半是系统一时没反应过来，再试一次。总是这样的话，可以改用 Shizuku 或 Root。", WirelessRecovery.RETRY,
    ),
    LOCAL_BLOCKED(
        "本机连接被拒绝", "请检查系统对本应用的联网和后台限制，再试一次。也可以改用 Shizuku 或 Root。", WirelessRecovery.RETRY,
    ),
    LOST_AFTER_RESTORE(
        "关闭无线调试后连接中断", "系统可能同时停止了调试服务。可手动打开无线调试再启动。要断 Wi-Fi 或用流量保持授权，可先在开发者选项里打开 USB 调试（不用插线），只允许可信电脑连接。", WirelessRecovery.OPEN_WIRELESS_DEBUGGING,
    ),
    SERVICE_LOST(
        "内置授权断开了", "重新启动即可，不用再配对。如果断开 Wi-Fi 或切流量就中断，可在开发者选项里打开 USB 调试（不用插线）后再试。只允许可信电脑连接。", WirelessRecovery.RETRY,
    ),
    SYSTEM_UNSUPPORTED(
        "这台手机用不了内置授权", "系统缺少需要的组件。可以改用 Shizuku 或 Root，功能完全一样。", WirelessRecovery.SWITCH_CHANNEL,
    ),
    UNKNOWN(
        "没有成功", "再试一次。总是这样的话，可以改用 Shizuku 或 Root。", WirelessRecovery.RETRY,
    ),
}

/** 一次失败。[detail] 是原始异常，只写进诊断日志，不给用户看。 */
internal data class WirelessFailure(val kind: WirelessFailureKind, val detail: String = "") {
    val title: String get() = kind.title
    val message: String get() = kind.message
    val recovery: WirelessRecovery get() = kind.recovery

    /** 只有一行位置时用的整句。 */
    val summary: String get() = "$title。$message"
}

/** 把底层异常翻译成用户能处理的失败。只看异常，不碰系统状态。 */
internal fun wirelessFailureOf(error: Throwable): WirelessFailure {
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    val detail = chain.joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }.take(600)
    chain.firstNotNullOfOrNull { it as? WirelessException }?.let { return WirelessFailure(it.kind, detail) }

    val stage = chain.firstNotNullOfOrNull { it as? AdbStageException }?.stage
    val timedOut = chain.any { it is SocketTimeoutException }
    val unreachable = chain.any { it is ConnectException || it is NoRouteToHostException }
    val kind = when (stage) {
        // 本机端口连不上只可能是窗口已经关了，超时也一样。
        AdbStage.PAIR_CONNECT -> WirelessFailureKind.PAIR_WINDOW_CLOSED
        AdbStage.PAIR_TLS -> if (timedOut) WirelessFailureKind.TIMEOUT else WirelessFailureKind.PAIR_PORT_WRONG
        AdbStage.PAIR_KEYS -> WirelessFailureKind.SYSTEM_UNSUPPORTED
        AdbStage.PAIR_CODE -> if (timedOut) WirelessFailureKind.TIMEOUT else WirelessFailureKind.CODE_REJECTED
        AdbStage.CONNECT -> if (timedOut && !unreachable) WirelessFailureKind.TIMEOUT else WirelessFailureKind.DEBUGGING_UNREACHABLE
        AdbStage.AUTH -> if (timedOut) WirelessFailureKind.TIMEOUT else WirelessFailureKind.AUTH_REJECTED
        AdbStage.SHELL -> WirelessFailureKind.SERVICE_START
        null -> if (timedOut) WirelessFailureKind.TIMEOUT else WirelessFailureKind.UNKNOWN
    }
    return WirelessFailure(kind, detail)
}
