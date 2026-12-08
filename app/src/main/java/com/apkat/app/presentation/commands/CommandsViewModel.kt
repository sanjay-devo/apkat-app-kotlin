package com.apkat.app.presentation.commands

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.data.firebase.Db
import com.apkat.app.domain.models.Command
import com.apkat.app.domain.models.CommandType
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.presentation.permissions.PermissionActions
import com.apkat.app.presentation.permissions.RequestOutcome
import com.apkat.app.utils.AppError
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

data class CommandUi(
    val command: Command,
    val entry: RegistryEntry?,
    val check: PermissionCheck?,
    val action: RequestAction?,
    val busy: Boolean = false,
    val error: String? = null,
) {
    val alreadyGranted: Boolean get() = check?.status == PermissionUiStatus.GRANTED
    val unavailable: Boolean get() = entry == null || action is RequestAction.Blocked ||
        check?.status == PermissionUiStatus.UNAVAILABLE || check?.status == PermissionUiStatus.RESTRICTED
}

sealed interface CommandEvent {
    data class Launch(val permissionId: String, val action: RequestAction) : CommandEvent
    data class Message(val text: String) : CommandEvent
}

/**
 * Shows admin requests one at a time (contract §8). The user always sees what the request does
 * before anything happens; approving only leads to the official Android request, which the user
 * can still refuse. The admin learns the outcome from the real deviceStatus.
 */
class CommandsViewModel(private val c: AppContainer) : ViewModel() {
    private companion object {
        const val LOCATION_PERMISSION_ID = "fine_location"
        const val LOCATION_CONSENT_VERSION = "location-2026-01"
    }

    private val actions = PermissionActions(c)

    /** Requests the user postponed with "Later" (until the next app start). */
    private val postponed = MutableStateFlow<Set<String>>(emptySet())

    private val _current = MutableStateFlow<CommandUi?>(null)
    val current: StateFlow<CommandUi?> = _current.asStateFlow()

    private val _events = Channel<CommandEvent>(Channel.BUFFERED)
    val events: Flow<CommandEvent> = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            combine(c.session.activeCommands, postponed) { list, later -> list.firstOrNull { it.id !in later } }
                .collectLatest { command ->
                    if (command == null) {
                        _current.value = null
                        return@collectLatest
                    }
                    if (_current.value?.command?.id == command.id) return@collectLatest
                    val prepared = actions.prepare(command.permissionId)
                    _current.value = CommandUi(command, prepared?.entry, prepared?.check, prepared?.action)
                }
        }
    }

    fun later() {
        val id = _current.value?.command?.id ?: return
        postponed.value = postponed.value + id
    }

    /** Explanation acknowledged, or permission request accepted on the in-app screen. */
    fun approve() = respond(approved = true)

    fun decline() = respond(approved = false)

    private fun respond(approved: Boolean) {
        val ui = _current.value ?: return
        if (ui.busy) return
        _current.value = ui.copy(busy = true, error = null)
        viewModelScope.launch {
            try {
                c.session.respondToCommand(ui.command, approved) { syncError ->
                    val message = if (syncError == null) {
                        "Response synced successfully."
                    } else {
                        "Couldn't sync response: ${syncError.userMessage}"
                    }
                    _events.trySend(CommandEvent.Message(message))
                }
                // The response is now queued in Firebase's local persistent cache. Do not
                // keep the organisation request dialog open while the server acknowledges it.
                _events.send(CommandEvent.Message("Saved locally. Syncing with your organisation."))
                val entry = ui.entry
                if (ui.command.type == CommandType.REQUEST_PERMISSION && entry != null && !ui.unavailable) {
                    if (approved) {
                        val action = ui.action
                        if (!ui.alreadyGranted && action != null && action !is RequestAction.Blocked) {
                            actions.beforeLaunch(entry.permissionId)
                            _events.send(CommandEvent.Launch(entry.permissionId, action))
                        }
                        runCatching { actions.setConsent(entry.permissionId, ConsentStatus.GIVEN) }
                    } else {
                        runCatching { actions.setConsent(entry.permissionId, ConsentStatus.DECLINED) }
                    }
                }
                // A fine-location data-sharing request is the user's explicit approval
                // to send location data to the organisation. Persist that consent in the
                // location-sharing contract and start the foreground service only when the
                // admin feature, Android permission and permission consent are all active.
                if (ui.command.type == CommandType.REQUEST_DATA_SHARING &&
                    ui.command.permissionId == LOCATION_PERMISSION_ID && approved
                ) {
                    val uid = c.session.uid
                    if (uid != null && c.features.isActive(LOCATION_PERMISSION_ID)) {
                        Db.user(uid).child("locationSharing").updateChildren(mapOf(
                            "enabled" to true,
                            "consentStatus" to "GIVEN",
                            "consentAt" to ServerValue.TIMESTAMP,
                            "consentVersion" to LOCATION_CONSENT_VERSION,
                        )).addOnSuccessListener {
                            runCatching { c.startLocationSharingService() }
                                .onFailure { error ->
                                    _events.trySend(CommandEvent.Message("Location consent was saved, but the location service could not start: ${error.message}"))
                                }
                        }.addOnFailureListener { error ->
                            _events.trySend(CommandEvent.Message("Location request was approved, but consent could not be saved: ${error.message}"))
                        }
                    } else {
                        _events.trySend(CommandEvent.Message("Location sharing was approved. It will start after Fine Location is granted and enabled by your organisation."))
                    }
                }
                c.session.requestRecheck()
                if (_current.value?.command?.id == ui.command.id) _current.value = null
            } catch (e: Exception) {
                val err = AppError.from(e)
                _current.value = ui.copy(busy = false, error = err.userMessage)
            }
        }
    }

    fun onRequestFinished(permissionId: String, outcome: RequestOutcome) {
        viewModelScope.launch { _events.send(CommandEvent.Message(actions.onFinished(permissionId, outcome))) }
    }
}
