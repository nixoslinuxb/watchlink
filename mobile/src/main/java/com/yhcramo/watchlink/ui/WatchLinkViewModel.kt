package com.yhcramo.watchlink.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.yhcramo.watchlink.data.WatchRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class WatchLinkViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = WatchRepository(application)

    val status = repository.status
    val log = repository.log

    private val _permissionsGranted =
        MutableStateFlow(WatchRepository.hasBluetoothPermissions(application))
    val permissionsGranted = _permissionsGranted.asStateFlow()

    init {
        // The Bluetooth link does not need the Nearby-devices permission for the bond,
        // but it is requested up front so the device list and socket work.
        // starts immediately; permissions only gate the bonded-device list.
        repository.start()
    }

    fun onPermissionsResult(granted: Boolean) {
        _permissionsGranted.value = granted
        if (granted) repository.refresh()
    }

    fun refresh() = repository.refresh()

    fun ping() = repository.ping()

    fun ringWatch() = repository.ringWatch()

    fun setWatchFace() = repository.setWatchFace()

    override fun onCleared() {
        repository.close()
    }
}
