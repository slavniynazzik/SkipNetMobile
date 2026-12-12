package com.skipnet.mobile.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ProxyEngine(
    private val config: ProxyConfig,
    private val log: ProxyLog,
    private val listener: Listener,
) {
    interface Listener {
        fun onState(status: EngineStatus)
    }

    private val stats = ProxyStats()
    private val running = AtomicBoolean(false)
    private val sessions: MutableSet<Session> = Collections.synchronizedSet(HashSet())
    @Volatile private var executor = newExecutor()
    private val secrets: List<ByteArray> = listOf(config.secretBytes())
    @Volatile private var lastBadHandshakeLogAt = 0L
    private val connector = UpstreamConnector(config, log, stats)

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptThread: Thread? = null

    private fun newExecutor() = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "skipnet-client").apply { isDaemon = true }
    }

    fun start(): Boolean {
        if (!running.compareAndSet(false, true)) return true
        if (executor.isShutdown) {
            // Allow a stopped engine instance to be started again.
            executor = newExecutor()
        }
        listener.onState(EngineStatus(EngineState.STARTING, "Запуск прокси…"))
        return try {
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress(config.host, config.port), 64)
            serverSocket = server
            acceptThread = Thread({ acceptLoop(server) }, "skipnet-accept").apply {
                isDaemon = true
                start()
            }
            listener.onState(EngineStatus(EngineState.RUNNING, "Прокси работает на ${config.endpoint()}"))
            log.info("SkipNetMobile запущен: ${config.endpoint()}")
            log.info("Ссылка: ${config.telegramLinkMasked()}")
            log.info("DC: ${config.dcRedirects.entries.joinToString { "DC${it.key}=${it.value}" }}")
            log.info("CF fallback: ${if (config.fallbackCf) "вкл (${config.cfDomains.size} доменов)" else "выкл"}, " +
                "CF worker: ${if (config.cfWorkerDomains.isEmpty()) "выкл" else "вкл (${config.cfWorkerDomains.size})"}, " +
                "TCP fallback: ${if (config.fallbackTcp) "вкл" else "выкл"}")
            log.info("WS pool: ${if (config.poolSize > 0) "вкл (${config.poolSize} на DC/media)" else "выкл"}")
            connector.warmup()
            true
        } catch (t: Throwable) {
            running.set(false)
            closeServer()
            connector.close()
            listener.onState(EngineStatus(EngineState.ERROR, "Не удалось запустить: ${t.message ?: t.javaClass.simpleName}"))
            log.error("Ошибка запуска: ${t.message ?: t.javaClass.simpleName}")
            false
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) {
            listener.onState(EngineStatus(EngineState.STOPPED, "Прокси остановлен"))
            return
        }
        closeServer()
        for (session in sessions.toList()) {
            session.close()
        }
        sessions.clear()
        connector.close()
        executor.shutdownNow()
        // Do not block the caller (often the Android main thread) waiting for
        // connections stuck in the handshake phase; wait on a daemon thread.
        val stopping = executor
        Thread({
            try {
                stopping.awaitTermination(2, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }, "skipnet-stop").apply { isDaemon = true }.start()
        listener.onState(EngineStatus(EngineState.STOPPED, "Прокси остановлен"))
        log.info("SkipNetMobile остановлен")
    }

    fun statsSnapshot(): StatsSnapshot = stats.snapshot()

    /**
     * Applies a refreshed Cloudflare domain list to new connections without
     * tearing down live bridges.
     */
    fun updateCfDomains(domains: List<String>) {
        connector.updateCfDomains(domains)
        log.info("CF-домены обновлены: ${connector.domainCount()} шт.")
    }

    private fun closeServer() {
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
    }

    private fun acceptLoop(server: ServerSocket) {
        while (running.get()) {
            try {
                val socket = server.accept()
                if (!running.get()) {
                    socket.close()
                    break
                }
                try {
                    executor.execute { handleClient(socket) }
                } catch (_: RejectedExecutionException) {
                    // Shutdown raced with accept(): do not leak the socket.
                    try {
                        socket.close()
                    } catch (_: Exception) {
                    }
                }
            } catch (t: Throwable) {
                if (!running.get()) break
                log.warn("accept: ${t.message ?: t.javaClass.simpleName}")
                try {
                    Thread.sleep(750)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    break
                }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        val label = try {
            "${socket.inetAddress.hostAddress}:${socket.port}"
        } catch (_: Exception) {
            "client"
        }
        var session: Session? = null
        stats.connectionOpened()
        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 15_000
            val input = BufferedInputStream(socket.getInputStream())
            val handshake = readExact(input, MtProtoConstants.HANDSHAKE_LEN)
            if (handshake[0] == 0x16.toByte()) {
                stats.badHandshake()
                log.warn("[$label] FakeTLS ClientHello получен, но FakeTLS в этой сборке не включён. Используйте dd-ссылку.")
                return
            }

            val matched = MtProtoCrypto.parseHandshake(handshake, secrets)
            if (matched == null) {
                stats.badHandshake()
                // Telegram retries a stale link in a tight loop; do not flood the log.
                val now = System.currentTimeMillis()
                if (now - lastBadHandshakeLogAt >= 2_000) {
                    lastBadHandshakeLogAt = now
                    log.warn("[$label] Неверный секрет или MTProto handshake — обновите прокси в Telegram (повторы подавлены)")
                }
                return
            }
            val parsed = matched.first
            val activeSecret = matched.second

            val mediaTag = if (parsed.isMedia) " media" else ""
            val testTag = if (parsed.isTestDc) " test" else ""
            log.info("[$label] DC${parsed.dc}$mediaTag$testTag handshake ok")

            val dcIdx = if (parsed.isMedia) -parsed.dc else parsed.dc
            val relayInit = MtProtoCrypto.generateRelayInit(parsed.protoTag, dcIdx)
            val ctx = MtProtoCrypto.buildContext(parsed, activeSecret, relayInit)

            val upstream = connector.connect(parsed.dc, parsed.isMedia, parsed.isTestDc)
            if (upstream == null) {
                log.warn("[$label] DC${parsed.dc} нет доступного upstream")
                return
            }

            session = Session(socket, upstream)
            sessions.add(session)
            when (upstream.kind) {
                UpstreamKind.WS_DIRECT -> stats.ws()
                UpstreamKind.WS_CF -> {
                    stats.ws()
                    stats.cf()
                }
                UpstreamKind.WS_WORKER -> {
                    stats.ws()
                    stats.cf()
                }
                UpstreamKind.TCP_FALLBACK -> stats.tcpFallback()
            }

            upstream.send(relayInit)
            socket.soTimeout = 0
            runBridge(socket, input, upstream, ctx, parsed.protoInt, label, parsed.dc, parsed.isMedia)
        } catch (t: EOFException) {
            log.debug("[$label] клиент закрыл соединение до handshake")
        } catch (t: SocketTimeoutException) {
            stats.badHandshake()
            log.warn("[$label] таймаут MTProto handshake")
        } catch (t: SocketException) {
            log.debug("[$label] socket: ${t.message}")
        } catch (t: Throwable) {
            log.error("[$label] ${t.message ?: t.javaClass.simpleName}")
        } finally {
            session?.close()
            session?.let { sessions.remove(it) }
            try {
                socket.close()
            } catch (_: Exception) {
            }
            stats.connectionClosed()
        }
    }

    private fun runBridge(
        socket: Socket,
        clientInput: InputStream,
        upstream: Upstream,
        ctx: CryptoCtx,
        protoInt: Int,
        label: String,
        dc: Int,
        isMedia: Boolean,
    ) {
        val splitter = MsgSplitter(protoInt)
        val closed = AtomicBoolean(false)
        val clientOutput = BufferedOutputStream(socket.getOutputStream())

        val upstreamToClient = {
            try {
                while (!closed.get()) {
                    val data = upstream.recv() ?: break
                    if (data.isEmpty()) continue
                    stats.addDown(data.size.toLong())
                    val plain = ctx.relayDecrypt.process(data)
                    val out = ctx.clientEncrypt.process(plain)
                    clientOutput.write(out)
                    clientOutput.flush()
                }
            } catch (t: Throwable) {
                if (!closed.get()) log.debug("[$label] upstream->client: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                closed.set(true)
                upstream.close()
            }
        }

        val readerThread = Thread({
            try {
                val buf = ByteArray(64 * 1024)
                while (!closed.get()) {
                    val n = clientInput.read(buf)
                    if (n < 0) break
                    if (n == 0) continue
                    stats.addUp(n.toLong())
                    val chunk = buf.copyOf(n)
                    val plain = ctx.clientDecrypt.process(chunk)
                    val cipher = ctx.relayEncrypt.process(plain)
                    val parts = splitter.split(cipher, plain)
                    if (parts.isNotEmpty()) upstream.sendBatch(parts)
                }
                val tail = splitter.flush()
                if (tail.isNotEmpty() && !closed.get()) upstream.sendBatch(tail)
            } catch (t: Throwable) {
                if (!closed.get()) log.debug("[$label] client->upstream: ${t.message ?: t.javaClass.simpleName}")
            } finally {
                closed.set(true)
                upstream.close()
            }
        }, "skipnet-up-$label").apply {
            isDaemon = true
            start()
        }

        log.info("[$label] DC$dc${if (isMedia) "m" else ""} bridge -> ${upstream.kind}")
        upstreamToClient()
        closed.set(true)
        try {
            clientInput.close()
        } catch (_: Exception) {
        }
        try {
            socket.close()
        } catch (_: Exception) {
        }
        readerThread.interrupt()
        try {
            readerThread.join(1_000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count) {
            val read = input.read(out, offset, count - offset)
            if (read < 0) throw EOFException("client closed")
            offset += read
        }
        return out
    }

    private class Session(
        private val socket: Socket,
        private val upstream: Upstream,
    ) : Closeable {
        override fun close() {
            try {
                upstream.close()
            } catch (_: Exception) {
            }
            try {
                socket.close()
            } catch (_: Exception) {
            }
        }
    }
}
