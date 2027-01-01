package com.yhcramo.watchlink.ui

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yhcramo.watchlink.data.RouteSession
import com.yhcramo.watchlink.data.RouteStore
import com.yhcramo.watchlink.ui.theme.StepsAccent
import com.yhcramo.watchlink.ui.theme.WatchLinkTheme
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Route map, drawn on the phone only.
 *
 * The watch records GPS points and sends them over Watch Link's Bluetooth link; this screen
 * renders them with MapLibre + OpenStreetMap-based vector tiles, so no Google
 * Maps and no API key are involved. The bottom panel is styled as a dark glass
 * sheet over the map.
 */
class RouteMapActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        MapLibre.getInstance(this)
        RouteStore.attach(this)

        val initialId = intent.getStringExtra(EXTRA_SESSION_ID)
        setContent {
            WatchLinkTheme {
                RouteMapScreen(initialId = initialId, onClose = { finish() })
            }
        }
    }

    companion object {
        const val EXTRA_SESSION_ID = "session_id"
    }
}

@Composable
private fun RouteMapScreen(initialId: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val sessions by RouteStore.sessions.collectAsStateWithLifecycle()
    var selectedId by remember { mutableStateOf(initialId) }

    val current = sessions.firstOrNull { it.id == selectedId } ?: sessions.firstOrNull()

    Box(Modifier.fillMaxSize()) {
        MapCanvas(
            session = current,
            modifier = Modifier.fillMaxSize(),
        )

        // OSM attribution (required by the OpenStreetMap ODbL).
        Text(
            text = "© OpenStreetMap contributors",
            fontSize = 10.sp,
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF070B15).copy(alpha = 0.55f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            SessionSummary(current, onClose)
            if (sessions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sessions, key = { it.id }) { session ->
                        SessionChip(
                            label = sessionLabel(session),
                            selected = session.id == current?.id,
                            onClick = { selectedId = session.id },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        modifier = Modifier
            .shadow(8.dp, shape)
            .clip(shape)
            .background(
                if (selected) {
                    Color(0xFF4D7CFF).copy(alpha = 0.78f)
                } else {
                    Color(0xFF070B15).copy(alpha = 0.78f)
                },
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (selected) 0.65f else 0.28f),
                        Color.White.copy(alpha = 0.05f),
                    ),
                ),
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = Color.White.copy(alpha = if (selected) 1f else 0.8f),
        )
    }
}

@Composable
private fun SessionSummary(session: RouteSession?, onClose: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 24.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.6f),
                spotColor = Color.Black.copy(alpha = 0.7f),
            )
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF101828).copy(alpha = 0.88f),
                        Color(0xFF070B15).copy(alpha = 0.88f),
                    ),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.42f),
                        Color.White.copy(alpha = 0.12f),
                        Color.White.copy(alpha = 0.05f),
                        Color.White.copy(alpha = 0.16f),
                    ),
                ),
                shape = shape,
            )
            .padding(16.dp),
    ) {
        if (session == null) {
            Text(
                text = "No routes yet",
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Open Watch Link on the watch and start a walk from Workouts; the route is drawn here when finished.",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = Color.White.copy(alpha = 0.62f),
            )
            Spacer(Modifier.height(12.dp))
            GlassButton(
                text = "Close",
                onClick = onClose,
                compact = true,
                expand = false,
            )
            return@Column
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = displayWorkoutLabel(session.typeLabel).uppercase(Locale.ENGLISH),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = StepsAccent,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = sessionLabel(session),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append("%.2f km".format(session.distanceMeters / 1000.0))
                        sessionDurationSec(session)?.let { append(" · ${formatDuration(it)}") }
                        session.steps?.let { append(" · ${formatSteps(it)} steps") }
                        append(" · ${session.points.size} points")
                        if (!session.isFinished) append(" · recording")
                    },
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.62f),
                )
            }
            Spacer(Modifier.width(10.dp))
            GlassButton(
                text = "Close",
                onClick = onClose,
                compact = true,
                expand = false,
            )
        }
    }
}

@Composable
private fun MapCanvas(session: RouteSession?, modifier: Modifier = Modifier) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = LocalContext.current

    val mapView = remember {
        MapView(context).apply { onCreate(null) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    val styleIndex = remember { mutableIntStateOf(0) }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = { view ->
            view.getMapAsync { map ->
                if (map.style == null) {
                    loadStyle(map, styleIndex.intValue, session) {
                        styleIndex.intValue = minOf(styleIndex.intValue + 1, STYLE_URLS.lastIndex)
                        loadStyle(map, styleIndex.intValue, session) {}
                    }
                } else {
                    map.style?.let { style ->
                        installRouteLayer(style)
                        drawRoute(map, style, session)
                    }
                }
            }
        },
    )
}

/**
 * Loads [STYLE_URLS] in order; if a style does not finish loading within a few
 * seconds (no internet, blocked host), tries the next one.
 */
private fun loadStyle(
    map: org.maplibre.android.maps.MapLibreMap,
    index: Int,
    session: RouteSession?,
    onFailure: () -> Unit,
) {
    val url = STYLE_URLS.getOrElse(index) { return }
    var loaded = false
    val handler = Handler(Looper.getMainLooper())
    handler.postDelayed({
        if (!loaded) onFailure()
    }, 6000L)
    map.setStyle(Style.Builder().fromUri(url)) { style ->
        loaded = true
        handler.removeCallbacksAndMessages(null)
        installRouteLayer(style)
        drawRoute(map, style, session)
    }
}

private fun installRouteLayer(style: Style) {
    if (style.getSource(ROUTE_SOURCE) != null) return

    style.addSource(
        GeoJsonSource(ROUTE_SOURCE, FeatureCollection.fromFeatures(emptyList())),
    )
    // White casing under the route line so it stays readable on any map style.
    style.addLayer(
        LineLayer(ROUTE_CASING_LAYER, ROUTE_SOURCE).withProperties(
            PropertyFactory.lineColor("#FFFFFF"),
            PropertyFactory.lineWidth(10f),
            PropertyFactory.lineCap("round"),
            PropertyFactory.lineJoin("round"),
            PropertyFactory.lineOpacity(0.9f),
        ),
    )
    style.addLayer(
        LineLayer(ROUTE_LAYER, ROUTE_SOURCE).withProperties(
            PropertyFactory.lineColor("#0E8F7E"),
            PropertyFactory.lineWidth(6f),
            PropertyFactory.lineCap("round"),
            PropertyFactory.lineJoin("round"),
        ),
    )
}

private fun drawRoute(map: org.maplibre.android.maps.MapLibreMap, style: Style, session: RouteSession?) {
    val source = style.getSourceAs<GeoJsonSource>(ROUTE_SOURCE) ?: return
    val points = session?.points.orEmpty()

    if (points.size < 2) {
        source.setGeoJson(FeatureCollection.fromFeatures(emptyList()))
        return
    }

    val coordinates = points.map { org.maplibre.geojson.Point.fromLngLat(it.lon, it.lat) }
    val line = Feature.fromGeometry(LineString.fromLngLats(coordinates))
    source.setGeoJson(FeatureCollection.fromFeature(line))

    val bounds = LatLngBounds.Builder()
        .apply { points.forEach { include(LatLng(it.lat, it.lon)) } }
        .build()

    runCatching {
        map.animateCamera(
            CameraUpdateFactory.newLatLngBounds(bounds, 80),
            600,
        )
    }
}

private fun sessionLabel(session: RouteSession): String {
    val formatter = DateTimeFormatter.ofPattern("d MMMM yyyy · HH:mm", Locale.ENGLISH)
        .withZone(ZoneId.systemDefault())
    val time = formatter.format(Instant.ofEpochMilli(session.startedAt))
    val km = "%.2f".format(session.distanceMeters / 1000.0)
    return "$time · $km km"
}

/**
 * Street map styles, tried in order. OpenFreeMap Liberty is a free OpenStreetMap
 * vector style with street and place names; CARTO Positron is the fallback; the
 * MapLibre demo style (country outlines only) is the last resort offline.
 */
private val STYLE_URLS = listOf(
    "https://tiles.openfreemap.org/styles/liberty",
    "https://basemaps.cartocdn.com/gl/positron-gl-style/style.json",
    "https://demotiles.maplibre.org/style.json",
)
private const val ROUTE_SOURCE = "watchlink-route"
private const val ROUTE_CASING_LAYER = "watchlink-route-casing"
private const val ROUTE_LAYER = "watchlink-route-line"
