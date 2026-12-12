package com.skipnet.mobile.core

import java.net.HttpURLConnection
import java.net.URL

/**
 * Fetches the current Cloudflare-proxied domain list published by upstream
 * `tg-ws-proxy`. The list changes over time (domains die), so refreshing it is
 * the difference between "works today" and "works in a month".
 *
 * This object is intentionally dependency-free and safe to call from any
 * background thread. It never throws: a failed refresh simply returns null and
 * the caller keeps using the cached/embedded list.
 */
object CfDomainUpdater {
    /** Mirrors are tried in order; the first successful response wins. */
    private val SOURCES = listOf(
        "https://raw.githubusercontent.com/Flowseal/tg-ws-proxy/main/.github/cfproxy-domains.txt",
        "https://cdn.jsdelivr.net/gh/Flowseal/tg-ws-proxy@main/.github/cfproxy-domains.txt",
        "https://raw.githack.com/Flowseal/tg-ws-proxy/main/.github/cfproxy-domains.txt",
    )

    /**
     * @return decoded domain list, or null when every mirror failed or returned
     *         fewer than [MIN_DOMAINS] valid entries.
     */
    fun fetch(timeoutMs: Int = 5_000): List<String>? {
        for (source in SOURCES) {
            val text = download(source, timeoutMs) ?: continue
            val domains = CfDomains.parse(text)
            if (domains.size >= MIN_DOMAINS) return domains
        }
        return null
    }

    private fun download(url: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                requestMethod = "GET"
                setRequestProperty("User-Agent", "SkipNetMobile/${BuildInfo.VERSION}")
                setRequestProperty("Accept", "text/plain")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            // Redirects must never downgrade the list fetch to cleartext.
            if (!conn.url.protocol.equals("https", ignoreCase = true)) return null
            val reader = conn.inputStream.bufferedReader(Charsets.UTF_8)
            val body = StringBuilder()
            val chunk = CharArray(8192)
            while (true) {
                val read = reader.read(chunk)
                if (read < 0) break
                body.append(chunk, 0, read)
                if (body.length > MAX_BODY_CHARS) return null
            }
            body.toString()
        } catch (_: Throwable) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    private const val MIN_DOMAINS = 3
    private const val MAX_BODY_CHARS = 256 * 1024
}

/** Kept in core so the updater can send a meaningful User-Agent without Android. */
internal object BuildInfo {
    const val VERSION = "1.0.0"
}
