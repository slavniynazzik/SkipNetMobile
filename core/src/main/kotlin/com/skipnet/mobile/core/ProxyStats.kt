package com.skipnet.mobile.core

import java.util.concurrent.atomic.AtomicLong

data class StatsSnapshot(
    val totalConnections: Long = 0,
    val activeConnections: Long = 0,
    val wsConnections: Long = 0,
    val tcpFallbackConnections: Long = 0,
    val cfConnections: Long = 0,
    val badHandshakes: Long = 0,
    val bytesUp: Long = 0,
    val bytesDown: Long = 0,
) {
    fun totalBytes(): Long = bytesUp + bytesDown
}

class ProxyStats {
    private val total = AtomicLong()
    private val active = AtomicLong()
    private val ws = AtomicLong()
    private val tcp = AtomicLong()
    private val cf = AtomicLong()
    private val bad = AtomicLong()
    private val up = AtomicLong()
    private val down = AtomicLong()

    fun connectionOpened() {
        total.incrementAndGet()
        active.incrementAndGet()
    }

    fun connectionClosed() {
        active.decrementAndGet()
    }

    fun ws() = ws.incrementAndGet()
    fun tcpFallback() = tcp.incrementAndGet()
    fun cf() = cf.incrementAndGet()
    fun badHandshake() = bad.incrementAndGet()
    fun addUp(n: Long) = up.addAndGet(n)
    fun addDown(n: Long) = down.addAndGet(n)

    fun snapshot(): StatsSnapshot = StatsSnapshot(
        totalConnections = total.get(),
        activeConnections = active.get(),
        wsConnections = ws.get(),
        tcpFallbackConnections = tcp.get(),
        cfConnections = cf.get(),
        badHandshakes = bad.get(),
        bytesUp = up.get(),
        bytesDown = down.get(),
    )

    fun reset() {
        total.set(0)
        active.set(0)
        ws.set(0)
        tcp.set(0)
        cf.set(0)
        bad.set(0)
        up.set(0)
        down.set(0)
    }
}
