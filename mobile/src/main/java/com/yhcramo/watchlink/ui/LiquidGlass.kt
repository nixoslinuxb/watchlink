package com.yhcramo.watchlink.ui

import android.graphics.Bitmap
import android.graphics.LinearGradient
import android.os.Handler
import android.os.Looper
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Canvas as AndroidCanvas
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/* ----------------------------------------------------------------- backdrop */

/**
 * The aurora backdrop is painted once into a low-res software bitmap on a worker
 * thread and then simply upscaled on the GPU. There is no continuous animation:
 * the app stays completely idle between interactions (a full-screen animated
 * backdrop costs 10-20 ms of GPU/CPU per frame on this device), while the glass
 * cards still blur the real aurora behind them.
 */
class LiquidScene {
    val origin = mutableStateOf(Offset.Zero)
    val size = mutableStateOf(Size.Zero)
    val backdrop = mutableStateOf<ImageBitmap?>(null)
    val backdropVersion = mutableIntStateOf(0)
}

/** The aurora is soft and blurred everywhere; a quarter-res bitmap is plenty. */
private const val BACKDROP_SCALE = 0.25f

val LocalLiquidScene = staticCompositionLocalOf { LiquidScene() }

/**
 * Per-card backdrop alignment. Deliberately not Compose state (except [tick],
 * which is only read in the draw phase): moving a card while scrolling must not
 * trigger recomposition or re-recording of the blurred layer.
 */
internal class BackdropAlignment {
    var x = 0f
    var y = 0f
    val tick = mutableIntStateOf(0)
    private val handler = Handler(Looper.getMainLooper())
    private val apply = Runnable { tick.intValue++ }

    fun update(px: Float, py: Float) {
        if (abs(px - x) <= 0.5f && abs(py - y) <= 0.5f) return
        x = px
        y = py
        handler.removeCallbacks(apply)
        handler.postDelayed(apply, 160)
    }
}

private val BackdropBaseTop = Color(0xFF0A1024)
private val BackdropBaseMid = Color(0xFF060913)
private val BackdropBaseBottom = Color(0xFF020308)

private val BlobIndigo = Color(0xFF3D5BFF)
private val BlobTeal = Color(0xFF00D7C1)
private val BlobViolet = Color(0xFF8B4DFF)
private val BlobMagenta = Color(0xFFFF3F86)
private val BlobCyan = Color(0xFF1FA8FF)

private val ScrimColor = Color(0xFF010307)

private class AuroraBlob(
    val fx: Float,
    val fy: Float,
    val radius: Float,
    val color: Color,
    val alpha: Float,
)

private val AuroraBlobs = listOf(
    AuroraBlob(0.10f, 0.08f, 0.88f, BlobIndigo, 0.62f),
    AuroraBlob(1.02f, 0.22f, 0.82f, BlobTeal, 0.44f),
    AuroraBlob(0.58f, 0.58f, 0.98f, BlobViolet, 0.42f),
    AuroraBlob(0.02f, 0.94f, 0.74f, BlobMagenta, 0.24f),
    AuroraBlob(0.98f, 0.90f, 0.68f, BlobCyan, 0.28f),
    AuroraBlob(0.52f, 1.02f, 0.60f, BlobTeal, 0.20f),
)

private fun argbWithAlpha(color: Color, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt()
    return (a shl 24) or (color.toArgb() and 0x00FFFFFF)
}

/** Paints the aurora into an Android canvas of size [w] x [h]. */
private fun drawAurora(canvas: AndroidCanvas, w: Float, h: Float, paint: Paint) {
    if (w <= 0f || h <= 0f) return
    paint.shader = LinearGradient(
        0f, 0f, 0f, h,
        intArrayOf(
            BackdropBaseTop.toArgb(),
            BackdropBaseMid.toArgb(),
            BackdropBaseBottom.toArgb(),
        ),
        null,
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, 0f, w, h, paint)

    for (blob in AuroraBlobs) {
        val cx = blob.fx * w
        val cy = blob.fy * h
        val r = blob.radius * w
        if (r <= 0f) continue
        paint.shader = RadialGradient(
            cx, cy, r,
            intArrayOf(
                argbWithAlpha(blob.color, blob.alpha),
                argbWithAlpha(blob.color, blob.alpha * 0.55f),
                android.graphics.Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, r, paint)
    }

    paint.shader = LinearGradient(
        0f, h * 0.58f, 0f, h,
        android.graphics.Color.TRANSPARENT,
        argbWithAlpha(ScrimColor, 0.70f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawRect(0f, h * 0.58f, w, h, paint)
}

private fun renderAuroraBitmap(width: Int, height: Int, scale: Float): ImageBitmap {
    val bw = ceil(width * scale).toInt().coerceAtLeast(1)
    val bh = ceil(height * scale).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
    drawAurora(AndroidCanvas(bitmap), bw.toFloat(), bh.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG))
    return bitmap.asImageBitmap()
}

/**
 * Root of the app: publishes the static aurora snapshot behind [content]. The
 * snapshot is rendered once per size on a worker thread, so the UI thread only
 * draws a single upscaled bitmap and is idle as soon as the screen settles.
 */
@Composable
fun LiquidRoot(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val scene = remember { LiquidScene() }

    CompositionLocalProvider(LocalLiquidScene provides scene) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Color(0xFF03050B))
                .onGloballyPositioned { coords ->
                    val o = coords.positionInRoot()
                    if (scene.origin.value != o) scene.origin.value = o
                    val s = coords.size.let { Size(it.width.toFloat(), it.height.toFloat()) }
                    if (scene.size.value != s) scene.size.value = s
                },
        ) {
            BackdropCanvas(scene, Modifier.matchParentSize())
            content()
        }
    }
}

@Composable
private fun BackdropCanvas(scene: LiquidScene, modifier: Modifier = Modifier) {
    val size = scene.size.value
    LaunchedEffect(size) {
        if (size.width < 1f || size.height < 1f) return@LaunchedEffect
        val w = size.width.roundToInt()
        val h = size.height.roundToInt()
        val snapshot = withContext(Dispatchers.Default) {
            renderAuroraBitmap(w, h, BACKDROP_SCALE)
        }
        scene.backdrop.value = snapshot
        scene.backdropVersion.intValue += 1
    }
    // Its own layer so updating the snapshot re-records only this tiny display list.
    Canvas(modifier.graphicsLayer {}) {
        val bmp = scene.backdrop.value
        scene.backdropVersion.intValue
        if (bmp != null) {
            drawImage(
                image = bmp,
                dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                filterQuality = FilterQuality.Low,
            )
        }
    }
}

/* ------------------------------------------------------------- glass surface */

/**
 * A rounded, frosted-glass panel. It blurs the real aurora backdrop behind it,
 * tints it, adds a diagonal sheen, a top rim light and a gradient glass border.
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    radius: Dp = 28.dp,
    tint: Color = Color.White,
    tintAlpha: Float = 0.06f,
    dimAlpha: Float = 0.20f,
    blurRadius: Dp = 22.dp,
    borderWidth: Dp = 1.dp,
    glowColor: Color = Color.Transparent,
    glowCenter: Offset = Offset(0.9f, 0.0f),
    glowRadius: Float = 0.9f,
    glowAlpha: Float = 0.30f,
    fillBrush: Brush? = null,
    elevation: Dp = 18.dp,
    sampleContent: GraphicsLayer? = null,
    contentFill: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val scene = LocalLiquidScene.current
    val blurPx = with(LocalDensity.current) { blurRadius.toPx() }
    val shape = remember(radius) { RoundedCornerShape(radius) }
    // The card's root position stays outside Compose state: writing state while
    // scrolling would re-record (and re-blur) every card on every frame. The
    // blurred backdrop is only re-aligned once scrolling has settled.
    val align = remember { BackdropAlignment() }

    Box(
        modifier = modifier
            .onGloballyPositioned { coords ->
                val p = coords.positionInRoot()
                align.update(p.x, p.y)
            }
            .shadow(
                elevation = elevation,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.65f),
            )
            .clip(shape),
    ) {
        // Frosted backdrop: the same aurora painter, blurred, aligned to the card.
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    renderEffect = BlurEffect(blurPx, blurPx, TileMode.Clamp)
                },
        ) {
            Canvas(Modifier.matchParentSize()) {
                val bmp = scene.backdrop.value
                scene.backdropVersion.intValue // read so a new snapshot invalidates the draw
                align.tick.intValue // draw-only invalidation after scroll settled
                val rootSize = scene.size.value
                if (bmp != null && rootSize.width > 0f) {
                    val sx = bmp.width / rootSize.width
                    val sy = bmp.height / rootSize.height
                    val base = scene.origin.value
                    val dx = (align.x - base.x) * sx
                    val dy = (align.y - base.y) * sy
                    val srcW = ceil(size.width * sx).toInt().coerceAtLeast(1)
                    val srcH = ceil(size.height * sy).toInt().coerceAtLeast(1)
                    val srcX = dx.roundToInt().coerceIn(0, (bmp.width - srcW).coerceAtLeast(0))
                    val srcY = dy.roundToInt().coerceIn(0, (bmp.height - srcH).coerceAtLeast(0))
                    drawImage(
                        image = bmp,
                        srcOffset = IntOffset(srcX, srcY),
                        srcSize = IntSize(
                            srcW.coerceAtMost(bmp.width),
                            srcH.coerceAtMost(bmp.height),
                        ),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(
                            ceil(size.width).toInt(),
                            ceil(size.height).toInt(),
                        ),
                        filterQuality = FilterQuality.Low,
                    )
                }
                if (sampleContent != null && rootSize.width > 0f) {
                    val base = scene.origin.value
                    translate(-(align.x - base.x), -(align.y - base.y)) {
                        drawLayer(sampleContent)
                    }
                }
            }
        }
        // Tint, sheen, rim light and border. Its own layer keeps this display list
        // cached while the card scrolls, so gradients/shaders are not rebuilt.
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {}
                .drawBehind {
                    drawGlassOverlay(
                        radius = radius,
                        tint = tint,
                        tintAlpha = tintAlpha,
                        dimAlpha = dimAlpha,
                        borderWidth = borderWidth,
                        glowColor = glowColor,
                        glowCenter = glowCenter,
                        glowRadius = glowRadius,
                        glowAlpha = glowAlpha,
                        fillBrush = fillBrush,
                    )
                },
        )
        Box(
            modifier = Modifier
                .padding(contentPadding)
                .then(if (contentFill) Modifier.fillMaxWidth() else Modifier),
            content = content,
        )
    }
}

private fun DrawScope.drawGlassOverlay(
    radius: Dp,
    tint: Color,
    tintAlpha: Float,
    dimAlpha: Float,
    borderWidth: Dp,
    glowColor: Color,
    glowCenter: Offset,
    glowRadius: Float,
    glowAlpha: Float,
    fillBrush: Brush?,
) {
    val w = size.width
    val h = size.height
    val r = radius.toPx().coerceAtMost(min(w, h) / 2f)
    val corner = CornerRadius(r, r)

    if (dimAlpha > 0f) {
        drawRoundRect(color = Color(0xFF050912).copy(alpha = dimAlpha), cornerRadius = corner)
    }
    if (fillBrush != null) {
        drawRoundRect(brush = fillBrush, cornerRadius = corner)
    }
    if (tintAlpha > 0f) {
        drawRoundRect(color = tint.copy(alpha = tintAlpha), cornerRadius = corner)
    }
    if (glowColor != Color.Transparent && glowAlpha > 0f) {
        val center = Offset(w * glowCenter.x, h * glowCenter.y)
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(glowColor.copy(alpha = glowAlpha), Color.Transparent),
                center = center,
                radius = w * glowRadius,
            ),
            cornerRadius = corner,
        )
    }
    // Diagonal specular sheen from the top-left.
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.White.copy(alpha = 0.13f),
                0.35f to Color.White.copy(alpha = 0.035f),
                0.65f to Color.Transparent,
                1f to Color.Transparent,
            ),
            start = Offset(0f, 0f),
            end = Offset(w * 0.85f, h * 0.8f),
        ),
        cornerRadius = corner,
    )
    // Rim light along the top edge.
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(Color.White.copy(alpha = 0.10f), Color.Transparent),
            startY = 0f,
            endY = min(h * 0.42f, 58.dp.toPx()),
        ),
        cornerRadius = corner,
    )
    // Gradient glass border, brighter at the top-left.
    val stroke = borderWidth.toPx()
    val inset = stroke / 2f
    drawRoundRect(
        brush = Brush.linearGradient(
            colorStops = arrayOf(
                0f to Color.White.copy(alpha = 0.58f),
                0.32f to Color.White.copy(alpha = 0.16f),
                0.70f to Color.White.copy(alpha = 0.06f),
                1f to Color.White.copy(alpha = 0.18f),
            ),
            start = Offset(0f, 0f),
            end = Offset(w, h),
        ),
        topLeft = Offset(inset, inset),
        size = Size((w - stroke).coerceAtLeast(0f), (h - stroke).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((r - inset).coerceAtLeast(0f), (r - inset).coerceAtLeast(0f)),
        style = Stroke(width = stroke),
    )
}

/* ------------------------------------------------------------------ buttons */

@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconRes: Int? = null,
    accent: Boolean = false,
    accentStart: Color = Color(0xFF4D7CFF),
    accentEnd: Color = Color(0xFF00C8B4),
    enabled: Boolean = true,
    compact: Boolean = false,
    expand: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val contentColor = if (enabled) Color.White else Color.White.copy(alpha = 0.55f)
    GlassSurface(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            ),
        radius = if (compact) 999.dp else 20.dp,
        tintAlpha = if (accent) 0f else 0.06f,
        dimAlpha = if (accent) 0f else 0.16f,
        blurRadius = 18.dp,
        glowColor = if (accent) accentStart else Color.Transparent,
        glowAlpha = if (accent) 0.5f else 0f,
        glowCenter = Offset(0.1f, 0f),
        glowRadius = 1.1f,
        fillBrush = if (accent) {
            Brush.linearGradient(
                listOf(accentStart.copy(alpha = 0.62f), accentEnd.copy(alpha = 0.46f)),
            )
        } else {
            null
        },
        elevation = 8.dp,
        contentFill = expand,
        contentPadding = PaddingValues(
            horizontal = if (compact) 14.dp else 18.dp,
            vertical = if (compact) 9.dp else 13.dp,
        ),
    ) {
        Row(
            modifier = if (expand) Modifier.fillMaxWidth() else Modifier,
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (iconRes != null) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 15.dp else 18.dp),
                    tint = contentColor,
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                fontSize = if (compact) 13.sp else 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun GlassIconButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    tint: Color = Color.White,
) {
    val interaction = remember { MutableInteractionSource() }
    GlassSurface(
        modifier = modifier
            .size(size)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        radius = size / 2,
        blurRadius = 18.dp,
        dimAlpha = 0.16f,
        tintAlpha = 0.05f,
        elevation = 8.dp,
        contentFill = false,
        contentPadding = PaddingValues(0.dp),
    ) {
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = contentDescription,
                modifier = Modifier.size(size * 0.46f),
                tint = tint,
            )
        }
    }
}

/** Small status pill: coloured dot + short label. */
@Composable
fun GlassPill(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    dot: Boolean = true,
) {
    GlassSurface(
        modifier = modifier,
        radius = 999.dp,
        blurRadius = 16.dp,
        dimAlpha = 0.14f,
        tintAlpha = 0.06f,
        glowColor = color,
        glowAlpha = 0.18f,
        glowCenter = Offset(0f, 0.5f),
        glowRadius = 1.4f,
        elevation = 6.dp,
        contentFill = false,
        contentPadding = PaddingValues(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (dot) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(color),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 1,
            )
        }
    }
}

/** Inset glass tile used inside cards for stats and actions. */
@Composable
fun GlassInset(
    modifier: Modifier = Modifier,
    radius: Dp = 18.dp,
    glowColor: Color = Color.Transparent,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    content: @Composable BoxScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    GlassSurface(
        modifier = if (onClick != null) {
            modifier.clickable(interactionSource = interaction, indication = null, onClick = onClick)
        } else {
            modifier
        },
        radius = radius,
        blurRadius = 14.dp,
        dimAlpha = 0.10f,
        tintAlpha = 0.045f,
        glowColor = glowColor,
        glowAlpha = if (glowColor == Color.Transparent) 0f else 0.22f,
        glowCenter = Offset(0.5f, 0f),
        glowRadius = 1.2f,
        borderWidth = 0.8.dp,
        elevation = 4.dp,
        contentPadding = contentPadding,
        content = content,
    )
}

/* ------------------------------------------------------------------ header */

@Composable
fun GlassHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = 34.sp,
                    lineHeight = 40.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp,
                ),
                color = Color(0xFFF4F7FF),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
        Spacer(Modifier.width(12.dp))
        trailing()
    }
}

/** Small uppercase section label between cards. */
@Composable
fun GlassSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier.padding(start = 6.dp, top = 6.dp, bottom = 0.dp),
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        color = Color.White.copy(alpha = 0.48f),
    )
}

/* ---------------------------------------------------------------- nav bar */

data class GlassNavItem(val iconRes: Int, val label: String)

@Composable
fun GlassNavBar(
    items: List<GlassNavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    contentLayer: GraphicsLayer? = null,
) {
    GlassSurface(
        modifier = modifier,
        radius = 36.dp,
        blurRadius = 30.dp,
        dimAlpha = 0.34f,
        tintAlpha = 0.06f,
        glowColor = Color(0xFF6A8BFF),
        glowAlpha = 0.10f,
        glowCenter = Offset(0.5f, 0f),
        glowRadius = 0.9f,
        sampleContent = contentLayer,
        elevation = 22.dp,
        contentPadding = PaddingValues(6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEachIndexed { index, item ->
                val active = index == selected
                val interaction = remember { MutableInteractionSource() }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                        ) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .clip(CircleShape)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.White.copy(alpha = 0.20f),
                                            Color.White.copy(alpha = 0.06f),
                                        ),
                                    ),
                                ),
                        )
                        Box(
                            Modifier
                                .matchParentSize()
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            Color(0xFF4BE8C8).copy(alpha = 0.30f),
                                            Color.Transparent,
                                        ),
                                    ),
                                ),
                        )
                        Box(
                            Modifier
                                .matchParentSize()
                                .clip(CircleShape)
                                .border(
                                    width = 1.dp,
                                    brush = Brush.linearGradient(
                                        listOf(
                                            Color.White.copy(alpha = 0.58f),
                                            Color.White.copy(alpha = 0.08f),
                                        ),
                                    ),
                                    shape = CircleShape,
                                ),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            painter = painterResource(item.iconRes),
                            contentDescription = item.label,
                            modifier = Modifier.size(21.dp),
                            tint = if (active) Color.White else Color.White.copy(alpha = 0.55f),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (active) Color.White else Color.White.copy(alpha = 0.55f),
                        )
                    }
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ bits */

@Composable
fun GlassAccentBadge(
    iconRes: Int,
    accent: Color,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.38f), accent.copy(alpha = 0.12f)),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.45f),
                        accent.copy(alpha = 0.15f),
                    ),
                ),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(size * 0.5f),
            tint = accent,
        )
    }
}

/** Thin rounded progress track with a luminous fill. */
@Composable
fun GlassProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    startColor: Color = Color(0xFF4BE8C8),
    endColor: Color = Color(0xFF4D7CFF),
    height: Dp = 6.dp,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.10f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(height)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(listOf(startColor, endColor))),
        )
    }
}

/** Soft vertical divider used inside glass cards. */
@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(
                Brush.horizontalGradient(
                    listOf(
                        Color.Transparent,
                        Color.White.copy(alpha = 0.14f),
                        Color.Transparent,
                    ),
                ),
            ),
    )
}
