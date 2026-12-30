package com.yhcramo.watchlink.data

/**
 * Message paths used over Watch Link's Bluetooth link ([PhoneLink]).
 *
 * Both this class and the one in the `wear` module must stay in sync.
 */
object WatchLinkPaths {
    private const val PREFIX = "/watchlink"

    /** Phone -> watch: "are you there? tell me your battery". */
    const val PING = "$PREFIX/ping"

    /** Watch -> phone: reply to [PING]. */
    const val PONG = "$PREFIX/pong"

    /** Watch -> phone: the watch app was opened / tapped "say hi". */
    const val HELLO = "$PREFIX/hello"

    /** Watch -> phone: a background step batch (pushed by the passive listener service). */
    const val STEPS = "$PREFIX/steps"

    /** Watch -> phone: full health snapshot (steps, distance, calories, floors, heart rate). */
    const val HEALTH = "$PREFIX/health"

    // ------------------------------------------------------------------ calls

    /** Watch -> phone: place a call to the given number. */
    const val DIAL = "$PREFIX/dial"

    /** Watch -> phone: answer the ringing call. */
    const val ANSWER = "$PREFIX/answer"

    /** Watch -> phone: decline the ringing call. */
    const val REJECT = "$PREFIX/reject"

    /** Watch -> phone: hang up the active call. */
    const val HANGUP = "$PREFIX/hangup"

    /** Phone -> watch: current call state (`incoming` / `outgoing` / `active` / `idle`). */
    const val CALL_STATE = "$PREFIX/call_state"

    // ------------------------------------------------------------------ routes

    /** Watch -> phone: a walk/ride recording just started. */
    const val ROUTE_START = "$PREFIX/route_start"

    /** Watch -> phone: a batch of GPS points for the running session. */
    const val ROUTE_POINTS = "$PREFIX/route_points"

    /** Watch -> phone: the recording ended (carries totals). */
    const val ROUTE_END = "$PREFIX/route_end"

    // ------------------------------------------------------------- device tools

    /** Watch -> phone: ring the phone so it can be found. */
    const val FIND_PHONE = "$PREFIX/find_phone"

    /** Phone -> watch: vibrate / notify the watch so it can be found. */
    const val RING_WATCH = "$PREFIX/ring_watch"

    // --------------------------------------------------------- notifications

    /** Phone -> watch: mirror a phone notification. */
    const val NOTIF = "$PREFIX/notif"

    /** Phone -> watch: dismiss a mirrored notification. */
    const val NOTIF_DISMISS = "$PREFIX/notif_dismiss"

    /** Watch -> phone: the user typed a reply on the watch for a mirrored notification. */
    const val NOTIF_REPLY = "$PREFIX/notif_reply"

    // ------------------------------------------------------------- watch face

    /** Phone -> watch: open the Watch Link watch face picker on the watch. */
    const val WATCH_FACE = "$PREFIX/watch_face"
}
