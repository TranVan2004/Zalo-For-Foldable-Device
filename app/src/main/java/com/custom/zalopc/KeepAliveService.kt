package com.custom.zalopc

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class KeepAliveService : Service() {

    companion object {
        private const val CHANNEL_ID = "zalo_keepalive_channel"
        private const val NOTIF_ID = 101

        const val ACTION_ZOOM_OUT = "com.custom.zalopc.ACTION_ZOOM_OUT"
        const val ACTION_ZOOM_IN = "com.custom.zalopc.ACTION_ZOOM_IN"
        const val ACTION_RELOAD = "com.custom.zalopc.ACTION_RELOAD"
    }

    override fun onCreate() {
        super.onCreate()
        createServiceChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WebViewManager.getOrCreateWebView(applicationContext)

        when (intent?.action) {
            ACTION_ZOOM_OUT -> {
                WebViewManager.applyZoom(WebViewManager.currentZoomPercent - 10)
            }
            ACTION_ZOOM_IN -> {
                WebViewManager.applyZoom(WebViewManager.currentZoomPercent + 10)
            }
            ACTION_RELOAD -> {
                WebViewManager.reload()
            }
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val zoomOutPendingIntent = createActionPendingIntent(ACTION_ZOOM_OUT, 1)
        val zoomInPendingIntent = createActionPendingIntent(ACTION_ZOOM_IN, 2)
        val reloadPendingIntent = createActionPendingIntent(ACTION_RELOAD, 3)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notif_zalo)
            .setContentTitle("Zalo đang chạy ngầm")
            .setContentText("Thu phóng hiện tại: ${WebViewManager.currentZoomPercent}%")
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPendingIntent)
            .addAction(0, "A-", zoomOutPendingIntent)
            .addAction(0, "A+", zoomInPendingIntent)
            .addAction(0, "↻ Tải lại", reloadPendingIntent)
            .build()
    }

    private fun createActionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, KeepAliveService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createServiceChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Duy trì kết nối Zalo",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Giữ kết nối Zalo và điều khiển thu phóng"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
