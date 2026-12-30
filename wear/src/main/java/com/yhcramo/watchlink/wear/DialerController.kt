package com.yhcramo.watchlink.wear

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Watch side of the dialer.
 *
 * The watch has no SIM, so the paired phone owns the actual call. This controller
 * only renders [CallUi] and asks the phone to dial / answer / hang up over the
 * Bluetooth link ([WearLink]). The phone reports the real call state back on
 * [WearPaths.CALL_STATE].
 */
sealed interface CallUi {
    data object Idle : CallUi
    data class Outgoing(val number: String) : CallUi
    data class Incoming(val number: String) : CallUi
    data class Active(val number: String) : CallUi
}

class DialerController(context: Context) {

    private val appContext = context.applicationContext

    private val _call = MutableStateFlow<CallUi>(CallUi.Idle)
    val call = _call.asStateFlow()

    /** True when the link to the phone app is up. */
    private val _phoneReachable = MutableStateFlow(false)
    val phoneReachable = _phoneReachable.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice = _notice.asStateFlow()

    private var pendingNumber: String? = null

    /** Called by [WearMessageHandler] when the phone reports a state change. */
    fun onPhoneState(state: String, number: String?) {
        _phoneReachable.value = true
        val shown = number?.takeIf { it.isNotBlank() }

        _call.value = when (state) {
            "incoming" -> CallUi.Incoming(shown ?: pendingNumber ?: "Unknown")
            "outgoing" -> CallUi.Outgoing(shown ?: pendingNumber ?: "Calling…")
            "active" -> CallUi.Active(shown ?: pendingNumber ?: "In call")
            else -> {
                pendingNumber = null
                CallUi.Idle
            }
        }
    }

    fun setPhoneReachable(reachable: Boolean) {
        _phoneReachable.value = reachable
    }

    fun dial(rawNumber: String) {
        val number = rawNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        if (number.isBlank()) {
            _notice.value = "Enter a number first"
            return
        }

        pendingNumber = number
        _call.value = CallUi.Outgoing(number)
        if (!send(WearPaths.DIAL, JSONObject().put("number", number))) {
            pendingNumber = null
            _call.value = CallUi.Idle
            _notice.value = "Phone app is not reachable"
        }
    }

    fun answer() {
        if (!send(WearPaths.ANSWER, null)) _notice.value = "Phone app is not reachable"
    }

    fun reject() {
        if (!send(WearPaths.REJECT, null)) _notice.value = "Phone app is not reachable"
    }

    fun hangUp() {
        if (!send(WearPaths.HANGUP, null)) _notice.value = "Phone app is not reachable"
    }

    fun clearNotice() {
        _notice.value = null
    }

    private fun send(path: String, json: JSONObject?): Boolean {
        val payload = (json?.toString() ?: "{}").toByteArray(Charsets.UTF_8)
        val sent = WearLink.send(appContext, path, payload, queueIfOffline = false)
        _phoneReachable.value = WearLink.connected.value
        return sent
    }
}

/** One controller shared by the activity and the message service. */
object Dialer {
    @Volatile
    private var instance: DialerController? = null

    fun get(context: Context): DialerController =
        instance ?: synchronized(this) {
            instance ?: DialerController(context).also { instance = it }
        }
}
