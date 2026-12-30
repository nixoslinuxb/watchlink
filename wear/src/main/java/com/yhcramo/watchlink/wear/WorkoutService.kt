package com.yhcramo.watchlink.wear

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseEvent
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseState
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationData
import androidx.health.services.client.endExercise
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.pauseExercise
import androidx.health.services.client.resumeExercise
import androidx.health.services.client.startExercise
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Workout presets shown on the watch picker. */
enum class WorkoutKind(
    val label: String,
    val exerciseType: ExerciseType,
    val gps: Boolean,
    val group: String = "Other",
) {
    WALKING("Walking", ExerciseType.WALKING, true, "Popular"),
    RUNNING("Running", ExerciseType.RUNNING, true, "Popular"),
    BIKING("Biking", ExerciseType.BIKING, true, "Popular"),
    HIKING("Hiking", ExerciseType.HIKING, true, "Popular"),
    INDOOR("Free workout", ExerciseType.WORKOUT, false, "Popular"),
    RUNNING_TREADMILL("Treadmill run", ExerciseType.RUNNING_TREADMILL, false, "Cardio"),
    ELLIPTICAL("Elliptical", ExerciseType.ELLIPTICAL, false, "Cardio"),
    ROWING_MACHINE("Rowing machine", ExerciseType.ROWING_MACHINE, false, "Cardio"),
    ROWING("Rowing (water)", ExerciseType.ROWING, true, "Cardio"),
    BIKING_STATIONARY("Stationary bike", ExerciseType.BIKING_STATIONARY, false, "Cardio"),
    MOUNTAIN_BIKING("Mountain biking", ExerciseType.MOUNTAIN_BIKING, true, "Cardio"),
    STAIR_CLIMBING("Stair climbing", ExerciseType.STAIR_CLIMBING, false, "Cardio"),
    STAIR_CLIMBING_MACHINE("Stair climber", ExerciseType.STAIR_CLIMBING_MACHINE, false, "Cardio"),
    HIIT("HIIT", ExerciseType.HIGH_INTENSITY_INTERVAL_TRAINING, false, "Cardio"),
    JUMP_ROPE("Jump rope", ExerciseType.JUMP_ROPE, false, "Cardio"),
    SWIMMING_POOL("Pool swim", ExerciseType.SWIMMING_POOL, false, "Sports"),
    SWIMMING_OPEN_WATER("Open-water swim", ExerciseType.SWIMMING_OPEN_WATER, true, "Sports"),
    STRENGTH("Strength training", ExerciseType.STRENGTH_TRAINING, false, "Sports"),
    WEIGHTLIFTING("Weightlifting", ExerciseType.WEIGHTLIFTING, false, "Sports"),
    YOGA("Yoga", ExerciseType.YOGA, false, "Sports"),
    PILATES("Pilates", ExerciseType.PILATES, false, "Sports"),
    STRETCHING("Stretching", ExerciseType.STRETCHING, false, "Sports"),
    DANCING("Dancing", ExerciseType.DANCING, false, "Sports"),
    BOXING("Boxing", ExerciseType.BOXING, false, "Sports"),
    MARTIAL_ARTS("Martial arts", ExerciseType.MARTIAL_ARTS, false, "Sports"),
    TENNIS("Tennis", ExerciseType.TENNIS, false, "Sports"),
    TABLE_TENNIS("Table tennis", ExerciseType.TABLE_TENNIS, false, "Sports"),
    BADMINTON("Badminton", ExerciseType.BADMINTON, false, "Sports"),
    SOCCER("Football", ExerciseType.SOCCER, true, "Sports"),
    BASKETBALL("Basketball", ExerciseType.BASKETBALL, false, "Sports"),
    VOLLEYBALL("Volleyball", ExerciseType.VOLLEYBALL, false, "Sports"),
    SKIING("Skiing", ExerciseType.SKIING, true, "Outdoors"),
    SNOWBOARDING("Snowboard", ExerciseType.SNOWBOARDING, true, "Outdoors"),
    ICE_SKATING("Ice skating", ExerciseType.ICE_SKATING, false, "Outdoors"),
    ROCK_CLIMBING("Rock climbing", ExerciseType.ROCK_CLIMBING, false, "Outdoors"),
    GOLF("Golf", ExerciseType.GOLF, true, "Outdoors"),
    HORSE_RIDING("Horse riding", ExerciseType.HORSE_RIDING, true, "Outdoors"),
    BACKPACKING("Backpacking", ExerciseType.BACKPACKING, true, "Outdoors"),
    GUIDED_BREATHING("Breathing exercise", ExerciseType.GUIDED_BREATHING, false, "Relaxation"),
    MEDITATION("Meditation", ExerciseType.MEDITATION, false, "Relaxation"),
}

/** Live state of the current workout, shared with the watch UI. */
data class WorkoutUi(
    val active: Boolean = false,
    val paused: Boolean = false,
    val typeName: String = "",
    val startedAt: Long = 0L,
    val elapsedMs: Long = 0L,
    val distanceMeters: Double = 0.0,
    val steps: Int = 0,
    val calories: Double = 0.0,
    val heartRate: Int? = null,
    val points: Int = 0,
    val notice: String? = null,
)

object WorkoutState {
    private val _state = MutableStateFlow(WorkoutUi())
    val state = _state.asStateFlow()

    fun update(transform: (WorkoutUi) -> WorkoutUi) {
        _state.update(transform)
    }

    fun reset() {
        _state.value = WorkoutUi()
    }
}

/**
 * Full workout tracking through Health Services' [ExerciseClient] (the same API
 * Xiaomi's own workout app sits on). Metrics come straight from Health Services;
 * GPS points are streamed to the phone so the route can be drawn with MapLibre.
 */
class WorkoutService : Service(), ExerciseUpdateCallback {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var exerciseClient: ExerciseClient

    private var sessionId: String? = null
    private var kind: WorkoutKind? = null
    private var startedAt = 0L
    private var lastLocation: LocationData? = null
    private var lastLocationAt = 0L
    private var gpsDistance = 0.0
    private var distanceMeters = 0.0
    private var steps = 0
    private var calories = 0.0
    private var pointCount = 0
    private var hrSum = 0.0
    private var hrCount = 0
    private var lastHeartRate: Int? = null
    private val pending = ArrayList<JSONObject>()
    private var finishing = false

    override fun onCreate() {
        super.onCreate()
        exerciseClient = HealthServices.getClient(this).exerciseClient
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val selected = WorkoutKind.entries.firstOrNull {
                    it.name == intent.getStringExtra(EXTRA_KIND)
                } ?: WorkoutKind.WALKING
                val started = runCatching {
                    startForeground(
                        NOTIF_ID,
                        buildNotification(selected, null),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
                    )
                }.isSuccess
                if (started) {
                    begin(selected)
                } else {
                    WorkoutState.reset()
                    WorkoutState.update { it.copy(notice = "Location permission needed") }
                    stopSelf()
                }
            }

            ACTION_PAUSE -> scope.launch {
                runCatching { exerciseClient.pauseExercise() }
            }

            ACTION_RESUME -> scope.launch {
                runCatching { exerciseClient.resumeExercise() }
            }

            ACTION_END -> scope.launch {
                runCatching { exerciseClient.endExercise() }
                finish()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (sessionId != null) finish()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ start

    private fun begin(selected: WorkoutKind) {
        if (sessionId != null) return
        val id = UUID.randomUUID().toString()
        sessionId = id
        kind = selected
        startedAt = System.currentTimeMillis()
        lastLocation = null
        lastLocationAt = 0L
        gpsDistance = 0.0
        distanceMeters = 0.0
        steps = 0
        calories = 0.0
        pointCount = 0
        hrSum = 0.0
        hrCount = 0
        lastHeartRate = null
        pending.clear()
        finishing = false

        WorkoutState.reset()
        WorkoutState.update {
            WorkoutUi(
                active = true,
                typeName = selected.label,
                startedAt = startedAt,
            )
        }

        send(
            WearPaths.ROUTE_START,
            JSONObject()
                .put("id", id)
                .put("startedAt", startedAt)
                .put("type", selected.name)
                .put("typeLabel", selected.label),
        )

        exerciseClient.setUpdateCallback(ContextCompat.getMainExecutor(this), this)

        scope.launch {
            try {
                val capabilities = runCatching { exerciseClient.getCapabilities() }.getOrNull()
                val supported = runCatching {
                    capabilities?.getExerciseTypeCapabilities(selected.exerciseType)
                        ?.supportedDataTypes
                }.getOrNull().orEmpty()

                val desired = linkedSetOf<DataType<*, *>>(
                    DataType.HEART_RATE_BPM,
                    DataType.STEPS_TOTAL,
                    DataType.DISTANCE_TOTAL,
                    DataType.CALORIES_TOTAL,
                )
                if (selected.gps) desired.add(DataType.LOCATION)

                val chosen: Set<DataType<*, *>> = desired
                    .filterTo(LinkedHashSet()) { it in supported }
                    .ifEmpty { desired }

                val config = ExerciseConfig.builder(selected.exerciseType)
                    .setDataTypes(chosen)
                    .setIsAutoPauseAndResumeEnabled(false)
                    .setIsGpsEnabled(selected.gps)
                    .build()

                exerciseClient.startExercise(config)
            } catch (error: Exception) {
                WorkoutState.update {
                    it.copy(notice = "Could not start workout: ${error.message}")
                }
                finish()
            }
        }
    }

    // ---------------------------------------------------------- exercise callbacks

    override fun onRegistered() = Unit

    override fun onRegistrationFailed(error: Throwable) {
        WorkoutState.update { it.copy(notice = "Health Services registration failed: ${error.message}") }
    }

    override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

    override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) = Unit

    override fun onExerciseEventReceived(event: ExerciseEvent) = Unit

    override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
        val id = sessionId ?: return
        val state = update.exerciseStateInfo.state
        val metrics = update.latestMetrics

        runCatching {
            metrics.getData(DataType.HEART_RATE_BPM).lastOrNull()?.value
        }.getOrNull()?.let { bpm ->
            val value = bpm.roundToInt()
            if (value in 20..250) {
                lastHeartRate = value
                hrSum += value
                hrCount++
                HealthSnapshot.setHeartRate(value)
            }
        }

        runCatching {
            metrics.getData(DataType.STEPS_TOTAL)?.total?.toInt()
        }.getOrNull()?.let { total -> steps = total.coerceAtLeast(0) }

        runCatching {
            metrics.getData(DataType.CALORIES_TOTAL)?.total?.toDouble()
        }.getOrNull()?.let { total -> calories = total.coerceAtLeast(0.0) }

        val healthDistance = runCatching {
            metrics.getData(DataType.DISTANCE_TOTAL)?.total?.toDouble()
        }.getOrNull()?.takeIf { it >= 0.0 }

        val locations = runCatching { metrics.getData(DataType.LOCATION) }.getOrNull().orEmpty()
        locations.lastOrNull()?.value?.let { loc ->
            val now = System.currentTimeMillis()
            lastLocation?.let { previous ->
                val step = haversineMeters(previous.latitude, previous.longitude, loc.latitude, loc.longitude)
                val seconds = ((now - lastLocationAt).coerceAtLeast(1)) / 1000.0
                if (step >= MIN_STEP_METERS && step / seconds < MAX_SPEED_MPS) {
                    gpsDistance += step
                }
            }
            lastLocation = loc
            lastLocationAt = now

            val point = JSONObject()
                .put("id", id)
                .put("lat", loc.latitude)
                .put("lon", loc.longitude)
                .put("t", now)
                .put("acc", 0.0)
            pending += point
            pointCount++
            if (pending.size >= SEND_BATCH) flushPoints()
        }

        distanceMeters = maxOf(gpsDistance, healthDistance ?: 0.0)

        val elapsedMs = update.activeDurationCheckpoint?.activeDuration?.toMillis()
            ?: (System.currentTimeMillis() - startedAt)

        WorkoutState.update {
            it.copy(
                active = true,
                paused = state.isPaused,
                elapsedMs = elapsedMs,
                distanceMeters = distanceMeters,
                steps = steps,
                calories = calories,
                heartRate = lastHeartRate,
                points = pointCount,
            )
        }

        updateNotification()

        if (state.isEnded) finish()
    }

    // ------------------------------------------------------------------ finish

    private fun finish() {
        if (finishing) return
        val id = sessionId ?: return
        finishing = true
        flushPoints()

        val endedAt = System.currentTimeMillis()
        val durationSec = ((endedAt - startedAt) / 1000).coerceAtLeast(0)
        val avgHeartRate = if (hrCount > 0) (hrSum / hrCount).roundToInt() else null

        send(
            WearPaths.ROUTE_END,
            JSONObject()
                .put("id", id)
                .put("endedAt", endedAt)
                .put("distanceMeters", distanceMeters)
                .put("steps", steps)
                .put("points", pointCount)
                .put("calories", calories)
                .put("durationSec", durationSec)
                .put("avgHeartRate", avgHeartRate ?: JSONObject.NULL)
                .put("type", kind?.name ?: "WORKOUT")
                .put("typeLabel", kind?.label ?: "Antrenman"),
        )

        runCatching { exerciseClient.clearUpdateCallbackAsync(this) }

        WorkoutState.update { it.copy(active = false, paused = false, notice = "Recording finished") }

        sessionId = null
        kind = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ---------------------------------------------------------------- location

    private fun flushPoints() {
        if (pending.isEmpty()) return
        val id = sessionId ?: return
        val batch = ArrayList(pending)
        pending.clear()

        val array = org.json.JSONArray()
        batch.forEach { array.put(it) }

        send(
            WearPaths.ROUTE_POINTS,
            JSONObject()
                .put("id", id)
                .put("points", array),
        )
    }

    // ------------------------------------------------------------ data layer

    private fun send(path: String, payload: JSONObject) {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        WearLink.send(this, path, bytes)
    }

    // --------------------------------------------------------- notification

    private fun updateNotification() {
        val selected = kind ?: return
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.notify(NOTIF_ID, buildNotification(selected, lastHeartRate)) }
    }

    private fun buildNotification(selected: WorkoutKind, heartRate: Int?) =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(selected.label)
            .setContentText(
                buildString {
                    append("%.2f km".format(distanceMeters / 1000.0))
                    heartRate?.let { append(" · ♥ $it") }
                    append(" · %d steps".format(steps))
                },
            )
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    2,
                    Intent(this, WearMainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    private fun createChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Workout", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
    }

    private fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(a), sqrt(1 - a))
    }

    companion object {
        private const val CHANNEL = "watchlink_workout"
        private const val NOTIF_ID = 45
        private const val SEND_BATCH = 4
        private const val MIN_STEP_METERS = 1.0
        private const val MAX_SPEED_MPS = 20.0

        const val ACTION_START = "com.yhcramo.watchlink.wear.WORKOUT_START"
        const val ACTION_PAUSE = "com.yhcramo.watchlink.wear.WORKOUT_PAUSE"
        const val ACTION_RESUME = "com.yhcramo.watchlink.wear.WORKOUT_RESUME"
        const val ACTION_END = "com.yhcramo.watchlink.wear.WORKOUT_END"
        const val EXTRA_KIND = "kind"

        fun start(context: Context, kind: WorkoutKind) {
            context.startForegroundService(
                Intent(context, WorkoutService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_KIND, kind.name),
            )
        }

        fun pause(context: Context) {
            context.startService(
                Intent(context, WorkoutService::class.java).setAction(ACTION_PAUSE),
            )
        }

        fun resume(context: Context) {
            context.startService(
                Intent(context, WorkoutService::class.java).setAction(ACTION_RESUME),
            )
        }

        fun end(context: Context) {
            context.startService(
                Intent(context, WorkoutService::class.java).setAction(ACTION_END),
            )
        }
    }
}
