package com.yhcramo.watchlink.wear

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val Ink = Color(0xFF0A0E14)
private val InkElevated = Color(0xFF121821)
private val CardColor = Color(0xFF1B2430)
private val Accent = Color(0xFF7BF1D0)
private val HeartRed = Color(0xFFFF6B6B)
private val TextMuted = Color(0xFF8A93A3)
private val TextBright = Color(0xFFF6F9FC)

private val LabelStyle = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
private val TitleStyle = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
private val BodyStyle = TextStyle(fontSize = 13.sp)
private val BigStyle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.SemiBold)

/** Watch screen: choose a workout type. */
@Composable
fun WorkoutPicker(onBack: () -> Unit, onStart: (WorkoutKind) -> Unit) {
    val scrollState = rememberScrollState()
    rotaryScrollTarget(scrollState)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(InkElevated, Ink))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onBack,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text("‹", color = Accent, fontSize = 22.sp)
                }
                Text(
                    text = "WORKOUT",
                    style = LabelStyle,
                    color = TextMuted,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(24.dp))
            }

            Spacer(Modifier.height(4.dp))

            WorkoutState.state.collectAsState().value.notice?.let { notice ->
                Text(
                    text = notice,
                    style = LabelStyle,
                    color = Color(0xFFFBBF24),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            WorkoutKind.entries.groupBy { it.group }.forEach { (group, kinds) ->
                Text(
                    text = group.uppercase(),
                    style = LabelStyle,
                    color = TextMuted,
                    letterSpacing = 1.5.sp,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
                )
                kinds.forEach { kind ->
                    Button(
                        onClick = { onStart(kind) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = CardColor,
                            contentColor = Color(0xFFEAFBF6),
                        ),
                    ) {
                        Text(kind.label, style = TitleStyle)
                    }
                }
            }
        }
    }
}

/** Watch screen: live workout metrics with pause / resume / end. */
@Composable
fun ActiveWorkoutScreen(
    ui: WorkoutUi,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEnd: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ui.active, ui.paused) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val elapsedMs = if (ui.elapsedMs > 0L) ui.elapsedMs else (now - ui.startedAt)
    val heartRate = ui.heartRate

    val scrollState = rememberScrollState()
    rotaryScrollTarget(scrollState)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(InkElevated, Ink))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = ui.typeName.uppercase(),
                style = LabelStyle,
                color = Accent,
                letterSpacing = 1.5.sp,
            )
            if (ui.paused) {
                Text(text = "paused", style = LabelStyle, color = Color(0xFFFBBF24))
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = "%.2f".format(ui.distanceMeters / 1000.0),
                style = BigStyle,
                color = TextBright,
            )
            Text(text = "km", style = LabelStyle, color = TextMuted)

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutMetric("%02d:%02d".format((elapsedMs / 60_000) % 100, (elapsedMs / 1000) % 60), "time")
                WorkoutMetric(heartRate?.toString() ?: "–", "bpm", if (heartRate != null) HeartRed else TextBright)
                WorkoutMetric(ui.calories.toInt().toString(), "kcal")
            }

            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutMetric(ui.steps.toString(), "steps")
                WorkoutMetric(ui.points.toString(), "points")
            }

            ui.notice?.let { notice ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = notice,
                    style = LabelStyle,
                    color = Color(0xFFFBBF24),
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { if (ui.paused) onResume() else onPause() },
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CardColor,
                        contentColor = TextBright,
                    ),
                ) {
                    Text(if (ui.paused) "Resume" else "Pause", style = TitleStyle)
                }
                Button(
                    onClick = onEnd,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HeartRed,
                        contentColor = TextBright,
                    ),
                ) {
                    Text("End", style = TitleStyle)
                }
            }
        }
    }
}

@Composable
private fun WorkoutMetric(
    value: String,
    label: String,
    valueColor: Color = TextBright,
) {
    Column(
        modifier = Modifier
            .background(CardColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = value, style = BodyStyle, color = valueColor, fontWeight = FontWeight.SemiBold)
        Text(text = label, style = LabelStyle, color = TextMuted)
    }
}
