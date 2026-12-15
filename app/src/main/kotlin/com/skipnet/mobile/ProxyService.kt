package com.skipnet.mobile

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.skipnet.mobile.core.StatsSnapshot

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
        ServiceNotifications.ensureChannel(this)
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
        ServiceNotifications.setTelegram(null)
        ServiceNotifications.publish(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startProxyAndPublish() {
        publishState(startingState())
        if (ProxyController.startProxy()) {
            publishRunning()
            scheduleStats()
        } else {
            stopEverything()
        }
    }

    private fun restartProxy() {
        handler.removeCallbacks(statsTicker)
        publishState(startingState())
        ProxyController.stopProxy()
        if (ProxyController.startProxy()) {
            publishRunning()
            scheduleStats()
        } else {
            stopEverything()
        }
    }

    private fun startingState() = ServiceNotifications.TelegramState(
        running = false,
        stats = StatsSnapshot(),
    )

    private fun publishRunning() {
        publishState(
            ServiceNotifications.TelegramState(
                running = true,
                stats = ProxyController.currentStats(),
            ),
        )
    }

    private fun publishState(state: ServiceNotifications.TelegramState) {
        ServiceNotifications.setTelegram(state)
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

    private fun scheduleStats() {
        handler.removeCallbacks(statsTicker)
        handler.postDelayed(statsTicker, STATS_INTERVAL_MS)
    }

    private fun stopEverything() {
        handler.removeCallbacks(statsTicker)
        ProxyController.stopProxy()
        ServiceNotifications.setTelegram(null)
        if (foregroundStarted) {
            // Detach instead of remove: the DPI-VPN service may still be
            // showing the same shared notification.
            stopForeground(STOP_FOREGROUND_DETACH)
            foregroundStarted = false
        }
        ServiceNotifications.publish(this)
        stopSelf()
    }

    companion object {
        const val ACTION_START = "com.skipnet.mobile.action.START"
        const val ACTION_STOP = "com.skipnet.mobile.action.STOP"
        const val ACTION_RESTART = "com.skipnet.mobile.action.RESTART"
        const val ACTION_REFRESH = "com.skipnet.mobile.action.REFRESH"
        private const val STATS_INTERVAL_MS = 2_000L
    }
}
