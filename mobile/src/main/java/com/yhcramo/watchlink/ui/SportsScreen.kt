package com.yhcramo.watchlink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yhcramo.watchlink.R
import com.yhcramo.watchlink.data.RoutePoint
import com.yhcramo.watchlink.data.RouteSession
import com.yhcramo.watchlink.ui.theme.CaloriesAccent
import com.yhcramo.watchlink.ui.theme.DistanceAccent
import com.yhcramo.watchlink.ui.theme.FloorsAccent
import com.yhcramo.watchlink.ui.theme.StepsAccent
import com.yhcramo.watchlink.ui.theme.VioletAccent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/** "Workouts" tab: liquid glass summary, CTA and recorded route sessions. */
@Composable
fun SportsScreen(
    sessions: List<RouteSession>,
    connected: Boolean,
    onOpenMap: (String?) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                GlassHeader(
                    title = "Workouts",
                    subtitle = "Recorded routes and maps",
                ) {
                    GlassPill(
                        text = if (connected) "Watch connected" else "Watch not connected",
                        color = if (connected) StepsAccent else Color.White.copy(alpha = 0.45f),
                    )
                }
            }

            item { SportsOverview(sessions) }

            if (sessions.isEmpty()) {
                item { EmptySportsCard(connected) }
            } else {
                item { MapCtaCard(onClick = { onOpenMap(null) }) }
                item { GlassSectionLabel("ROUTES · ${sessions.size}") }
                items(sessions, key = { it.id }) { session ->
                    SessionCard(session, onOpenMap = { onOpenMap(session.id) })
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- overview */

@Composable
private fun SportsOverview(sessions: List<RouteSession>) {
    val totalMeters = sessions.sumOf { it.distanceMeters }
    val totalSeconds = sessions.sumOf { sessionDurationSec(it) ?: 0L }
    val totalSteps = sessions.sumOf { (it.steps ?: 0).toLong() }

    GlassSurface(
        radius = 30.dp,
        glowColor = StepsAccent,
        glowAlpha = 0.26f,
        glowCenter = Offset(0.02f, 0f),
        glowRadius = 1.1f,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassAccentBadge(R.drawable.ic_run, StepsAccent, size = 38.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "TOTAL",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.2.sp,
                        color = Color.White.copy(alpha = 0.5f),
                    )
                    Text(
                        text = if (sessions.isEmpty()) "No routes yet" else "${sessions.size} route sessions",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OverviewStat(
                    modifier = Modifier.weight(1f),
                    value = "%.2f".format(totalMeters / 1000.0),
                    unit = "km",
                    label = "Distance",
                    accent = DistanceAccent,
                )
                StatDivider()
                OverviewStat(
                    modifier = Modifier.weight(1f),
                    value = formatDuration(totalSeconds),
                    unit = null,
                    label = "Time",
                    accent = VioletAccent,
                )
                StatDivider()
                OverviewStat(
                    modifier = Modifier.weight(1f),
                    value = formatSteps(totalSteps.toInt()),
                    unit = null,
                    label = "Steps",
                    accent = StepsAccent,
                )
            }
        }
    }
}

@Composable
private fun StatDivider() {
    Box(
        Modifier
            .width(1.dp)
            .height(34.dp)
            .background(Color.White.copy(alpha = 0.12f)),
    )
}

@Composable
private fun OverviewStat(
    modifier: Modifier = Modifier,
    value: String,
    unit: String?,
    label: String,
    accent: Color,
) {
    Column(
        modifier = modifier.padding(horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = value,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
            )
            if (unit != null) {
                Spacer(Modifier.width(3.dp))
                Text(
                    text = unit,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}

/* -------------------------------------------------------------------- CTA */

@Composable
private fun MapCtaCard(onClick: () -> Unit) {
    GlassSurface(
        modifier = Modifier.clickable(onClick = onClick),
        radius = 26.dp,
        tintAlpha = 0f,
        dimAlpha = 0f,
        blurRadius = 22.dp,
        glowColor = StepsAccent,
        glowAlpha = 0.55f,
        glowCenter = Offset(0.05f, 0.1f),
        glowRadius = 1.1f,
        fillBrush = Brush.linearGradient(
            listOf(
                Color(0xFF4D7CFF).copy(alpha = 0.62f),
                Color(0xFF00C8B4).copy(alpha = 0.44f),
            ),
        ),
        contentPadding = PaddingValues(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_map),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = Color.White,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Open map",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "View all routes on the map",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_arrow_forward),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = Color.White.copy(alpha = 0.9f),
            )
        }
    }
}

/* ------------------------------------------------------------------ empty */

@Composable
private fun EmptySportsCard(connected: Boolean) {
    GlassSurface(
        radius = 30.dp,
        glowColor = DistanceAccent,
        glowAlpha = 0.24f,
        glowCenter = Offset(0.9f, 0f),
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassAccentBadge(R.drawable.ic_run, DistanceAccent, size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = "No recorded routes yet",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = if (connected) "Watch connected · ready to record" else "Watch not connected",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            GuideStep("1", "Open Watch Link on the watch and go to Workouts.", StepsAccent)
            GuideStep("2", "Pick Walking, Running, Biking or Hiking.", DistanceAccent)
            GuideStep("3", "Record outdoors; when finished the route appears here on the map.", VioletAccent)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Location must be enabled on the watch for GPS points.",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.5f),
            )
        }
    }
}

@Composable
private fun GuideStep(number: String, text: String, accent: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(RoundedCornerShape(50))
                .background(accent.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = number,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.82f),
        )
    }
}

/* ----------------------------------------------------------- session card */

private fun accentFor(session: RouteSession): Color =
    when (displayWorkoutLabel(session.typeLabel).lowercase(Locale.ENGLISH)) {
        "walking" -> StepsAccent
        "running" -> CaloriesAccent
        "biking" -> DistanceAccent
        "hiking" -> FloorsAccent
        else -> DistanceAccent
    }

@Composable
private fun SessionCard(session: RouteSession, onOpenMap: () -> Unit) {
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("d MMMM yyyy · HH:mm", Locale.ENGLISH)
    }
    val started = Instant.ofEpochMilli(session.startedAt).atZone(ZoneId.systemDefault())
    val accent = accentFor(session)
    val duration = sessionDurationSec(session)
    val running = !session.isFinished

    GlassSurface(
        radius = 30.dp,
        glowColor = accent,
        glowAlpha = 0.22f,
        glowCenter = Offset(0.95f, 0f),
        glowRadius = 1.0f,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassAccentBadge(R.drawable.ic_distance, accent, size = 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = displayWorkoutLabel(session.typeLabel),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.4.sp,
                        color = accent,
                    )
                    Text(
                        text = started.format(dateFormatter),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                }
                if (running) {
                    GlassPill("Recording", StepsAccent, dot = true)
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "%.2f".format(session.distanceMeters / 1000.0),
                    fontSize = 34.sp,
                    lineHeight = 36.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    letterSpacing = (-0.5).sp,
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = "km",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(bottom = 5.dp),
                )
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "TIME",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.1.sp,
                        color = Color.White.copy(alpha = 0.45f),
                    )
                    Text(
                        text = duration?.let(::formatDuration) ?: "in progress",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.92f),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            RoutePreview(points = session.points, accent = accent)
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniStat(
                    modifier = Modifier.weight(1f),
                    value = session.steps?.let(::formatSteps) ?: "—",
                    label = "Steps",
                )
                session.calories?.let { kcal ->
                    MiniStat(
                        modifier = Modifier.weight(1f),
                        value = kcal.toInt().toString(),
                        label = "kcal",
                    )
                }
                session.avgHeartRate?.let { bpm ->
                    MiniStat(
                        modifier = Modifier.weight(1f),
                        value = bpm.toString(),
                        label = "bpm",
                    )
                }
                MiniStat(
                    modifier = Modifier.weight(1f),
                    value = session.points.size.toString(),
                    label = "Points",
                )
            }

            Spacer(Modifier.height(14.dp))
            GlassButton(
                text = "Show on map",
                onClick = onOpenMap,
                modifier = Modifier.fillMaxWidth(),
                iconRes = R.drawable.ic_map,
                compact = true,
                accent = session.points.size >= 2,
                accentStart = accent,
                accentEnd = Color(0xFF4D7CFF),
            )
        }
    }
}

@Composable
private fun MiniStat(
    modifier: Modifier = Modifier,
    value: String,
    label: String,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.055f))
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f)),
                ),
                shape = RoundedCornerShape(16.dp),
            )
            .padding(horizontal = 8.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp,
            color = Color.White.copy(alpha = 0.5f),
        )
    }
}

/* ----------------------------------------------------------- route preview */

@Composable
private fun RoutePreview(
    points: List<RoutePoint>,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
            .clip(shape)
            .background(Color.White.copy(alpha = 0.045f))
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.04f)),
                ),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (points.size >= 2) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            ) {
                val minLat = points.minOf { it.lat }
                val maxLat = points.maxOf { it.lat }
                val minLon = points.minOf { it.lon }
                val maxLon = points.maxOf { it.lon }
                val spanLat = max(maxLat - minLat, 1e-5)
                val spanLon = max(maxLon - minLon, 1e-5)
                val scale = min(size.width / spanLon.toFloat(), size.height / spanLat.toFloat())
                val drawW = spanLon.toFloat() * scale
                val drawH = spanLat.toFloat() * scale
                val offX = (size.width - drawW) / 2f
                val offY = (size.height - drawH) / 2f

                fun project(p: RoutePoint): Offset = Offset(
                    x = offX + ((p.lon - minLon).toFloat() * scale),
                    y = offY + drawH - ((p.lat - minLat).toFloat() * scale),
                )

                val path = Path()
                points.forEachIndexed { index, point ->
                    val o = project(point)
                    if (index == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                }
                drawPath(
                    path = path,
                    brush = Brush.linearGradient(listOf(accent, Color(0xFF7EA8FF))),
                    style = Stroke(
                        width = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
                val start = project(points.first())
                val end = project(points.last())
                drawCircle(color = accent.copy(alpha = 0.30f), radius = 9.dp.toPx(), center = start)
                drawCircle(color = accent, radius = 4.dp.toPx(), center = start)
                drawCircle(color = Color.White.copy(alpha = 0.22f), radius = 9.dp.toPx(), center = end)
                drawCircle(color = Color.White, radius = 4.dp.toPx(), center = end)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_distance),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Color.White.copy(alpha = 0.45f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "No GPS points · keep location on in the watch",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
        }
    }
}
