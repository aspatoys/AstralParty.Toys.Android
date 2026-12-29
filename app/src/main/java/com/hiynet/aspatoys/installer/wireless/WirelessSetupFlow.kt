package com.hiynet.aspatoys.installer.wireless

/*
 * 内置授权向导的判断逻辑：现在该做哪一步、提示什么、用户填的东西怎么认。
 * 全是纯函数，不碰系统接口和界面，方便单测。
 */

/** 向导里的一步。 */
internal enum class WirelessStep { UNSUPPORTED, WIFI, DEVELOPER_OPTIONS, PAIR, START, READY }

/** 手机现在的状态，由 [inspectWireless] 读出来。 */
internal data class WirelessEnvironment(
    /** Android 11 及以上。 */
    val supported: Boolean,
    val wifiConnected: Boolean,
    val developerOptions: Boolean,
    /** 无线调试开关；null 表示系统不让读。 */
    val wirelessDebugging: Boolean?,
    /** 现在发通知能不能看到。 */
    val notifications: Boolean,
    /** Android 17 起自动找端口要单独的权限，更早的系统恒为 true。 */
    val localNetwork: Boolean = true,
    /** 有权限自己打开无线调试。 */
    val canToggleDebugging: Boolean = false,
)

/**
 * 现在该做哪一步。
 *
 * 已经找到端口、或者开关确实开着，就说明 Wi-Fi 和开发者选项都没问题，不再检查它们：
 * 有的系统会把这两项报错，不能因此把人拦住。[skipped] 是用户说「已经弄好了」的步骤。
 */
internal fun wirelessStep(
    env: WirelessEnvironment,
    paired: Boolean,
    alive: Boolean,
    discovered: Boolean = false,
    skipped: Set<WirelessStep> = emptySet(),
): WirelessStep {
    val next = if (paired) WirelessStep.START else WirelessStep.PAIR
    return when {
        !env.supported -> WirelessStep.UNSUPPORTED
        alive -> WirelessStep.READY
        discovered || env.wirelessDebugging == true -> next
        !env.wifiConnected && WirelessStep.WIFI !in skipped -> WirelessStep.WIFI
        !env.developerOptions && WirelessStep.DEVELOPER_OPTIONS !in skipped &&
            // 能自己打开开关时用不着开发者选项。
            !(paired && env.canToggleDebugging) -> WirelessStep.DEVELOPER_OPTIONS
        else -> next
    }
}

/** 进度条上的位置：准备手机、配对、启动。 */
internal const val WirelessPhaseCount = 3

internal fun wirelessPhase(step: WirelessStep): Int = when (step) {
    WirelessStep.UNSUPPORTED, WirelessStep.WIFI, WirelessStep.DEVELOPER_OPTIONS -> 0
    WirelessStep.PAIR -> 1
    WirelessStep.START -> 2
    WirelessStep.READY -> WirelessPhaseCount
}

/** 配对时用户在系统设置里走到了哪。 */
internal enum class PairProgress { SWITCH_OFF, WINDOW_CLOSED, WINDOW_OPEN }

internal fun pairProgress(wirelessDebugging: Boolean?, connectPort: Int?, pairingPort: Int?): PairProgress = when {
    pairingPort != null -> PairProgress.WINDOW_OPEN
    // 开关读得到就以它为准：有的系统关着开关也会一直广播端口。
    wirelessDebugging ?: (connectPort != null) -> PairProgress.WINDOW_CLOSED
    else -> PairProgress.SWITCH_OFF
}

/** 配对码从哪里填。 */
internal enum class PairRoute { NOTIFICATION, IN_APP }

/**
 * 默认走哪条路。用户自己选过就听用户的，但通知发不出来时选了也没用，只能在应用里填。
 *
 * @param refused 已经申请过通知权限，用户没给。
 * @param splitScreen 已经在分屏或小窗里，两边都看得到，直接在应用里填最省事。
 */
internal fun pairRoute(chosen: PairRoute?, notifications: Boolean, refused: Boolean, splitScreen: Boolean): PairRoute = when {
    !notifications && refused -> PairRoute.IN_APP
    chosen != null -> chosen
    splitScreen -> PairRoute.IN_APP
    else -> PairRoute.NOTIFICATION
}

/** 只留数字，全角数字转成半角。 */
internal fun digitsOf(text: String): String = buildString {
    text.forEach { char ->
        val digit = Character.digit(char, 10)
        if (digit >= 0) append(digit)
    }
}

/** 端口输入框：可以只填端口，也可以把「192.168.1.5:37123」整段粘进来。 */
internal fun portInputOf(text: String): String = digitsOf(text.substringAfterLast(':').substringAfterLast('：')).take(5)

internal fun parsePort(text: String): Int? = portInputOf(text).toIntOrNull()?.takeIf { it in 1..65535 }

internal const val PairingCodeLength = 6

internal data class PairingReply(val code: String, val port: Int?)

/**
 * 认出用户在通知栏里回复的内容：平时就是 6 位数字；自动找不到端口时可以带上端口，
 * 例如 `123456 37123` 或 `123456 192.168.1.5:37123`。认不出来返回 null。
 */
internal fun parsePairingReply(text: String): PairingReply? {
    val normalized = buildString {
        text.forEach { char ->
            val digit = Character.digit(char, 10)
            append(if (digit >= 0) '0' + digit else if (char == '：') ':' else if (char == '。') '.' else char)
        }
    }.replace(Regex("""\d{1,3}(\.\d{1,3}){3}:?"""), " ")
    val groups = Regex("""\d+""").findAll(normalized).map { it.value }.toMutableList()
    // 系统把配对码显示成「123 456」时，有人会照着空格打。
    if (groups.size >= 2 && groups[0].length == 3 && groups[1].length == 3) {
        groups[0] = groups[0] + groups.removeAt(1)
    }
    val code = groups.firstOrNull()?.takeIf { it.length == PairingCodeLength } ?: return null
    if (groups.size == 1) return PairingReply(code, null)
    val port = groups.getOrNull(1)?.toIntOrNull()?.takeIf { groups.size == 2 && it in 1..65535 } ?: return null
    return PairingReply(code, port)
}

/** 各家手机打开「开发者选项」的做法。 */
internal data class DeveloperOptionsGuide(val brand: String, val find: String, val tap: String) {
    val steps: List<String>
        get() = listOf(find, "连续点「$tap」7 次，要求输入锁屏密码就照常输入", "看到「您已处于开发者模式」后回到这里，会自动进入下一步")
}

internal object DeveloperOptionsGuides {
    // 小米新旧系统叫法不同，两个名字都写上；steps 里会在两头补引号。
    private val Xiaomi = DeveloperOptionsGuide("小米 / 红米", "进「我的设备」→「全部参数与信息」", "OS 版本」或「MIUI 版本")
    private val Oppo = DeveloperOptionsGuide("OPPO / 一加 / 真我", "进「关于本机」→「版本信息」", "版本号")
    private val Vivo = DeveloperOptionsGuide("vivo / iQOO", "进「关于手机」→「版本信息」", "软件版本号")
    private val Huawei = DeveloperOptionsGuide("华为 / 荣耀", "进「关于手机」", "版本号")
    private val Samsung = DeveloperOptionsGuide("三星", "进「关于手机」→「软件信息」", "编译编号")
    private val Other = DeveloperOptionsGuide("其他手机", "进「关于手机」，拉到最下面", "版本号")

    val all = listOf(Xiaomi, Oppo, Vivo, Huawei, Samsung, Other)

    /** 按厂商和品牌名挑一份；认不出来给原生系统的做法。 */
    fun of(manufacturer: String, brand: String = ""): DeveloperOptionsGuide {
        val names = "$manufacturer $brand".lowercase()
        fun any(vararg keys: String) = keys.any { it in names }
        return when {
            any("xiaomi", "redmi", "poco", "blackshark") -> Xiaomi
            any("oppo", "oneplus", "realme") -> Oppo
            any("vivo", "iqoo") -> Vivo
            any("huawei", "honor") -> Huawei
            any("samsung") -> Samsung
            else -> Other
        }
    }
}

/** 通知栏里该显示什么。 */
internal data class WirelessNotice(
    val title: String,
    val text: String,
    /** 带「输入配对码」按钮。 */
    val acceptsCode: Boolean = false,
    /** 弹出来提醒；否则安静地更新。 */
    val alert: Boolean = false,
    val working: Boolean = false,
)

/**
 * @param hint 刚才那次回复没认出来、或没找到配对窗口时的说明，优先显示。
 * @param searchedLong 等了一阵子还没找到配对窗口，允许连端口一起回复。
 */
internal fun wirelessNotice(
    paired: Boolean,
    busyText: String?,
    failure: WirelessFailure?,
    progress: PairProgress,
    hint: String? = null,
    searchedLong: Boolean = false,
): WirelessNotice = when {
    busyText != null -> WirelessNotice("内置授权", busyText, working = true)
    paired && failure != null -> WirelessNotice(failure.title, failure.message, alert = true)
    paired -> WirelessNotice("打开「无线调试」开关就行", "不用再填配对码，打开后会自动接上。")
    hint != null -> WirelessNotice("再填一次配对码", hint, acceptsCode = true, alert = true)
    failure != null -> WirelessNotice(failure.title, failure.message, acceptsCode = true, alert = true)
    progress == PairProgress.WINDOW_OPEN -> WirelessNotice(
        "填写 6 位配对码", "点「输入配对码」，填好发送。窗口先别关。", acceptsCode = true, alert = true,
    )
    searchedLong -> WirelessNotice(
        "没自动找到配对码窗口？", "窗口已经打开的话，直接回复「配对码 空格 端口」，例如 123456 37123。端口是 IP 地址冒号后面的数字。",
        acceptsCode = true,
    )
    progress == PairProgress.WINDOW_CLOSED -> WirelessNotice("再点「使用配对码配对设备」", "无线调试已经打开。点开后会出现 6 位数字，到时在这里填。")
    else -> WirelessNotice("先打开「无线调试」", "打开开关，再点「使用配对码配对设备」，出现 6 位数字后在这里填。")
}
