package com.apkat.app.presentation.navigation

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.BuildConfig
import com.apkat.app.services.synchronization.SyncScheduler
import com.apkat.app.utils.AppError
import com.apkat.app.utils.Validators
import kotlinx.coroutines.CancellationException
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

/**
 * The start-up gate: Firebase config → silent anonymous session → minimum version → terms →
 * profile → main app. There is no sign-in or sign-up screen.
 */
sealed interface AppGate {
    data object Loading : AppGate
    data object ConfigMissing : AppGate
    /** Starting (or restarting) the silent anonymous session. */
    data object Connecting : AppGate
    /** The anonymous session could not be started (offline, or the provider is disabled). */
    data class SessionFailed(val message: String) : AppGate
    data class UpdateRequired(val minVersionCode: Long) : AppGate
    data class NeedsTerms(val uid: String) : AppGate
    data class NeedsProfile(val uid: String) : AppGate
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
    private var termsWritePending = false
    private var profileWritePending = false
    /** Whether the gate's last server read found an existing profile (returning user re-accepting terms). */
    private var profileExists = false

    val gate: StateFlow<AppGate> = combine(base, minVersion) { b, min ->
        val blocks = min != null && BuildConfig.VERSION_CODE < min
        if (blocks && b !is AppGate.Connecting && b !is AppGate.SessionFailed && b !is AppGate.ConfigMissing) AppGate.UpdateRequired(min!!) else b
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
                        startAnonymousSession()
                    } else {
                        observeMinVersion()
                        evaluate(user.uid)
                    }
                }
            }
        }
    }

    /** Signs in anonymously; the auth-state listener above then evaluates the new UID. */
    private suspend fun startAnonymousSession() {
        base.value = AppGate.Connecting
        try {
            container.auth.ensureSignedIn()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (container.auth.currentUid == null) base.value = AppGate.SessionFailed(AppError.from(e).userMessage)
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
            // Firebase says this anonymous account is gone: start a fresh one.
            container.account.resetSession()
            return
        }
        try {
            val info = container.users.fetchGateInfo(uid)
            profileExists = info.hasProfile
            base.value = when {
                !info.termsAccepted -> AppGate.NeedsTerms(uid)
                !info.hasProfile -> AppGate.NeedsProfile(uid)
                else -> AppGate.Ready(uid)
            }
            if (base.value is AppGate.Ready) {
                container.session.start(uid)
                SyncScheduler.schedulePeriodic(app)
            }
        } catch (e: Exception) {
            val err = AppError.from(e)
            if (err is AppError.AuthExpired) {
                container.account.resetSession()
            } else {
                base.value = AppGate.Failed(err.userMessage)
            }
        }
    }

    fun retry() {
        val uid = container.auth.currentUid
        viewModelScope.launch { if (uid == null) startAnonymousSession() else evaluate(uid) }
    }

    fun acceptTerms() {
        val uid = container.auth.currentUid ?: return
        if (termsWritePending) return
        termsWritePending = true
        _action.value = GateAction(busy = true)

        // Firebase applies this write to its durable local queue immediately. Do not hold the
        // onboarding screen open waiting for a slow server acknowledgement.
        container.users.acceptTerms(uid) { error ->
            termsWritePending = false
            if (error != null) onGateWriteRejected(uid, "Terms acceptance couldn't sync: ${error.userMessage}")
        }
        // A returning user who only re-accepts a newer policy already has a profile: never send them
        // back through profile creation (createdAt is write-once in the Security Rules).
        if (profileExists) {
            enterReady(uid)
        } else {
            base.value = AppGate.NeedsProfile(uid)
        }
        _action.value = GateAction()
    }

    fun completeProfile(name: String, email: String, phone: String) {
        val uid = container.auth.currentUid ?: return
        val errors = Validators.validateProfile(name, email, phone)
        if (!errors.isValid) {
            _action.value = GateAction(error = "Check the highlighted fields.")
            return
        }
        if (profileWritePending) return
        profileWritePending = true
        _action.value = GateAction(busy = true)

        val onResult: (AppError?) -> Unit = { error ->
            profileWritePending = false
            if (error != null) onGateWriteRejected(uid, "Profile couldn't sync: ${error.userMessage}")
        }
        if (profileExists) {
            // Never rewrite the immutable createdAt of an existing profile.
            container.users.updateProfile(uid, name, email, phone, onResult)
        } else {
            // New profile: queue createdAt and the profile leaves together.
            container.users.createProfile(uid, name, email, phone, onResult)
            profileExists = true
        }
        enterReady(uid)
        _action.value = GateAction()
    }

    private fun enterReady(uid: String) {
        base.value = AppGate.Ready(uid)
        container.session.start(uid)
        SyncScheduler.schedulePeriodic(app)
    }

    /**
     * A queued onboarding write was rejected by the server. Ignore results for a session that is no
     * longer current; otherwise stop the session and re-read the server state to pick the right step.
     */
    private fun onGateWriteRejected(uid: String, message: String) {
        if (container.auth.currentUid != uid) return
        viewModelScope.launch {
            container.session.stop()
            SyncScheduler.cancelAll(app)
            evaluate(uid)
            _action.value = GateAction(error = message)
        }
    }

    fun clearActionError() {
        _action.value = _action.value.copy(error = null)
    }

}
