package com.yhcramo.watchlink.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the phone's call-state listener alive so the watch learns about incoming
 * calls even when the app was not opened recently.
 */
class CallMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(
            NOTIF_ID,
            NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_call)
                .setContentTitle("Watch Link")
                .setContentText("Watch link and call forwarding active")
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setSilent(true)
                .setOngoing(true)
                .build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
        CallBridge.ensureStarted(this)
        CallBridge.registerIfPermitted()
        PhoneLink.start(this)
        // Ask the notification listener to rebind if MIUI dropped it.
        scope.launch {
            while (isActive) {
                WatchNotificationListener.ensureBound(applicationContext)
                delay(15_000L)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        CallBridge.ensureStarted(this)
        CallBridge.registerIfPermitted()
        PhoneLink.start(this)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Watch Link", NotificationManager.IMPORTANCE_MIN)
                .apply {
                    description = "Keeps the watch dialer in sync with the phone"
                    setShowBadge(false)
                },
        )
    }

    companion object {
        private const val CHANNEL = "watchlink_call_monitor"
        private const val NOTIF_ID = 43

        fun start(context: Context) {
            context.startForegroundService(Intent(context, CallMonitorService::class.java))
        }
    }
}
