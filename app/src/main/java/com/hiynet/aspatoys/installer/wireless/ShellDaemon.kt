package com.hiynet.aspatoys.installer.wireless

import android.os.Process
import android.system.Os
import android.system.OsConstants
import androidx.annotation.Keep
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface DaemonLockResult {
    data class Acquired(val lock: FileLock) : DaemonLockResult
    data class Reused(val endpoint: String) : DaemonLockResult
    data object Unavailable : DaemonLockResult
}

internal fun parseEndpointLine(line: String?): Pair<Int, Int>? {
    val parts = line?.trim()?.split(Regex("\\s+")) ?: return null
    if (parts.size != 2) return null
    val port = parts[0].toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val pid = parts[1].toIntOrNull()?.takeIf { it > 1 } ?: return null
    return port to pid
}

internal fun matchesProcessCmdline(cmdlineBytes: ByteArray, expectedName: String): Boolean {
    if (expectedName.isEmpty() || cmdlineBytes.isEmpty()) return false
    val nul = cmdlineBytes.indexOf(0.toByte()).let { if (it >= 0) it else cmdlineBytes.size }
    return cmdlineBytes.decodeToString(0, nul) == expectedName
}

internal fun acquireDaemonLock(
    readEndpoint: () -> String?,
    expectedProcessName: String,
    myPid: Int,
    tryLock: () -> FileLock?,
    canReuse: (port: Int, pid: Int) -> Boolean,
    isOurProcess: (pid: Int, name: String) -> Boolean,
    terminateProcess: (pid: Int, force: Boolean) -> Unit,
    pause: (Long) -> Unit = Thread::sleep,
): DaemonLockResult {
    tryLock()?.let { return DaemonLockResult.Acquired(it) }

    var existing: Pair<Int, Int>? = null
    repeat(20) {
        existing = parseEndpointLine(readEndpoint())
        if (existing != null) return@repeat
        pause(50)
        tryLock()?.let { return DaemonLockResult.Acquired(it) }
    }
    val (existingPort, existingPid) = existing ?: return DaemonLockResult.Unavailable
    if (canReuse(existingPort, existingPid)) {
        return DaemonLockResult.Reused("$existingPort $existingPid")
    }
    // Only replace a stale lock holder if its live /proc cmdline matches our exact nice-name.
    if (existingPid == myPid || !isOurProcess(existingPid, expectedProcessName)) {
        return DaemonLockResult.Unavailable
    }
    runCatching { terminateProcess(existingPid, false) }
    repeat(30) {
        pause(50)
        tryLock()?.let { return DaemonLockResult.Acquired(it) }
    }
    if (isOurProcess(existingPid, expectedProcessName)) {
        runCatching { terminateProcess(existingPid, true) }
        repeat(20) {
            pause(50)
            tryLock()?.let { return DaemonLockResult.Acquired(it) }
        }
    }
    return DaemonLockResult.Unavailable
}

/**
 * Private persistent shell daemon launched via `app_process` under `shell` (uid 2000).
 *
 * Transport & security model:
 * - Binds ONLY to `127.0.0.1` on an ephemeral port (never `0.0.0.0`, zero LAN exposure).
 * - Needs no Wi-Fi route. OEM network policy may still restrict individual UIDs.
 * - Reads its secret once from a private pipe. No token in argv, logs or staging files.
 * - Zero hidden APIs: uses only standard `java.net.ServerSocket` + `java.lang.ProcessBuilder`.
 */
@Keep
object ShellDaemon {

    @Keep
    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size == 2)
        val portFile = File(args[0])
        val lockFile = File(args[1])
        val token = System.`in`.bufferedReader().use { decodeHex(it.readLine().orEmpty()) }
        require(token.size == ShellDaemonProtocol.TOKEN_BYTES)

        val myPid = Process.myPid()
        val myUid = Process.myUid()
        val expectedProcessName = lockFile.name.removePrefix(".").removeSuffix(".lock")

        // Reuse an existing live daemon when the token matches; if app data was cleared and
        // the lock holder rejects our token, safely replace it only after verifying /proc cmdline.
        RandomAccessFile(lockFile, "rw").use { owner ->
            val acquired = acquireDaemonLock(
                readEndpoint = {
                    runCatching {
                        owner.seek(0)
                        owner.readLine()
                    }.getOrNull()
                },
                expectedProcessName = expectedProcessName,
                myPid = myPid,
                tryLock = { owner.channel.tryLock() },
                canReuse = { port, pid -> verifyExistingDaemon(port, pid, myUid, token) },
                isOurProcess = ::isOurLiveProcess,
                terminateProcess = { pid, force ->
                    Os.kill(pid, if (force) OsConstants.SIGKILL else OsConstants.SIGTERM)
                },
            )
            when (acquired) {
                is DaemonLockResult.Reused -> {
                    publish(portFile, acquired.endpoint, myPid)
                    return
                }
                DaemonLockResult.Unavailable -> return
                is DaemonLockResult.Acquired -> acquired.lock.use {
                    ServerSocket(0, 32, InetAddress.getByName("127.0.0.1")).use { server ->
                        owner.seek(0)
                        owner.setLength(0)
                        val endpoint = "${server.localPort} $myPid"
                        owner.writeBytes("$endpoint\n")
                        publish(portFile, endpoint, myPid)
                        serve(server, token)
                    }
                }
            }
        }
    }

    private fun verifyExistingDaemon(port: Int, expectedPid: Int, expectedUid: Int, token: ByteArray): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.tcpNoDelay = true
                socket.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 1000)
                socket.soTimeout = 1000
                ShellDaemonProtocol.writeRequestHeader(
                    DataOutputStream(socket.getOutputStream()),
                    token,
                    ShellDaemonProtocol.CMD_PING,
                )
                val info = ShellDaemonProtocol.readPingResponse(DataInputStream(socket.getInputStream()))
                info.protocolVersion == ShellDaemonProtocol.PROTOCOL_VERSION &&
                    info.uid == expectedUid &&
                    info.pid == expectedPid
            }
        }.getOrDefault(false)

    private fun isOurLiveProcess(pid: Int, expectedName: String): Boolean =
        runCatching {
            matchesProcessCmdline(File("/proc/$pid/cmdline").readBytes(), expectedName)
        }.getOrDefault(false)

    private fun publish(portFile: File, endpoint: String, pid: Int) {
        val tmp = File("${portFile.path}.$pid.tmp")
        tmp.writeText("$endpoint\n")
        check(tmp.renameTo(portFile))
    }

    private fun serve(server: ServerSocket, token: ByteArray) {
        val myPid = Process.myPid()
        val running = AtomicBoolean(true)
        // Bound pre-auth connections. A slow local client must not exhaust all threads.
        val pool = ThreadPoolExecutor(
            0, 32, 60L, TimeUnit.SECONDS, SynchronousQueue(),
            java.util.concurrent.ThreadFactory { r -> Thread(r, "aspatoys-daemon-worker").apply { isDaemon = true } },
        )

        val uid = Process.myUid()
        try {
            while (running.get()) {
                val client: Socket = try {
                    server.accept()
                } catch (_: IOException) {
                    if (!running.get() || server.isClosed) break
                    Thread.sleep(100)
                    continue
                }
                val handle = Runnable {
                    try {
                        client.tcpNoDelay = true
                        // Short timeout during auth header read; cleared once streaming begins.
                        client.soTimeout = 3000
                        val rawIn = client.getInputStream()
                        val rawOut = client.getOutputStream()
                        ShellDaemonProtocol.serveConnection(
                            rawIn = rawIn,
                            rawOut = rawOut,
                            expectedToken = token,
                            uid = uid,
                            pid = myPid,
                            onAuthorizedExec = { runCatching { client.soTimeout = 0 } },
                            onShutdown = {
                                running.set(false)
                                runCatching { server.close() }
                            },
                        )
                    } catch (_: Throwable) {
                        // Never let a single client crash the daemon.
                    } finally {
                        runCatching { client.close() }
                    }
                }
                try {
                    pool.execute(handle)
                } catch (_: java.util.concurrent.RejectedExecutionException) {
                    runCatching { client.close() }
                }
            }
        } finally {
            runCatching { server.close() }
            pool.shutdownNow()
        }
    }

    private fun decodeHex(hex: String): ByteArray {
        if (hex.length % 2 != 0) return ByteArray(0)
        return try {
            ByteArray(hex.length / 2) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        } catch (_: NumberFormatException) {
            ByteArray(0)
        }
    }
}
