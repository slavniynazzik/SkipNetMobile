package com.skipnet.mobile

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.skipnet.mobile.core.StatsSnapshot
import com.skipnet.mobile.dpi.DpiVpnService
import java.util.Locale

/**
 * One foreground-service notification shared by [ProxyService] and
 * [DpiVpnService].
 *
 * Android requires every foreground service to own a notification, but both
 * engines are part of the same user-facing "SkipNet is on" state. They publish
 * into the same id, so the shade always shows a single SkipNet entry that
 * reflects whichever modes are currently active.
 *
 * Stopping one engine must not remove the shared notification, therefore the
 * services detach from foreground before this object republishes the state for
 * the engine that is still running.
 */
object ServiceNotifications {
    const val NOTIFICATION_ID = 1443
    const val CHANNEL_ID = "skipnet_service"
    private const val LEGACY_PROXY_CHANNEL = "skipnet_proxy"
    private const val LEGACY_DPI_CHANNEL = "skipnet_dpi"

    data class TelegramState(
        val running: Boolean,
        val stats: StatsSnapshot,
    )

    data class DpiState(
        val running: Boolean,
        val txBytes: Long,
        val rxBytes: Long,
    )

    private val lock = Any()
    private var telegram: TelegramState? = null
    private var dpi: DpiState? = null
    private var channelReady = false

    fun ensureChannel(context: Context) {
        synchronized(lock) {
            if (channelReady) return
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "SkipNetMobile",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Работа Telegram-прокси и DPI-VPN"
                    setShowBadge(false)
                },
            )
            // Older builds used one channel per mode. Remove them so settings
            // do not keep listing channels that no longer receive anything.
            manager.deleteNotificationChannel(LEGACY_PROXY_CHANNEL)
            manager.deleteNotificationChannel(LEGACY_DPI_CHANNEL)
            channelReady = true
        }
    }

    fun setTelegram(state: TelegramState?) {
        synchronized(lock) { telegram = state }
    }

    fun setDpi(state: DpiState?) {
        synchronized(lock) { dpi = state }
    }

    fun publish(context: Context) {
        val hasModes = synchronized(lock) { telegram != null || dpi != null }
        if (!hasModes) {
            try {
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            } catch (_: SecurityException) {
            }
            return
        }
        if (!canPost(context)) return
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, build(context))
        } catch (_: SecurityException) {
        }
    }

    fun build(context: Context): Notification {
        val (tg, dpiState) = synchronized(lock) { telegram to dpi }
        val openIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val tgRunning = tg?.running == true
        val dpiRunning = dpiState?.running == true
        val bothRunning = tgRunning && dpiRunning
        val text = when {
            bothRunning -> "Telegram и DPI-VPN работают"
            tgRunning -> "Telegram-прокси работает"
            dpiRunning -> "DPI-VPN работает"
            tg != null && dpiState != null -> "Запуск Telegram и DPI-VPN…"
            tg != null -> "Запуск Telegram-прокси…"
            dpiState != null -> "Запуск DPI-VPN…"
            else -> "SkipNetMobile"
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_skipnet)
            .setContentTitle("SkipNetMobile")
            .setContentText(text)
            .setContentIntent(openIntent)
            .setOngoing(tgRunning || dpiRunning)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (tgRunning || dpiRunning) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(details(tg, dpiState)))
        } else {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }

        if (tgRunning) {
            val stop = PendingIntent.getService(
                context,
                1,
                Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            if (bothRunning) {
                builder.addAction(0, "Стоп Telegram", stop)
            } else {
                val restart = PendingIntent.getService(
                    context,
                    2,
                    Intent(context, ProxyService::class.java).setAction(ProxyService.ACTION_RESTART),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                builder.addAction(0, "Перезапустить", restart)
                builder.addAction(0, "Остановить", stop)
            }
        }
        if (dpiRunning) {
            val stop = PendingIntent.getService(
                context,
                11,
                Intent(context, DpiVpnService::class.java).setAction(DpiVpnService.ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            if (bothRunning) {
                builder.addAction(0, "Стоп DPI-VPN", stop)
            } else {
                val restart = PendingIntent.getService(
                    context,
                    12,
                    Intent(context, DpiVpnService::class.java).setAction(DpiVpnService.ACTION_RESTART),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                builder.addAction(0, "Перезапустить", restart)
                builder.addAction(0, "Остановить", stop)
            }
        }
        return builder.build()
    }

    private fun details(tg: TelegramState?, dpiState: DpiState?): String = buildString {
        if (tg != null) {
            appendLine(if (tg.running) "Telegram-прокси работает." else "Telegram-прокси запускается…")
            if (tg.running) {
                appendLine("↑ ${humanBytes(tg.stats.bytesUp)} · ↓ ${humanBytes(tg.stats.bytesDown)}")
            }
        }
        if (dpiState != null) {
            if (tg != null) appendLine()
            appendLine(if (dpiState.running) "DPI-VPN работает." else "DPI-VPN запускается…")
            if (dpiState.running) {
                append("↑ ${humanBytes(dpiState.txBytes)} · ↓ ${humanBytes(dpiState.rxBytes)}")
            }
        }
    }.trimEnd()

    private fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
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
}
