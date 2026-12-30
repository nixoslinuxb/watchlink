package com.yhcramo.watchlink.data

import android.content.Context
import org.json.JSONObject

/**
 * Handles one frame received from the watch. Previously this lived inside a
 * WearableListenerService; now [PhoneLink] calls it directly, so call commands,
 * health records and route data still work when the UI is not running.
 */
object LinkMessageDispatcher {

    fun dispatch(context: Context, path: String, data: ByteArray) {
        val app = context.applicationContext
        CallBridge.ensureStarted(app)

        if (path == WatchLinkPaths.FIND_PHONE) {
            PhoneRinger.start(app)
            return
        }

        if (path == WatchLinkPaths.NOTIF_REPLY) {
            val json = runCatching {
                JSONObject(String(data, Charsets.UTF_8))
            }.getOrNull()
            val id = json?.optInt("id", 0) ?: 0
            val text = json?.optString("text").orEmpty()
            if (id != 0 && text.isNotBlank()) {
                NotificationReplies.send(app, id, text)
            }
            return
        }

        if (CallBridge.handle(path, data)) return

        HealthStore.attach(app)
        HealthStore.handle(path, data)

        RouteStore.attach(app)
        if (RouteStore.handle(path, data)) return

        WatchLinkBus.publish(path, data)
    }
}
