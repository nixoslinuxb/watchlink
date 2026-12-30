package com.yhcramo.watchlink.wear

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Records a walk / ride: GPS track, step delta and distance.
 *
 * The watch only collects points; the phone draws the map. Points are streamed as
 * they arrive so a long session never has to fit in a single link Layer message.
 */
class RouteRecordingService : Service(), LocationListener {

    private lateinit var locationManager: LocationManager

    private var sessionId: String? = null
    private var startedAt = 0L
    private var stepsBaseline: Int? = null
    private var distance = 0.0
    private var lastLocation: Location? = null
    private var pointCount = 0
    private var lastSentIndex = 0
    private val pending = ArrayList<JSONObject>()

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LocationManager::class.java)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForegroundWithNotification()
                begin()
            }

            ACTION_STOP -> {
                finish()
                stopSelf()
            }

            else -> startForegroundWithNotification()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ------------------------------------------------------------------ state

    private fun begin() {
        if (sessionId != null) return

        if (!hasLocationPermission()) {
            RouteState.setNotice("Location permission needed")
            stopSelf()
            return
        }

        sessionId = UUID.randomUUID().toString()
        startedAt = System.currentTimeMillis()
        distance = 0.0
        pointCount = 0
        lastSentIndex = 0
        lastLocation = null
        pending.clear()
        stepsBaseline = HealthSnapshot.steps.value

        RouteState.markRunning(sessionId!!, startedAt)

        send(
            WearPaths.ROUTE_START,
            JSONObject()
                .put("id", sessionId)
                .put("startedAt", startedAt),
        )

        startLocationUpdates()
    }

    @SuppressLint("MissingPermission")
    private fun startLocationUpdates() {
        runCatching {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                LOCATION_INTERVAL_MS,
                0f,
                this,
                Looper.getMainLooper(),
            )
            locationManager.requestLocationUpdates(
                LocationManager.NETWORK_PROVIDER,
                LOCATION_INTERVAL_MS,
                0f,
                this,
                Looper.getMainLooper(),
            )
        }.onFailure {
            RouteState.setNotice("Could not start GPS")
        }
    }

    private fun finish() {
        val id = sessionId ?: return
        runCatching {
            locationManager.removeUpdates(this)
        }

        flushPoints()

        val steps = stepsBaseline?.let { base ->
            HealthSnapshot.steps.value?.let { (it - base).coerceAtLeast(0) }
        }

        send(
            WearPaths.ROUTE_END,
            JSONObject()
                .put("id", id)
                .put("endedAt", System.currentTimeMillis())
                .put("distanceMeters", distance)
                .put("steps", steps ?: JSONObject.NULL)
                .put("points", pointCount),
        )

        RouteState.markFinished()
        sessionId = null
        stepsBaseline = null
        lastLocation = null
    }

    override fun onDestroy() {
        runCatching { locationManager.removeUpdates(this) }
        if (sessionId != null) finish()
        super.onDestroy()
    }

    // --------------------------------------------------------------- location

    override fun onLocationChanged(location: Location) {
        val id = sessionId ?: return

        lastLocation?.let { previous ->
            // Ignore jitter: sub-3 m hops and unrealistically fast jumps.
            val step = previous.distanceTo(location)
            val seconds = (location.time - previous.time).coerceAtLeast(1) / 1000.0
            val speed = step / seconds
            if (step >= MIN_STEP_METERS && speed < MAX_SPEED_MPS) {
                distance += step
            }
        }
        lastLocation = location

        val point = JSONObject()
            .put("id", id)
            .put("lat", location.latitude)
            .put("lon", location.longitude)
            .put("t", location.time)
            .put("acc", location.accuracy.toDouble())

        pending += point
        pointCount++

        RouteState.update(pointCount, distance)
        updateNotification()

        // Buckle points up so we do not send hundreds of tiny messages.
        if (pending.size >= SEND_BATCH) flushPoints()
    }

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
        lastSentIndex += batch.size
    }

    @Deprecated("Required by the platform on older API levels")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    override fun onProviderEnabled(provider: String) = Unit

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            RouteState.setNotice("GPS is off")
        }
    }

    // ------------------------------------------------------------ data layer

    private fun send(path: String, payload: JSONObject) {
        val bytes = payload.toString().toByteArray(Charsets.UTF_8)
        WearLink.send(this, path, bytes)
    }

    // --------------------------------------------------------- notification

    private fun startForegroundWithNotification() {
        startForeground(
            NOTIF_ID,
            buildNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            } else {
                0
            },
        )
    }

    private fun updateNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        runCatching { manager.notify(NOTIF_ID, buildNotification()) }
    }

    private fun buildNotification() = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_menu_mylocation)
        .setContentTitle("Recording route")
        .setContentText(
            "%.2f km · %d points".format(distance / 1000.0, pointCount),
        )
        .setOngoing(true)
        .setSilent(true)
        .setContentIntent(
            PendingIntent.getActivity(
                this,
                1,
                Intent(this, WearMainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ),
        )
        .build()

    private fun createChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Route recording", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            },
        )
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    companion object {
        private const val CHANNEL = "watchlink_route"
        private const val NOTIF_ID = 44
        private const val LOCATION_INTERVAL_MS = 5_000L
        private const val MIN_STEP_METERS = 3.0
        private const val MAX_SPEED_MPS = 12.0
        private const val SEND_BATCH = 4

        const val ACTION_START = "com.yhcramo.watchlink.wear.ROUTE_START"
        const val ACTION_STOP = "com.yhcramo.watchlink.wear.ROUTE_STOP"

        fun start(context: Context) {
            context.startForegroundService(
                Intent(context, RouteRecordingService::class.java).setAction(ACTION_START),
            )
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, RouteRecordingService::class.java).setAction(ACTION_STOP),
            )
        }
    }
}

/** Live state of the current recording, shared with the UI. */
object RouteState {
    private val _recording = MutableStateFlow(false)
    val recording = _recording.asStateFlow()

    private val _points = MutableStateFlow(0)
    val points = _points.asStateFlow()

    private val _distanceMeters = MutableStateFlow(0.0)
    val distanceMeters = _distanceMeters.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice = _notice.asStateFlow()

    private var sessionId: String? = null
    private var startedAt = 0L

    fun markRunning(id: String, at: Long) {
        sessionId = id
        startedAt = at
        _recording.value = true
        _points.value = 0
        _distanceMeters.value = 0.0
        _notice.value = null
    }

    fun update(points: Int, meters: Double) {
        _points.value = points
        _distanceMeters.value = meters
    }

    fun markFinished() {
        _recording.value = false
    }

    fun setNotice(message: String?) {
        _notice.value = message
    }
}

/** Straight-line helper kept for quick sanity checks in the UI. */
internal fun distanceMeters(a: DoubleArray, b: DoubleArray): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(b[0] - a[0])
    val dLon = Math.toRadians(b[1] - a[1])
    val lat1 = Math.toRadians(a[0])
    val lat2 = Math.toRadians(b[0])
    val h = sin(dLat / 2) * sin(dLat / 2) +
        cos(lat1) * cos(lat2) * sin(dLon / 2) * sin(dLon / 2)
    return 2 * r * atan2(sqrt(h), sqrt(1 - h))
}
