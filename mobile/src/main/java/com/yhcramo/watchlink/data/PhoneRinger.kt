package com.yhcramo.watchlink.data

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * "Find my phone": plays the ringtone at alarm volume and vibrates for 20 seconds
 * when the watch asks for it. No permission needed (ringtone + vibration only).
 */
object PhoneRinger {

    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null
    private var ringing = false
    private val handler = Handler(Looper.getMainLooper())
    private val stopRunnable = Runnable { stop() }

    fun start(context: Context) {
        stop()
        val appContext = context.applicationContext
        runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return
            val r = RingtoneManager.getRingtone(appContext, uri)
            r.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            r.isLooping = false
            r.play()
            ringtone = r

            val vb = appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
            vb?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400), 0))
            vibrator = vb

            ringing = true
            handler.postDelayed(stopRunnable, 20_000L)
        }
    }

    fun stop() {
        handler.removeCallbacks(stopRunnable)
        runCatching { ringtone?.stop() }
        ringtone = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        ringing = false
    }

    fun isRinging(): Boolean = ringing
}
