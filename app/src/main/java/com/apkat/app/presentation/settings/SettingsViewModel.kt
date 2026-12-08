package com.apkat.app.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.utils.AppError
import com.apkat.app.utils.Validators
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

enum class SaveState { IDLE, SAVING, QUEUED, SAVED }

data class SettingsUiState(
    val loading: Boolean = true,
    val loadError: String? = null,
    val name: String = "",
    val email: String = "",
    val phone: String = "",
    val showErrors: Boolean = false,
    val save: SaveState = SaveState.IDLE,
    val saveError: String? = null,
    val userId: String? = null,
    /** False only for a session kept from an Email/Password install (app 1.0.1 and earlier). */
    val anonymous: Boolean = true,
    val deviceId: String? = null,
    val dirty: Boolean = false,
    val deleting: Boolean = false,
    val deleteError: String? = null,
)

class SettingsViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        val uid = container.auth.currentUid ?: return
        _state.update { it.copy(loading = true, loadError = null, userId = uid, anonymous = container.auth.currentUser?.isAnonymous != false) }
        viewModelScope.launch {
            val deviceId = container.localStore.stableDeviceId()
            try {
                val loaded = withTimeoutOrNull(15_000) { listOf(container.users.observeProfile(uid).first()) }
                if (loaded == null) {
                    _state.update { it.copy(loading = false, deviceId = deviceId, loadError = AppError.Timeout().userMessage) }
                    return@launch
                }
                val profile = loaded.first()
                _state.update {
                    it.copy(
                        loading = false, deviceId = deviceId,
                        name = profile?.name.orEmpty(), email = profile?.email.orEmpty(),
                        phone = profile?.phone.orEmpty(), dirty = false,
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, deviceId = deviceId, loadError = AppError.from(e).userMessage) }
            }
        }
    }

    private var saveGeneration = 0

    fun setName(v: String) = _state.update { it.copy(name = v, dirty = true, save = SaveState.IDLE, saveError = null) }
    fun setEmail(v: String) = _state.update { it.copy(email = v.trim(), dirty = true, save = SaveState.IDLE, saveError = null) }
    fun setPhone(v: String) = _state.update { it.copy(phone = v, dirty = true, save = SaveState.IDLE, saveError = null) }

    fun save() {
        val s = _state.value
        val uid = container.auth.currentUid ?: return
        if (s.save == SaveState.SAVING || (s.save == SaveState.QUEUED && !s.dirty)) return
        if (!Validators.validateProfile(s.name, s.email, s.phone).isValid) {
            _state.update { it.copy(showErrors = true, saveError = "Check the highlighted fields.") }
            return
        }
        _state.update { it.copy(save = SaveState.QUEUED, dirty = false, saveError = null, showErrors = true) }
        // Fields stay editable while a save is queued; only the newest save may update the UI.
        val generation = ++saveGeneration
        viewModelScope.launch {
            try {
                container.users.updateProfile(uid, s.name, s.email, s.phone) { error ->
                    if (generation != saveGeneration) {
                        // Superseded by a newer save; Firebase applies queued writes in order.
                    } else if (error != null) {
                        _state.update { it.copy(save = SaveState.IDLE, dirty = true, saveError = "Profile couldn't sync: ${error.userMessage}") }
                    } else {
                        _state.update { it.copy(save = SaveState.SAVED, dirty = false) }
                        viewModelScope.launch {
                            delay(2_500)
                            _state.update { if (it.save == SaveState.SAVED) it.copy(save = SaveState.IDLE) else it }
                        }
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(save = SaveState.IDLE, dirty = true, saveError = AppError.from(e).userMessage) }
            }
        }
    }

    fun deleteAccount() {
        if (_state.value.deleting) return
        _state.update { it.copy(deleting = true, deleteError = null) }
        viewModelScope.launch {
            try {
                container.account.deleteAccount()
            } catch (e: Exception) {
                _state.update { it.copy(deleting = false, deleteError = AppError.from(e).userMessage) }
            }
        }
    }

    fun clearDeleteError() = _state.update { it.copy(deleteError = null) }
}
