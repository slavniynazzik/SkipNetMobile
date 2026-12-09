package com.skipnet.mobile.core

import java.util.concurrent.atomic.AtomicLong

data class StatsSnapshot(
    val totalConnections: Long = 0,
    val activeConnections: Long = 0,
    val wsConnections: Long = 0,
    val tcpFallbackConnections: Long = 0,
    val cfConnections: Long = 0,
    val poolHits: Long = 0,
    val poolMisses: Long = 0,
    val badHandshakes: Long = 0,
    val bytesUp: Long = 0,
    val bytesDown: Long = 0,
)

class ProxyStats {
    private val total = AtomicLong()
    private val active = AtomicLong()
    private val ws = AtomicLong()
    private val tcp = AtomicLong()
    private val cf = AtomicLong()
    private val poolHit = AtomicLong()
    private val poolMiss = AtomicLong()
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
    fun poolHit() = poolHit.incrementAndGet()
    fun poolMiss() = poolMiss.incrementAndGet()
    fun badHandshake() = bad.incrementAndGet()
    fun addUp(n: Long) = up.addAndGet(n)
    fun addDown(n: Long) = down.addAndGet(n)

    fun snapshot(): StatsSnapshot = StatsSnapshot(
        totalConnections = total.get(),
        activeConnections = active.get(),
        wsConnections = ws.get(),
        tcpFallbackConnections = tcp.get(),
        cfConnections = cf.get(),
        poolHits = poolHit.get(),
        poolMisses = poolMiss.get(),
        badHandshakes = bad.get(),
        bytesUp = up.get(),
        bytesDown = down.get(),
    )
}
