package com.skipnet.mobile.core

import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * DNS-over-HTTPS resolver used when the carrier blocks or poisons normal DNS
 * (common for Cloudflare fronting domains in throttled networks).
 *
 * Resolution goes to Cloudflare 1.1.1.1 by IP, so it does not itself depend on
 * the system resolver. Results are cached briefly.
 */
internal object DohResolver {
    private data class Entry(val expiresAt: Long, val addresses: List<InetAddress>)

    private val cache = ConcurrentHashMap<String, Entry>()
    private const val TTL_MS = 5 * 60 * 1000L
    private const val MAX_ENTRIES = 128

    // 1.1.1.1 by IP (certificate includes the IP SAN) and Google DoH as backup.
    private val endpoints = listOf(
        "https://1.1.1.1/dns-query?type=A&name=",
        "https://8.8.8.8/resolve?type=A&name=",
    )

    fun resolve(host: String, timeoutMs: Int): List<InetAddress> {
        val now = System.currentTimeMillis()
        cache[host]?.let { entry ->
            if (entry.expiresAt > now && entry.addresses.isNotEmpty()) return entry.addresses
        }
        for (base in endpoints) {
            val found = query(base + host, timeoutMs)
            if (found.isNotEmpty()) {
                if (cache.size >= MAX_ENTRIES) cache.clear()
                cache[host] = Entry(now + TTL_MS, found)
                return found
            }
        }
        return emptyList()
    }

    private fun query(url: String, timeoutMs: Int): List<InetAddress> {
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = timeoutMs
            conn.readTimeout = timeoutMs
            conn.setRequestProperty("Accept", "application/dns-json")
            if (conn.responseCode != 200) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            Regex("\"data\"\\s*:\\s*\"([0-9.]+)\"")
                .findAll(body)
                .mapNotNull { match -> parseIpv4(match.groupValues[1]) }
                .toList()
                .distinctBy { it.hostAddress }
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    /** Accepts only a literal IPv4 address, never a hostname or malformed value. */
    private fun parseIpv4(text: String): InetAddress? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in parts.indices) {
            val value = parts[i].toIntOrNull() ?: return null
            if (value !in 0..255) return null
            bytes[i] = value.toByte()
        }
        return InetAddress.getByAddress(bytes)
    }
}
