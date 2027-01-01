package com.yhcramo.watchlink.ui

/** "2 053" style grouping for step counts. */
fun formatSteps(steps: Int): String {
    val digits = steps.toString()
    val out = StringBuilder()
    digits.forEachIndexed { index, c ->
        if (index > 0 && (digits.length - index) % 3 == 0) out.append(' ')
        out.append(c)
    }
    return out.toString()
}

/** "45 sn", "2 dk 50 sn", "1 sa 04 dk". */
fun formatDuration(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0)
    return when {
        seconds < 60 -> "$seconds s"
        seconds < 3600 -> "%d min %02d s".format(seconds / 60, seconds % 60)
        else -> "%d h %02d min".format(seconds / 3600, (seconds % 3600) / 60)
    }
}

/** Total seconds of a route session, or null while it is still running. */
fun sessionDurationSec(session: com.yhcramo.watchlink.data.RouteSession): Long? {
    session.durationSec?.let { return it }
    val ended = session.endedAt ?: return null
    return ((ended - session.startedAt).coerceAtLeast(0)) / 1000
}

fun shortSource(source: String): String = when {
    source.contains("Health", ignoreCase = true) -> "Health"
    source.contains("sensor", ignoreCase = true) -> "sensor"
    else -> source
}

/**
 * Sessions recorded before the app was translated store Turkish type labels
 * ("Yürüyüş", "Koşu", …); show them in English without rewriting the files.
 */
fun displayWorkoutLabel(label: String?): String {
    val raw = label?.trim().orEmpty()
    if (raw.isEmpty()) return "Route"
    return when (raw.lowercase(java.util.Locale.ENGLISH)) {
        "yürüyüş", "yuruyus" -> "Walking"
        "koşu", "kosu" -> "Running"
        "bisiklet" -> "Biking"
        "doğa yürüyüşü", "doga yuruyusu", "doğa", "doga" -> "Hiking"
        "serbest antrenman" -> "Free workout"
        else -> raw
    }
}
