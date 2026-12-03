package com.example.notifyrelay.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

class HttpServerService : Service() {

    private val executor: ExecutorService = Executors.newSingleThreadExecutor()

    @Volatile
    private var destroyed = false

    @Volatile
    private var httpServer: NotificationHttpServer? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForegroundCompat(buildNotification("正在启动局域网服务…"))
        startServerIfNeeded()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startServerIfNeeded()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        httpServer?.stop()
        httpServer = null
        isRunning = false
        isStarting = false
        lastError = ""
        executor.shutdownNow()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun startServerIfNeeded() {
        synchronized(this) {
            if (destroyed || isRunning || isStarting) return
            isStarting = true
            lastError = ""
        }

        try {
            executor.execute {
                try {
                    val newServer = NotificationHttpServer(NotificationStore.get(applicationContext))
                    newServer.start()
                    if (destroyed) {
                        newServer.stop()
                        return@execute
                    }
                    httpServer = newServer
                    isRunning = true
                    isStarting = false
                    lastError = ""
                    updateNotification("正在端口 ${RelayConfig.SERVER_PORT} 监听通知")
                } catch (error: Throwable) {
                    if (!destroyed) {
                        isRunning = false
                        isStarting = false
                        lastError = error.message ?: error.javaClass.simpleName
                        Log.e(TAG, "Could not start HTTP server", error)
                        updateNotification("启动失败：$lastError")
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            isStarting = false
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "通知中继服务",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "保持局域网通知共享服务运行"
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val contentIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_relay)
            .setContentTitle("通知中继")
            .setContentText(text)
            .setSubText("端口 ${RelayConfig.SERVER_PORT}")
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setColor(getColor(R.color.primary))
            .build()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(text: String) {
        try {
            val manager = getSystemService(NotificationManager::class.java)
            manager.notify(NOTIFICATION_ID, buildNotification(text))
        } catch (_: Exception) {
            // Notification permission may be denied; the service still runs.
        }
    }

    companion object {
        private const val TAG = "NotifyRelayService"
        const val CHANNEL_ID = "notify_relay_server"
        const val NOTIFICATION_ID = 1001

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isStarting: Boolean = false
            private set

        @Volatile
        var lastError: String = ""
            private set
    }
}
