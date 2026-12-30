package com.yhcramo.watchlink.wear

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import androidx.core.content.edit
import org.json.JSONObject

/**
 * Handles frames arriving from the phone over [WearLink]: status pings, call-state
 * updates, mirrored notifications and "find my watch" requests. The reply carries
 * battery, charging state, model name and the last known health snapshot.
 *
 * Previously this logic lived in a `WearableListenerService`; now [WearLink]'s read
 * loop calls it directly.
 */
object WearMessageHandler {
    private const val PREFS = "watchlink_wear"
    const val KEY_LAST_PING = "last_ping"

    fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun handle(context: Context, path: String, data: ByteArray) {
        val app = context.applicationContext
        val json = runCatching { JSONObject(String(data, Charsets.UTF_8)) }.getOrNull()

        // Any frame from the phone proves the phone app is reachable.
        Dialer.get(app).setPhoneReachable(true)

        when (path) {
            WearPaths.CALL_STATE -> {
                val state = json?.optString("state")?.takeIf { it.isNotBlank() } ?: "idle"
                val number = json?.optString("number")?.takeIf { it.isNotBlank() }
                val dialer = Dialer.get(app)
                dialer.onPhoneState(state, number)
                CallNotifications.show(app, dialer.call.value)
                return
            }

            WearPaths.RING_WATCH -> {
                RingWatch.ring(app)
                return
            }

            WearPaths.NOTIF -> {
                val id = json?.optInt("id", 0) ?: 0
                if (id == 0) return
                PhoneNotifications.show(
                    context = app,
                    id = id,
                    app = json?.optString("app").orEmpty().ifBlank { "Phone" },
                    title = json?.optString("title").orEmpty(),
                    text = json?.optString("text").orEmpty(),
                    replyAvailable = json?.optBoolean("reply", false) == true,
                )
                return
            }

            WearPaths.WATCH_FACE -> {
                runCatching {
                    val intent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                        .putExtra(
                            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            ComponentName(app, WatchLinkFaceService::class.java),
                        )
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    app.startActivity(intent)
                }
                return
            }

            WearPaths.NOTIF_DISMISS -> {
                val id = json?.optInt("id", 0) ?: 0
                if (id != 0) PhoneNotifications.dismiss(app, id)
                return
            }

            WearPaths.PING -> {
                HealthSnapshot.attach(app)
                val battery = app.getSystemService(BatteryManager::class.java)
                val reply = HealthSnapshot.toJson()
                    .put(
                        "battery",
                        battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1,
                    )
                    .put("charging", battery?.isCharging ?: false)
                    .put("watchName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                    .put("ts", System.currentTimeMillis())
                    .toString()
                    .toByteArray(Charsets.UTF_8)

                prefs(app).edit { putLong(KEY_LAST_PING, System.currentTimeMillis()) }
                WearLink.send(app, WearPaths.PONG, reply, queueIfOffline = false)
            }
        }
    }
}
