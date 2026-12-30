package com.yhcramo.watchlink.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.yhcramo.watchlink.R
import org.json.JSONObject

/** Mirrors phone notifications on the watch (Mi Fitness-style notification bridge). */
object PhoneNotifications {
    private const val CHANNEL = "watchlink_phone_notifications"

    const val EXTRA_ID = "watchlink_notif_id"
    const val KEY_REPLY_TEXT = "watchlink_reply_text"

    fun show(
        context: Context,
        id: Int,
        app: String,
        title: String,
        text: String,
        replyAvailable: Boolean = false,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)

        val contentIntent = PendingIntent.getActivity(
            context,
            100,
            Intent(context, WearMainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifBlank { app })
            .setContentText(text)
            .setSubText(app)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .setContentIntent(contentIntent)

        if (text.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
        }

        if (replyAvailable) {
            val replyIntent = Intent(context, PhoneReplyReceiver::class.java)
                .setAction(PhoneReplyReceiver.ACTION_REPLY)
                .putExtra(EXTRA_ID, id)
            val replyPendingIntent = PendingIntent.getBroadcast(
                context,
                id,
                replyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
            val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT)
                .setLabel("Write a reply")
                .build()
            val replyAction = NotificationCompat.Action.Builder(
                R.drawable.ic_notification,
                "Reply",
                replyPendingIntent,
            )
                .addRemoteInput(remoteInput)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .build()
            builder.addAction(replyAction)
        }

        runCatching { manager.notify(id, builder.build()) }
    }

    fun dismiss(context: Context, id: Int) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching { manager.cancel(id) }
    }

    private fun ensureChannel(manager: NotificationManager) {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                "Phone notifications",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifications mirrored from the phone to the watch"
                setShowBadge(true)
            },
        )
    }
}

/**
 * Receives the text the user typed / spoke on the watch through the notification's
 * inline reply action, forwards it to the phone and clears the watch notification.
 */
class PhoneReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_REPLY) return
        val id = intent.getIntExtra(PhoneNotifications.EXTRA_ID, 0)
        if (id == 0) return

        val results = RemoteInput.getResultsFromIntent(intent)
        val text = results?.getCharSequence(PhoneNotifications.KEY_REPLY_TEXT)
            ?.toString()?.trim().orEmpty()

        PhoneNotifications.dismiss(context, id)
        if (text.isEmpty()) return

        val payload = JSONObject()
            .put("id", id)
            .put("text", text)
            .put("ts", System.currentTimeMillis())
            .toString()
            .toByteArray(Charsets.UTF_8)

        val appContext = context.applicationContext
        val sent = WearLink.send(
            appContext,
            WearPaths.NOTIF_REPLY,
            payload,
            queueIfOffline = false,
        )
        Toast.makeText(
            appContext,
            if (sent) "Reply sent" else "Phone not reachable",
            Toast.LENGTH_SHORT,
        ).show()
    }

    companion object {
        const val ACTION_REPLY = "com.yhcramo.watchlink.wear.NOTIF_REPLY"
    }
}

/** "Find my watch": vibrate + high-priority notification for ~15 seconds. */
object RingWatch {
    private const val CHANNEL = "watchlink_ring_watch"
    private const val NOTIF_ID = 77

    fun ring(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        ensureChannel(manager)

        val vibrator = getVibrator(context)
        val pattern = longArrayOf(0, 600, 300, 600, 300, 600, 300, 1200)
        if (vibrator?.hasVibrator() == true) {
            runCatching {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0))
            }
            Handler(Looper.getMainLooper()).postDelayed(
                { runCatching { vibrator.cancel() } },
                15_000L,
            )
        }

        val contentIntent = PendingIntent.getActivity(
            context,
            101,
            Intent(context, WearMainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Watch Link")
            .setContentText("Your watch is ringing 🔔")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        runCatching { manager?.notify(NOTIF_ID, notification) }
    }

    private fun getVibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    private fun ensureChannel(manager: NotificationManager?) {
        manager?.createNotificationChannel(
            NotificationChannel(
                CHANNEL,
                "Find watch",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                enableVibration(true)
            },
        )
    }
}
