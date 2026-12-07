package com.apkat.app.presentation.device_info

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.data.repository.SyncRecord
import com.apkat.app.domain.models.DeviceSnapshot
import com.apkat.app.domain.models.RemoteDevice
import com.apkat.app.domain.models.SharingPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DeviceInfoUi(
    val snapshot: DeviceSnapshot? = null,
    val remote: RemoteDevice? = null,
    val remoteLoaded: Boolean = false,
    val sync: SyncRecord = SyncRecord(),
    val sharing: SharingPrefs = SharingPrefs(),
    val telemetryGranted: Boolean = false,
)

class DeviceInfoViewModel(private val c: AppContainer) : ViewModel() {
    private val snapshot = MutableStateFlow<DeviceSnapshot?>(null)
    private val uid = c.auth.currentUid

    private val remoteFlow: Flow<Pair<Boolean, RemoteDevice?>> =
        (if (uid != null) c.users.observeDevice(uid) else emptyFlow())
            .map<RemoteDevice?, Pair<Boolean, RemoteDevice?>> { true to it }
            .onStart { emit(false to null) }
            .catch { emit(true to null) }

    val state: StateFlow<DeviceInfoUi> = combine(
        snapshot, remoteFlow, c.localStore.sync, c.localStore.sharing, c.session.consent,
    ) { snap, remote, sync, sharing, consent ->
        DeviceInfoUi(snap, remote.second, remote.first, sync, sharing, consent?.telemetryGranted == true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DeviceInfoUi())

    init {
        refresh()
    }

    /** Reads battery, storage and network locally. Reading never uploads. */
    fun refresh() {
        viewModelScope.launch {
            snapshot.value = c.deviceInfo.snapshot(c.localStore.stableDeviceId())
        }
    }
}
