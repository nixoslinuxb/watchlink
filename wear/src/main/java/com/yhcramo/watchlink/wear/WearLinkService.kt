package com.yhcramo.watchlink.wear

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.yhcramo.watchlink.R

/**
 * Keeps the watch side of [WearLink] alive in the background: a foreground service
 * holding the Bluetooth RFCOMM socket to the phone, so pings, call states, mirrored
 * notifications and "find my watch" reach the watch even when its UI is closed.
 * This replaces the Play-services-bound `WearableListenerService`.
 */
class WearLinkService : Service() {

    private var foregroundStarted = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ensureForeground()
        WearLink.start(this)
        SleepTracker.start(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        WearLink.start(this)
        return START_STICKY
    }

    private fun ensureForeground() {
        if (foregroundStarted) return
        // connectedDevice needs BLUETOOTH_CONNECT granted before startForeground;
        // WearLinkService.start() avoids startForegroundService until it is.
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        try {
            startForeground(
                NOTIF_ID,
                buildNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                } else {
                    0
                },
            )
            foregroundStarted = true
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed: ${e.message}")
        }
    }

    override fun onDestroy() {
        SleepTracker.stop()
        WearLink.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification() =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Watch Link")
            .setContentText("Phone link active")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOngoing(true)
            .build()

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Phone link", NotificationManager.IMPORTANCE_MIN)
                .apply {
                    description = "Keeps the link between Watch Link and the phone alive"
                    setShowBadge(false)
                },
        )
    }

    companion object {
        private const val TAG = "WearLinkService"
        private const val CHANNEL = "watchlink_link"
        private const val NOTIF_ID = 41

        /** Starts (or re-delivers to) the foreground link service; safe to call anywhere. */
        fun start(context: Context) {
            val app = context.applicationContext
            val granted = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                // Can't become a foreground service yet; still allow an in-process
                // connection attempt while the app is open.
                WearLink.start(app)
                return
            }
            runCatching {
                ContextCompat.startForegroundService(
                    app,
                    Intent(app, WearLinkService::class.java),
                )
            }.onFailure { Log.w(TAG, "could not start link service: ${it.message}") }
        }
    }
}
