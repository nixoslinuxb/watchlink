package com.yhcramo.watchlink.wear

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.core.content.edit
import androidx.health.services.client.HealthServices
import androidx.health.services.client.HealthServicesClient
import androidx.health.services.client.MeasureCallback
import androidx.health.services.client.PassiveListenerCallback
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataPointContainer
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.DataTypeAvailability
import androidx.health.services.client.data.DeltaDataType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import kotlin.math.roundToInt

/**
 * Single source of truth for the last health values.
 *
 * Both [WearHealth] (while the UI is open) and [WearPassiveListenerService] (in the
 * background) write here, and [WearMessageHandler] reads from here when answering a
 * status ping. Daily totals are persisted, so a reply stays correct after the
 * process is recreated; heart rate is live-only, because a stale reading would be
 * misleading.
 */
object HealthSnapshot {
    private const val PREFS = "watchlink_health_snapshot"
    private const val KEY_DAY = "day"
    private const val KEY_STEPS = "steps"
    private const val KEY_DISTANCE = "distance_m"
    private const val KEY_CALORIES = "calories"
    private const val KEY_FLOORS = "floors"
    private const val KEY_STEPS_SOURCE = "steps_source"
    private const val KEY_UPDATED = "updated_at"
    private const val KEY_HR = "heart_rate"
    private const val KEY_HR_AT = "heart_rate_at"
    private const val KEY_STRESS = "stress"
    private const val KEY_STRESS_AT = "stress_at"
    private const val KEY_SLEEP_MIN = "sleep_minutes"
    private const val KEY_SLEEP_DEEP = "sleep_deep"
    private const val KEY_SLEEP_LIGHT = "sleep_light"
    private const val KEY_SLEEP_REM = "sleep_rem"
    private const val KEY_SLEEP_DAY = "sleep_day"

    /** Last heart rate is still shared with the phone this long after it was measured. */
    private const val HR_FRESH_MS = 30 * 60_000L
    /** Estimated stress stays fresh this long. */
    private const val ESTIMATE_FRESH_MS = 60 * 60_000L

    private val _heartRate = MutableStateFlow<Int?>(null)
    private val _steps = MutableStateFlow<Int?>(null)
    private val _distanceMeters = MutableStateFlow<Double?>(null)
    private val _calories = MutableStateFlow<Double?>(null)
    private val _floors = MutableStateFlow<Double?>(null)
    private val _stepsSource = MutableStateFlow<String?>(null)
    private val _updatedAt = MutableStateFlow(0L)
    private val _heartRateAt = MutableStateFlow(0L)
    private val _stress = MutableStateFlow<Int?>(null)
    private val _stressAt = MutableStateFlow(0L)
    private val _sleepMinutes = MutableStateFlow<Int?>(null)
    private val _sleepDeep = MutableStateFlow(0)
    private val _sleepLight = MutableStateFlow(0)
    private val _sleepRem = MutableStateFlow(0)

    val heartRate: StateFlow<Int?> = _heartRate.asStateFlow()
    val stress: StateFlow<Int?> = _stress.asStateFlow()
    val sleepMinutes: StateFlow<Int?> = _sleepMinutes.asStateFlow()
    val sleepDeep: StateFlow<Int> = _sleepDeep.asStateFlow()
    val sleepLight: StateFlow<Int> = _sleepLight.asStateFlow()
    val sleepRem: StateFlow<Int> = _sleepRem.asStateFlow()
    val steps: StateFlow<Int?> = _steps.asStateFlow()
    val distanceMeters: StateFlow<Double?> = _distanceMeters.asStateFlow()
    val calories: StateFlow<Double?> = _calories.asStateFlow()
    val floors: StateFlow<Double?> = _floors.asStateFlow()
    val stepsSource: StateFlow<String?> = _stepsSource.asStateFlow()

    private var prefs: android.content.SharedPreferences? = null

    /** Restores the persisted daily totals. Safe to call more than once. */
    @Synchronized
    fun attach(context: Context) {
        val p = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val savedDay = p.getString(KEY_DAY, null)
        if (savedDay != today()) {
            // A new day: yesterday's persisted totals must not leak into today.
            p.edit {
                putString(KEY_DAY, today())
                remove(KEY_STEPS)
                remove(KEY_DISTANCE)
                remove(KEY_CALORIES)
                remove(KEY_FLOORS)
                remove(KEY_STEPS_SOURCE)
                remove(KEY_UPDATED)
            }
            _steps.value = null
            _distanceMeters.value = null
            _calories.value = null
            _floors.value = null
            _stepsSource.value = null
            _updatedAt.value = 0L
        } else if (_steps.value == null && _distanceMeters.value == null) {
            _steps.value = p.getInt(KEY_STEPS, -1).takeIf { it >= 0 }
            _distanceMeters.value = p.getFloat(KEY_DISTANCE, -1f).takeIf { it >= 0f }?.toDouble()
            _calories.value = p.getFloat(KEY_CALORIES, -1f).takeIf { it >= 0f }?.toDouble()
            _floors.value = p.getFloat(KEY_FLOORS, -1f).takeIf { it >= 0f }?.toDouble()
            _stepsSource.value = p.getString(KEY_STEPS_SOURCE, null)
            _updatedAt.value = p.getLong(KEY_UPDATED, 0L)
        }
        val savedAt = p.getLong(KEY_HR_AT, 0L)
        val savedHr = p.getInt(KEY_HR, -1).takeIf { it in 20..250 }
        if (savedHr != null && System.currentTimeMillis() - savedAt <= HR_FRESH_MS) {
            _heartRate.value = savedHr
            _heartRateAt.value = savedAt
        }
        val now = System.currentTimeMillis()
        val stressAt = p.getLong(KEY_STRESS_AT, 0L)
        if (now - stressAt <= ESTIMATE_FRESH_MS) {
            _stress.value = p.getInt(KEY_STRESS, -1).takeIf { it in 0..100 }
            _stressAt.value = stressAt
        }
        if (p.getString(KEY_SLEEP_DAY, null) == today()) {
            _sleepMinutes.value = p.getInt(KEY_SLEEP_MIN, -1).takeIf { it >= 0 }
            _sleepDeep.value = p.getInt(KEY_SLEEP_DEEP, 0)
            _sleepLight.value = p.getInt(KEY_SLEEP_LIGHT, 0)
            _sleepRem.value = p.getInt(KEY_SLEEP_REM, 0)
        }
    }

    private fun today(): String = LocalDate.now().toString()

    private fun ensureDay(p: android.content.SharedPreferences) {
        if (p.getString(KEY_DAY, null) != today()) {
            p.edit {
                putString(KEY_DAY, today())
                remove(KEY_STEPS)
                remove(KEY_DISTANCE)
                remove(KEY_CALORIES)
                remove(KEY_FLOORS)
                remove(KEY_STEPS_SOURCE)
                remove(KEY_UPDATED)
            }
            _steps.value = null
            _distanceMeters.value = null
            _calories.value = null
            _floors.value = null
            _stepsSource.value = null
        }
    }

    fun setStress(value: Int?) {
        _stress.value = value
        val now = System.currentTimeMillis()
        _stressAt.value = if (value == null) 0L else now
        prefs?.edit {
            if (value == null) {
                remove(KEY_STRESS)
                remove(KEY_STRESS_AT)
            } else {
                putInt(KEY_STRESS, value)
                putLong(KEY_STRESS_AT, now)
            }
        }
    }

    fun setSleep(minutes: Int?, deep: Int, light: Int, rem: Int) {
        _sleepMinutes.value = minutes
        _sleepDeep.value = deep
        _sleepLight.value = light
        _sleepRem.value = rem
        val p = prefs ?: return
        p.edit {
            putString(KEY_SLEEP_DAY, today())
            if (minutes == null) remove(KEY_SLEEP_MIN) else putInt(KEY_SLEEP_MIN, minutes)
            putInt(KEY_SLEEP_DEEP, deep)
            putInt(KEY_SLEEP_LIGHT, light)
            putInt(KEY_SLEEP_REM, rem)
        }
    }

    fun setHeartRate(value: Int?) {
        _heartRate.value = value
        val now = System.currentTimeMillis()
        if (value == null) {
            _heartRateAt.value = 0L
            prefs?.edit {
                remove(KEY_HR)
                remove(KEY_HR_AT)
            }
        } else {
            _heartRateAt.value = now
            prefs?.edit {
                putInt(KEY_HR, value)
                putLong(KEY_HR_AT, now)
            }
        }
    }

    fun setSteps(value: Int?, source: String?) {
        val p = prefs ?: return
        ensureDay(p)
        _steps.value = value
        _stepsSource.value = source
        _updatedAt.value = System.currentTimeMillis()
        p.edit {
            if (value == null) remove(KEY_STEPS) else putInt(KEY_STEPS, value)
            if (source == null) remove(KEY_STEPS_SOURCE) else putString(KEY_STEPS_SOURCE, source)
            putLong(KEY_UPDATED, _updatedAt.value)
        }
    }

    fun setDistanceMeters(value: Double?) {
        val p = prefs ?: return
        ensureDay(p)
        _distanceMeters.value = value
        _updatedAt.value = System.currentTimeMillis()
        p.edit {
            if (value == null) remove(KEY_DISTANCE) else putFloat(KEY_DISTANCE, value.toFloat())
            putLong(KEY_UPDATED, _updatedAt.value)
        }
    }

    fun setCalories(value: Double?) {
        val p = prefs ?: return
        ensureDay(p)
        _calories.value = value
        _updatedAt.value = System.currentTimeMillis()
        p.edit {
            if (value == null) remove(KEY_CALORIES) else putFloat(KEY_CALORIES, value.toFloat())
            putLong(KEY_UPDATED, _updatedAt.value)
        }
    }

    fun setFloors(value: Double?) {
        val p = prefs ?: return
        ensureDay(p)
        _floors.value = value
        _updatedAt.value = System.currentTimeMillis()
        p.edit {
            if (value == null) remove(KEY_FLOORS) else putFloat(KEY_FLOORS, value.toFloat())
            putLong(KEY_UPDATED, _updatedAt.value)
        }
    }

    /**
     * Applies every daily health datatype in [dataPoints] that is present.
     * Returns true when at least one value changed.
     */
    fun ingest(dataPoints: DataPointContainer, source: String): Boolean {
        var changed = false

        dataPoints.getData(DataType.STEPS_DAILY)
            .maxByOrNull { it.endDurationFromBoot }
            ?.let { point ->
                val steps = point.value.toInt()
                if (steps != _steps.value) {
                    setSteps(steps, source)
                    changed = true
                }
            }

        dataPoints.getData(DataType.DISTANCE_DAILY)
            .maxByOrNull { it.endDurationFromBoot }
            ?.let { point ->
                val meters = point.value
                if (meters != _distanceMeters.value) {
                    setDistanceMeters(meters)
                    changed = true
                }
            }

        dataPoints.getData(DataType.CALORIES_DAILY)
            .maxByOrNull { it.endDurationFromBoot }
            ?.let { point ->
                // Some Wear OS devices report CALORIES_DAILY as negative; fix the sign.
                val kcal = kotlin.math.abs(point.value)
                if (kcal != _calories.value) {
                    setCalories(kcal)
                    changed = true
                }
            }

        dataPoints.getData(DataType.FLOORS_DAILY)
            .maxByOrNull { it.endDurationFromBoot }
            ?.let { point ->
                val floors = point.value
                if (floors != _floors.value) {
                    setFloors(floors)
                    changed = true
                }
            }

        return changed
    }

    /** The health fields shared by the pong and health messages. */
    fun toJson(): JSONObject {
        val json = JSONObject()
            .put("ts", System.currentTimeMillis())
        val hr = _heartRate.value
        val hrAt = _heartRateAt.value
        if (hr != null && System.currentTimeMillis() - hrAt <= HR_FRESH_MS) {
            json.put("heartRate", hr)
            json.put("heartRateAt", hrAt)
        }
        _steps.value?.let { json.put("steps", it) }
        _distanceMeters.value?.let { json.put("distanceMeters", it) }
        _calories.value?.let { json.put("calories", it) }
        _floors.value?.let { json.put("floors", it) }
        _stepsSource.value?.let { json.put("stepsSource", it) }
        val now = System.currentTimeMillis()
        _stress.value?.let { if (now - _stressAt.value <= ESTIMATE_FRESH_MS) json.put("stress", it) }
        _sleepMinutes.value?.let { json.put("sleepMinutes", it) }
        if (_sleepMinutes.value != null) {
            json.put("sleepDeep", _sleepDeep.value)
            json.put("sleepLight", _sleepLight.value)
            json.put("sleepRem", _sleepRem.value)
        }
        return json
    }
}

/**
 * Health data for the watch, read through **Health Services** (the only supported
 * path on Wear OS 3+).
 *
 * - Heart rate: [androidx.health.services.client.MeasureClient], the on-demand
 *   measurement client. Requires `BODY_SENSORS`.
 * - Daily totals (steps, distance, calories, floors): registered twice, on purpose:
 *   * [androidx.health.services.client.PassiveMonitoringClient.setPassiveListenerCallback]
 *     for snappy updates while this screen is visible,
 *   * [androidx.health.services.client.PassiveMonitoringClient.setPassiveListenerServiceAsync]
 *     pointing at [WearPassiveListenerService], which keeps collecting in the
 *     background and is deliberately left registered by [stop].
 *   Only the datatypes the watch actually reports as supported are requested.
 *   If the watch does not expose `STEPS_DAILY` at all, we fall back to the raw
 *   `TYPE_STEP_COUNTER` sensor with a per-day baseline.
 */
class WearHealth(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("watchlink_step_sensor", Context.MODE_PRIVATE)

    val heartRate: StateFlow<Int?> = HealthSnapshot.heartRate
    val steps: StateFlow<Int?> = HealthSnapshot.steps
    val distanceMeters: StateFlow<Double?> = HealthSnapshot.distanceMeters
    val calories: StateFlow<Double?> = HealthSnapshot.calories
    val floors: StateFlow<Double?> = HealthSnapshot.floors
    val stepsSource: StateFlow<String?> = HealthSnapshot.stepsSource
    val stress: StateFlow<Int?> = HealthSnapshot.stress
    val sleepMinutes: StateFlow<Int?> = HealthSnapshot.sleepMinutes

    private val _heartRateAvailable = MutableStateFlow(true)
    val heartRateAvailable: StateFlow<Boolean> = _heartRateAvailable.asStateFlow()

    private val healthClient: HealthServicesClient by lazy { HealthServices.getClient(context) }

    private var measureRegistered = false
    private var callbackRegistered = false
    private var sensorListener: SensorEventListener? = null
    private val hrHistory = ArrayDeque<Int>()

    init {
        HealthSnapshot.attach(context)
    }

    private var lastPushedHrAt = 0L

    private val measureCallback = object : MeasureCallback {
        override fun onAvailabilityChanged(
            dataType: DeltaDataType<*, *>,
            availability: Availability,
        ) {
            _heartRateAvailable.value = availability == DataTypeAvailability.AVAILABLE
        }

        override fun onDataReceived(data: DataPointContainer) {
            val latest = data.getData(DataType.HEART_RATE_BPM).lastOrNull()?.value ?: return
            if (latest > 0) {
                val rounded = latest.roundToInt()
                HealthSnapshot.setHeartRate(rounded)
                _heartRateAvailable.value = true
                updateStress(rounded)
                // Push the fresh reading so the phone's heart-rate card updates too.
                val now = System.currentTimeMillis()
                if (now - lastPushedHrAt >= HR_PUSH_INTERVAL_MS) {
                    lastPushedHrAt = now
                    WearPassiveListenerService.pushHealth(context)
                }
            }
        }
    }

    /** Foreground-only listener; the service handles the background case. */
    private val passiveCallback = object : PassiveListenerCallback {
        override fun onNewDataPointsReceived(dataPoints: DataPointContainer) {
            if (HealthSnapshot.ingest(dataPoints, WearPassiveListenerService.SOURCE)) {
                WearPassiveListenerService.pushHealth(context)
            }
        }
    }

    fun start() {
        startHeartRate()
        scope.launch { startDailyTotals() }
    }

    /**
     * Stops the foreground work only. The passive listener *service* registration is
     * intentionally kept so daily totals keep being collected with the app closed.
     */
    fun stop() {
        if (measureRegistered) {
            runCatching {
                healthClient.measureClient
                    .unregisterMeasureCallbackAsync(DataType.HEART_RATE_BPM, measureCallback)
            }
            measureRegistered = false
        }
        if (callbackRegistered) {
            runCatching { healthClient.passiveMonitoringClient.clearPassiveListenerCallbackAsync() }
            callbackRegistered = false
        }
        sensorListener?.let { runCatching { sensorManager()?.unregisterListener(it) } }
        sensorListener = null
    }

    fun shutdown() {
        stop()
        scope.cancel()
    }

    // ------------------------------------------------------------- heart rate

    private fun startHeartRate() {
        if (measureRegistered) return
        runCatching {
            healthClient.measureClient.registerMeasureCallback(
                DataType.HEART_RATE_BPM,
                measureCallback,
            )
            measureRegistered = true
        }.onFailure {
            // BODY_SENSORS not granted, or the device has no sensor exposed.
            _heartRateAvailable.value = false
        }
    }

    // ------------------------------------------------------- stress estimate

    /**
     * Estimated stress: a rough 0-100 index from the average and variability of
     * recent heart-rate values. Not a medical measurement, only a trend hint.
     */
    private fun updateStress(bpm: Int) {
        hrHistory.addLast(bpm)
        while (hrHistory.size > 20) hrHistory.removeFirst()
        if (hrHistory.size < 3) return
        val avg = hrHistory.average()
        val spread = (hrHistory.max() - hrHistory.min()).toDouble()
        val index = ((avg - 55.0) * 1.5 + spread * 0.8).coerceIn(5.0, 95.0).roundToInt()
        HealthSnapshot.setStress(index)
    }

    // ---------------------------------------------------------- daily totals

    private suspend fun startDailyTotals() {
        val client = healthClient.passiveMonitoringClient
        val types = supportedDailyTypes(context)

        if (DataType.STEPS_DAILY in types) {
            callbackRegistered = runCatching {
                client.setPassiveListenerCallback(
                    dailyPassiveConfig(types),
                    passiveCallback,
                )
            }.isSuccess

            // Background delivery. Failures surface asynchronously in a Task, so the
            // sensor fallback below covers the case where this never takes effect.
            registerPassiveMonitoring(context)
        }

        if (DataType.STEPS_DAILY !in types || !callbackRegistered) startStepSensor()
    }

    private fun startStepSensor() {
        val manager = sensorManager() ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val raw = event.values.firstOrNull()?.toInt() ?: return
                HealthSnapshot.setSteps(stepsSinceMidnight(raw), "Step sensor")
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorListener = listener
        runCatching {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    /**
     * `TYPE_STEP_COUNTER` counts since boot, so we keep a per-day baseline to turn
     * it into "steps today".
     */
    private fun stepsSinceMidnight(raw: Int): Int {
        val today = System.currentTimeMillis() / DAY_MS
        val storedDay = prefs.getLong(KEY_DAY, -1L)
        var baseline = prefs.getInt(KEY_BASELINE, -1)

        if (storedDay != today || baseline < 0 || raw < baseline) {
            baseline = raw
            prefs.edit { putLong(KEY_DAY, today).putInt(KEY_BASELINE, raw) }
        }
        return (raw - baseline).coerceAtLeast(0)
    }

    private fun sensorManager(): SensorManager? =
        context.getSystemService(SensorManager::class.java)

    private companion object {
        const val HR_PUSH_INTERVAL_MS = 10_000L
        const val DAY_MS = 86_400_000L
        const val KEY_DAY = "steps_day"
        const val KEY_BASELINE = "steps_baseline"
    }
}
