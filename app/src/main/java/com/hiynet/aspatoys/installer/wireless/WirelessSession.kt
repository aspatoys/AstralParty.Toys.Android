package com.hiynet.aspatoys.installer.wireless

/** Only parse the fixed fields emitted by bootstrap. Never log untrusted shell output. */
internal data class WirelessLaunch(
    val port: Int,
    val pid: Int,
    val adbEnabled: Boolean?,
    val ppid: Int?,
    val cgroup: String?,
    val adbdPid: Int? = null,
)

internal fun parseWirelessLaunch(output: String): WirelessLaunch {
    fun field(key: String) = output.lineSequence().firstOrNull { it.startsWith("$key:") }
        ?.substringAfter(':')?.trim()
    val port = field("PORT")?.toIntOrNull()?.takeIf { it in 1..65535 }
    val pid = field("PID")?.toIntOrNull()?.takeIf { it > 1 }
    if (port == null || pid == null) {
        throw WirelessException(WirelessFailureKind.SERVICE_START, when (field("ERR")) {
            "apk_not_found" -> "apk path not found"
            "port_timeout" -> "port timeout"
            else -> "missing endpoint"
        })
    }
    val usb = when (field("USB")) {
        "1" -> true
        "0" -> false
        else -> null
    }
    val groups = output.lineSequence().filter { it.startsWith("CG:") }.map { it.removePrefix("CG:") }
        .filter { it.matches(Regex("""\d+:[\w,=.-]*:/[\w./-]*""")) }
        .take(16).joinToString("|").take(512).ifEmpty { null }
    return WirelessLaunch(port, pid, usb, field("PARENT")?.toIntOrNull(), groups, field("ADBD")?.toIntOrNull())
}

/** Last transport going away can stop adbd. Only the user can opt to leave our switch on. */
internal fun needsDebuggingChoice(openedByUs: Boolean, usb: Boolean?, wireless: Boolean?) =
    openedByUs && usb != true && wireless != false

/** Check again after the asynchronous settings observer and init have had time to run. */
internal fun verifyWirelessSession(
    expected: DaemonInfo,
    restored: Boolean,
    pause: (Long) -> Unit = Thread::sleep,
    ping: (Int) -> DaemonInfo?,
): DaemonInfo {
    if (restored) pause(1200)
    val current = retryWirelessProbe(pause, ping)
    if (current != expected) {
        val reason = if (restored) WirelessFailureKind.LOST_AFTER_RESTORE else WirelessFailureKind.SERVICE_LOST
        throw WirelessException(reason, "pid=${expected.pid}, afterRestore=$restored, sameDaemon=false")
    }
    return current
}

/** Space failures apart even on immediate ECONNREFUSED. Never retry a command with side effects. */
internal fun retryWirelessProbe(
    pause: (Long) -> Unit = Thread::sleep,
    ping: (Int) -> DaemonInfo?,
): DaemonInfo? {
    ping(800)?.let { return it }
    pause(200)
    ping(1200)?.let { return it }
    pause(400)
    return ping(2000)
}

/**
 * Use shell v2 pipes, a new session and a short-lived intermediate shell. Descriptor 3
 * preserves the private input pipe across the background fork. Never change cgroups or
 * USB settings. Session isolation handles terminal teardown, not an init cgroup kill.
 */
internal fun wirelessBootstrapScript(pkg: String, uid: Int, daemonClass: String): String {
    val portFile = "/data/local/tmp/.aspatoys_port_$uid"
    val lockFile = "/data/local/tmp/.aspatoys_shell_$uid.lock"
    val launch = "app_process /system/bin --nice-name=aspatoys_shell_$uid $daemonClass $portFile $lockFile"
    return """
        umask 077
        cd / || exit 1
        APK=${'$'}(pm path $pkg </dev/null | sed -n 's/^package://p' | head -n 1)
        if [ -z "${'$'}APK" ]; then echo ERR:apk_not_found; exit 0; fi
        rm -f '$portFile' '$portFile'.*.tmp '$portFile.tmp'
        if command -v setsid >/dev/null 2>&1; then
            head -n 1 | CLASSPATH="${'$'}APK" setsid sh -c 'trap "" HUP PIPE; exec 3<&0; $launch <&3 3<&- >/dev/null 2>&1 &'
        else
            exec 3<&0
            head -n 1 <&3 3<&- | CLASSPATH="${'$'}APK" nohup $launch 3<&- >/dev/null 2>&1 &
            exec 3<&-
        fi
        exec </dev/null
        pm grant $pkg android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true
        printf 'ADBD:%s\n' "${'$'}(pidof adbd 2>/dev/null)"
        printf 'USB:%s\n' "${'$'}(settings get global adb_enabled 2>/dev/null)"
        i=0
        while [ ${'$'}i -lt 50 ] && [ ! -s '$portFile' ]; do sleep 0.1; i=${'$'}((i+1)); done
        if [ ! -s '$portFile' ]; then echo ERR:port_timeout; exit 0; fi
        read -r port pid < '$portFile'
        printf 'PORT:%s\nPID:%s\n' "${'$'}port" "${'$'}pid"
        sed -n 's/^PPid:[[:space:]]*/PARENT:/p' "/proc/${'$'}pid/status" 2>/dev/null
        sed 's/^/CG:/' "/proc/${'$'}pid/cgroup" 2>/dev/null
        rm -f '$portFile'
    """.trimIndent()
}
