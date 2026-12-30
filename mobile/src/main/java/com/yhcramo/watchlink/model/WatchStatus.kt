package com.yhcramo.watchlink.model

/**
 * Everything the UI knows about the watch connection.
 */
data class WatchStatus(
    val bluetoothOn: Boolean = false,
    /** Name of the watch we paired with, if we found one. */
    val pairedName: String? = null,
    val pairedAddress: String? = null,
    /** Classic-Bluetooth link state, reported by the system. */
    val aclConnected: Boolean = false,
    /** True when a Wear OS node (app running on the watch) is reachable. */
    val wearNodeConnected: Boolean = false,
    val wearNodeName: String? = null,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val watchModel: String? = null,
    /** Last heart rate reported by the watch, in bpm. */
    val heartRate: Int? = null,
    /** Last step count reported by the watch. */
    val steps: Int? = null,
    /** Where the watch got the steps from ("Health Services" / "Step sensor"). */
    val stepsSource: String? = null,
    val stress: Int? = null,
    val sleepMinutes: Int? = null,
    val latencyMs: Long? = null,
    val lastReplyAt: Long? = null,
) {
    val connected: Boolean get() = aclConnected || wearNodeConnected
}

data class LogLine(
    val at: Long,
    val message: String,
)

/** Daily step goal used for the progress ring. */
const val STEP_GOAL = 10_000
