package com.skipnet.mobile.dpi

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.skipnet.mobile.MainActivity
import com.skipnet.mobile.R
import com.skipnet.mobile.core.EngineState
import com.skipnet.mobile.core.LogLevel
import com.skipnet.mobile.core.dpi.DpiStatsSnapshot
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Locale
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
            refreshNotification()
            handler.postDelayed(this, STATS_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        DpiController.init(this)
        createChannel()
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
                if (tun != null) refreshNotification()
                return START_STICKY
            }
            ACTION_START, null -> {
                // startForegroundService() must reach startForeground() quickly,
                // before the single worker thread picks up the heavy work.
                startForegroundCompat(buildNotification("Запуск DPI-VPN…", running = false))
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
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    private fun startTunnel() {
        if (destroyed) return
        if (tun != null || starting) return
        starting = true

        startForegroundCompat(buildNotification("Запуск DPI-VPN…", running = false))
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
            refreshNotification()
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
        foregroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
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
        foregroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (stopService) {
            NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID)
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

    private fun refreshNotification() {
        if (tun == null) return
        publishNotification(buildNotification("DPI-VPN работает", running = true))
    }

    private fun publishNotification(notification: Notification) {
        startForegroundCompat(notification)
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        try {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (!foregroundStarted) {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        }
    }

    private fun buildNotification(text: String, running: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, DpiVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val restartIntent = PendingIntent.getService(
            this,
            12,
            Intent(this, DpiVpnService::class.java).setAction(ACTION_RESTART),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_skipnet)
            .setContentTitle("SkipNetMobile · DPI-VPN")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(running)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (running) {
            val profile = DpiController.preset().title
            val details = buildString {
                appendLine("DPI-VPN работает для всех приложений.")
                appendLine("Профиль: $profile")
                if (activePort > 0) appendLine("Туннель: $TUN_IPV4/$TUN_PREFIX · порт $activePort")
                appendLine(
                    "Трафик: ↑ ${humanBytes(lastStats.txBytes)} · ↓ ${humanBytes(lastStats.rxBytes)}",
                )
                appendLine("Пакеты: TX ${lastStats.txPackets} · RX ${lastStats.rxPackets}")
                append("Telegram-прокси работает независимо.")
            }
            builder.setSubText(
                "↑ ${humanBytes(lastStats.txBytes)} · ↓ ${humanBytes(lastStats.rxBytes)}"
            )
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(details))
            builder.addAction(0, "Перезапустить", restartIntent)
            builder.addAction(0, "Остановить", stopIntent)
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        return builder.build()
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

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "SkipNetMobile DPI-VPN",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Локальный обход DPI для всех приложений"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun humanBytes(n: Long): String {
        if (n < 1024) return "$n B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = n.toDouble()
        var index = -1
        while (value >= 1024 && index < units.lastIndex) {
            value /= 1024
            index++
        }
        return String.format(Locale.US, "%.1f %s", value, units[index])
    }

    companion object {
        const val ACTION_START = "com.skipnet.mobile.dpi.action.START"
        const val ACTION_STOP = "com.skipnet.mobile.dpi.action.STOP"
        const val ACTION_RESTART = "com.skipnet.mobile.dpi.action.RESTART"
        const val ACTION_REFRESH = "com.skipnet.mobile.dpi.action.REFRESH"

        private const val CHANNEL_ID = "skipnet_dpi"
        private const val NOTIFICATION_ID = 1444
        private const val PORT_ATTEMPTS = 3
        private const val STATS_INTERVAL_MS = 2_000L

        private const val MTU = 8500
        private const val TUN_IPV4 = "198.18.0.1"
        private const val TUN_IPV6 = "fc00::1"
        private const val TUN_PREFIX = 15
        private const val DNS_IPV4 = "198.18.0.2"
    }
}
