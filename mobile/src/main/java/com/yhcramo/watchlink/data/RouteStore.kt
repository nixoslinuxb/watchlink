package com.yhcramo.watchlink.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One GPS point of a recorded route. */
data class RoutePoint(
    val lat: Double,
    val lon: Double,
    val time: Long,
)

/** A finished (or still running) walk / ride session. */
data class RouteSession(
    val id: String,
    val startedAt: Long,
    val endedAt: Long?,
    val steps: Int?,
    val distanceMeters: Double,
    val points: List<RoutePoint>,
    val typeLabel: String? = null,
    val calories: Double? = null,
    val avgHeartRate: Int? = null,
    val durationSec: Long? = null,
) {
    val isFinished: Boolean get() = endedAt != null
}

/**
 * Collects route messages pushed by the watch and keeps them on disk, so the map
 * can be drawn without the watch being nearby.
 *
 * Sessions are stored as one small JSON file per session; there are only ever a
 * handful of them, so no database is needed.
 */
object RouteStore {

    private val _sessions = MutableStateFlow<List<RouteSession>>(emptyList())
    val sessions = _sessions.asStateFlow()

    private var dir: File? = null
    private val open = LinkedHashMap<String, MutableSession>()

    private class MutableSession(
        val id: String,
        val startedAt: Long,
        val points: MutableList<RoutePoint> = mutableListOf(),
        var endedAt: Long? = null,
        var steps: Int? = null,
        var distanceMeters: Double = 0.0,
        var typeLabel: String? = null,
        var calories: Double? = null,
        var avgHeartRate: Int? = null,
        var durationSec: Long? = null,
    )

    @Synchronized
    fun attach(context: Context) {
        if (dir != null) return
        val folder = File(context.applicationContext.filesDir, "routes")
        folder.mkdirs()
        dir = folder
        load()
    }

    fun handle(path: String, payload: ByteArray): Boolean {
        val json = runCatching { JSONObject(String(payload, Charsets.UTF_8)) }.getOrNull()
            ?: return false
        val id = json.optString("id").takeIf { it.isNotBlank() } ?: return false

        return when (path) {
            WatchLinkPaths.ROUTE_START -> {
                start(
                    id = id,
                    startedAt = json.optLong("startedAt", System.currentTimeMillis()),
                    typeLabel = json.optString("typeLabel")
                        .takeIf { it.isNotBlank() && it != "null" },
                )
                true
            }

            WatchLinkPaths.ROUTE_POINTS -> {
                val array = json.optJSONArray("points") ?: JSONArray()
                addPoints(id, array)
                true
            }

            WatchLinkPaths.ROUTE_END -> {
                finish(
                    id = id,
                    endedAt = json.optLong("endedAt", System.currentTimeMillis()),
                    steps = json.optInt("steps", -1).takeIf { it >= 0 },
                    distance = json.optDouble("distanceMeters", 0.0),
                    typeLabel = json.optString("typeLabel")
                        .takeIf { it.isNotBlank() && it != "null" },
                    calories = json.optDouble("calories", -1.0)
                        .takeIf { !it.isNaN() && it >= 0.0 },
                    avgHeartRate = json.optInt("avgHeartRate", -1).takeIf { it in 20..250 },
                    durationSec = json.optLong("durationSec", -1).takeIf { it >= 0 },
                )
                true
            }

            else -> false
        }
    }

    private fun start(id: String, startedAt: Long, typeLabel: String?) {
        open[id] = MutableSession(id, startedAt, typeLabel = typeLabel)
        publish()
    }

    private fun addPoints(id: String, array: JSONArray) {
        val session = open.getOrPut(id) { MutableSession(id, System.currentTimeMillis()) }
        for (i in 0 until array.length()) {
            val point = array.optJSONObject(i) ?: continue
            session.points += RoutePoint(
                lat = point.optDouble("lat"),
                lon = point.optDouble("lon"),
                time = point.optLong("t"),
            )
        }
        publish()
    }

    private fun finish(
        id: String,
        endedAt: Long,
        steps: Int?,
        distance: Double,
        typeLabel: String?,
        calories: Double?,
        avgHeartRate: Int?,
        durationSec: Long?,
    ) {
        val session = open.getOrPut(id) { MutableSession(id, endedAt) }
        session.endedAt = endedAt
        session.steps = steps
        session.distanceMeters = if (distance > 0) distance else computeDistance(session.points)
        if (typeLabel != null) session.typeLabel = typeLabel
        if (calories != null) session.calories = calories
        if (avgHeartRate != null) session.avgHeartRate = avgHeartRate
        if (durationSec != null) session.durationSec = durationSec
        write(session)
        open.remove(id)
        load()
    }

    // ------------------------------------------------------------------ disk

    private fun write(session: MutableSession) {
        val folder = dir ?: return
        val json = JSONObject()
            .put("id", session.id)
            .put("startedAt", session.startedAt)
            .put("endedAt", session.endedAt ?: System.currentTimeMillis())
            .put("steps", session.steps ?: JSONObject.NULL)
            .put("distanceMeters", session.distanceMeters)
            .put("typeLabel", session.typeLabel ?: JSONObject.NULL)
            .put("calories", session.calories ?: JSONObject.NULL)
            .put("avgHeartRate", session.avgHeartRate ?: JSONObject.NULL)
            .put("durationSec", session.durationSec ?: JSONObject.NULL)

        val points = JSONArray()
        session.points.forEach { point ->
            points.put(
                JSONObject()
                    .put("lat", point.lat)
                    .put("lon", point.lon)
                    .put("t", point.time),
            )
        }
        json.put("points", points)

        runCatching { File(folder, "${session.id}.json").writeText(json.toString()) }
    }

    private fun load() {
        val folder = dir ?: return
        val loaded = folder.listFiles { file -> file.extension == "json" }
            .orEmpty()
            .mapNotNull { read(it) }
            .sortedByDescending { it.startedAt }
        _sessions.value = loaded
    }

    private fun read(file: File): RouteSession? = runCatching {
        val json = JSONObject(file.readText())
        val array = json.optJSONArray("points") ?: JSONArray()
        val points = (0 until array.length()).mapNotNull { i ->
            val point = array.optJSONObject(i) ?: return@mapNotNull null
            RoutePoint(
                lat = point.optDouble("lat"),
                lon = point.optDouble("lon"),
                time = point.optLong("t"),
            )
        }
        RouteSession(
            id = json.optString("id"),
            startedAt = json.optLong("startedAt"),
            endedAt = json.optLong("endedAt").takeIf { it > 0 },
            steps = json.optInt("steps", -1).takeIf { it >= 0 },
            distanceMeters = json.optDouble("distanceMeters", computeDistance(points)),
            points = points,
            typeLabel = json.optString("typeLabel")
                .takeIf { it.isNotBlank() && it != "null" },
            calories = json.optDouble("calories", -1.0)
                .takeIf { !it.isNaN() && it >= 0.0 },
            avgHeartRate = json.optInt("avgHeartRate", -1).takeIf { it in 20..250 },
            durationSec = json.optLong("durationSec", -1).takeIf { it >= 0 },
        )
    }.getOrNull()

    private fun publish() {
        val running = open.values.map {
            RouteSession(
                id = it.id,
                startedAt = it.startedAt,
                endedAt = null,
                steps = it.steps,
                distanceMeters = if (it.distanceMeters > 0) {
                    it.distanceMeters
                } else {
                    computeDistance(it.points)
                },
                points = it.points.toList(),
                typeLabel = it.typeLabel,
                calories = it.calories,
                avgHeartRate = it.avgHeartRate,
                durationSec = it.durationSec,
            )
        }
        _sessions.value = (running + _sessions.value.filter { saved ->
            running.none { it.id == saved.id }
        }).sortedByDescending { it.startedAt }
    }

    fun delete(session: RouteSession) {
        val folder = dir ?: return
        runCatching { File(folder, "${session.id}.json").delete() }
        open.remove(session.id)
        load()
    }

    private fun computeDistance(points: List<RoutePoint>): Double {
        var meters = 0.0
        for (i in 1 until points.size) {
            meters += haversine(points[i - 1], points[i])
        }
        return meters
    }

    private fun haversine(a: RoutePoint, b: RoutePoint): Double {
        val r = 6371000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val h = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(lat1) * kotlin.math.cos(lat2) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * r * kotlin.math.atan2(kotlin.math.sqrt(h), kotlin.math.sqrt(1 - h))
    }
}
