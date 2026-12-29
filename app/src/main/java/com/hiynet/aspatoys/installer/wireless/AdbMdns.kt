package com.hiynet.aspatoys.installer.wireless

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal data class AdbEndpoint(val host: String, val port: Int)

/**
 * Discovers local wireless debugging endpoints (`_adb-tls-pairing._tcp` / `_adb-tls-connect._tcp`)
 * via [NsdManager], handling both Android 14+ (`registerServiceInfoCallback`) and Android 11–13 (`resolveService`).
 */
@RequiresApi(Build.VERSION_CODES.R)
internal class AdbMdns(
    context: Context,
    private val serviceType: String,
    private val onEndpoint: (AdbEndpoint?) -> Unit,
) {
    private val nsdManager = context.applicationContext.getSystemService(NsdManager::class.java)
    @Volatile
    private var running = false

    @Volatile
    private var registered = false

    @Volatile
    private var activeServiceName: String? = null

    @Volatile
    private var startAttempts = 0

    private val infoCallbacks = ConcurrentHashMap<String, Any>()

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) {
            registered = true
            // stop() may have run before the registration was confirmed; undo it now or it leaks.
            if (!running) unregister()
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            registered = false
            // Typically transient (daemon restarting, too many outstanding requests).
            if (++startAttempts < MAX_START_ATTEMPTS) {
                executor.schedule(::discover, RETRY_DELAY_MS * startAttempts, TimeUnit.MILLISECONDS)
            }
        }

        override fun onDiscoveryStopped(serviceType: String) {
            registered = false
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            registered = false
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            if (running) resolve(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            if (running && serviceInfo.serviceName == activeServiceName) {
                activeServiceName = null
                onEndpoint(null)
            }
        }
    }

    /** One-shot: create a new instance to search again after [stop]. */
    fun start() {
        if (running) return
        running = true
        discover()
    }

    private fun discover() {
        if (!running || registered) return
        // Throws SecurityException without the Android 17 local network permission; manual port entry still works.
        runCatching { nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener) }
    }

    private fun unregister() {
        registered = false
        runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
    }

    fun stop() {
        if (!running) return
        running = false
        activeServiceName = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            for ((_, cb) in infoCallbacks) {
                runCatching {
                    nsdManager.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                }
            }
            infoCallbacks.clear()
        }
        if (registered) unregister()
    }

    private fun resolve(info: NsdServiceInfo, attempt: Int = 1) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (infoCallbacks.containsKey(info.serviceName)) return
            val callback = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    infoCallbacks.remove(info.serviceName)
                }

                override fun onServiceUpdated(serviceInfo: NsdServiceInfo) {
                    if (!running) return
                    handleResolved(serviceInfo.serviceName, serviceInfo.hostAddresses, serviceInfo.port)
                }

                override fun onServiceLost() {
                    if (running && info.serviceName == activeServiceName) {
                        activeServiceName = null
                        onEndpoint(null)
                    }
                }

                override fun onServiceInfoCallbackUnregistered() {
                    infoCallbacks.remove(info.serviceName)
                }
            }
            infoCallbacks[info.serviceName] = callback
            runCatching {
                nsdManager.registerServiceInfoCallback(info, executor, callback)
            }.onFailure {
                infoCallbacks.remove(info.serviceName)
            }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                nsdManager.resolveService(
                    info,
                    object : NsdManager.ResolveListener {
                        // Before Android 14 only one resolve may run at a time across the whole app, so the
                        // pairing and connect searches regularly collide (FAILURE_ALREADY_ACTIVE).
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                            if (running && attempt < MAX_RESOLVE_ATTEMPTS) {
                                executor.schedule({ if (running) resolve(info, attempt + 1) }, RETRY_DELAY_MS, TimeUnit.MILLISECONDS)
                            }
                        }

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (!running) return
                            @Suppress("DEPRECATION")
                            val host = serviceInfo.host ?: return
                            executor.execute {
                                if (running) handleResolved(serviceInfo.serviceName, listOf(host), serviceInfo.port)
                            }
                        }
                    },
                )
            }
        }
    }

    private fun handleResolved(serviceName: String, addresses: List<InetAddress>, port: Int) {
        if (port <= 0) return
        val localAddresses = collectLocalAddresses()
        val matched = addresses.firstOrNull { addr ->
            val host = addr.hostAddress?.substringBefore('%') ?: return@firstOrNull false
            host in localAddresses
        } ?: return

        // Prefer 127.0.0.1 if adbd is bound on loopback/any, otherwise fall back to the resolved local IP.
        val localHost = matched.hostAddress?.substringBefore('%')
        val connectHost = when {
            isPortListening("127.0.0.1", port) -> "127.0.0.1"
            localHost != null && ':' !in localHost && isPortListening(localHost, port) -> localHost
            // A cached record whose port nobody listens on any more: wireless debugging was switched off.
            else -> return
        }
        activeServiceName = serviceName
        onEndpoint(AdbEndpoint(connectHost, port))
    }

    private fun collectLocalAddresses(): Set<String> {
        val out = hashSetOf("127.0.0.1", "::1")
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    addrs.nextElement().hostAddress?.substringBefore('%')?.let { out += it }
                }
            }
        }
        return out
    }

    /** Returns true when binding [host]:[port] fails (meaning adbd is actively listening on it). */
    private fun isPortListening(host: String, port: Int): Boolean = try {
        ServerSocket().use {
            it.bind(InetSocketAddress(host, port), 1)
            false
        }
    } catch (_: IOException) {
        true
    }

    companion object {
        private const val MAX_START_ATTEMPTS = 4
        private const val MAX_RESOLVE_ATTEMPTS = 8
        private const val RETRY_DELAY_MS = 400L

        // Shared and never shut down: NsdManager still posts "unregistered" callbacks after stop().
        private val executor = ScheduledThreadPoolExecutor(1) { r ->
            Thread(r, "aspatoys-mdns").apply { isDaemon = true }
        }

        const val TLS_CONNECT = "_adb-tls-connect._tcp"
        const val TLS_PAIRING = "_adb-tls-pairing._tcp"
    }
}
