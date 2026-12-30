package com.yhcramo.watchlink.wear

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.sqrt

/**
 * Estimated sleep tracking. Since Wear OS Health Services does not expose sleep
 * stages to third-party apps, sleep is inferred from accelerometer movement
 * during the night window (21:00-10:30):
 *
 *  - 10+ min still → sleep starts
 *  - 15+ min still → deep sleep
 *  - brief movements within the last 5 min → REM
 *  - otherwise light sleep
 *
 * Values are estimates, not medical measurements. Runs in [WearLinkService].
 */
object SleepTracker {
    private const val PREFS = "watchlink_sleep"
    private const val KEY_DAY = "day"
    private const val KEY_DEEP = "deep"
    private const val KEY_LIGHT = "light"
    private const val KEY_REM = "rem"
    private const val KEY_MOVED = "last_moved"
    private const val KEY_COUNTED_TO = "counted_to"

    private const val STILL_MS = 10 * 60_000L
    private const val DEEP_MS = 15 * 60_000L
    private const val TICK_MS = 60_000L

    private var started = false
    private var job: Job? = null
    private var scope: CoroutineScope? = null
    private var listener: SensorEventListener? = null

    @Volatile
    private var lastMovementAt = 0L
    @Volatile
    private var motionEvents = 0

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        lastMovementAt = System.currentTimeMillis()
        registerAccel(app)
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = newScope
        newScope.launch {
            while (isActive) {
                delay(TICK_MS)
                tick(app)
            }
        }
    }

    fun stop() {
        started = false
        job?.cancel()
        job = null
        scope?.cancel()
        scope = null
        val app = ctx
        listener?.let { runCatching { app?.getSystemService(SensorManager::class.java)?.unregisterListener(it) } }
        listener = null
    }

    private var ctx: Context? = null

    private fun registerAccel(context: Context) {
        ctx = context
        val manager = context.getSystemService(SensorManager::class.java) ?: return
        val accel = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        val l = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val mag = sqrt(
                    event.values[0] * event.values[0] +
                        event.values[1] * event.values[1] +
                        event.values[2] * event.values[2],
                )
                if (mag > 10.9f || mag < 8.6f) {
                    lastMovementAt = System.currentTimeMillis()
                    motionEvents++
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        listener = l
        runCatching { manager.registerListener(l, accel, SensorManager.SENSOR_DELAY_UI) }
    }

    private fun inNightWindow(): Boolean {
        val h = LocalTime.now().hour
        return h >= 21 || h < 10
    }

    private fun tick(context: Context) {
        val now = System.currentTimeMillis()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        if (prefs.getString(KEY_DAY, null) != today) {
            prefs.edit {
                putString(KEY_DAY, today)
                putInt(KEY_DEEP, 0)
                putInt(KEY_LIGHT, 0)
                putInt(KEY_REM, 0)
                putLong(KEY_COUNTED_TO, now)
            }
            HealthSnapshot.setSleep(0, 0, 0, 0)
        }

        val stillFor = now - lastMovementAt
        if (!inNightWindow() || stillFor < STILL_MS) {
            if (motionEvents > 0) motionEvents = 0
            persist(context, prefs, now)
            return
        }

        // Add this minute to the matching stage.
        val recentMoves = motionEvents
        val stage = when {
            recentMoves in 2..12 && stillFor < DEEP_MS -> KEY_REM
            stillFor >= DEEP_MS -> KEY_DEEP
            else -> KEY_LIGHT
        }
        val deep = prefs.getInt(KEY_DEEP, 0) + if (stage == KEY_DEEP) 1 else 0
        val light = prefs.getInt(KEY_LIGHT, 0) + if (stage == KEY_LIGHT) 1 else 0
        val rem = prefs.getInt(KEY_REM, 0) + if (stage == KEY_REM) 1 else 0
        prefs.edit { putInt(KEY_DEEP, deep).putInt(KEY_LIGHT, light).putInt(KEY_REM, rem) }
        motionEvents = 0
        val total = deep + light + rem
        HealthSnapshot.setSleep(total, deep, light, rem)
        // Her 5 dakikada bir telefona pushla.
        if (total % 5 == 0) {
            runCatching { WearPassiveListenerService.pushHealth(context) }
        }
        persist(context, prefs, now)
    }

    private fun persist(context: Context, prefs: android.content.SharedPreferences, now: Long) {
        val deep = prefs.getInt(KEY_DEEP, 0)
        val light = prefs.getInt(KEY_LIGHT, 0)
        val rem = prefs.getInt(KEY_REM, 0)
        if (deep + light + rem > 0) {
            HealthSnapshot.setSleep(deep + light + rem, deep, light, rem)
        }
    }
}
