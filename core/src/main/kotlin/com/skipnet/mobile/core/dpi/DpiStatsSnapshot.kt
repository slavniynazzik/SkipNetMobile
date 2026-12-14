package com.skipnet.mobile.core.dpi

/** Traffic counters reported by the native tunnel. */
data class DpiStatsSnapshot(
    val txPackets: Long = 0,
    val txBytes: Long = 0,
    val rxPackets: Long = 0,
    val rxBytes: Long = 0,
) {
    val totalBytes: Long get() = txBytes + rxBytes
}
