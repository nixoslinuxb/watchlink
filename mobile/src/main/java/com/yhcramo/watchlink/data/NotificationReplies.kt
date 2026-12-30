package com.yhcramo.watchlink.data

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the reply action (RemoteInput + PendingIntent) of mirrored notifications so
 * a text typed on the watch can be injected back into the original app
 * (WhatsApp, Messages, …) without that app knowing anything about Watch Link.
 *
 * The cache lives in process memory next to [WatchNotificationListener], which
 * refills it from the active notifications whenever it (re)connects.
 */
object NotificationReplies {

    private class Target(
        val key: String,
        val remoteInputs: Array<RemoteInput>,
        val pendingIntent: PendingIntent,
    )

    private val targets = ConcurrentHashMap<Int, Target>()
    private val keys = ConcurrentHashMap<Int, String>()

    /** Returns the reply label when [notification] supports an inline text reply. */
    fun remember(id: Int, key: String, notification: Notification): String? {
        keys[id] = key
        val action = notification.actions?.firstOrNull { raw ->
            val inputs = raw.remoteInputs
            inputs != null && inputs.isNotEmpty() && inputs.any { !it.isFreeFormInputDisabled() }
        } ?: notification.actions?.firstOrNull { raw ->
            val inputs = raw.remoteInputs
            inputs != null && inputs.isNotEmpty()
        } ?: return null

        val inputs = action.remoteInputs ?: return null
        val pendingIntent = action.actionIntent ?: return null
        targets[id] = Target(key, inputs, pendingIntent)
        return action.title?.toString()?.takeIf { it.isNotBlank() }
    }

    fun forget(id: Int) {
        targets.remove(id)
        keys.remove(id)
    }

    fun keyFor(id: Int): String? = keys[id]

    fun isAvailable(id: Int): Boolean = targets.containsKey(id)

    /**
     * Sends the typed reply through the notification's own reply action and then
     * clears the notification, so a message answered from the watch does not linger
     * on the phone either.
     */
    fun send(context: Context, id: Int, text: String): Boolean {
        val target = targets[id] ?: return false
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false

        val resultKey = target.remoteInputs.firstOrNull { !it.isFreeFormInputDisabled() }?.resultKey
            ?: target.remoteInputs.first().resultKey
        val results = Bundle().apply { putCharSequence(resultKey, trimmed) }

        val intent = Intent()
        RemoteInput.addResultsToIntent(target.remoteInputs, intent, results)
        val sent = runCatching {
            target.pendingIntent.send(context, 0, intent)
            true
        }.getOrDefault(false)

        // Drop the phone notification; apps like WhatsApp usually cancel it
        // themselves after a reply, but not all of them do.
        WatchNotificationListener.cancelById(id)
        forget(id)
        return sent
    }

    private fun RemoteInput.isFreeFormInputDisabled(): Boolean =
        !allowFreeFormInput
}
