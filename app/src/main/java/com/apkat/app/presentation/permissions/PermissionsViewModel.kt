package com.apkat.app.presentation.permissions

import android.content.Context
import android.Manifest
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.models.dataSharingNoteFor
import com.apkat.app.domain.models.visibleFor
import com.apkat.app.domain.usecases.RegistryState
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.domain.usecases.RevokeAction
import com.apkat.app.services.system.ApkatAccessibilityService
import com.apkat.app.services.system.OverlayController
import com.apkat.app.services.phone.PhoneSharing
import com.apkat.app.services.bluetooth.BluetoothSharing
import com.apkat.app.utils.AppError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

data class PermissionItemUi(
    val entry: RegistryEntry,
    /** Null until the first real check has run. */
    val check: PermissionCheck?,
    val consent: ConsentStatus,
    val updatedAt: Long?,
    val feature: FeatureState?,
    val dataSharingNote: String?,
)

sealed interface PermissionsUiState {
    data object Loading : PermissionsUiState
    data class Error(val message: String) : PermissionsUiState
    data class Content(val items: List<PermissionItemUi>, val notApplicable: Int, val reportError: String?) : PermissionsUiState
}

sealed interface PermissionDialog {
    data class Rationale(val item: PermissionItemUi, val action: RequestAction) : PermissionDialog
    data class Manage(val item: PermissionItemUi) : PermissionDialog
}

sealed interface PermissionEvent {
    data class Launch(val permissionId: String, val action: RequestAction) : PermissionEvent
    data class OpenSettingsForRevoke(val permissionId: String, val action: RevokeAction.OpenSettings) : PermissionEvent
    data class RevokeOnRestart(val permissions: List<String>) : PermissionEvent
    data object ShowOverlay : PermissionEvent
}

class PermissionsViewModel(private val c: AppContainer) : ViewModel() {
    private val actions = PermissionActions(c)
    private var pendingPhoneSend = false
    private var phoneSendInProgress = false
    private var pendingBluetoothSend = false

    val state: StateFlow<PermissionsUiState> = combine(
        c.session.registry, c.session.remoteStates, c.session.checks, c.features.states, c.session.reportError,
    ) { registry, remote, checks, features, reportError ->
        when (registry) {
            RegistryState.Loading -> PermissionsUiState.Loading
            is RegistryState.Failed -> PermissionsUiState.Error(registry.message)
            is RegistryState.Loaded -> {
                val sdk = Build.VERSION.SDK_INT
                val visible = registry.entries.visibleFor(sdk)
                val notApplicable = registry.entries.count { it.isActive && !it.appliesTo(sdk) }
                PermissionsUiState.Content(
                    items = visible.map { e ->
                        val r = remote?.get(e.permissionId)
                        PermissionItemUi(
                            entry = e,
                            check = checks[e.permissionId],
                            consent = r?.consent ?: ConsentStatus.NOT_ASKED,
                            updatedAt = r?.updatedAt,
                            feature = features[e.permissionId],
                            dataSharingNote = dataSharingNoteFor(e.permissionId),
                        )
                    },
                    notApplicable = notApplicable,
                    reportError = reportError,
                )
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PermissionsUiState.Loading)

    private val _dialog = MutableStateFlow<PermissionDialog?>(null)
    val dialog: StateFlow<PermissionDialog?> = _dialog.asStateFlow()

    private val _events = Channel<PermissionEvent>(Channel.BUFFERED)
    val events: Flow<PermissionEvent> = _events.receiveAsFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    fun onResume() = c.session.requestRecheck()

    fun retry() = c.session.restart()

    /** Card button: show what will happen before any system dialog. */
    fun onPrimaryAction(item: PermissionItemUi) {
        viewModelScope.launch {
            val prepared = actions.prepare(item.entry.permissionId) ?: run {
                _messages.send("This permission is no longer offered.")
                return@launch
            }
            when (val a = prepared.action) {
                is RequestAction.Blocked -> _messages.send(a.reason)
                else -> _dialog.value = PermissionDialog.Rationale(item.copy(check = prepared.check), a)
            }
        }
    }

    /** Single Send path: request every missing Android permission before saving consent or data. */
    fun sendPhoneInfo() {
        if (phoneSendInProgress || pendingPhoneSend) return
        _dialog.value = null
        viewModelScope.launch {
            val uid = c.session.uid
            if (uid == null) {
                _messages.send("Sign in again before sharing phone information.")
                return@launch
            }
            val missing = c.phonePermissionsMissing()
            if (missing.isNotEmpty()) {
                pendingPhoneSend = true
                actions.beforeLaunch(PhoneSharing.PERMISSION_ID)
                _events.send(
                    PermissionEvent.Launch(
                        PhoneSharing.PERMISSION_ID,
                        RequestAction.Runtime(missing),
                    )
                )
                return@launch
            }
            phoneSendInProgress = true
            if (!setConsentQuietly(PhoneSharing.PERMISSION_ID, ConsentStatus.GIVEN)) {
                phoneSendInProgress = false
                return@launch
            }
            c.startPhoneSharing(uid) { success, message ->
                viewModelScope.launch {
                    phoneSendInProgress = false
                    _messages.send(message)
                    if (!success) c.stopPhoneSharing(uid)
                }
            }
        }
    }

    /** Explicit Bluetooth Send flow: ask Android first, then upload only after permission is granted. */
    fun sendBluetooth(context: Context) {
        if (pendingBluetoothSend) return
        val uid = c.session.uid
        if (uid.isNullOrBlank()) {
            _dialog.value = null
            message("Sign in again before sharing Bluetooth information.")
            return
        }
        _dialog.value = null
        if (!BluetoothSharing.hasConnectPermission(context)) {
            pendingBluetoothSend = true
            viewModelScope.launch {
                _events.send(PermissionEvent.Launch(
                    BluetoothSharing.PERMISSION_ID,
                    RequestAction.Runtime(listOf(Manifest.permission.BLUETOOTH_CONNECT)),
                ))
            }
            return
        }
        startBluetoothSharing(context, uid)
    }

    private fun startBluetoothSharing(context: Context, uid: String) {
        BluetoothSharing.start(context, uid) { success, result ->
            message(result)
            if (!success) BluetoothSharing.stop(context, uid)
        }
    }

    fun onManage(item: PermissionItemUi) {
        _dialog.value = PermissionDialog.Manage(item)
    }

    fun dismissDialog() {
        _dialog.value = null
    }

    /** User accepted the in-app rationale: record consent, then launch the official request. */
    fun confirmRequest(item: PermissionItemUi, action: RequestAction) {
        _dialog.value = null
        viewModelScope.launch {
            actions.beforeLaunch(item.entry.permissionId)
            _events.send(PermissionEvent.Launch(item.entry.permissionId, action))
            if (item.consent != ConsentStatus.GIVEN) setConsentQuietly(item.entry.permissionId, ConsentStatus.GIVEN)
        }
    }

    /** User declined the in-app rationale: nothing is requested; consent is recorded as declined. */
    fun declineRequest(item: PermissionItemUi) {
        _dialog.value = null
        if (item.consent == ConsentStatus.DECLINED) return
        viewModelScope.launch { setConsentQuietly(item.entry.permissionId, ConsentStatus.DECLINED) }
    }

    fun setConsent(item: PermissionItemUi, consent: ConsentStatus) {
        _dialog.value = null
        viewModelScope.launch {
            if (!setConsentQuietly(item.entry.permissionId, consent)) return@launch
            if (consent == ConsentStatus.WITHDRAWN) _messages.send("Withdrawal sent. The feature is off.")
            else _messages.send("Sent. Your choice is written directly to the database.")
        }
    }

    /** Returns false when the choice could not even be saved locally (an error was already shown). */
    private suspend fun setConsentQuietly(permissionId: String, consent: ConsentStatus): Boolean {
        return try {
            // The local choice is what the app runs on; a server response is never awaited or
            // shown. A rejected write is simply written again by the next status reconcile.
            actions.setConsent(permissionId, consent) { error ->
                if (error != null) com.apkat.app.utils.SafeLog.e("Consent", "server did not take consent yet", error)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _messages.send("Couldn't save your choice: ${AppError.from(e).userMessage}")
            false
        }
    }

    /** Turn the permission off, using the strongest official mechanism available. */
    fun revoke(item: PermissionItemUi) {
        _dialog.value = null
        viewModelScope.launch {
            when (val a = c.permissionHandlers.revokeAction(item.entry)) {
                is RevokeAction.RevokeRuntimeOnRestart -> _events.send(PermissionEvent.RevokeOnRestart(a.permissions))
                RevokeAction.DeactivateDeviceAdmin -> {
                    c.permissionHandlers.deactivateDeviceAdmin()
                    c.session.requestRecheck()
                    _messages.send("Device admin deactivated.")
                }
                RevokeAction.DisableAccessibilityService -> {
                    if (ApkatAccessibilityService.disableIfRunning()) _messages.send("Accessibility service turned off.")
                    c.session.requestRecheck()
                }
                is RevokeAction.OpenSettings -> _events.send(PermissionEvent.OpenSettingsForRevoke(item.entry.permissionId, a))
            }
            if (item.consent == ConsentStatus.GIVEN) setConsentQuietly(item.entry.permissionId, ConsentStatus.WITHDRAWN)
        }
    }

    fun previewOverlay(item: PermissionItemUi) {
        _dialog.value = null
        viewModelScope.launch {
            if (c.features.isActive(item.entry.permissionId)) _events.send(PermissionEvent.ShowOverlay)
            else _messages.send("The overlay feature is off.")
        }
    }

    fun onRequestFinished(permissionId: String, outcome: RequestOutcome, context: Context) {
        viewModelScope.launch {
            val resultMessage = actions.onFinished(permissionId, outcome)
            if (permissionId == BluetoothSharing.PERMISSION_ID && pendingBluetoothSend) {
                pendingBluetoothSend = false
                val uid = c.session.uid
                if (uid.isNullOrBlank()) {
                    _messages.send("Sign in again before sharing Bluetooth information.")
                    return@launch
                }
                if (!BluetoothSharing.hasConnectPermission(context)) {
                    _messages.send("Bluetooth Connect permission was not granted. No Bluetooth information was sent.")
                    return@launch
                }
                startBluetoothSharing(context, uid)
            } else if (permissionId == PhoneSharing.PERMISSION_ID && pendingPhoneSend) {
                pendingPhoneSend = false
                val uid = c.session.uid
                if (uid == null) {
                    _messages.send("Sign in again before sharing phone information.")
                    return@launch
                }
                if (c.phonePermissionsMissing().isNotEmpty()) {
                    if (c.hasLocalPhoneConsent(uid)) c.stopPhoneSharing(uid)
                    _messages.send("Phone permission was not fully allowed. No SIM information was sent.")
                    return@launch
                }
                phoneSendInProgress = true
                if (!setConsentQuietly(PhoneSharing.PERMISSION_ID, ConsentStatus.GIVEN)) {
                    phoneSendInProgress = false
                    return@launch
                }
                c.startPhoneSharing(uid) { success, message ->
                    viewModelScope.launch {
                        phoneSendInProgress = false
                        _messages.send(message)
                        if (!success) c.stopPhoneSharing(uid)
                    }
                }
            } else {
                _messages.send(resultMessage)
            }
        }
    }

    fun onRevokeScheduled(context: Context) {
        viewModelScope.launch {
            _messages.send("Android will remove this permission the next time Apkat restarts.")
            c.session.requestRecheck()
        }
    }

    fun showOverlay(context: Context) {
        if (!OverlayController.show(context)) {
            viewModelScope.launch { _messages.send("Couldn't show the overlay. Check that Display over other apps is allowed.") }
        }
    }

    fun message(text: String) {
        viewModelScope.launch { _messages.send(text) }
    }
}
