package com.yhcramo.watchlink.data

import android.telecom.Call
import android.telecom.CallScreeningService

/**
 * Optional caller-ID bridge. When the user grants Watch Link the "Caller ID &
 * spam" role, Android hands us the incoming number before the phone rings, so the
 * watch can show who is calling.
 *
 * Every call is allowed through unchanged.
 */
class CallScreening : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        if (callDetails.callDirection == Call.Details.DIRECTION_INCOMING) {
            val number = callDetails.handle?.schemeSpecificPart
            CallBridge.ensureStarted(this)
            CallBridge.onIncomingNumber(number)
        }

        respondToCall(callDetails, CallResponse.Builder().build())
    }
}
