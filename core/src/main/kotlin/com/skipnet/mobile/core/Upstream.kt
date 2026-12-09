package com.skipnet.mobile.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

internal interface Upstream : Closeable {
    val kind: UpstreamKind
    fun send(data: ByteArray)
    fun sendBatch(parts: List<ByteArray>)
    fun recv(): ByteArray?
}

internal enum class UpstreamKind {
    WS_DIRECT,
    WS_CF,
    WS_WORKER,
    TCP_FALLBACK,
}

internal class WsUpstream(
    private val ws: RawWebSocket,
    override val kind: UpstreamKind,
) : Upstream {
    override fun send(data: ByteArray) = ws.send(data)

    override fun sendBatch(parts: List<ByteArray>) = ws.sendBatch(parts)

    override fun recv(): ByteArray? = ws.recv()

    override fun close() = ws.close()
}

internal class TcpUpstream(private val socket: Socket) : Upstream {
    private val input = BufferedInputStream(socket.getInputStream())
    private val output = BufferedOutputStream(socket.getOutputStream())

    override val kind: UpstreamKind = UpstreamKind.TCP_FALLBACK

    override fun send(data: ByteArray) {
        output.write(data)
        output.flush()
    }

    override fun sendBatch(parts: List<ByteArray>) {
        for (part in parts) output.write(part)
        output.flush()
    }

    override fun recv(): ByteArray? {
        val buf = ByteArray(64 * 1024)
        val read = input.read(buf)
        if (read < 0) return null
        if (read == 0) return ByteArray(0)
        return buf.copyOf(read)
    }

    override fun close() {
        try {
            output.flush()
        } catch (_: Exception) {
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
    }

    companion object {
        fun connect(host: String, port: Int, timeoutMs: Int): TcpUpstream {
            val socket = Socket()
            socket.tcpNoDelay = true
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                socket.soTimeout = 0
                return TcpUpstream(socket)
            } catch (t: Throwable) {
                try {
                    socket.close()
                } catch (_: Exception) {
                }
                throw t
            }
        }
    }
}

internal class UpstreamConnector(
    private val config: ProxyConfig,
    private val log: ProxyLog,
) {
    /** After a failed direct attempt, skip the (blocked) direct route for a while. */
    @Volatile private var fallbackUntil = 0L

    /** Remember the last working Cloudflare base so later connections go straight there. */
    @Volatile private var goodCfBase: String? = null

    /**
     * Some carriers drop TLS to Cloudflare entirely (all ports) while still
     * allowing plain WebSocket on port 80. Remember that for a while so we stop
     * wasting 6s per TLS probe.
     */
    @Volatile private var cfTlsBlockedUntil = 0L

    /** Success counters used to prefer the transport that actually works. */
    private val cfTlsSuccess = AtomicInteger()
    private val cfPlainSuccess = AtomicInteger()

    /** Live CF domain list; can be replaced at runtime after a GitHub refresh. */
    @Volatile private var cfDomains: List<String> = config.cfDomains

    /** User-provided Cloudflare Worker domains (`*.workers.dev` or custom). */
    @Volatile private var workerDomains: List<String> = config.cfWorkerDomains

    /** Remember which worker actually works so later connections skip the rest. */
    @Volatile private var goodWorker: String? = null

    /** Back off from a misconfigured/unreachable worker instead of stalling every client. */
    @Volatile private var workerBlockedUntil = 0L

    fun updateCfDomains(domains: List<String>) {
        val cleaned = domains
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
        if (cleaned.isNotEmpty()) cfDomains = cleaned
    }

    fun domainCount(): Int = cfDomains.size

    fun connect(dc: Int, isMedia: Boolean, isTestDc: Boolean): Upstream? {
        val targetIp = config.dcRedirects[dc]
        val path = if (isTestDc) "/apiws_test" else "/apiws"
        val suffix = if (isMedia) " media" else ""
        val now = System.currentTimeMillis()

        if (targetIp != null && now >= fallbackUntil) {
            val domains = wsDomains(dc, isMedia)
            val directTimeout = minOf(config.connectTimeoutMs, 4_000)
            for (domain in domains) {
                // Mirror upstream: try a normal SNI first, then domain fronting.
                val normal = tryWs(targetIp, domain, domain, path, timeoutMs = directTimeout)
                if (normal != null) {
                    fallbackUntil = 0
                    return normal
                }
                val fronted = tryWs(targetIp, domain, "sprinthost.ru", path, timeoutMs = directTimeout)
                if (fronted != null) {
                    fallbackUntil = 0
                    return fronted
                }
            }
            // Direct route is blocked; skip it for a while so clients are not stalled.
            fallbackUntil = now + 120_000
            log.info("DC$dc$suffix: прямой WS недоступен, перехожу на fallback")
        }

        // Cloudflare Worker fallback (upstream `--cfproxy-worker-domain`).
        // A worker relays to the real DC IP from Cloudflare's network, so it
        // works even when the carrier blocks both Telegram and the public CF
        // proxy domains. It is the preferred fallback when configured.
        if (workerDomains.isNotEmpty() && now >= workerBlockedUntil) {
            val workerIp = if (isTestDc) {
                DC_TEST_IPS[dc] ?: config.dcRedirects[dc]
            } else {
                ProxyConfig.DC_DEFAULT_IPS[dc] ?: config.dcRedirects[dc]
            }
            if (workerIp != null) {
                val ws = tryCfWorker(dc, workerIp)
                if (ws != null) {
                    fallbackUntil = System.currentTimeMillis() + 120_000
                    return ws
                }
            }
        }

        if (config.fallbackCf && !isTestDc) {
            val bases = cfDomains.filter { it.isNotBlank() }
            val preferred = goodCfBase
            val ordered = if (preferred != null && preferred in bases) {
                listOf(preferred) + (bases - preferred).shuffled()
            } else {
                bases.shuffled()
            }
            val now2 = System.currentTimeMillis()
            val deadline = now2 + CF_TOTAL_BUDGET_MS
            // Mirror upstream: prefer whichever transport (TLS or plain) has
            // been succeeding, and stop retrying a mode known to be blocked.
            val preferPlain = cfPlainSuccess.get() > cfTlsSuccess.get()
            val tlsBlocked = now2 < cfTlsBlockedUntil

            // Phase 1: proper TLS (wss://) when it is still viable.
            if (!preferPlain && !tlsBlocked) {
                val secureDeadline = minOf(deadline, now2 + CF_SECURE_BUDGET_MS)
                val ws = tryCfDomains(dc, path, ordered, secure = true, deadline = secureDeadline) { error ->
                    if (error is java.net.SocketTimeoutException) {
                        // TLS handshake timed out: carrier is dropping TLS to CF.
                        cfTlsBlockedUntil = System.currentTimeMillis() + 120_000
                    }
                }
                if (ws != null) {
                    fallbackUntil = System.currentTimeMillis() + 120_000
                    return ws
                }
                if (cfTlsBlockedUntil > System.currentTimeMillis()) {
                    log.info("DC$dc$suffix: TLS к Cloudflare заблокирован, перехожу на ws:// (порт 80)")
                }
            }

            // Phase 2: plain WebSocket on port 80. MTProto stays encrypted end
            // to end; only the outer WS framing is unencrypted. Upstream treats
            // this as a first-class transport (Cloudflare "Flexible" mode).
            if (System.currentTimeMillis() < deadline) {
                val ws = tryCfDomains(dc, path, ordered, secure = false, deadline = deadline, onError = null)
                if (ws != null) {
                    fallbackUntil = System.currentTimeMillis() + 120_000
                    return ws
                }
            }
            log.warn("DC$dc$suffix: CF fallback failed")
        }

        if (config.fallbackTcp) {
            val ip = if (isTestDc) DC_TEST_IPS[dc] ?: config.dcRedirects[dc] else ProxyConfig.DC_DEFAULT_IPS[dc]
            if (ip != null) {
                return try {
                    log.info("DC$dc${if (isMedia) " media" else ""}: TCP fallback to $ip:443")
                    TcpUpstream.connect(ip, 443, config.connectTimeoutMs)
                } catch (t: Throwable) {
                    log.warn("DC$dc TCP fallback failed: ${t.message ?: t.javaClass.simpleName}")
                    null
                }
            }
        }
        return null
    }

    private fun tryCfWorker(dc: Int, dstIp: String): WsUpstream? {
        val path = "/apiws?dst=$dstIp&dc=$dc"
        val preferred = goodWorker
        val bases = if (preferred != null && preferred in workerDomains) {
            listOf(preferred) + (workerDomains - preferred).shuffled()
        } else {
            workerDomains.shuffled()
        }
        val timeout = minOf(config.connectTimeoutMs, CF_WORKER_TIMEOUT_MS)
        for (domain in bases) {
            // Mirror upstream: TLS first, then plain ws:// on port 80.
            for (secure in booleanArrayOf(true, false)) {
                val ws = tryWs(
                    domain, domain, domain, path,
                    secure = secure,
                    timeoutMs = timeout,
                    kind = UpstreamKind.WS_WORKER,
                )
                if (ws != null) {
                    goodWorker = domain
                    workerBlockedUntil = 0
                    log.info("DC$dc: CF worker через ${if (secure) "wss" else "ws"}://$domain")
                    return ws
                }
            }
        }
        workerBlockedUntil = System.currentTimeMillis() + CF_WORKER_COOLDOWN_MS
        log.warn("DC$dc: CF worker недоступен")
        return null
    }

    private fun tryCfDomains(
        dc: Int,
        path: String,
        bases: List<String>,
        secure: Boolean,
        deadline: Long,
        onError: ((Throwable) -> Unit)?,
    ): WsUpstream? {
        val edgeTimeout = minOf(config.connectTimeoutMs, CF_EDGE_TIMEOUT_MS)
        var attempted = 0
        var timeouts = 0
        for (base in bases) {
            if (attempted >= MAX_CF_ATTEMPTS || System.currentTimeMillis() >= deadline) break
            attempted++
            val host = "kws$dc.$base"
            // Escalating timeout mirroring upstream (3s, 3s, 5s, 5s, 10s…)
            val attemptTimeout = minOf(edgeTimeout, CF_CONNECT_TIMEOUTS[minOf(timeouts, CF_CONNECT_TIMEOUTS.size - 1)])

            // 1) Direct to a known Cloudflare edge IP with Host = kws host.
            //    This bypasses carrier DNS *and* DoH entirely.
            for (ip in CF_EDGE_IPS) {
                if (System.currentTimeMillis() >= deadline) break
                val ws = tryWs(
                    ip, host, host, path,
                    secure = secure,
                    timeoutMs = attemptTimeout,
                    kind = UpstreamKind.WS_CF,
                    onError = { error ->
                        if (error is java.net.SocketTimeoutException) timeouts++
                        onError?.invoke(error)
                    },
                )
                if (ws != null) {
                    if (secure) cfTlsSuccess.incrementAndGet() else cfPlainSuccess.incrementAndGet()
                    goodCfBase = base
                    log.info("DC$dc: CF fallback via ${if (secure) "wss" else "ws"}://$host ($ip)")
                    return ws
                }
            }

            // 2) Resolve the host (DoH, then system DNS) and connect normally.
            if (System.currentTimeMillis() >= deadline) break
            val ws = tryWs(
                host, host, host, path,
                secure = secure,
                timeoutMs = attemptTimeout,
                kind = UpstreamKind.WS_CF,
                onError = onError,
            )
            if (ws != null) {
                if (secure) cfTlsSuccess.incrementAndGet() else cfPlainSuccess.incrementAndGet()
                goodCfBase = base
                log.info("DC$dc: CF fallback via ${if (secure) "wss" else "ws"}://$host")
                return ws
            }
        }
        return null
    }

    private fun tryWs(
        host: String,
        domain: String,
        sni: String,
        path: String,
        secure: Boolean = true,
        timeoutMs: Int = config.connectTimeoutMs,
        kind: UpstreamKind = if (host == domain) UpstreamKind.WS_CF else UpstreamKind.WS_DIRECT,
        onError: ((Throwable) -> Unit)? = null,
    ): WsUpstream? {
        return try {
            val ws = RawWebSocket.connect(
                host = host,
                domain = domain,
                path = path,
                sni = sni,
                secure = secure,
                timeoutMs = timeoutMs,
            )
            WsUpstream(ws, kind)
        } catch (t: Throwable) {
            onError?.invoke(t)
            log.debug("WS connect $host / $domain (sni=$sni, secure=$secure) failed: ${t.message ?: t.javaClass.simpleName}")
            null
        }
    }

    private fun wsDomains(dc: Int, isMedia: Boolean): List<String> {
        val effectiveDc = if (dc == 203) 2 else dc
        return if (!isMedia) {
            listOf("kws$effectiveDc.web.telegram.org")
        } else {
            listOf(
                "kws$effectiveDc-1.web.telegram.org",
                "kws$effectiveDc.web.telegram.org",
            )
        }
    }

    companion object {
        private const val MAX_CF_ATTEMPTS = 8

        /** Overall time budget for Cloudflare attempts before giving up to TCP. */
        private const val CF_TOTAL_BUDGET_MS = 25_000L

        /** Short budget for wss:// before we conclude TLS to CF is blocked. */
        private const val CF_SECURE_BUDGET_MS = 8_000L

        /** Per-connection timeout for CF edge probes. */
        private const val CF_EDGE_TIMEOUT_MS = 10_000

        /** Per-connection timeout for Cloudflare Worker probes. */
        private const val CF_WORKER_TIMEOUT_MS = 10_000

        /** Do not retry a broken worker on every client for this long. */
        private const val CF_WORKER_COOLDOWN_MS = 60_000L

        /** Escalating CF connect timeouts, mirroring upstream. */
        private val CF_CONNECT_TIMEOUTS = intArrayOf(3_000, 3_000, 5_000, 5_000, 10_000)

        /**
         * Cloudflare anycast edge IPs that front the kws domains. Connecting to
         * one of these with SNI/Host = kws domain reaches the same CF fronting
         * endpoint even when carrier DNS (and DoH) are blocked.
         */
        private val CF_EDGE_IPS = listOf(
            "104.16.0.1",
            "104.21.80.254",
            "104.16.1.1",
            "172.67.155.165",
            "172.67.177.105",
            "104.21.43.90",
        )

        private val DC_TEST_IPS: Map<Int, String> = mapOf(
            1 to "149.154.175.10",
            2 to "149.154.167.40",
            3 to "149.154.175.117",
        )
    }
}
