package com.skipnet.mobile.dpi

import com.skipnet.mobile.core.dpi.DpiStatsSnapshot

/**
 * Thin Kotlin wrapper around the libskipnetdpi JNI bridge.
 *
 * The native library bundles hev-socks5-tunnel (MIT) and exposes only the
 * public tunnel API. Loading is defensive so the UI can explain a missing ABI
 * instead of crashing.
 */
object HevTunnel {
    private val loaded: Boolean = try {
        System.loadLibrary("skipnetdpi")
        true
    } catch (t: Throwable) {
        false
    }

    val available: Boolean get() = loaded

    private external fun nativeStart(configPath: String, fd: Int): Boolean
    private external fun nativeStop(): Boolean
    private external fun nativeIsRunning(): Boolean
    private external fun nativeStats(): LongArray

    fun start(configPath: String, fd: Int): Boolean =
        loaded && runCatching { nativeStart(configPath, fd) }.getOrDefault(false)

    fun stop() {
        if (!loaded) return
        runCatching { nativeStop() }
    }

    fun isRunning(): Boolean =
        loaded && runCatching { nativeIsRunning() }.getOrDefault(false)

    fun stats(): DpiStatsSnapshot {
        if (!loaded) return DpiStatsSnapshot()
        val values = runCatching { nativeStats() }.getOrNull() ?: return DpiStatsSnapshot()
        if (values.size < 4) return DpiStatsSnapshot()
        return DpiStatsSnapshot(
            txPackets = values[0],
            txBytes = values[1],
            rxPackets = values[2],
            rxBytes = values[3],
        )
    }
}
