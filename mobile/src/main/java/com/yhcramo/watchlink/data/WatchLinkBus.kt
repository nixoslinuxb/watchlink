package com.yhcramo.watchlink.data

import kotlinx.coroutines.flow.MutableSharedFlow

/**
 * Tiny in-process bus. [LinkMessageDispatcher] runs on [PhoneLink]'s socket
 * thread, so it cannot reach the repository instance held by the ViewModel.
 * It publishes here instead and the repository collects.
 */
object WatchLinkBus {

    data class Incoming(val path: String, val payload: ByteArray)

    val messages = MutableSharedFlow<Incoming>(extraBufferCapacity = 32)

    fun publish(path: String, payload: ByteArray) {
        messages.tryEmit(Incoming(path, payload))
    }
}
