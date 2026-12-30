package com.yhcramo.watchlink.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.yhcramo.watchlink.model.STEP_GOAL
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** One heart-rate sample (bpm at a point in time). */
data class HrSample(
    val at: Long,
    val bpm: Int,
)

/** Everything Watch Link knows about one calendar day, stored locally. */
data class DailyHealth(
    val day: String,
    val steps: Int? = null,
    val distanceMeters: Double? = null,
    val calories: Double? = null,
    val floors: Double? = null,
    val heartRate: Int? = null,
    val hrMin: Int? = null,
    val hrMax: Int? = null,
    val stepsSource: String? = null,
    val hrSamples: List<HrSample> = emptyList(),
    val stress: Int? = null,
    val sleepMinutes: Int? = null,
    val sleepDeepMinutes: Int? = null,
    val sleepLightMinutes: Int? = null,
    val sleepRemMinutes: Int? = null,
    val updatedAt: Long = 0L,
) {
    val distanceKm: Double get() = (distanceMeters ?: 0.0) / 1000.0
}

/**
 * Local-only health history. There is no account, no cloud and no network call here:
 * the watch pushes snapshots over Watch Link's Bluetooth link and this store keeps one
 * small JSON file per day under `files/health/`.
 */
object HealthStore {

    private const val PREFS = "watchlink_health_prefs"
    private const val KEY_STEP_GOAL = "step_goal"
    private const val MAX_SAMPLES = 1000
    private const val MIN_SAMPLE_GAP_MS = 30_000L

    private val _days = MutableStateFlow<List<DailyHealth>>(emptyList())
    val days = _days.asStateFlow()

    private val _stepGoal = MutableStateFlow(STEP_GOAL)
    val stepGoal = _stepGoal.asStateFlow()

    private var dir: File? = null
    private var prefs: SharedPreferences? = null
    private val map = LinkedHashMap<String, DailyHealth>()

    @Synchronized
    fun attach(context: Context) {
        val appContext = context.applicationContext
        if (prefs == null) {
            val p = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs = p
            _stepGoal.value = p.getInt(KEY_STEP_GOAL, STEP_GOAL).coerceIn(1_000, 200_000)
        }
        if (dir != null) return

        val folder = File(appContext.filesDir, "health").apply { mkdirs() }
        dir = folder
        map.clear()
        folder.listFiles { file -> file.extension == "json" }
            .orEmpty()
            .mapNotNull { read(it) }
            .forEach { map[it.day] = it }
        publish()
    }

    /** Called by [LinkMessageDispatcher] for every incoming link message. */
    fun handle(path: String, payload: ByteArray): Boolean {
        if (path != WatchLinkPaths.PONG &&
            path != WatchLinkPaths.STEPS &&
            path != WatchLinkPaths.HEALTH
        ) {
            return false
        }
        if (dir == null) return false
        val json = runCatching { JSONObject(String(payload, Charsets.UTF_8)) }.getOrNull()
            ?: return false
        apply(json)
        return true
    }

    fun setStepGoal(goal: Int) {
        val clamped = goal.coerceIn(1_000, 200_000)
        _stepGoal.value = clamped
        prefs?.edit { putInt(KEY_STEP_GOAL, clamped) }
    }

    /** Deletes every stored health record; the settings (step goal) stay. */
    fun deleteAll() {
        val folder = dir ?: return
        folder.listFiles { file -> file.extension == "json" }.orEmpty().forEach { it.delete() }
        map.clear()
        publish()
    }

    // ---------------------------------------------------------------- ingest

    @Synchronized
    private fun apply(json: JSONObject) {
        val now = System.currentTimeMillis()
        val rawTs = json.optLong("ts", now)
        val ts = if (rawTs in 1_500_000_000_000L..(now + 86_400_000L)) rawTs else now
        val day = LocalDate.ofInstant(Instant.ofEpochMilli(ts), ZoneId.systemDefault()).toString()
        val prev = map[day] ?: DailyHealth(day = day)

        val steps = json.optInt("steps", -1).takeIf { it >= 0 }
        val distance = json.optDouble("distanceMeters", -1.0)
            .takeIf { !it.isNaN() && it >= 0.0 }
        val calories = json.optDouble("calories", -1.0)
            .takeIf { !it.isNaN() && it >= 0.0 }
        val floors = json.optDouble("floors", -1.0)
            .takeIf { !it.isNaN() && it >= 0.0 }
        val heartRate = json.optInt("heartRate", -1).takeIf { it in 20..250 }
        val source = json.optString("stepsSource")
            .takeIf { it.isNotBlank() && it != "null" }
        val stress = json.optInt("stress", -1).takeIf { it in 0..100 }
        val sleepMinutes = json.optInt("sleepMinutes", -1).takeIf { it >= 0 }
        val sleepDeep = json.optInt("sleepDeep", -1).takeIf { it >= 0 }
        val sleepLight = json.optInt("sleepLight", -1).takeIf { it >= 0 }
        val sleepRem = json.optInt("sleepRem", -1).takeIf { it >= 0 }

        val samples = prev.hrSamples.toMutableList()
        if (heartRate != null) {
            val last = samples.lastOrNull()
            if (last == null || ts - last.at >= MIN_SAMPLE_GAP_MS || ts < last.at) {
                samples.add(HrSample(ts, heartRate))
            } else {
                samples[samples.lastIndex] = HrSample(ts, heartRate)
            }
            if (samples.size > MAX_SAMPLES) {
                val trimmed = samples.subList(samples.size - MAX_SAMPLES, samples.size).toList()
                samples.clear()
                samples.addAll(trimmed)
            }
        }

        val hrMin = when {
            samples.isNotEmpty() -> samples.minOf { it.bpm }
            else -> prev.hrMin
        }
        val hrMax = when {
            samples.isNotEmpty() -> samples.maxOf { it.bpm }
            else -> prev.hrMax
        }

        val updated = prev.copy(
            day = day,
            steps = steps ?: prev.steps,
            distanceMeters = distance ?: prev.distanceMeters,
            calories = calories ?: prev.calories,
            floors = floors ?: prev.floors,
            heartRate = heartRate ?: prev.heartRate,
            hrMin = hrMin,
            hrMax = hrMax,
            stepsSource = source ?: prev.stepsSource,
            hrSamples = samples.toList(),
            stress = stress ?: prev.stress,
            sleepMinutes = sleepMinutes ?: prev.sleepMinutes,
            sleepDeepMinutes = sleepDeep ?: prev.sleepDeepMinutes,
            sleepLightMinutes = sleepLight ?: prev.sleepLightMinutes,
            sleepRemMinutes = sleepRem ?: prev.sleepRemMinutes,
            updatedAt = maxOf(prev.updatedAt, now),
        )

        map[day] = updated
        write(updated)
        publish()
    }

    // ------------------------------------------------------------------ disk

    private fun write(day: DailyHealth) {
        val folder = dir ?: return
        val json = JSONObject()
            .put("day", day.day)
            .put("steps", day.steps ?: JSONObject.NULL)
            .put("distanceMeters", day.distanceMeters ?: JSONObject.NULL)
            .put("calories", day.calories ?: JSONObject.NULL)
            .put("floors", day.floors ?: JSONObject.NULL)
            .put("heartRate", day.heartRate ?: JSONObject.NULL)
            .put("hrMin", day.hrMin ?: JSONObject.NULL)
            .put("hrMax", day.hrMax ?: JSONObject.NULL)
            .put("stepsSource", day.stepsSource ?: JSONObject.NULL)
            .put("stress", day.stress ?: JSONObject.NULL)
            .put("sleepMinutes", day.sleepMinutes ?: JSONObject.NULL)
            .put("sleepDeep", day.sleepDeepMinutes ?: JSONObject.NULL)
            .put("sleepLight", day.sleepLightMinutes ?: JSONObject.NULL)
            .put("sleepRem", day.sleepRemMinutes ?: JSONObject.NULL)
            .put("updatedAt", day.updatedAt)

        val samples = JSONArray()
        day.hrSamples.forEach { sample ->
            samples.put(JSONObject().put("at", sample.at).put("bpm", sample.bpm))
        }
        json.put("hrSamples", samples)

        runCatching { File(folder, "health-${day.day}.json").writeText(json.toString()) }
    }

    private fun read(file: File): DailyHealth? = runCatching {
        val json = JSONObject(file.readText())
        val array = json.optJSONArray("hrSamples") ?: JSONArray()
        val samples = (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            HrSample(at = item.optLong("at"), bpm = item.optInt("bpm"))
        }
        DailyHealth(
            day = json.optString("day").ifBlank { file.nameWithoutExtension.removePrefix("health-") },
            steps = json.optInt("steps", -1).takeIf { it >= 0 },
            distanceMeters = json.optDouble("distanceMeters", -1.0)
                .takeIf { !it.isNaN() && it >= 0.0 },
            calories = json.optDouble("calories", -1.0)
                .takeIf { !it.isNaN() && it >= 0.0 },
            floors = json.optDouble("floors", -1.0)
                .takeIf { !it.isNaN() && it >= 0.0 },
            heartRate = json.optInt("heartRate", -1).takeIf { it in 20..250 },
            hrMin = json.optInt("hrMin", -1).takeIf { it in 20..250 },
            hrMax = json.optInt("hrMax", -1).takeIf { it in 20..250 },
            stepsSource = json.optString("stepsSource")
                .takeIf { it.isNotBlank() && it != "null" },
            hrSamples = samples,
            stress = json.optInt("stress", -1).takeIf { it in 0..100 },
            sleepMinutes = json.optInt("sleepMinutes", -1).takeIf { it >= 0 },
            sleepDeepMinutes = json.optInt("sleepDeep", -1).takeIf { it >= 0 },
            sleepLightMinutes = json.optInt("sleepLight", -1).takeIf { it >= 0 },
            sleepRemMinutes = json.optInt("sleepRem", -1).takeIf { it >= 0 },
            updatedAt = json.optLong("updatedAt", 0L),
        )
    }.getOrNull()

    private fun publish() {
        _days.value = map.values.sortedByDescending { it.day }
    }
}
