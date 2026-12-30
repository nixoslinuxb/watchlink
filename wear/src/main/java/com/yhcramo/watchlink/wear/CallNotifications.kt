package com.yhcramo.watchlink.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/** Incoming-call notification, also shown when the dialer is not on screen. */
object CallNotifications {
    private const val CHANNEL = "watchlink_calls"
    private const val ID = 42

    fun show(context: Context, call: CallUi) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        if (call == CallUi.Idle) {
            manager.cancel(ID)
            return
        }

        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Incoming call controls for the paired phone"
                setShowBadge(false)
            },
        )

        val open = PendingIntent.getActivity(
            context,
            1,
            Intent(context, WearMainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(false)
            .setOngoing(call is CallUi.Active || call is CallUi.Outgoing)

        when (call) {
            is CallUi.Incoming -> builder
                .setContentTitle(call.number)
                .setContentText("Incoming call")
                .setFullScreenIntent(open, true)
                .addAction(0, "Answer", action(context, ACTION_ANSWER))
                .addAction(0, "Decline", action(context, ACTION_DECLINE))

            is CallUi.Outgoing -> builder
                .setContentTitle(call.number)
                .setContentText("Calling…")
                .addAction(0, "Hang up", action(context, ACTION_HANGUP))

            is CallUi.Active -> builder
                .setContentTitle(call.number)
                .setContentText("Call in progress")
                .addAction(0, "Hang up", action(context, ACTION_HANGUP))

            CallUi.Idle -> return
        }

        runCatching { manager.notify(ID, builder.build()) }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(ID)
    }

    private fun action(context: Context, action: String): PendingIntent {
        val intent = Intent(context, CallActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    const val ACTION_ANSWER = "com.yhcramo.watchlink.wear.ANSWER"
    const val ACTION_DECLINE = "com.yhcramo.watchlink.wear.DECLINE"
    const val ACTION_HANGUP = "com.yhcramo.watchlink.wear.HANGUP"
}

/** Answers / declines / hangs up straight from the notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val dialer = Dialer.get(context)
        when (intent.action) {
            CallNotifications.ACTION_ANSWER -> dialer.answer()
            CallNotifications.ACTION_DECLINE -> dialer.reject()
            CallNotifications.ACTION_HANGUP -> dialer.hangUp()
        }
    }
}
