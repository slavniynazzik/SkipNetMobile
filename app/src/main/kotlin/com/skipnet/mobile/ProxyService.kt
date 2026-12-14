package com.skipnet.mobile

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.skipnet.mobile.core.StatsSnapshot
import java.util.Locale

class ProxyService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var foregroundStarted = false

    private val statsTicker = object : Runnable {
        override fun run() {
            if (!ProxyController.isRunning()) return
            publishRunning()
            handler.postDelayed(this, STATS_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopEverything()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> restartProxy()
            ACTION_START, null -> startProxyAndPublish()
            ACTION_REFRESH -> {
                if (ProxyController.isRunning()) {
                    publishRunning()
                    scheduleStats()
                } else {
                    stopEverything()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(statsTicker)
        ProxyController.stopProxy()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startProxyAndPublish() {
        startForegroundCompat(buildNotification("Запуск прокси…", false, StatsSnapshot()))
        if (ProxyController.startProxy()) {
            publishRunning()
            scheduleStats()
        } else {
            stopEverything()
        }
    }

    private fun restartProxy() {
        handler.removeCallbacks(statsTicker)
        startForegroundCompat(buildNotification("Перезапуск…", false, StatsSnapshot()))
        ProxyController.stopProxy()
        if (ProxyController.startProxy()) {
            publishRunning()
            scheduleStats()
        } else {
            stopEverything()
        }
    }

    private fun publishRunning() {
        val config = ProxyController.currentConfig()
        val stats = ProxyController.currentStats()
        startForegroundCompat(buildNotification("Работает · ${config.endpoint()}", true, stats))
    }

    private fun scheduleStats() {
        handler.removeCallbacks(statsTicker)
        handler.postDelayed(statsTicker, STATS_INTERVAL_MS)
    }

    private fun stopEverything() {
        handler.removeCallbacks(statsTicker)
        ProxyController.stopProxy()
        foregroundStarted = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (!foregroundStarted) {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            foregroundStarted = true
        } else {
            // Updating an existing notification needs POST_NOTIFICATIONS on 33+.
            // If the user denied it, the foreground-service notification stays
            // in the system task manager but cannot be refreshed in the shade.
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            try {
                NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification)
            } catch (_: SecurityException) {
            }
        }
    }

    private fun buildNotification(
        text: String,
        running: Boolean,
        stats: StatsSnapshot,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ProxyService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val restartIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, ProxyService::class.java).setAction(ACTION_RESTART),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_skipnet)
            .setContentTitle("SkipNetMobile")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(running)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (running) {
            val config = ProxyController.currentConfig()
            val details = buildString {
                appendLine("Telegram-прокси работает.")
                appendLine("Адрес: ${config.endpoint()}")
                appendLine(
                    "Соединения: активных ${stats.activeConnections} · всего ${stats.totalConnections}",
                )
                appendLine(
                    "Трафик: принято ${humanBytes(stats.bytesUp)} · отдано ${humanBytes(stats.bytesDown)}",
                )
                append("DPI-VPN работает независимо.")
            }
            val statsLine = "Принято ${humanBytes(stats.bytesUp)} · Отдано ${humanBytes(stats.bytesDown)}"
            builder.setSubText(statsLine)
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(details))
            builder.addAction(0, "Перезапустить", restartIntent)
            builder.addAction(0, "Остановить", stopIntent)
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }
        return builder.build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "SkipNetMobile",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Локальный MTProto прокси"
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
        const val ACTION_START = "com.skipnet.mobile.action.START"
        const val ACTION_STOP = "com.skipnet.mobile.action.STOP"
        const val ACTION_RESTART = "com.skipnet.mobile.action.RESTART"
        const val ACTION_REFRESH = "com.skipnet.mobile.action.REFRESH"
        private const val CHANNEL_ID = "skipnet_proxy"
        private const val NOTIFICATION_ID = 1443
        private const val STATS_INTERVAL_MS = 2_000L
    }
}
