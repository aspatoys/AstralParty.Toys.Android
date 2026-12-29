package com.hiynet.aspatoys.installer.wireless

import java.io.IOException

// Only retry before sending any command. A failed reply does not mean execution failed.
internal fun <T> retryLocalConnect(connect: () -> T): T {
    return try {
        connect()
    } catch (first: IOException) {
        Thread.sleep(250)
        try {
            connect()
        } catch (second: IOException) {
            second.addSuppressed(first)
            throw second
        }
    }
}

internal fun <T> checkLocalService(wasAlive: Boolean, ping: (Int) -> T?): T? {
    ping(800)?.let { return it }
    if (!wasAlive) return null
    // Connection refused can return immediately, regardless of the configured timeout.
    Thread.sleep(250)
    return ping(2000)
}

internal class ProbeBreaker {
    private val misses = java.util.concurrent.atomic.AtomicInteger()
    val paused: Boolean get() = misses.get() >= 3
    fun reset() { misses.set(0) }

    @Synchronized
    fun <T : Any> check(ping: () -> T?): T? {
        if (paused) return null
        val result = ping()
        if (result == null) misses.incrementAndGet() else reset()
        return result
    }
}
