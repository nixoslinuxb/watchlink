package com.yhcramo.watchlink.data

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.yhcramo.watchlink.model.LogLine
import com.yhcramo.watchlink.model.WatchStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Owns the "is my watch connected" state.
 *
 * Two independent signals are merged:
 *
 *  1. Classic Bluetooth: the phone reports the watch as a bonded device and the
 *     system broadcasts ACL_CONNECTED / ACL_DISCONNECTED as the link comes up
 *     and down. This works without any app on the watch.
 *  2. Watch Link's own RFCOMM link ([PhoneLink]): the watch app opens a socket to
 *     the phone and exchanges messages. No Wear OS companion app is involved.
 */
class WatchRepository(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val bluetoothAdapter: BluetoothAdapter?
        get() = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    private val _status = MutableStateFlow(WatchStatus())
    val status = _status.asStateFlow()

    private val _log = MutableStateFlow<List<LogLine>>(emptyList())
    val log = _log.asStateFlow()

    @Volatile
    private var linkConnected = false
    private var pendingPingAt: Long? = null
    private var pollJob: Job? = null
    private var started = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    refresh()
                }

                BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED,
                    -> {
                    val device = intent.getParcelableExtra(
                        BluetoothDevice.EXTRA_DEVICE,
                        BluetoothDevice::class.java,
                    ) ?: return
                    onDeviceEvent(intent.action, device)
                }
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle

    fun start() {
        if (started) return
        started = true

        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        scope.launch {
            PhoneLink.connected.collect { applyLinkConnected(it) }
        }

        pollJob = scope.launch {
            var tick = 0
            while (isActive) {
                refreshAcl()
                // Keep battery/heart-rate/steps fresh without user action.
                if (linkConnected && tick % AUTO_SYNC_EVERY == 0) {
                    sendToNodes(WatchLinkPaths.PING, pingPayload(), record = false)
                }
                tick++
                delay(NODE_POLL_MS)
            }
        }

        scope.launch {
            WatchLinkBus.messages.collect { incoming -> onIncoming(incoming) }
        }

        PhoneLink.start(appContext)
        appendLog("Monitoring Bluetooth link to the watch")
        refresh()
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { appContext.unregisterReceiver(receiver) }
        pollJob?.cancel()
        pollJob = null
    }

    fun close() {
        stop()
        scope.cancel()
    }

    // ------------------------------------------------------------------ state

    /** Re-reads the bonded-device list and the current app link state. */
    fun refresh() {
        val adapter = bluetoothAdapter
        val enabled = try {
            adapter?.isEnabled == true
        } catch (e: SecurityException) {
            false
        }

        val target = try {
            adapter?.bondedDevices.orEmpty().firstOrNull { isOurWatch(it) }
        } catch (e: SecurityException) {
            appendLog("Bluetooth permission missing - cannot list paired devices")
            null
        }

        _status.update { current ->
            current.copy(
                bluetoothOn = enabled,
                pairedName = target?.let { safeName(it) },
                pairedAddress = target?.address,
                aclConnected = if (enabled) aclUp(current.aclConnected) else false,
            )
        }

        applyLinkConnected(PhoneLink.connected.value)
    }

    /**
     * Real ACL state: Android's ACTION_ACL_CONNECTED broadcast is not reliable on
     * newer MIUI builds, but an active RFCOMM socket is proof that the Bluetooth
     * link to the watch is up, so that counts as connected too.
     */
    private fun aclUp(currentAcl: Boolean): Boolean =
        currentAcl || PhoneLink.connected.value

    private fun refreshAcl() {
        val enabled = runCatching { bluetoothAdapter?.isEnabled == true }.getOrDefault(false)
        if (!enabled) return
        val up = PhoneLink.connected.value
        _status.update { current ->
            if (current.aclConnected == up) current else current.copy(aclConnected = up)
        }
    }

    private fun applyLinkConnected(connected: Boolean) {
        val wasConnected = linkConnected
        linkConnected = connected

        _status.update {
            it.copy(
                wearNodeConnected = connected,
                wearNodeName = if (connected) {
                    it.pairedName ?: "Xiaomi Watch 2 Pro"
                } else {
                    null
                },
                aclConnected = if (connected) true else it.aclConnected,
            )
        }
        if (!connected) refreshAcl()

        if (connected && !wasConnected) {
            appendLog("Watch app connected (Watch Link Bluetooth)")
            // Ask the watch for its current state right away.
            sendToNodes(WatchLinkPaths.PING, pingPayload(), record = false)
        } else if (!connected && wasConnected) {
            appendLog("Watch app is no longer reachable")
        }
    }

    @SuppressLint("MissingPermission") // guarded: see safeName() and the runCatching below
    private fun onDeviceEvent(action: String?, device: BluetoothDevice) {
        if (!isOurWatch(device)) return
        val name = safeName(device) ?: device.address

        when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> {
                _status.update {
                    it.copy(pairedAddress = device.address, pairedName = name, aclConnected = true)
                }
                appendLog("$name connected (Bluetooth link up)")
                applyLinkConnected(PhoneLink.connected.value)
            }

            BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                _status.update { it.copy(aclConnected = false) }
                appendLog("$name disconnected (Bluetooth link down)")
            }

            BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                val state = runCatching { device.bondState }.getOrNull() ?: return
                appendLog(
                    when (state) {
                        BluetoothDevice.BOND_BONDED -> "$name paired"
                        BluetoothDevice.BOND_NONE -> "$name unpaired"
                        else -> "$name pairing…"
                    }
                )
                refresh()
            }
        }
    }

    // ------------------------------------------------------------- data layer

    /** Sends a ping and records the round-trip time until the reply arrives. */
    fun ping() {
        if (!linkConnected && !PhoneLink.connected.value) {
            appendLog("No watch app reachable - open Watch Link on the watch")
            return
        }
        pendingPingAt = System.currentTimeMillis()
        sendToNodes(WatchLinkPaths.PING, pingPayload(), record = true)
    }

    /** Asks the watch to vibrate and show a "find my watch" notification. */
    fun ringWatch() {
        if (!linkConnected && !PhoneLink.connected.value) {
            appendLog("No watch app reachable")
            return
        }
        sendToNodes(WatchLinkPaths.RING_WATCH, "{}".toByteArray(Charsets.UTF_8), record = false)
        appendLog("Ring watch sent")
    }

    /** Opens the Watch Link watch face picker on the watch. */
    fun setWatchFace() {
        if (!linkConnected && !PhoneLink.connected.value) {
            appendLog("No watch app reachable")
            return
        }
        sendToNodes(WatchLinkPaths.WATCH_FACE, "{}".toByteArray(Charsets.UTF_8), record = false)
        appendLog("Watch face picker opened on watch")
    }

    private fun pingPayload(): ByteArray =
        JSONObject().put("cmd", "ping").put("ts", System.currentTimeMillis())
            .toString().toByteArray(Charsets.UTF_8)

    private fun sendToNodes(path: String, payload: ByteArray, record: Boolean) {
        val sent = PhoneLink.send(path, payload)
        if (!sent) appendLog("Send failed: watch app not reachable")
        if (record) appendLog(if (sent) "Ping sent to watch" else "Ping could not be sent")
    }

    private fun onIncoming(incoming: WatchLinkBus.Incoming) {
        val json = runCatching { JSONObject(String(incoming.payload, Charsets.UTF_8)) }
            .getOrNull()

        when (incoming.path) {
            WatchLinkPaths.PONG, WatchLinkPaths.HEALTH -> {
                val sent = if (incoming.path == WatchLinkPaths.PONG) pendingPingAt else null
                if (incoming.path == WatchLinkPaths.PONG) pendingPingAt = null
                val latency = sent?.let { System.currentTimeMillis() - it }
                val battery = json?.optInt("battery", -1)?.takeIf { it in 0..100 }
                val charging = json?.optBoolean("charging", false)
                val heartRate = json?.optInt("heartRate", -1)?.takeIf { it in 20..250 }
                val steps = json?.optInt("steps", -1)?.takeIf { it >= 0 }
                val stepsSource = json?.optString("stepsSource")?.takeIf(String::isNotBlank)
                val stress = json?.optInt("stress", -1)?.takeIf { it in 0..100 }
                val sleepMinutes = json?.optInt("sleepMinutes", -1)?.takeIf { it >= 0 }

                _status.update { current ->
                    current.copy(
                        batteryPercent = battery ?: current.batteryPercent,
                        charging = if (json?.has("charging") == true) charging else current.charging,
                        watchModel = json?.optString("watchName")?.takeIf(String::isNotBlank)
                            ?: current.watchModel,
                        heartRate = heartRate ?: current.heartRate,
                        steps = steps ?: current.steps,
                        stepsSource = stepsSource ?: current.stepsSource,
                        stress = stress ?: current.stress,
                        sleepMinutes = sleepMinutes ?: current.sleepMinutes,
                        latencyMs = latency ?: current.latencyMs,
                        lastReplyAt = System.currentTimeMillis(),
                    )
                }

                val batteryText = battery?.let { "$it%" } ?: "unknown battery"
                val chargeText = if (charging == true) " (charging)" else ""
                val healthText = buildList {
                    heartRate?.let { add("$it bpm") }
                    steps?.let { add("$it steps") }
                }.joinToString(", ").let { if (it.isEmpty()) "" else " · $it" }
                if (incoming.path == WatchLinkPaths.PONG) {
                    val latencyText = latency?.let { " · ${it}ms" } ?: ""
                    appendLog("Watch replied: $batteryText$chargeText$healthText$latencyText")
                } else {
                    appendLog("Health synced: $batteryText$healthText")
                }
            }

            WatchLinkPaths.HELLO -> {
                appendLog("Watch app says hello")
                ping()
            }

            WatchLinkPaths.STEPS -> {
                val steps = json?.optInt("steps", -1)?.takeIf { it >= 0 } ?: return
                val source = json?.optString("source")?.takeIf(String::isNotBlank)
                _status.update { it.copy(steps = steps, stepsSource = source) }
                appendLog("Background step sync: $steps steps")
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun isOurWatch(device: BluetoothDevice): Boolean =
        looksLikeWatch(safeName(device))

    private fun safeName(device: BluetoothDevice): String? = try {
        device.name
    } catch (e: SecurityException) {
        null
    }

    private fun appendLog(message: String) {
        _log.update { previous ->
            (listOf(LogLine(System.currentTimeMillis(), message)) + previous).take(MAX_LOG)
        }
    }

    companion object {
        private const val MAX_LOG = 100
        private const val NODE_POLL_MS = 20_000L
        private const val AUTO_SYNC_EVERY = 1

        /** Only the paired Xiaomi Watch 2 Pro is accepted as the watch. */
        fun looksLikeWatch(name: String?): Boolean {
            if (name.isNullOrBlank()) return false
            return name.lowercase().contains("watch 2 pro")
        }

        fun hasBluetoothPermissions(context: Context): Boolean {
            val scan = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN,
            ) == PackageManager.PERMISSION_GRANTED
            val connect = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
            return scan && connect
        }

        fun hasCallPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CALL_PHONE,
            ) == PackageManager.PERMISSION_GRANTED
    }
}
