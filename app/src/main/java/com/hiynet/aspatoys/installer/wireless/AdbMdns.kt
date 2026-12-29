package com.hiynet.aspatoys.installer.wireless

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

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
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "aspatoys-mdns-$serviceType").apply { isDaemon = true }
    }

    @Volatile
    private var running = false

    @Volatile
    private var registered = false

    @Volatile
    private var activeServiceName: String? = null

    private val infoCallbacks = ConcurrentHashMap<String, Any>()

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(regType: String) {
            registered = true
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            registered = false
        }

        override fun onDiscoveryStopped(serviceType: String) {
            registered = false
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            registered = false
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            if (!running) return
            resolve(serviceInfo)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            if (serviceInfo.serviceName == activeServiceName) {
                activeServiceName = null
                onEndpoint(null)
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        if (!registered) {
            runCatching {
                nsdManager.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, discoveryListener)
            }.onFailure {
                running = false
            }
        }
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
        if (registered) {
            runCatching { nsdManager.stopServiceDiscovery(discoveryListener) }
            registered = false
        }
    }

    private fun resolve(info: NsdServiceInfo) {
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
                    if (info.serviceName == activeServiceName) {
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
                        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

                        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                            if (!running) return
                            @Suppress("DEPRECATION")
                            val host = serviceInfo.host ?: return
                            handleResolved(serviceInfo.serviceName, listOf(host), serviceInfo.port)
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
        val connectHost = when {
            isPortListening("127.0.0.1", port) -> "127.0.0.1"
            matched is Inet4Address && !matched.hostAddress.isNullOrBlank() -> matched.hostAddress!!
            else -> matched.hostAddress?.substringBefore('%') ?: "127.0.0.1"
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

    /** Returns true when binding 127.0.0.1:[port] fails (meaning adbd is actively listening on it). */
    private fun isPortListening(host: String, port: Int): Boolean = try {
        ServerSocket().use {
            it.bind(InetSocketAddress(host, port), 1)
            false
        }
    } catch (_: IOException) {
        true
    }

    companion object {
        const val TLS_CONNECT = "_adb-tls-connect._tcp"
        const val TLS_PAIRING = "_adb-tls-pairing._tcp"
    }
}
