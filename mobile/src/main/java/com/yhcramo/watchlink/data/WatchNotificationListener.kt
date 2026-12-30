package com.yhcramo.watchlink.data

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject

/**
 * Mirrors phone notifications to the watch over Watch Link's Bluetooth link.
 *
 * This is the only way to bring phone notifications to the watch now that Mi Fitness
 * (and its relay) is gone. Nothing is stored or uploaded: a notification's title /
 * text is forwarded as-is and a dismiss message cancels the copy on the watch.
 * Notifications that expose a text reply action (Messages, WhatsApp, …) are flagged
 * as replyable, and the typed answer on the watch is injected back through that same
 * action (see [NotificationReplies]).
 *
 * The user enables it explicitly from Android's "Notification access" screen.
 */
class WatchNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        connected = true
        // Re-populate the reply cache (and the watch copy) after a reconnect.
        runCatching {
            activeNotifications.orEmpty().forEach { sbn -> onNotificationPosted(sbn) }
        }
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        connected = false
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        connected = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val notification = sbn?.notification ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        if (sbn.isOngoing) return
        // Calls are handled natively by the Mphone watch app; a mirrored "Incoming
        // call" notification on top would be a duplicate.
        if (notification.category == Notification.CATEGORY_CALL) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (
            extras.getCharSequence(Notification.EXTRA_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)
            )?.toString()?.trim().orEmpty()

        if (title.isEmpty() && text.isEmpty()) return

        val app = runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)

        val id = notificationId(sbn)
        val replyLabel = NotificationReplies.remember(id, sbn.key, notification)

        val payload = JSONObject()
            .put("id", id)
            .put("app", app)
            .put("pkg", pkg)
            .put("title", title)
            .put("text", text)
            .put("reply", replyLabel != null)
            .put("replyLabel", replyLabel ?: JSONObject.NULL)
            .put("ts", sbn.postTime)
            .toString()
            .toByteArray(Charsets.UTF_8)

        send(WatchLinkPaths.NOTIF, payload)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val sbn = sbn ?: return
        if (sbn.packageName == packageName) return
        val id = notificationId(sbn)
        NotificationReplies.forget(id)
        val payload = JSONObject()
            .put("id", id)
            .put("pkg", sbn.packageName)
            .toString()
            .toByteArray(Charsets.UTF_8)
        send(WatchLinkPaths.NOTIF_DISMISS, payload)
    }

    private fun notificationId(sbn: StatusBarNotification): Int = sbn.key.hashCode() and 0x7fffffff

    private fun send(path: String, bytes: ByteArray) {
        PhoneLink.send(path, bytes)
    }

    companion object {
        @Volatile
        private var instance: WatchNotificationListener? = null

        /** True while the system has this listener bound (MIUI sometimes drops it silently). */
        @Volatile
        var connected: Boolean = false
            private set

        /**
         * MIUI may drop the notification listener from the live list after an
         * app update or battery saver; if it is permitted but not bound, ask the
         * system to rebind it.
         */
        fun ensureBound(context: Context) {
            if (connected) return
            val enabled = isEnabled(context)
            if (!enabled) return
            runCatching {
                requestRebind(ComponentName(context, WatchNotificationListener::class.java))
            }
        }

        /**
         * Cancels the phone notification with the given Watch Link id (the id is a
         * hash of [StatusBarNotification.key]). Only the system-bound listener can
         * cancel another app's notification, which is why this goes through the
         * live service instance.
         */
        fun cancelById(id: Int): Boolean {
            val service = instance ?: return false
            val key = NotificationReplies.keyFor(id) ?: return false
            return runCatching {
                service.cancelNotification(key)
                true
            }.getOrDefault(false)
        }

        /** True when the user has granted notification access to Watch Link. */
        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners",
            ) ?: return false
            val component = ComponentName(context, WatchNotificationListener::class.java)
            return flat.split(':').any { entry ->
                val parsed = ComponentName.unflattenFromString(entry) ?: return@any false
                parsed.packageName == component.packageName &&
                    parsed.className == component.className
            }
        }
    }
}
