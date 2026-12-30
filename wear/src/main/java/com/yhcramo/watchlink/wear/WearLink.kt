package com.yhcramo.watchlink.wear

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Watch side of Watch Link's own phone <-> watch transport.
 *
 * A Bluetooth RFCOMM socket to the bonded phone replaces Google's Wearable Data
 * Layer, so the watch app no longer needs the official Wear OS companion package
 * (`com.google.android.wearable.app`) on the phone, nor GMS Wearable at all.
 *
 * Framing matches `PhoneLink.kt` in the phone module:
 * `[pathLen:int][payloadLen:int][path UTF-8][payload bytes]`, big-endian.
 */
object WearLinkProtocol {
    const val SERVICE_NAME = "WatchLink"
    val SERVICE_UUID: UUID = UUID.fromString("8b7c5e8a-2f4b-4d0e-9a31-7c6f2d5e1b90")
    const val MAX_PATH_BYTES = 256
    const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024
}

private fun writeWearFrame(out: DataOutputStream, path: String, payload: ByteArray) {
    val pathBytes = path.toByteArray(Charsets.UTF_8)
    require(pathBytes.size <= WearLinkProtocol.MAX_PATH_BYTES) { "path too long" }
    require(payload.size <= WearLinkProtocol.MAX_PAYLOAD_BYTES) { "payload too large" }
    out.writeInt(pathBytes.size)
    out.writeInt(payload.size)
    out.write(pathBytes)
    out.write(payload)
    out.flush()
}

private class WearFrame(val path: String, val payload: ByteArray)

private fun readWearFrame(input: DataInputStream): WearFrame {
    val pathLen = input.readInt()
    val payloadLen = input.readInt()
    if (pathLen <= 0 || pathLen > WearLinkProtocol.MAX_PATH_BYTES) {
        throw IOException("bad path length $pathLen")
    }
    if (payloadLen < 0 || payloadLen > WearLinkProtocol.MAX_PAYLOAD_BYTES) {
        throw IOException("bad payload length $payloadLen")
    }
    val pathBytes = ByteArray(pathLen)
    input.readFully(pathBytes)
    val payload = ByteArray(payloadLen)
    input.readFully(payload)
    return WearFrame(String(pathBytes, Charsets.UTF_8), payload)
}

object WearLink {
    private const val TAG = "WearLink"
    private const val PREFS = "watchlink_link"
    private const val KEY_PHONE = "phone_address"
    private const val MAX_OUTBOX = 200

    private val _connected = MutableStateFlow(false)
    val connected = _connected.asStateFlow()

    private val writeLock = Any()
    private val outboxLock = Any()
    private val outbox = ArrayDeque<Pair<String, ByteArray>>()

    @Volatile
    private var socket: BluetoothSocket? = null
    @Volatile
    private var scope: CoroutineScope? = null
    @Volatile
    private var appContext: Context? = null

    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        synchronized(this) {
            if (scope != null) return
            val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = newScope
            newScope.launch { connectLoop(app, newScope) }
        }
    }

    fun stop() {
        val current = synchronized(this) {
            val s = scope
            scope = null
            s
        }
        current?.cancel()
        runCatching { socket?.close() }
        socket = null
        _connected.value = false
    }

    /**
     * Sends a frame to the phone. When the socket is momentarily down the frame is
     * queued (if [queueIfOffline]) and flushed on the next connect. Returns true
     * when the frame was written or queued.
     */
    fun send(
        context: Context,
        path: String,
        payload: ByteArray,
        queueIfOffline: Boolean = true,
    ): Boolean {
        appContext = context.applicationContext
        val written = tryWrite(path, payload)
        if (written) return true
        if (!queueIfOffline) return false
        synchronized(outboxLock) {
            if (outbox.size >= MAX_OUTBOX) outbox.removeFirst()
            outbox.addLast(path to payload)
        }
        WearLinkService.start(context)
        return true
    }

    private fun tryWrite(path: String, payload: ByteArray): Boolean {
        val s = socket ?: return false
        return try {
            synchronized(writeLock) {
                if (socket !== s) return false
                writeWearFrame(DataOutputStream(s.outputStream), path, payload)
            }
            true
        } catch (e: IOException) {
            Log.w(TAG, "send failed: ${e.message}")
            runCatching { s.close() }
            false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "bad frame: ${e.message}")
            false
        }
    }

    private fun flushOutbox() {
        val pending: List<Pair<String, ByteArray>>
        synchronized(outboxLock) {
            if (outbox.isEmpty()) return
            pending = outbox.toList()
            outbox.clear()
        }
        for ((path, payload) in pending) {
            if (!tryWrite(path, payload)) {
                synchronized(outboxLock) {
                    if (outbox.isEmpty()) outbox.addAll(pending)
                }
                break
            }
        }
    }

    private fun onConnected(context: Context, s: BluetoothSocket) {
        socket = s
        _connected.value = true
        Log.i(TAG, "phone connected: ${runCatching { s.remoteDevice.address }.getOrNull()}")
        Dialer.get(context).setPhoneReachable(true)

        // Let the phone know the watch app is up (it replies with a ping), then
        // flush anything that was queued while the socket was down.
        val hello = JSONObject()
            .put("watchName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("ts", System.currentTimeMillis())
            .toString()
            .toByteArray(Charsets.UTF_8)
        tryWrite(WearPaths.HELLO, hello)
        flushOutbox()
    }

    private fun onDisconnected(context: Context, s: BluetoothSocket) {
        runCatching { s.close() }
        if (socket === s) {
            socket = null
            _connected.value = false
            Dialer.get(context).setPhoneReachable(false)
            Log.i(TAG, "phone disconnected")
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connectLoop(app: Context, current: CoroutineScope) {
        while (current.isActive) {
            val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                delay(2000)
                continue
            }
            val granted = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                delay(2000)
                continue
            }

            val bonded = runCatching { adapter.bondedDevices.toList() }.getOrDefault(emptyList())
            if (bonded.isEmpty()) {
                delay(3000)
                continue
            }
            val saved = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PHONE, null)
            val ordered = bonded.sortedByDescending { it.address == saved }

            var connectedSocket: BluetoothSocket? = null
            for (device in ordered) {
                if (!current.isActive) break
                val candidate = try {
                    device.createRfcommSocketToServiceRecord(WearLinkProtocol.SERVICE_UUID)
                } catch (e: SecurityException) {
                    continue
                } catch (e: IOException) {
                    continue
                }
                try {
                    runCatching { adapter.cancelDiscovery() }
                    candidate.connect()
                    connectedSocket = candidate
                    app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit { putString(KEY_PHONE, device.address) }
                    break
                } catch (e: IOException) {
                    runCatching { candidate.close() }
                }
            }

            val s = connectedSocket
            if (s == null) {
                delay(3000)
                continue
            }

            onConnected(app, s)
            try {
                val input = DataInputStream(s.inputStream)
                while (current.isActive) {
                    val frame = readWearFrame(input)
                    runCatching {
                        WearMessageHandler.handle(app, frame.path, frame.payload)
                    }.onFailure { Log.w(TAG, "dispatch failed: ${it.message}") }
                }
            } catch (e: IOException) {
                Log.i(TAG, "phone link closed: ${e.message}")
            } finally {
                onDisconnected(app, s)
            }
            delay(1500)
        }
    }
}
