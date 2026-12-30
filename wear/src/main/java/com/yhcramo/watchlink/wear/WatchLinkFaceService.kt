package com.yhcramo.watchlink.wear

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.BatteryManager
import android.view.SurfaceHolder
import androidx.wear.watchface.CanvasType
import androidx.wear.watchface.ComplicationSlotsManager
import androidx.wear.watchface.Renderer
import androidx.wear.watchface.WatchFace
import androidx.wear.watchface.WatchFaceService
import androidx.wear.watchface.WatchFaceType
import androidx.wear.watchface.WatchState
import androidx.wear.watchface.style.CurrentUserStyleRepository
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Watch Link's own watch face. Shows up as "Watch Link" in the Wear OS face
 * picker and draws time, date, steps, heart rate and battery in one screen.
 */
class WatchLinkFaceService : WatchFaceService() {

    override suspend fun createWatchFace(
        surfaceHolder: SurfaceHolder,
        watchState: WatchState,
        complicationSlotsManager: ComplicationSlotsManager,
        currentUserStyleRepository: CurrentUserStyleRepository,
    ): WatchFace {
        HealthSnapshot.attach(applicationContext)
        val renderer = FaceRenderer(
            surfaceHolder = surfaceHolder,
            currentUserStyleRepository = currentUserStyleRepository,
            watchState = watchState,
            context = applicationContext,
        )
        return WatchFace(WatchFaceType.DIGITAL, renderer)
    }

    private class FaceRenderer(
        surfaceHolder: SurfaceHolder,
        currentUserStyleRepository: CurrentUserStyleRepository,
        watchState: WatchState,
        private val context: Context,
    ) : Renderer.CanvasRenderer(
        surfaceHolder,
        currentUserStyleRepository,
        watchState,
        CanvasType.SOFTWARE,
        INTERACTIVE_UPDATE_RATE_MS,
        false,
    ) {
        private val timeFmt = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())
        private val dateFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

        private val bgPaint = Paint().apply { color = Color.parseColor("#05070D") }
        private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7BF1D0")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#8A93A3")
            textAlign = Paint.Align.CENTER
        }
        private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#EAFBF6")
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        override fun render(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime) {
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val r = minOf(w, h) / 2f

            canvas.drawRect(bounds, bgPaint)

            // seconds ring
            val sec = zonedDateTime.second + zonedDateTime.nano / 1_000_000_000f
            accentPaint.strokeWidth = r * 0.018f
            accentPaint.color = Color.parseColor("#233042")
            canvas.drawCircle(cx, cy, r * 0.93f, accentPaint)
            accentPaint.color = Color.parseColor("#7BF1D0")
            canvas.drawArc(
                cx - r * 0.93f, cy - r * 0.93f, cx + r * 0.93f, cy + r * 0.93f,
                -90f, 360f * sec / 60f, false, accentPaint,
            )
            // tick at 12
            accentPaint.color = Color.parseColor("#7BF1D0")
            val tickR1 = r * 0.86f
            val tickR2 = r * 0.80f
            canvas.drawLine(cx, cy - tickR1, cx, cy - tickR2, accentPaint)

            timePaint.textSize = r * 0.44f
            canvas.drawText(zonedDateTime.format(timeFmt), cx, cy + timePaint.textSize * 0.16f, timePaint)

            smallPaint.textSize = r * 0.125f
            canvas.drawText(zonedDateTime.format(dateFmt), cx, cy + r * 0.36f, smallPaint)

            val steps = HealthSnapshot.steps.value
            val hr = HealthSnapshot.heartRate.value
            val battery = context.getSystemService(BatteryManager::class.java)
                ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)

            valuePaint.textSize = r * 0.155f
            smallPaint.textSize = r * 0.105f
            val y1 = cy - r * 0.50f
            val y2 = cy + r * 0.62f

            // top: steps
            canvas.drawText(steps?.toString() ?: "--", cx, y1, valuePaint)
            canvas.drawText("STEPS", cx, y1 + r * 0.14f, smallPaint)
            // bottom: heart rate | battery
            val leftX = cx - r * 0.32f
            val rightX = cx + r * 0.32f
            canvas.drawText(hr?.let { "$it" } ?: "--", leftX, y2, valuePaint)
            canvas.drawText("BPM", leftX, y2 + r * 0.14f, smallPaint)
            canvas.drawText(battery?.let { "%$it" } ?: "--", rightX, y2, valuePaint)
            canvas.drawText("BATT", rightX, y2 + r * 0.14f, smallPaint)
        }

        override fun renderHighlightLayer(canvas: Canvas, bounds: Rect, zonedDateTime: ZonedDateTime) = Unit

        private companion object {
            const val INTERACTIVE_UPDATE_RATE_MS = 33L
        }
    }
}
