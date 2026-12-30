package com.yhcramo.watchlink.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yhcramo.watchlink.R
import com.yhcramo.watchlink.model.LogLine
import com.yhcramo.watchlink.model.WatchStatus
import com.yhcramo.watchlink.ui.theme.CaloriesAccent
import com.yhcramo.watchlink.ui.theme.DistanceAccent
import com.yhcramo.watchlink.ui.theme.HeartAccent
import com.yhcramo.watchlink.ui.theme.StepsAccent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.min

@Composable
fun WatchLinkScreen(
    status: WatchStatus,
    log: List<LogLine>,
    permissionsGranted: Boolean,
    onRefresh: () -> Unit,
    onPing: () -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    notificationAccess: Boolean,
    notificationLive: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onOpenAutostart: () -> Unit,
    onRingWatch: () -> Unit,
    onRingPhone: () -> Unit,
    onChangeWatchFace: () -> Unit,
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
                    title = "Device",
                    subtitle = status.pairedName ?: "Xiaomi Watch 2 Pro companion",
                ) {
                    GlassIconButton(
                        iconRes = R.drawable.ic_refresh,
                        contentDescription = "Refresh",
                        onClick = onRefresh,
                    )
                }
            }
            if (!permissionsGranted) {
                item { PermissionCard(onRequestPermissions) }
            }
            item { DeviceHeroCard(status, onPing, onOpenBluetoothSettings) }
            item { DeviceStatTiles(status) }
            item { ToolsCard(notificationAccess, notificationLive, onOpenNotificationSettings, onOpenAutostart, onRingWatch, onRingPhone) }
            item { DetailsCard(status, onChangeWatchFace) }
            item { ActivityCard(log) }
        }
    }
}

/* ----------------------------------------------------------- permission card */

@Composable
private fun PermissionCard(onRequestPermissions: () -> Unit) {
    GlassSurface(
        radius = 26.dp,
        glowColor = HeartAccent,
        glowAlpha = 0.30f,
        glowCenter = Offset(0.95f, 0f),
        glowRadius = 1.1f,
        contentPadding = PaddingValues(18.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassAccentBadge(R.drawable.ic_bluetooth, HeartAccent, size = 38.dp)
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        text = "Bluetooth permission needed",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = "Needed to see the watch and read its connection state.",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.6f),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            GlassButton(
                text = "Allow",
                onClick = onRequestPermissions,
                modifier = Modifier.fillMaxWidth(),
                iconRes = R.drawable.ic_check,
                accent = true,
                accentStart = HeartAccent,
                accentEnd = Color(0xFFFF8E5C),
                compact = true,
            )
        }
    }
}

/* ---------------------------------------------------------------- hero card */

@Composable
private fun DeviceHeroCard(
    status: WatchStatus,
    onPing: () -> Unit,
    onOpenBluetoothSettings: () -> Unit,
) {
    val connected = status.connected
    GlassSurface(
        radius = 30.dp,
        glowColor = if (connected) StepsAccent else DistanceAccent,
        glowAlpha = 0.26f,
        glowCenter = Offset(0.05f, 0f),
        glowRadius = 1.15f,
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                WatchPulse(connected = connected, size = 68.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = headline(status),
                        fontSize = 21.sp,
                        lineHeight = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = subline(status),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = Color.White.copy(alpha = 0.62f),
                    )
                }
                Spacer(Modifier.width(8.dp))
                BatteryRing(
                    percent = status.batteryPercent,
                    charging = status.charging == true,
                    size = 60.dp,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    text = "Ping",
                    onClick = onPing,
                    modifier = Modifier.weight(1f),
                    iconRes = R.drawable.ic_watch,
                    accent = true,
                    enabled = status.wearNodeConnected,
                )
                GlassButton(
                    text = "Bluetooth",
                    onClick = onOpenBluetoothSettings,
                    modifier = Modifier.weight(1f),
                    iconRes = R.drawable.ic_bluetooth,
                )
            }
        }
    }
}

@Composable
private fun WatchPulse(connected: Boolean, size: Dp) {
    val transition = rememberInfiniteTransition(label = "watch-pulse")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse",
    )
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (connected) {
            Canvas(Modifier.fillMaxSize()) {
                val c = center
                val maxR = min(this.size.width, this.size.height) / 2f
                val baseR = maxR * 0.64f
                val r1 = baseR + (maxR - baseR) * pulse
                drawCircle(
                    color = StepsAccent.copy(alpha = (1f - pulse) * 0.5f),
                    radius = r1,
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                val p2 = (pulse + 0.5f) % 1f
                val r2 = baseR + (maxR - baseR) * p2
                drawCircle(
                    color = StepsAccent.copy(alpha = (1f - p2) * 0.32f),
                    radius = r2,
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(size * 0.64f)
                .clip(CircleShape)
                .background(
                    if (connected) {
                        Brush.linearGradient(
                            listOf(
                                Color(0xFF4D7CFF).copy(alpha = 0.80f),
                                Color(0xFF00C8B4).copy(alpha = 0.68f),
                            ),
                        )
                    } else {
                        Brush.linearGradient(
                            listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.07f)),
                        )
                    },
                )
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.65f), Color.White.copy(alpha = 0.10f)),
                    ),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_watch),
                contentDescription = null,
                modifier = Modifier.size(size * 0.30f),
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun BatteryRing(percent: Int?, charging: Boolean, size: Dp) {
    val fraction = ((percent ?: 0) / 100f).coerceIn(0f, 1f)
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 5.dp.toPx()
            val inset = stroke / 2f
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = Color.White.copy(alpha = 0.18f),
                startAngle = 135f,
                sweepAngle = 270f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(StepsAccent, Color(0xFF7EA8FF), StepsAccent),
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = percent?.let { "$it" } ?: "—",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = if (charging) "chg" else "batt",
                fontSize = 9.sp,
                color = Color.White.copy(alpha = 0.6f),
            )
        }
    }
}

/* --------------------------------------------------------------- stat tiles */

@Composable
private fun DeviceStatTiles(status: WatchStatus) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassSurface(
            modifier = Modifier.weight(1f),
            radius = 24.dp,
            glowColor = HeartAccent,
            glowAlpha = 0.20f,
            glowCenter = Offset(0f, 0f),
            contentPadding = PaddingValues(14.dp),
        ) {
            Column {
                GlassAccentBadge(R.drawable.ic_heart, HeartAccent, size = 34.dp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = status.heartRate?.let { "$it" } ?: "—",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    if (status.heartRate != null) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "bpm",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Heart rate",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.55f),
                )
            }
        }
        GlassSurface(
            modifier = Modifier.weight(1f),
            radius = 24.dp,
            glowColor = StepsAccent,
            glowAlpha = 0.20f,
            glowCenter = Offset(0f, 0f),
            contentPadding = PaddingValues(14.dp),
        ) {
            Column {
                GlassAccentBadge(R.drawable.ic_steps, StepsAccent, size = 34.dp)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = status.steps?.let(::formatSteps) ?: "—",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                    )
                    if (status.stepsSource != null) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = shortSource(status.stepsSource),
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Steps",
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.55f),
                )
                Spacer(Modifier.height(10.dp))
                GlassProgressBar(
                    progress = (status.steps ?: 0) / 10_000f,
                    startColor = StepsAccent,
                    endColor = DistanceAccent,
                    height = 5.dp,
                )
            }
        }
    }
}

/* -------------------------------------------------------------- tools card */

@Composable
private fun ToolsCard(
    notificationAccess: Boolean,
    notificationLive: Boolean,
    onOpenNotificationSettings: () -> Unit,
    onOpenAutostart: () -> Unit,
    onRingWatch: () -> Unit,
    onRingPhone: () -> Unit,
) {
    GlassSurface(
        radius = 28.dp,
        glowColor = CaloriesAccent,
        glowAlpha = 0.16f,
        glowCenter = Offset(0.95f, 0f),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            CardHeading("TOOLS")
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlassAccentBadge(R.drawable.ic_notifications, CaloriesAccent, size = 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Phone notifications",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    Text(
                        text = when {
                            notificationAccess && notificationLive ->
                                "On · forwarding to the watch, replyable"
                            notificationAccess ->
                                "On but listener not bound · enable MIUI autostart"
                            else -> "Off · notification access needed"
                        },
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = if (notificationAccess && notificationLive) {
                            StepsAccent.copy(alpha = 0.9f)
                        } else if (notificationAccess) {
                            CaloriesAccent.copy(alpha = 0.95f)
                        } else {
                            Color.White.copy(alpha = 0.55f)
                        },
                    )
                }
                Spacer(Modifier.width(8.dp))
                GlassButton(
                    text = when {
                        !notificationAccess -> "Enable"
                        !notificationLive -> "Autostart"
                        else -> "Settings"
                    },
                    onClick = if (notificationAccess && !notificationLive) {
                        onOpenAutostart
                    } else {
                        onOpenNotificationSettings
                    },
                    compact = true,
                    expand = false,
                    accent = !notificationAccess || !notificationLive,
                    accentStart = CaloriesAccent,
                    accentEnd = Color(0xFFFF8E5C),
                )
            }
            Spacer(Modifier.height(14.dp))
            GlassDivider()
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RingTile(
                    modifier = Modifier.weight(1f),
                    iconRes = R.drawable.ic_watch,
                    accent = StepsAccent,
                    title = "Ring watch",
                    subtitle = "Play sound",
                    onClick = onRingWatch,
                )
                RingTile(
                    modifier = Modifier.weight(1f),
                    iconRes = R.drawable.ic_phone,
                    accent = DistanceAccent,
                    title = "Ring phone",
                    subtitle = "Find",
                    onClick = onRingPhone,
                )
            }
        }
    }
}

@Composable
private fun RingTile(
    modifier: Modifier = Modifier,
    iconRes: Int,
    accent: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(Color.White.copy(alpha = 0.055f))
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.03f)),
                ),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(14.dp),
    ) {
        GlassAccentBadge(iconRes, accent, size = 36.dp)
        Spacer(Modifier.height(10.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
        )
        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.5f),
        )
    }
}

/* ------------------------------------------------------------ details card */

@Composable
private fun DetailsCard(status: WatchStatus, onChangeWatchFace: () -> Unit) {
    GlassSurface(
        radius = 28.dp,
        glowColor = DistanceAccent,
        glowAlpha = 0.16f,
        glowCenter = Offset(0.05f, 0f),
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            CardHeading("CONNECTION")
            Spacer(Modifier.height(6.dp))
            DetailRow("Paired watch", status.pairedName ?: "Not found")
            DetailRow("Address", status.pairedAddress ?: "—", mono = true)
            DetailRow(
                label = "Bluetooth",
                value = if (status.bluetoothOn) "On" else "Off",
                dotColor = if (status.bluetoothOn) StepsAccent else HeartAccent,
            )
            DetailRow(
                label = "Bluetooth link",
                value = if (status.aclConnected) "Connected" else "Disconnected",
                dotColor = if (status.aclConnected) StepsAccent else Color.White.copy(alpha = 0.35f),
            )
            DetailRow(
                label = "Watch app",
                value = if (status.wearNodeConnected) {
                    status.wearNodeName?.let { "Connected · $it" } ?: "Connected"
                } else {
                    "Not reachable"
                },
                dotColor = if (status.wearNodeConnected) StepsAccent else Color.White.copy(alpha = 0.35f),
            )
            DetailRow(
                label = "Watch battery",
                value = status.batteryPercent?.let {
                    if (status.charging == true) "%$it · charging" else "%$it"
                } ?: "—",
            )
            DetailRow(
                label = "Watch health",
                value = when {
                    status.heartRate == null && status.steps == null -> "—"
                    else -> buildString {
                        status.heartRate?.let { append("$it bpm") }
                        if (status.heartRate != null && status.steps != null) append(" · ")
                        status.steps?.let { append("${formatSteps(it)} steps") }
                    }
                },
            )
            DetailRow("Round trip", status.latencyMs?.let { "$it ms" } ?: "—")
            DetailRow("Last reply", status.lastReplyAt?.let(::formatTime) ?: "—")
            Spacer(Modifier.height(10.dp))
            GlassButton(
                text = "Change watch face (Watch Link)",
                onClick = onChangeWatchFace,
                modifier = Modifier.fillMaxWidth(),
                iconRes = R.drawable.ic_watch,
                compact = true,
            )
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    dotColor: Color? = null,
    mono: Boolean = false,
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                modifier = Modifier.weight(1.1f),
            )
            Spacer(Modifier.width(8.dp))
            if (dotColor != null) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = value,
                fontSize = if (mono) 12.sp else 13.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .height(1.dp)
                .background(Color.White.copy(alpha = 0.055f)),
        )
    }
}

/* ----------------------------------------------------------- activity card */

@Composable
private fun ActivityCard(log: List<LogLine>) {
    GlassSurface(
        radius = 28.dp,
        contentPadding = PaddingValues(16.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            CardHeading("ACTIVITY")
            Spacer(Modifier.height(10.dp))
            if (log.isEmpty()) {
                Text(
                    text = "Nothing yet.",
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.55f),
                )
            } else {
                log.take(14).forEach { line ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(
                            text = formatTime(line.at),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = DistanceAccent.copy(alpha = 0.85f),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = line.message,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

/* ----------------------------------------------------------------- helpers */

@Composable
private fun CardHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        color = Color.White.copy(alpha = 0.48f),
    )
}

private fun headline(status: WatchStatus): String = when {
    !status.bluetoothOn -> "Bluetooth is off"
    status.wearNodeConnected -> "Watch connected"
    status.aclConnected -> "Watch linked, app not running"
    status.pairedName != null -> "Watch not connected"
    else -> "No watch paired yet"
}

private fun subline(status: WatchStatus): String = when {
    !status.bluetoothOn -> "Turn Bluetooth on to reach the watch."
    status.wearNodeConnected ->
        cleanModel(status.watchModel) ?: status.pairedName ?: "Wear OS device"

    status.aclConnected ->
        "Bluetooth link is up. Open the watch app for live status and ping."

    status.pairedName != null ->
        "Paired with ${status.pairedName}. Keep the watch on and nearby."

    else -> "Pair the watch in Bluetooth settings first."
}

/** The watch reports "xiaomi Xiaomi Watch 2 Pro"; collapse a duplicated brand token. */
private fun cleanModel(model: String?): String? {
    val raw = model?.trim().orEmpty()
    if (raw.isEmpty()) return null
    val parts = raw.split(Regex("\\s+"))
    if (parts.size >= 2 && parts[0].equals(parts[1], ignoreCase = true)) {
        return parts.drop(1).joinToString(" ")
    }
    return raw
}

private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

private fun formatTime(epochMillis: Long): String =
    timeFormatter.format(Instant.ofEpochMilli(epochMillis))
