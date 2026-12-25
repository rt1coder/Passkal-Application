package com.Passkalchannel

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/** Keeps the process alive while a video is being made smaller or sent, so leaving the app doesn't stop it. */
class V48UploadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!VideoQueue.busy()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("uploads", Tx48.upChannel, NotificationManager.IMPORTANCE_LOW))
        val open = packageManager.getLaunchIntentForPackage(packageName)
        val pi = if (open != null) PendingIntent.getActivity(this, 48, open, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)) else null
        @Suppress("DEPRECATION")
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "uploads") else Notification.Builder(this)
        val n = b.setContentTitle(Tx48.upTitle).setContentText(Tx48.upText).setSmallIcon(R.drawable.ic_passkal).setOngoing(true).apply { if (pi != null) setContentIntent(pi) }.build()
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(4848, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(4848, n)
        } catch (e: Throwable) {
            Watch.caught(e, "v48_UploadService.kt:fg")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try {
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= 24) stopForeground(Service.STOP_FOREGROUND_REMOVE) else stopForeground(true)
        } catch (e: Throwable) {}
        super.onDestroy()
    }

    companion object {
        fun sync(app: Context) {
            try {
                val i = Intent(app, V48UploadService::class.java)
                if (VideoQueue.busy()) {
                    if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
                } else app.stopService(i)
            } catch (e: Throwable) {
                Watch.caught(e, "v48_UploadService.kt:sync")
            }
        }
    }
}
