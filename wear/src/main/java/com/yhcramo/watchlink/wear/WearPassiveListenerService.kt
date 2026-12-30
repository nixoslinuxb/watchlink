package com.yhcramo.watchlink.wear

import android.content.Context
import androidx.health.services.client.PassiveListenerService
import androidx.health.services.client.data.DataPointContainer
import org.json.JSONObject

/**
 * Receives batched daily-total updates from Health Services in the background, i.e.
 * with the watch app closed.
 *
 * Health Services binds to this service itself, which is why the manifest entry
 * carries `com.google.android.wearable.healthservices.permission.PASSIVE_DATA_BINDING`.
 * Each batch is stored in [HealthSnapshot] (so a later status ping reports it) and
 * pushed straight to the phone over Watch Link's Bluetooth link.
 */
class WearPassiveListenerService : PassiveListenerService() {

    override fun onCreate() {
        super.onCreate()
        HealthSnapshot.attach(this)
    }

    override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
        if (HealthSnapshot.ingest(dataPoints, SOURCE)) {
            pushHealth(this)
        }
    }

    companion object {
        const val SOURCE = "Health Services"

        /** Sends the full health snapshot to the phone (no-op if no node is reachable). */
        fun pushHealth(context: Context) {
            val appContext = context.applicationContext
            val payload = HealthSnapshot.toJson()
                .put("source", SOURCE)
                .toString()
                .toByteArray(Charsets.UTF_8)

            WearLink.send(appContext, WearPaths.HEALTH, payload)
        }

        /** Legacy step-only push, kept for compatibility. */
        fun pushSteps(context: Context, steps: Int) {
            val appContext = context.applicationContext
            val payload = JSONObject()
                .put("steps", steps)
                .put("source", SOURCE)
                .put("ts", System.currentTimeMillis())
                .toString()
                .toByteArray(Charsets.UTF_8)

            WearLink.send(appContext, WearPaths.STEPS, payload)
        }
    }
}
