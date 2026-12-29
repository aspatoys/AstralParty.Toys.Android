package com.hiynet.aspatoys.installer.wireless

import android.os.Process
import androidx.annotation.Keep
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Private persistent shell daemon launched via `app_process` under `shell` (uid 2000).
 *
 * Transport & security model:
 * - Binds ONLY to `127.0.0.1` on an ephemeral port (never `0.0.0.0`, zero LAN exposure).
 * - Uses loopback TCP instead of a `shell`-owned Unix domain socket because SELinux Enforcing on
 *   Android 10+ denies `untrusted_app` -> `shell:unix_stream_socket connectto`, whereas loopback
 *   TCP between `untrusted_app` (with `INTERNET`) and `shell` is allowed on all Android versions.
 * - Requires a 256-bit cryptographically random session token (passed via a `0600` temp file that
 *   is unlinked immediately on boot) verified in constant time before any command is accepted.
 * - Zero hidden APIs: uses only standard `java.net.ServerSocket` + `java.lang.ProcessBuilder`.
 */
@Keep
object ShellDaemon {

    @Keep
    @JvmStatic
    fun main(args: Array<String>) {
        if (args.size < 4) {
            System.err.println("usage: ShellDaemon <allowedUid> <portFile> <tokenFile> <pidFile>")
            kotlin.system.exitProcess(2)
        }
        val portFile = File(args[1])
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

        // Eagerly resolve protocol class while base.apk is guaranteed mounted.
        @Suppress("UNUSED_VARIABLE")
        val protocolMagic = ShellDaemonProtocol.MAGIC

        // Terminate any stale previous daemon instance cleanly before publishing the new port.
        val myPid = Process.myPid()
        if (pidFile.isFile) {
            val oldPid = runCatching { pidFile.readText().trim().toIntOrNull() }.getOrNull()
            if (oldPid != null && oldPid > 1 && oldPid != myPid) {
                runCatching { Process.killProcess(oldPid) }
            }
        }
        writeAtomically(pidFile, "$myPid\n")

        val server = try {
            ServerSocket(0, 32, InetAddress.getLoopbackAddress())
        } catch (error: IOException) {
            System.err.println("failed to bind loopback socket: ${error.message}")
            kotlin.system.exitProcess(4)
        }

        val boundPort = server.localPort
        // Publish bound port atomically so bootstrap shell reader never observes a partial write.
        writeAtomically(portFile, "$boundPort\n")

        val running = AtomicBoolean(true)
        val pool = Executors.newCachedThreadPool { r ->
            Thread(r, "aspatoys-daemon-worker").apply { isDaemon = true }
        }

        val uid = Process.myUid()
        try {
            while (running.get()) {
                val client: Socket = try {
                    server.accept()
                } catch (_: IOException) {
                    if (!running.get()) break
                    continue
                }
                pool.execute {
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
            }
        } finally {
            runCatching { server.close() }
            cleanupRuntimeFiles(pidFile, portFile, myPid)
            pool.shutdownNow()
        }
    }

    internal fun cleanupRuntimeFiles(pidFile: File, portFile: File, myPid: Int) {
        runCatching {
            val recordedPid = pidFile.takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim()?.toIntOrNull()
            // Only remove shared files if this daemon is still the owner; a replacement may already have taken over.
            if (recordedPid == myPid) {
                pidFile.delete()
                portFile.delete()
            }
        }
    }

    private fun writeAtomically(target: File, content: String) {
        val tmpFile = File("${target.path}.tmp")
        runCatching {
            tmpFile.writeText(content, Charsets.UTF_8)
            if (!tmpFile.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmpFile.delete()
            }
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
