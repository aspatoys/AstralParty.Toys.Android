package com.hiynet.aspatoys.installer.wireless

import android.net.LocalServerSocket
import android.net.LocalSocket
import android.os.Process
import androidx.annotation.Keep
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Private persistent shell daemon launched via `app_process` under `shell` (uid 2000).
 *
 * Security model:
 * - Binds ONLY an abstract Unix domain socket (never TCP).
 * - Rejects any peer whose Linux `SO_PEERCRED` UID != APT's app UID.
 * - Requires a 256-bit random session token passed through a `0600` temp file (deleted immediately on boot).
 * - Zero hidden APIs: uses only standard `android.net.LocalServerSocket` + `java.lang.ProcessBuilder`.
 */
@Keep
object ShellDaemon {

    @Keep
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 4) {
            System.err.println("usage: ShellDaemon <allowedUid> <socketName> <tokenFile> <pidFile>")
            kotlin.system.exitProcess(2)
        }
        val allowedUid = args[0].toIntOrNull() ?: kotlin.system.exitProcess(2)
        val socketName = args[1]
        val tokenFile = File(args[2])
        val pidFile = File(args[3])

        val tokenHex = try {
            tokenFile.readText(Charsets.UTF_8).trim()
        } finally {
            runCatching { tokenFile.delete() }
        }
        val token = decodeHex(tokenHex)
        if (token.size != ShellDaemonProtocol.TOKEN_BYTES) {
            System.err.println("invalid auth token")
            kotlin.system.exitProcess(3)
        }

        // Terminate any stale previous daemon instance cleanly before binding the socket.
        val myPid = Process.myPid()
        if (pidFile.isFile) {
            val oldPid = runCatching { pidFile.readText().trim().toIntOrNull() }.getOrNull()
            if (oldPid != null && oldPid > 1 && oldPid != myPid) {
                runCatching { Process.killProcess(oldPid) }
            }
        }
        runCatching { pidFile.writeText("$myPid\n", Charsets.UTF_8) }

        val server = bindWithRetry(socketName) ?: run {
            System.err.println("failed to bind local socket: $socketName")
            kotlin.system.exitProcess(4)
        }

        val running = AtomicBoolean(true)
        val pool = Executors.newCachedThreadPool { r ->
            Thread(r, "aspatoys-daemon-worker").apply { isDaemon = true }
        }

        val uid = Process.myUid()
        try {
            while (running.get()) {
                val client: LocalSocket = try {
                    server.accept()
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                pool.execute {
                    try {
                        val peerUid = runCatching { client.peerCredentials.uid }.getOrDefault(-1)
                        if (peerUid != allowedUid) {
                            runCatching { client.close() }
                            return@execute
                        }
                        ShellDaemonProtocol.serveConnection(
                            rawIn = client.inputStream,
                            rawOut = client.outputStream,
                            expectedToken = token,
                            uid = uid,
                            pid = myPid,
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
            }
        } finally {
            runCatching { server.close() }
            runCatching { pidFile.delete() }
            pool.shutdownNow()
        }
    }

    private fun bindWithRetry(socketName: String): LocalServerSocket? {
        repeat(25) {
            try {
                return LocalServerSocket(socketName)
            } catch (_: IOException) {
                try {
                    Thread.sleep(100)
                } catch (_: InterruptedException) {
                    return null
                }
            }
        }
        return null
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
