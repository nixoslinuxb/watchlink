package com.yhcramo.watchlink.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import org.json.JSONObject

/**
 * Owns call handling on the phone: reports state to the watch, places calls the
 * watch asks for, and answers / declines / hangs up on request.
 *
 * The watch is a Bluetooth hands-free device, so once a call is connected here
 * the phone routes the audio to the watch automatically. No Google watch dialer
 * is involved.
 */
object CallBridge {

    private const val TAG = "WatchLinkCalls"

    private var appContext: Context? = null
    private var telecom: TelecomManager? = null
    private var telephony: TelephonyManager? = null
    private var registered = false
    private var lastState: String? = null
    private var lastNumber: String? = null

    fun ensureStarted(context: Context) {
        val ctx = context.applicationContext
        if (appContext == null) {
            appContext = ctx
            telecom = ctx.getSystemService(TelecomManager::class.java)
            telephony = ctx.getSystemService(TelephonyManager::class.java)
        }
        registerIfPermitted()
    }

    /**
     * When Mphone (the default dialer) is installed, it owns the call flow and pushes
     * the caller name/number to its own watch app. Watch Link must not register a
     * second call listener, otherwise two incoming-call screens would appear.
     */
    private fun mphoneInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo("com.mphone", 0)
        true
    }.getOrDefault(false)

    /** Re-registers after the user grants READ_PHONE_STATE. */
    fun registerIfPermitted() {
        if (registered) return

        val ctx = appContext ?: return
        if (mphoneInstalled(ctx)) {
            Log.i(TAG, "Mphone installed; Watch Link call bridge disabled")
            return
        }
        val tm = telephony ?: return
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        runCatching {
            tm.registerTelephonyCallback(
                ContextCompat.getMainExecutor(ctx),
                object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        when (state) {
                            TelephonyManager.CALL_STATE_RINGING -> emit("incoming", lastNumber)
                            TelephonyManager.CALL_STATE_OFFHOOK -> emit("active", lastNumber)
                            else -> {
                                lastNumber = null
                                emit("idle", null)
                            }
                        }
                    }
                },
            )
            registered = true
            Log.i(TAG, "Call state listener registered")
        }.onFailure { Log.w(TAG, "Could not register call listener", it) }
    }

    /** Called by the call screening service before the phone rings. */
    fun onIncomingNumber(number: String?) {
        if (number.isNullOrBlank()) return
        lastNumber = number
        // The call state listener will also fire; this makes the number available.
        emit("incoming", number)
    }

    /** Returns true when the path is a call command. */
    fun handle(path: String, payload: ByteArray): Boolean {
        val ctx = appContext ?: return false
        if (mphoneInstalled(ctx)) return false
        val json = runCatching { JSONObject(String(payload, Charsets.UTF_8)) }.getOrNull()

        return when (path) {
            WatchLinkPaths.DIAL -> {
                val number = json?.optString("number")
                    ?.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
                    ?.takeIf { it.isNotBlank() }
                if (number != null) {
                    lastNumber = number
                    emit("outgoing", number)
                    dial(ctx, number)
                }
                true
            }

            WatchLinkPaths.ANSWER -> {
                answer()
                true
            }

            WatchLinkPaths.REJECT -> {
                end()
                lastNumber = null
                emit("idle", null)
                true
            }

            WatchLinkPaths.HANGUP -> {
                end()
                lastNumber = null
                emit("idle", null)
                true
            }

            else -> false
        }
    }

    // --------------------------------------------------------------- actions

    private fun dial(context: Context, number: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "CALL_PHONE not granted")
            lastNumber = null
            emit("idle", null)
            return
        }

        val uri = Uri.fromParts("tel", number, null)
        val placed = runCatching {
            telecom?.placeCall(uri, null) ?: error("no telecom")
        }.isSuccess

        if (!placed) {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_CALL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }.onFailure {
                Log.w(TAG, "Could not place call", it)
                lastNumber = null
                emit("idle", null)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun answer() {
        val tm = telecom ?: return
        runCatching { tm.acceptRingingCall() }
            .onFailure { Log.w(TAG, "Could not answer call", it) }
    }

    @SuppressLint("MissingPermission")
    private fun end() {
        val tm = telecom ?: return
        runCatching { tm.endCall() }
            .onFailure { Log.w(TAG, "Could not end call", it) }
    }

    // ------------------------------------------------------------- to watch

    private fun emit(state: String, number: String?) {
        val ctx = appContext ?: return
        if (state == lastState && number == null && state != "incoming") return
        lastState = state

        val payload = JSONObject()
            .put("state", state)
            .put("number", number ?: JSONObject.NULL)
            .put("ts", System.currentTimeMillis())
            .toString()
            .toByteArray(Charsets.UTF_8)

        if (!PhoneLink.send(WatchLinkPaths.CALL_STATE, payload)) {
            Log.w(TAG, "No watch link")
        }
    }
}
