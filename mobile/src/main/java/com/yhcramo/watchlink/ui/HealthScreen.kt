package com.yhcramo.watchlink.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yhcramo.watchlink.R
import com.yhcramo.watchlink.data.DailyHealth
import com.yhcramo.watchlink.data.HrSample
import com.yhcramo.watchlink.ui.theme.CaloriesAccent
import com.yhcramo.watchlink.ui.theme.DistanceAccent
import com.yhcramo.watchlink.ui.theme.FloorsAccent
import com.yhcramo.watchlink.ui.theme.HeartAccent
import com.yhcramo.watchlink.ui.theme.StepsAccent
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Health" tab: today's numbers, heart-rate history and a local 7-day step chart,
 * all drawn as liquid glass cards over the aurora backdrop.
 */
@Composable
fun HealthScreen(
    days: List<DailyHealth>,
    stepGoal: Int,
    connected: Boolean,
    onSetGoal: (Int) -> Unit,
) {
    val todayKey = LocalDate.now().toString()
    val today = days.firstOrNull { it.day == todayKey }
    var editingGoal by remember { mutableStateOf(false) }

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
            item { HealthHeader(connected) }
            item { StepsHeroCard(today, stepGoal, onEditGoal = { editingGoal = true }) }
            item { HeartRateCard(today) }
            item { MetricGrid(today) }
            item { WellnessGrid(today) }
            item { WeekStepsCard(days, stepGoal) }
            if (days.isNotEmpty()) {
                item { HistoryCard(days) }
            }
        }
    }

    if (editingGoal) {
        GoalDialog(
            current = stepGoal,
            onDismiss = { editingGoal = false },
            onConfirm = {
                onSetGoal(it)
                editingGoal = false
            },
        )
    }
}

/* ----------------------------------------------------------------- header */

@Composable
private fun HealthHeader(connected: Boolean) {
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)
    }
    GlassHeader(
        title = "Health",
        subtitle = LocalDate.now().format(dateFormatter),
    ) {
        GlassPill(
            text = if (connected) "Watch connected" else "Watch not connected",
            color = if (connected) StepsAccent else Color.White.copy(alpha = 0.45f),
        )
    }
}

/* ------------------------------------------------------------ steps hero */

@Composable
private fun StepsHeroCard(
    today: DailyHealth?,
    stepGoal: Int,
    onEditGoal: () -> Unit,
) {
    val steps = today?.steps ?: 0
    val progress = (steps.toFloat() / stepGoal).coerceIn(0f, 1f)

    GlassSurface(
        radius = 30.dp,
        glowColor = StepsAccent,
        glowAlpha = 0.28f,
        glowCenter = Offset(0.05f, 0f),
        glowRadius = 1.15f,
        contentPadding = PaddingValues(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(contentAlignment = Alignment.Center) {
                GoalRing(
                    progress = progress,
                    modifier = Modifier.size(136.dp),
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (today?.steps != null) formatSteps(steps) else "—",
                        fontSize = 26.sp,
                        lineHeight = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                    Text(
                        text = "steps",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.55f),
                    )
                }
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "DAILY STEPS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.4.sp,
                    color = Color.White.copy(alpha = 0.48f),
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "%${(progress * 100).toInt()}",
                    fontSize = 28.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Text(
                    text = "Goal ${formatSteps(stepGoal)} steps",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.6f),
                )
                Spacer(Modifier.height(10.dp))
                GlassProgressBar(
                    progress = progress,
                    startColor = StepsAccent,
                    endColor = DistanceAccent,
                )
                Spacer(Modifier.height(12.dp))
                GlassButton(
                    text = "Change goal",
                    onClick = onEditGoal,
                    iconRes = R.drawable.ic_steps,
                    compact = true,
                    expand = false,
                )
            }
        }
    }
}

@Composable
private fun GoalRing(
    progress: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val stroke = 11.dp.toPx()
        val diameter = size.minDimension - stroke
        val topLeft = Offset(
            x = (size.width - diameter) / 2f,
            y = (size.height - diameter) / 2f,
        )
        drawArc(
            color = Color.White.copy(alpha = 0.12f),
            startAngle = 135f,
            sweepAngle = 270f,
            useCenter = false,
            topLeft = topLeft,
            size = Size(diameter, diameter),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
        if (progress > 0f) {
            drawArc(
                brush = Brush.sweepGradient(
                    colorStops = arrayOf(
                        0f to DistanceAccent,
                        0.5f to StepsAccent,
                        1f to StepsAccent,
                    ),
                    center = center,
                ),
                startAngle = 135f,
                sweepAngle = 270f * progress,
                useCenter = false,
                topLeft = topLeft,
                size = Size(diameter, diameter),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
    }
}

/* -------------------------------------------------------------- heart rate */

@Composable
private fun HeartRateCard(today: DailyHealth?) {
    GlassSurface(
        radius = 28.dp,
        glowColor = HeartAccent,
        glowAlpha = 0.20f,
        glowCenter = Offset(0.95f, 0f),
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassAccentBadge(R.drawable.ic_heart, HeartAccent, size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Heart rate",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                if (today?.heartRate != null) {
                    GlassPill("Today", HeartAccent, dot = false)
                }
            }

            if (today?.heartRate == null) {
                Text(
                    text = "No heart-rate data yet. It appears within seconds while the watch is connected.",
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(top = 14.dp),
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = "${today.heartRate}",
                        fontSize = 40.sp,
                        lineHeight = 44.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = "bpm",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        val range = listOfNotNull(today.hrMin, today.hrMax).joinToString(" – ")
                        if (range.isNotBlank()) {
                            Text(
                                text = "Min / max",
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.5f),
                            )
                            Text(
                                text = "$range bpm",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    }
                }

                val samples = today.hrSamples.takeLast(80)
                if (samples.size >= 2) {
                    Spacer(Modifier.height(10.dp))
                    HeartSparkline(
                        samples = samples,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(64.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeartSparkline(samples: List<HrSample>, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val minBpm = (samples.minOf { it.bpm } - 5).coerceAtLeast(30)
        val maxBpm = (samples.maxOf { it.bpm } + 5).coerceAtLeast(minBpm + 1)
        val span = (maxBpm - minBpm).toFloat()
        val stepX = size.width / (samples.size - 1)

        val path = Path()
        samples.forEachIndexed { index, sample ->
            val x = index * stepX
            val y = size.height - ((sample.bpm - minBpm) / span) * size.height
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        val area = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(
            path = area,
            brush = Brush.verticalGradient(
                colors = listOf(HeartAccent.copy(alpha = 0.28f), Color.Transparent),
                startY = 0f,
                endY = size.height,
            ),
        )
        drawPath(
            path = path,
            brush = Brush.horizontalGradient(listOf(HeartAccent, Color(0xFFFFA36B))),
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
        )
    }
}

/* ------------------------------------------------------------ metric grid */

@Composable
private fun MetricGrid(today: DailyHealth?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        MetricCard(
            modifier = Modifier.weight(1f),
            icon = R.drawable.ic_distance,
            accent = DistanceAccent,
            value = today?.distanceMeters?.let { "%.2f".format(it / 1000.0) } ?: "—",
            unit = "km",
            label = "Distance",
        )
        MetricCard(
            modifier = Modifier.weight(1f),
            icon = R.drawable.ic_calories,
            accent = CaloriesAccent,
            value = today?.calories?.let { it.toInt().toString() } ?: "—",
            unit = "kcal",
            label = "Calories",
        )
        MetricCard(
            modifier = Modifier.weight(1f),
            icon = R.drawable.ic_floors,
            accent = FloorsAccent,
            value = today?.floors?.let { it.toInt().toString() } ?: "—",
            unit = "floors",
            label = "Floors",
        )
    }
}

@Composable
private fun MetricCard(
    modifier: Modifier = Modifier,
    icon: Int,
    accent: Color,
    value: String,
    unit: String,
    label: String,
) {
    GlassSurface(
        modifier = modifier,
        radius = 22.dp,
        glowColor = accent,
        glowAlpha = 0.16f,
        glowCenter = Offset(0.1f, 0f),
        contentPadding = PaddingValues(14.dp),
    ) {
        Column {
            GlassAccentBadge(icon, accent, size = 34.dp)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    text = unit,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.55f),
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}

/* --------------------------------------------------------- wellness grid */

@Composable
private fun WellnessGrid(today: DailyHealth?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val sleepText = today?.sleepMinutes?.let { minutes ->
            "${minutes / 60} h ${minutes % 60} min"
        } ?: "—"
        val stress = today?.stress
        WellnessCard(
            modifier = Modifier.weight(1f),
            icon = R.drawable.ic_steps,
            accent = FloorsAccent,
            value = sleepText,
            label = if (today?.sleepMinutes != null) "Sleep (estimated)" else "Sleep",
            sub = today?.sleepMinutes?.let { total ->
                val deep = today.sleepDeepMinutes ?: 0
                val light = today.sleepLightMinutes ?: 0
                val rem = today.sleepRemMinutes ?: 0
                "Deep ${deep}m · Light ${light}m · REM ${rem}m"
            },
        )
        WellnessCard(
            modifier = Modifier.weight(1f),
            icon = R.drawable.ic_heart,
            accent = HeartAccent,
            value = stress?.let { "$it" } ?: "—",
            label = "Stress (estimated)",
            sub = stress?.let { level ->
                when {
                    level < 30 -> "Low"
                    level < 60 -> "Medium"
                    else -> "High"
                }
            },
        )
    }
}

@Composable
private fun WellnessCard(
    modifier: Modifier = Modifier,
    icon: Int,
    accent: Color,
    value: String,
    label: String,
    unit: String = "",
    sub: String? = null,
    subAccent: Color? = null,
) {
    GlassSurface(
        modifier = modifier,
        radius = 22.dp,
        glowColor = accent,
        glowAlpha = 0.16f,
        glowCenter = Offset(0.1f, 0f),
        contentPadding = PaddingValues(14.dp),
    ) {
        Column {
            GlassAccentBadge(icon, accent, size = 34.dp)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = value,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
                if (unit.isNotBlank()) {
                    Spacer(Modifier.width(3.dp))
                    Text(
                        text = unit,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.55f),
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
            )
            if (sub != null) {
                Text(
                    text = sub,
                    fontSize = 10.sp,
                    lineHeight = 13.sp,
                    color = subAccent ?: Color.White.copy(alpha = 0.5f),
                    maxLines = 2,
                )
            }
        }
    }
}

/* ------------------------------------------------------------- week chart */

@Composable
private fun WeekStepsCard(days: List<DailyHealth>, stepGoal: Int) {
    val byDay = remember(days) { days.associateBy { it.day } }
    val week = remember(days) {
        val today = LocalDate.now()
        (6 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            date to byDay[date.toString()]
        }
    }
    val maxValue = maxOf(stepGoal, week.maxOfOrNull { it.second?.steps ?: 0 } ?: 0, 1)
    val trackColor = Color.White.copy(alpha = 0.07f)
    val goalColor = Color.White.copy(alpha = 0.38f)

    GlassSurface(
        radius = 28.dp,
        glowColor = StepsAccent,
        glowAlpha = 0.16f,
        glowCenter = Offset(0.95f, 0f),
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Last 7 days",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                GlassPill("steps", StepsAccent, dot = false)
            }
            Spacer(Modifier.height(14.dp))
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(130.dp),
            ) {
                val slot = size.width / week.size
                val barWidth = slot * 0.44f
                val goalY = size.height * (1f - stepGoal / maxValue.toFloat())

                week.forEachIndexed { index, (_, day) ->
                    val left = index * slot + (slot - barWidth) / 2f
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(left, 0f),
                        size = Size(barWidth, size.height),
                        cornerRadius = CornerRadius(8.dp.toPx()),
                    )
                    val steps = day?.steps ?: 0
                    if (steps > 0) {
                        val barHeight = (steps / maxValue.toFloat()) * size.height
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(DistanceAccent, StepsAccent),
                                startY = size.height - barHeight,
                                endY = size.height,
                            ),
                            topLeft = Offset(left, size.height - barHeight),
                            size = Size(barWidth, barHeight),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                        )
                    }
                }
                drawLine(
                    color = goalColor,
                    start = Offset(0f, goalY),
                    end = Offset(size.width, goalY),
                    strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth()) {
                val labelFormatter = remember { DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH) }
                week.forEachIndexed { index, (date, _) ->
                    Text(
                        text = date.format(labelFormatter).take(3),
                        fontSize = 11.sp,
                        fontWeight = if (index == week.lastIndex) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (index == week.lastIndex) {
                            Color.White.copy(alpha = 0.9f)
                        } else {
                            Color.White.copy(alpha = 0.5f)
                        },
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/* ------------------------------------------------------------- history */

@Composable
private fun HistoryCard(days: List<DailyHealth>) {
    val formatter = remember { DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH) }
    GlassSurface(
        radius = 28.dp,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = "History",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            days.take(30).forEachIndexed { index, day ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color.White.copy(alpha = 0.06f)),
                    )
                }
                val label = runCatching { LocalDate.parse(day.day).format(formatter) }
                    .getOrDefault(day.day)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlassAccentBadge(R.drawable.ic_steps, StepsAccent, size = 34.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White,
                        )
                        val sub = buildList {
                            day.distanceMeters?.let { add("%.2f km".format(it / 1000.0)) }
                            day.heartRate?.let { add("♥ $it") }
                        }.joinToString(" · ")
                        if (sub.isNotBlank()) {
                            Text(
                                text = sub,
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.5f),
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = day.steps?.let(::formatSteps) ?: "—",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                        )
                        Text(
                            text = "steps",
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.5f),
                        )
                    }
                }
            }
        }
    }
}

/* ---------------------------------------------------------------- dialog */

@Composable
private fun GoalDialog(
    current: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var text by remember { mutableStateOf(current.toString()) }
    val parsed = text.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0D1424),
        titleContentColor = Color.White,
        textContentColor = Color.White.copy(alpha = 0.82f),
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = "Step goal",
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { input -> text = input.filter(Char::isDigit).take(6) },
                label = { Text("Daily step goal") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = StepsAccent,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.25f),
                    focusedLabelColor = StepsAccent,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.55f),
                    cursorColor = StepsAccent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                ),
            )
        },
        confirmButton = {
            GlassButton(
                text = "Save",
                onClick = { parsed?.let(onConfirm) },
                enabled = parsed != null && parsed in 1_000..200_000,
                accent = true,
                accentStart = StepsAccent,
                accentEnd = DistanceAccent,
                compact = true,
                expand = false,
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = Color.White.copy(alpha = 0.7f))
            }
        },
    )
}
