package com.apkat.app.presentation.navigation

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.BuildConfig
import com.apkat.app.services.synchronization.SyncScheduler
import com.apkat.app.utils.AppError
import com.apkat.app.utils.Validators
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The start-up gate: Firebase config → sign-in → minimum version → terms → profile → main app. */
sealed interface AppGate {
    data object Loading : AppGate
    data object ConfigMissing : AppGate
    data class SignedOut(val message: String?) : AppGate
    data class UpdateRequired(val minVersionCode: Long) : AppGate
    data class NeedsTerms(val uid: String) : AppGate
    data class NeedsProfile(val uid: String, val email: String?) : AppGate
    data class Ready(val uid: String) : AppGate
    data class Failed(val message: String) : AppGate
}

data class GateAction(val busy: Boolean = false, val error: String? = null)

class AppViewModel(private val container: AppContainer, private val app: Application) : ViewModel() {

    private val base = MutableStateFlow<AppGate>(AppGate.Loading)
    private val minVersion = MutableStateFlow<Long?>(null)
    private var minVersionJob: Job? = null

    private val _action = MutableStateFlow(GateAction())
    val action: StateFlow<GateAction> = _action.asStateFlow()

    val gate: StateFlow<AppGate> = combine(base, minVersion) { b, min ->
        val blocks = min != null && BuildConfig.VERSION_CODE < min
        if (blocks && b !is AppGate.SignedOut && b !is AppGate.ConfigMissing) AppGate.UpdateRequired(min!!) else b
    }.stateIn(viewModelScope, SharingStarted.Eagerly, AppGate.Loading)

    init {
        if (!container.firebaseConfigured) {
            base.value = AppGate.ConfigMissing
        } else {
            viewModelScope.launch {
                container.auth.authState.collectLatest { user ->
                    if (user == null) {
                        minVersionJob?.cancel()
                        minVersion.value = null
                        container.session.stop()
                        base.value = AppGate.SignedOut(container.auth.signOutReason.value)
                    } else {
                        observeMinVersion()
                        evaluate(user.uid)
                    }
                }
            }
        }
    }

    private fun observeMinVersion() {
        minVersionJob?.cancel()
        minVersionJob = viewModelScope.launch {
            container.appConfig.observeMinVersionCode()
                .catch { minVersion.value = null } // Unreadable setting never locks the user out.
                .collect { minVersion.value = it }
        }
    }

    private suspend fun evaluate(uid: String) {
        base.value = AppGate.Loading
        if (!container.auth.validateSession()) {
            container.session.stop()
            container.auth.signOut("Your session has expired. Please sign in again.")
            return
        }
        try {
            val info = container.users.fetchGateInfo(uid)
            base.value = when {
                !info.termsAccepted -> AppGate.NeedsTerms(uid)
                !info.hasProfile -> AppGate.NeedsProfile(uid, container.auth.currentUser?.email)
                else -> AppGate.Ready(uid)
            }
            if (base.value is AppGate.Ready) {
                container.session.start(uid)
                SyncScheduler.schedulePeriodic(app)
            }
        } catch (e: Exception) {
            val err = AppError.from(e)
            if (err is AppError.AuthExpired) {
                container.auth.signOut(err.userMessage)
            } else {
                base.value = AppGate.Failed(err.userMessage)
            }
        }
    }

    fun retry() {
        val uid = container.auth.currentUid ?: return
        viewModelScope.launch { evaluate(uid) }
    }

    fun acceptTerms() {
        val uid = container.auth.currentUid ?: return
        runAction {
            container.users.acceptTerms(uid)
            evaluate(uid)
        }
    }

    fun completeProfile(name: String, email: String, phone: String) {
        val uid = container.auth.currentUid ?: return
        val errors = Validators.validateProfile(name, email, phone)
        if (!errors.isValid) {
            _action.value = GateAction(error = "Check the highlighted fields.")
            return
        }
        runAction {
            container.users.saveProfile(uid, name, email, phone)
            evaluate(uid)
        }
    }

    fun signOut() {
        viewModelScope.launch { container.account.signOut() }
    }

    fun clearActionError() {
        _action.value = _action.value.copy(error = null)
    }

    private fun runAction(block: suspend () -> Unit) {
        if (_action.value.busy) return
        _action.value = GateAction(busy = true)
        viewModelScope.launch {
            try {
                block()
                _action.value = GateAction()
            } catch (e: Exception) {
                _action.value = GateAction(error = AppError.from(e).userMessage)
            }
        }
    }
}
