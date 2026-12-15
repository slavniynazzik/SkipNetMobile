package com.skipnet.mobile.dpi

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.skipnet.mobile.ServiceNotifications
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.LogLevel
import com.skipnet.mobile.core.dpi.DpiStatsSnapshot
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * System-wide DPI bypass.
 *
 * Data path: applications -> VpnService TUN -> hev-socks5-tunnel (JNI) ->
 * 127.0.0.1:<port> -> ciadpi (byedpi) -> Internet.
 *
 * The app excludes itself from the tunnel so ciadpi's upstream sockets leave
 * through the regular network instead of looping back into the TUN.
 */
class DpiVpnService : VpnService() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dpi-tunnel").apply { isDaemon = true }
    }
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var ciadpi: CiadpiProcess? = null
    @Volatile private var foregroundStarted = false
    @Volatile private var starting = false
    @Volatile private var destroyed = false
    private var lastStats = DpiStatsSnapshot()
    @Volatile private var activePort = 0

    private val statsTicker = object : Runnable {
        override fun run() {
            if (tun == null) return
            lastStats = HevTunnel.stats()
            DpiController.setStatus(
                EngineState.RUNNING,
                "DPI-VPN работает · ${DpiController.preset().title}",
            )
            publishDpiState(running = true)
            handler.postDelayed(this, STATS_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        DpiController.init(this)
        ServiceNotifications.ensureChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                worker.execute { stopTunnel() }
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                worker.execute { restartTunnel() }
                return START_STICKY
            }
            ACTION_REFRESH -> {
                if (tun != null) publishDpiState(running = true)
                return START_STICKY
            }
            ACTION_START, null -> {
                // startForegroundService() must reach startForeground() quickly,
                // before the single worker thread picks up the heavy work.
                publishDpiState(running = false)
                worker.execute { startTunnel() }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        DpiController.addLog(LogLevel.WARN, "VPN отозван системой")
        try {
            worker.execute { stopTunnel() }
        } catch (_: RejectedExecutionException) {
            Thread({ stopTunnel() }, "dpi-revoke").start()
        }
    }

    override fun onDestroy() {
        destroyed = true
        handler.removeCallbacks(statsTicker)
        worker.shutdownNow()
        try {
            worker.awaitTermination(2, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        HevTunnel.stop()
        ciadpi?.stop()
        ciadpi = null
        tun?.close()
        tun = null
        if (DpiController.isRunning()) {
            DpiController.setStatus(EngineState.STOPPED, "DPI-VPN выключен")
        }
        ServiceNotifications.setDpi(null)
        ServiceNotifications.publish(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    private fun startTunnel() {
        if (destroyed) return
        if (tun != null || starting) return
        starting = true

        publishDpiState(running = false)
        DpiController.setStatus(EngineState.STARTING, "Запуск DPI-VPN…")
        DpiController.addLog(LogLevel.INFO, "Запуск DPI-VPN")

        try {
            if (!HevTunnel.available) {
                throw IllegalStateException("Нативная библиотека недоступна для этой архитектуры")
            }

            val chosenPort = startCiadpiWithRetry()
            activePort = chosenPort
            if (destroyed) {
                ciadpi?.stop()
                ciadpi = null
                return
            }
            val config = writeConfig(chosenPort)
            val builder = Builder()
                .setSession("SkipNetMobile DPI-VPN")
                .setMtu(MTU)
                .addAddress(TUN_IPV4, TUN_PREFIX)
                .addAddress(TUN_IPV6, 64)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addDnsServer(DNS_IPV4)
                // hev-socks5-tunnel drives the TUN fd with epoll and expects
                // EAGAIN on an empty queue. A blocking fd would stall the
                // whole task reactor.
                .setBlocking(false)

            // Prevent the app's own sockets (including ciadpi) from looping
            // back into the tunnel. This is a hard invariant: fail closed.
            builder.addDisallowedApplication(packageName)

            val established = builder.establish()
                ?: throw IllegalStateException("Система не создала TUN (нет разрешения VPN)")
            if (destroyed) {
                established.close()
                return
            }
            tun = established

            if (!HevTunnel.start(config.absolutePath, established.fd)) {
                throw IllegalStateException("hev-socks5-tunnel не запустился")
            }
            // The native main loop returns immediately on a bad config; give it
            // a moment and fail loudly instead of showing a fake "running".
            Thread.sleep(250)
            if (!HevTunnel.isRunning()) {
                throw IllegalStateException("hev-socks5-tunnel завершился сразу после старта")
            }

            DpiController.setStatus(
                EngineState.RUNNING,
                "DPI-VPN работает · ${DpiController.preset().title}",
            )
            DpiController.addLog(LogLevel.INFO, "DPI-VPN запущен: 127.0.0.1:$chosenPort")
            starting = false
            scheduleStats()
            publishDpiState(running = true)
        } catch (t: Throwable) {
            if (destroyed) {
                starting = false
                return
            }
            fail(t)
        }
    }

    private fun fail(error: Throwable) {
        starting = false
        val message = error.message ?: error.javaClass.simpleName
        DpiController.addLog(LogLevel.ERROR, "DPI-VPN: $message")
        DpiController.setStatus(EngineState.ERROR, "Ошибка DPI-VPN: $message")
        handler.removeCallbacks(statsTicker)
        HevTunnel.stop()
        ciadpi?.stop()
        ciadpi = null
        tun?.close()
        tun = null
        ServiceNotifications.setDpi(null)
        if (foregroundStarted) {
            // Leave the shared notification for the Telegram proxy if it is
            // still running; publish() below then rewrites or cancels it.
            stopForeground(STOP_FOREGROUND_DETACH)
            foregroundStarted = false
        }
        ServiceNotifications.publish(this)
        stopSelf()
    }

    private fun stopTunnel(stopService: Boolean = true) {
        handler.removeCallbacks(statsTicker)
        starting = false
        val wasActive = tun != null || ciadpi != null
        HevTunnel.stop()
        ciadpi?.stop()
        ciadpi = null
        tun?.close()
        tun = null
        activePort = 0
        DpiController.setStatus(EngineState.STOPPED, "DPI-VPN выключен")
        if (wasActive) DpiController.addLog(LogLevel.INFO, "DPI-VPN остановлен")
        if (stopService) {
            ServiceNotifications.setDpi(null)
            if (foregroundStarted) {
                // Detach instead of remove: Telegram may still be running and
                // showing the same shared notification.
                stopForeground(STOP_FOREGROUND_DETACH)
                foregroundStarted = false
            }
            ServiceNotifications.publish(this)
            stopSelf()
        }
    }

    private fun restartTunnel() {
        stopTunnel(stopService = false)
        startTunnel()
    }

    private fun scheduleStats() {
        handler.removeCallbacks(statsTicker)
        handler.postDelayed(statsTicker, STATS_INTERVAL_MS)
    }

    private fun publishDpiState(running: Boolean) {
        ServiceNotifications.setDpi(
            ServiceNotifications.DpiState(
                running = running,
                txBytes = lastStats.txBytes,
                rxBytes = lastStats.rxBytes,
            ),
        )
        pushForeground()
    }

    private fun pushForeground() {
        if (!foregroundStarted) {
            val notification = ServiceNotifications.build(this)
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    ServiceNotifications.NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(ServiceNotifications.NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        } else {
            ServiceNotifications.publish(this)
        }
    }

    private fun writeConfig(port: Int): File {
        val file = File(filesDir, "hev-dpi.yml")
        val config = """
            tunnel:
              mtu: $MTU
              ipv4: $TUN_IPV4
              ipv6: '$TUN_IPV6'
              icmp: 'reply'
            socks5:
              port: $port
              address: 127.0.0.1
              udp: 'udp'
            mapdns:
              address: $DNS_IPV4
              port: 53
              network: 100.64.0.0
              netmask: 255.192.0.0
              cache-size: 10000
            misc:
              task-stack-size: 86016
              max-session-count: 0
              log-level: warn
        """.trimIndent()
        file.writeText(config + "\n")
        return file
    }

    /**
     * ciadpi binds the port only after [findFreePort] released it, so a local
     * app can win the race and make bind fail. Retry with a fresh port.
     */
    private fun startCiadpiWithRetry(): Int {
        var lastError: Throwable? = null
        repeat(PORT_ATTEMPTS) { attempt ->
            val port = findFreePort()
            val args = DpiController.buildArgs(port).getOrElse { throw it }
            DpiController.addLog(LogLevel.DEBUG, "ciadpi ${args.joinToString(" ")}")
            val process = CiadpiProcess(this) { line ->
                DpiController.addLog(LogLevel.DEBUG, "ciadpi: $line")
            }
            ciadpi = process
            try {
                process.start(args).getOrElse { throw it }
                if (process.waitForPort(port, 5_000)) return port
                lastError = IllegalStateException("ciadpi не открыл порт $port")
            } catch (t: Throwable) {
                lastError = t
            }
            process.stop()
            ciadpi = null
            if (attempt < PORT_ATTEMPTS - 1) {
                DpiController.addLog(LogLevel.WARN, "Повторный запуск ciadpi на другом порту")
            }
        }
        throw lastError ?: IllegalStateException("ciadpi не запустился")
    }

    private fun findFreePort(): Int {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { socket ->
            return socket.localPort
        }
    }

    companion object {
        const val ACTION_START = "com.skipnet.mobile.dpi.action.START"
        const val ACTION_STOP = "com.skipnet.mobile.dpi.action.STOP"
        const val ACTION_RESTART = "com.skipnet.mobile.dpi.action.RESTART"
        const val ACTION_REFRESH = "com.skipnet.mobile.dpi.action.REFRESH"

        private const val PORT_ATTEMPTS = 3
        private const val STATS_INTERVAL_MS = 2_000L

        private const val MTU = 8500
        private const val TUN_IPV4 = "198.18.0.1"
        private const val TUN_IPV6 = "fc00::1"
        private const val TUN_PREFIX = 15
        private const val DNS_IPV4 = "198.18.0.2"
    }
}
