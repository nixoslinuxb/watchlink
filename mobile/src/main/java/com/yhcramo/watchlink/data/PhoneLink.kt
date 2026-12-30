package com.yhcramo.watchlink.data

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.util.UUID

/**
 * Our own phone <-> watch transport: a Bluetooth RFCOMM socket over the existing
 * classic Bluetooth bond, with a tiny length-prefixed frame format.
 *
 * This replaces the Google Wear OS Data Layer (play-services-wearable), which on
 * the phone refuses to work unless the official `com.google.android.wearable.app`
 * companion package is installed (we previously had to keep a signed stub of it
 * just to keep the Data Layer alive). With this link the watch app is its own
 * companion: no Wear OS app, no GMS Wearable module, no stub.
 *
 * Framing: `[pathLen:int][payloadLen:int][path UTF-8][payload bytes]`, big-endian.
 */
object LinkProtocol {
    const val SERVICE_NAME = "WatchLink"
    val SERVICE_UUID: UUID = UUID.fromString("8b7c5e8a-2f4b-4d0e-9a31-7c6f2d5e1b90")
    const val MAX_PATH_BYTES = 256
    const val MAX_PAYLOAD_BYTES = 2 * 1024 * 1024
}

internal fun writeLinkFrame(out: DataOutputStream, path: String, payload: ByteArray) {
    val pathBytes = path.toByteArray(Charsets.UTF_8)
    require(pathBytes.size <= LinkProtocol.MAX_PATH_BYTES) { "path too long" }
    require(payload.size <= LinkProtocol.MAX_PAYLOAD_BYTES) { "payload too large" }
    out.writeInt(pathBytes.size)
    out.writeInt(payload.size)
    out.write(pathBytes)
    out.write(payload)
    out.flush()
}

internal class LinkFrame(val path: String, val payload: ByteArray)

internal fun readLinkFrame(input: DataInputStream): LinkFrame {
    val pathLen = input.readInt()
    val payloadLen = input.readInt()
    if (pathLen <= 0 || pathLen > LinkProtocol.MAX_PATH_BYTES) {
        throw IOException("bad path length $pathLen")
    }
    if (payloadLen < 0 || payloadLen > LinkProtocol.MAX_PAYLOAD_BYTES) {
        throw IOException("bad payload length $payloadLen")
    }
    val pathBytes = ByteArray(pathLen)
    input.readFully(pathBytes)
    val payload = ByteArray(payloadLen)
    input.readFully(payload)
    return LinkFrame(String(pathBytes, Charsets.UTF_8), payload)
}

/**
 * Phone side of the link. Listens for the watch app (the watch is already bonded
 * to the phone over Bluetooth Classic) and dispatches frames to
 * [LinkMessageDispatcher]. Runs inside [CallMonitorService], the app's existing
 * foreground service, so it stays alive in the background.
 */
object PhoneLink {
    private const val TAG = "PhoneLink"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _connected = MutableStateFlow(false)
    val connected = _connected.asStateFlow()

    private val writeLock = Any()
    @Volatile
    private var clientSocket: BluetoothSocket? = null
    @Volatile
    private var started = false
    @Volatile
    private var appContext: Context? = null

    fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        synchronized(this) {
            if (started) return
            started = true
        }
        scope.launch { acceptLoop(app) }
    }

    /** Sends a frame to the connected watch. Returns false when the link is down. */
    fun send(path: String, payload: ByteArray): Boolean {
        val socket = clientSocket ?: return false
        return try {
            synchronized(writeLock) {
                if (clientSocket !== socket) return false
                writeLinkFrame(DataOutputStream(socket.outputStream), path, payload)
            }
            true
        } catch (e: IOException) {
            Log.w(TAG, "send failed: ${e.message}")
            runCatching { socket.close() }
            dropSocket(socket)
            false
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "bad frame: ${e.message}")
            false
        }
    }

    private fun dropSocket(socket: BluetoothSocket) {
        synchronized(writeLock) {
            if (clientSocket === socket) {
                clientSocket = null
                _connected.value = false
            }
        }
    }

    private fun isOurWatch(device: BluetoothDevice, @Suppress("UNUSED_PARAMETER") app: Context): Boolean {
        val name = try {
            device.name
        } catch (e: SecurityException) {
            null
        }
        return WatchRepository.looksLikeWatch(name)
    }

    @SuppressLint("MissingPermission")
    private suspend fun kotlinx.coroutines.CoroutineScope.acceptLoop(app: Context) {
        while (isActive) {
            val adapter = app.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter == null || !adapter.isEnabled) {
                delay(2000)
                continue
            }
            if (!WatchRepository.hasBluetoothPermissions(app)) {
                delay(2000)
                continue
            }
            val server: BluetoothServerSocket = try {
                adapter.listenUsingRfcommWithServiceRecord(
                    LinkProtocol.SERVICE_NAME,
                    LinkProtocol.SERVICE_UUID,
                )
            } catch (e: SecurityException) {
                delay(2000)
                continue
            } catch (e: IOException) {
                Log.w(TAG, "listen failed: ${e.message}")
                delay(2000)
                continue
            }

            try {
                while (isActive) {
                    val socket = try {
                        server.accept()
                    } catch (e: IOException) {
                        Log.w(TAG, "accept failed: ${e.message}")
                        break
                    }
                    val device = socket.remoteDevice
                    val bonded = runCatching {
                        device.bondState == BluetoothDevice.BOND_BONDED
                    }.getOrDefault(false)
                    if (!bonded || !isOurWatch(device, app)) {
                        Log.w(TAG, "rejected socket from ${runCatching { device.address }.getOrNull()}")
                        runCatching { socket.close() }
                        continue
                    }
                    Log.i(TAG, "watch connected: ${runCatching { device.address }.getOrNull()}")
                    val previous: BluetoothSocket?
                    synchronized(writeLock) {
                        previous = clientSocket
                        clientSocket = socket
                    }
                    runCatching { previous?.close() } // wakes an old read loop
                    _connected.value = true
                    launch { readLoop(app, socket) }
                }
            } finally {
                runCatching { server.close() }
            }
            delay(1500)
        }
    }

    private fun readLoop(app: Context, socket: BluetoothSocket) {
        try {
            val input = DataInputStream(socket.inputStream)
            while (true) {
                val frame = readLinkFrame(input)
                runCatching {
                    LinkMessageDispatcher.dispatch(app, frame.path, frame.payload)
                }.onFailure { Log.w(TAG, "dispatch failed: ${it.message}") }
            }
        } catch (e: IOException) {
            Log.i(TAG, "watch disconnected: ${e.message}")
        } finally {
            runCatching { socket.close() }
            dropSocket(socket)
        }
    }
}
