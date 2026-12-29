package com.hiynet.aspatoys.installer.wireless

import android.content.Context
import android.os.Build

/**
 * The single place that searches for this phone's wireless debugging ports.
 *
 * The setup sheet, [WirelessPairingService] and a one-tap start may all need the search at the same
 * time; each holds it with its own owner token and it stops when the last one lets go.
 */
internal object WirelessDiscovery {
    private val owners = HashSet<Any>()
    private var pairingSearch: AdbMdns? = null
    private var connectSearch: AdbMdns? = null

    @Volatile
    var pairing: AdbEndpoint? = null
        private set

    @Volatile
    var connect: AdbEndpoint? = null
        private set

    /** Called on an arbitrary thread whenever [pairing] or [connect] changes. */
    @Volatile
    var onChanged: () -> Unit = {}

    @Synchronized
    fun acquire(context: Context, owner: Any) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        owners += owner
        if (connectSearch == null) begin(context)
    }

    @Synchronized
    fun release(owner: Any) {
        if (owners.remove(owner) && owners.isEmpty()) end()
    }

    /** Starts over, e.g. once the local network permission has been granted. */
    @Synchronized
    fun restart(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || owners.isEmpty()) return
        end()
        begin(context)
    }

    /** Drops an endpoint that refused the connection so nobody waits on it again. */
    fun forget(endpoint: AdbEndpoint) {
        if (connect == endpoint) {
            connect = null
            onChanged()
        }
    }

    private fun begin(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        pairingSearch = AdbMdns(context, AdbMdns.TLS_PAIRING) { pairing = it; onChanged() }.also { it.start() }
        connectSearch = AdbMdns(context, AdbMdns.TLS_CONNECT) { connect = it; onChanged() }.also { it.start() }
    }

    private fun end() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        pairingSearch?.stop()
        connectSearch?.stop()
        pairingSearch = null
        connectSearch = null
        pairing = null
        connect = null
        onChanged()
    }
}
