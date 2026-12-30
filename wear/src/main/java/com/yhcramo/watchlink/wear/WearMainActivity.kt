package com.yhcramo.watchlink.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.yhcramo.watchlink.R
import kotlinx.coroutines.delay
import kotlin.math.min

private const val STEP_GOAL = 10_000

private val Ink = Color(0xFF05070D)
private val InkElevated = Color(0xFF0E1626)
private val CardColor = Color(0xFF121B2E)
private val CardBorder = Color(0xFF22304A)
private val Accent = Color(0xFF4BE8C8)
private val AccentBlue = Color(0xFF4D7CFF)
private val AccentViolet = Color(0xFFB593FF)
private val AccentAmber = Color(0xFFFFB65C)
private val HeartRed = Color(0xFFFF6B85)
private val TextMuted = Color(0xFF8A97AD)
private val TextBright = Color(0xFFF4F7FF)

private val LabelSmallStyle = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium)
private val LabelMediumStyle = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
private val BodyStyle = TextStyle(fontSize = 13.sp)
private val DisplayStyle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.SemiBold)

class WearMainActivity : ComponentActivity() {

    private lateinit var health: WearHealth

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        // Re-register so a freshly granted BODY_SENSORS starts delivering samples.
        health.stop()
        health.start()
        // BLUETOOTH_CONNECT may have just been granted: let the link try again.
        WearLinkService.start(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        health = WearHealth(applicationContext)

        setContent {
            val workout by WorkoutState.state.collectAsState()
            var showWorkouts by remember { mutableStateOf(false) }
            val context = androidx.compose.ui.platform.LocalContext.current

            if (workout.active) {
                ActiveWorkoutScreen(
                    ui = workout,
                    onPause = { WorkoutService.pause(context) },
                    onResume = { WorkoutService.resume(context) },
                    onEnd = { WorkoutService.end(context) },
                )
            } else if (showWorkouts) {
                WorkoutPicker(
                    onBack = { showWorkouts = false },
                    onStart = { kind ->
                        showWorkouts = false
                        WorkoutService.start(context, kind)
                    },
                )
            } else {
                WearLinkScreen(
                    health = health,
                    onOpenWorkout = { showWorkouts = true },
                )
            }
        }

        requestHealthPermissions()
        WearLinkService.start(this)
    }

    /**
     * The physical rotary crown arrives as MotionEvent.ACTION_SCROLL. We catch it
     * without requiring focus and forward it to the scroll area on screen.
     */
    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL) {
            // Wear OS rotary encoders (Xiaomi included) send AXIS_SCROLL; some builds
            // send AXIS_VSCROLL. Accept both.
            var delta = event.getAxisValue(MotionEvent.AXIS_SCROLL)
            if (delta == 0f) delta = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (delta == 0f) delta = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
            if (delta != 0f && RotaryScroll.scrollBy(delta)) return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent): Boolean {
        val step = when (keyCode) {
            android.view.KeyEvent.KEYCODE_DPAD_UP,
            android.view.KeyEvent.KEYCODE_PAGE_UP -> -1f
            android.view.KeyEvent.KEYCODE_DPAD_DOWN,
            android.view.KeyEvent.KEYCODE_PAGE_DOWN -> 1f
            else -> 0f
        }
        if (step != 0f && RotaryScroll.scrollBy(step)) return true
        return super.onKeyDown(keyCode, event)
    }


    override fun onStart() {
        super.onStart()
        health.start()
    }

    override fun onStop() {
        super.onStop()
        health.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        health.shutdown()
    }

    private fun requestHealthPermissions() {
        val missing = REQUIRED_PERMISSIONS.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private companion object {
        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.BODY_SENSORS,
            Manifest.permission.ACTIVITY_RECOGNITION,
            Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.BLUETOOTH_CONNECT,
        )
    }
}

@Composable
private fun WearLinkScreen(
    health: WearHealth,
    onOpenWorkout: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current

    val heartRate by health.heartRate.collectAsState()
    val stress by health.stress.collectAsState()
    val sleepMinutes by health.sleepMinutes.collectAsState()
    val steps by health.steps.collectAsState()
    val distanceMeters by health.distanceMeters.collectAsState()
    val calories by health.calories.collectAsState()
    val floors by health.floors.collectAsState()
    val stepsSource by health.stepsSource.collectAsState()
    val heartRateAvailable by health.heartRateAvailable.collectAsState()

    val phoneConnected by WearLink.connected.collectAsState()
    var batteryPercent by remember { mutableStateOf("–") }
    var charging by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            val batteryManager = context.getSystemService(BatteryManager::class.java)
            batteryPercent = batteryManager
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                ?.toString() ?: "–"
            charging = batteryManager?.isCharging ?: false

            delay(10_000)
        }
    }

    val stepProgress = ((steps ?: 0).toFloat() / STEP_GOAL).coerceIn(0f, 1f)
    val scrollState = rememberScrollState()
    rotaryScrollTarget(scrollState)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0C1526), Ink))),
    ) {
        // soft aurora blobs for depth
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(AccentBlue.copy(alpha = 0.28f), Color.Transparent),
                    center = Offset(size.width * 0.1f, size.height * 0.05f),
                    radius = size.width * 0.75f,
                ),
                radius = size.width * 0.75f,
                center = Offset(size.width * 0.1f, size.height * 0.05f),
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Accent.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.95f, size.height * 0.95f),
                    radius = size.width * 0.8f,
                ),
                radius = size.width * 0.8f,
                center = Offset(size.width * 0.95f, size.height * 0.95f),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ---- header: brand + link pill + battery
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "WATCH LINK",
                    style = LabelSmallStyle,
                    color = TextMuted,
                    letterSpacing = 1.5.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinkPill(connected = phoneConnected)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = buildString {
                            append(batteryPercent)
                            if (batteryPercent != "–") append("%")
                            if (charging) append("⚡")
                        },
                        style = LabelSmallStyle,
                        color = TextMuted,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // ---- heart rate gauge
            HeartGauge(
                heartRate = heartRate,
                available = heartRateAvailable,
                modifier = Modifier.size(96.dp),
            )

            Spacer(Modifier.height(6.dp))

            // ---- steps card
            GlassCard(modifier = Modifier.fillMaxWidth(), radius = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_steps),
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = steps?.let { formatSteps(it) } ?: "measuring…",
                            style = LabelMediumStyle,
                            color = TextBright,
                        )
                        Text(
                            text = "steps · goal ${formatSteps(STEP_GOAL)}",
                            style = LabelSmallStyle,
                            color = TextMuted,
                        )
                    }
                    Text(
                        text = "%${(stepProgress * 100).toInt()}",
                        style = LabelMediumStyle,
                        color = Accent,
                    )
                }
                StepProgress(
                    progress = stepProgress,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(4.dp),
                )
                Spacer(Modifier.height(7.dp))
            }

            Spacer(Modifier.height(6.dp))

            // ---- metrics grid (3 x 2)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetricTile(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_pin,
                    accent = AccentBlue,
                    value = distanceMeters?.let { "%.2f".format(it / 1000.0) } ?: "–",
                    label = "km",
                )
                MetricTile(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_flame,
                    accent = AccentAmber,
                    value = calories?.let { it.toInt().toString() } ?: "–",
                    label = "kcal",
                )
                MetricTile(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_stairs,
                    accent = AccentViolet,
                    value = floors?.let { it.toInt().toString() } ?: "–",
                    label = "floors",
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MetricTile(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_stress,
                    accent = HeartRed,
                    value = stress?.let { "$it" } ?: "–",
                    label = "stress",
                )
                MetricTile(
                    modifier = Modifier.weight(1f),
                    icon = R.drawable.ic_moon,
                    accent = AccentViolet,
                    value = sleepMinutes?.let {
                        if (it >= 60) "${it / 60}h" else "${it}m"
                    } ?: "–",
                    label = "sleep",
                )
            }

            Spacer(Modifier.height(8.dp))

            // ---- actions: Workouts + Find (no dialer here; mphone is the call app)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onOpenWorkout,
                    modifier = Modifier.weight(1f).height(34.dp),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentBlue,
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_run),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Workouts", style = LabelMediumStyle)
                }
                Button(
                    onClick = { sendToPhone(context, WearPaths.FIND_PHONE) },
                    modifier = Modifier.weight(1f).height(34.dp),
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CardColor,
                        contentColor = TextBright,
                    ),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_find),
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = Accent,
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Find", style = LabelMediumStyle)
                }
            }

            Spacer(Modifier.height(4.dp))
        }
    }
}

/* ------------------------------------------------------------------ pieces */

@Composable
private fun HeartGauge(
    heartRate: Int?,
    available: Boolean,
    modifier: Modifier = Modifier,
) {
    val pulse = rememberInfiniteTransition(label = "hr-pulse").animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse",
    )
    val fraction = ((heartRate ?: 0) / 180f).coerceIn(0f, 1f)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 6.dp.toPx()
            val diameter = min(size.width, size.height) - stroke
            val topLeft = Offset((size.width - diameter) / 2f, (size.height - diameter) / 2f)
            val arcSize = Size(diameter, diameter)
            drawArc(
                color = Color(0xFF1A2740),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            if (fraction > 0f) {
                drawArc(
                    brush = Brush.sweepGradient(
                        listOf(HeartRed, Color(0xFFFF9F6B), HeartRed),
                        center = center,
                    ),
                    startAngle = 135f,
                    sweepAngle = 270f * fraction,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painter = painterResource(R.drawable.ic_heart),
                contentDescription = null,
                tint = HeartRed,
                modifier = Modifier.size((15 * pulse.value).dp),
            )
            Text(
                text = when {
                    heartRate != null -> "$heartRate"
                    available -> "…"
                    else -> "--"
                },
                style = DisplayStyle,
                color = TextBright,
                lineHeight = 32.sp,
            )
            Text(
                text = "bpm",
                style = LabelSmallStyle,
                color = TextMuted,
            )
        }
    }
}

@Composable
private fun GlassCard(
    modifier: Modifier = Modifier,
    radius: androidx.compose.ui.unit.Dp = 16.dp,
    content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF18243A).copy(alpha = 0.92f), Color(0xFF0F1829).copy(alpha = 0.92f)),
                ),
            )
            .then(
                Modifier.background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
                    ),
                ),
            ),
        content = { content() },
    )
}

@Composable
private fun MetricTile(
    modifier: Modifier = Modifier,
    icon: Int,
    accent: Color,
    value: String,
    label: String,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(CardColor)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(text = value, style = LabelMediumStyle, color = TextBright, maxLines = 1)
        Text(text = label, style = LabelSmallStyle, color = TextMuted, maxLines = 1)
    }
}

@Composable
private fun StepProgress(progress: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(AccentBlue, Accent))),
        )
    }
}

@Composable
private fun LinkPill(connected: Boolean) {
    val dot = if (connected) Accent else Color(0xFF6B7280)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (connected) Accent.copy(alpha = 0.14f) else Color(0xFF1A2233))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dot),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = if (connected) "linked" else "offline",
            style = LabelSmallStyle,
            color = if (connected) Accent else TextMuted,
        )
    }
}

private fun formatSteps(steps: Int): String {
    val digits = steps.toString()
    val out = StringBuilder()
    digits.forEachIndexed { index, c ->
        if (index > 0 && (digits.length - index) % 3 == 0) out.append(' ')
        out.append(c)
    }
    return out.toString()
}

private fun sendHello(context: android.content.Context) {
    sendToPhone(context, WearPaths.HELLO)
}

private fun sendToPhone(context: android.content.Context, path: String, payload: String = "{}") {
    WearLink.send(context, path, payload.toByteArray(Charsets.UTF_8))
}
