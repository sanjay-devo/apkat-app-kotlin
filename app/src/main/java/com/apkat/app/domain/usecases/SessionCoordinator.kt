package com.apkat.app.domain.usecases

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.PresenceManager
import com.apkat.app.data.firebase.ServerClock
import com.apkat.app.data.repository.AuthRepository
import com.apkat.app.data.repository.LocalConsentStore
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.PermissionReportRepository
import com.apkat.app.data.repository.RegistryRepository
import com.apkat.app.data.repository.UserRepository
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.models.RemoteConsent
import com.apkat.app.domain.models.RemotePermissionState
import com.apkat.app.utils.AppError
import com.apkat.app.utils.SafeLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest

sealed interface RegistryState {
    data object Loading : RegistryState
    data class Loaded(val entries: List<RegistryEntry>) : RegistryState
    data class Failed(val message: String) : RegistryState
}

/**
 * Everything that runs while a registered user has the app open: presence, live registry and
 * status reporting, feature flags, telemetry consent reconciliation and the FCM
 * token. Started by the app gate when the user reaches the main screen; stopped when the session
 * is reset or the account is deleted.
 */
class SessionCoordinator(
    private val scope: CoroutineScope,
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val registryRepo: RegistryRepository,
    private val reportRepo: PermissionReportRepository,
    private val reportUseCase: ReportPermissionStatusesUseCase,
    private val features: FeatureController,
    private val sharing: DataSharingManager,
    private val presence: PresenceManager,
    private val connection: ConnectionManager,
    private val localStore: LocalStore,
    private val localConsents: LocalConsentStore,
    /** Called after a local consent choice is saved (uid, permissionId, consent). */
    private val onConsentChanged: (String, String, ConsentStatus) -> Unit = { _, _, _ -> },
) {
    private var job: Job? = null

    /** Invalidates delayed lifecycle work when a newer foreground/background transition wins. */
    private var lifecycleGeneration = 0L
    private var backgroundJob: Job? = null

    @Volatile
    var uid: String? = null
        private set

    private val recheckTicks = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val _registry = MutableStateFlow<RegistryState>(RegistryState.Loading)
    val registry: StateFlow<RegistryState> = _registry.asStateFlow()

    /** The database's permission states exactly as the listener delivers them. */
    private val _rawRemote = MutableStateFlow<Map<String, RemotePermissionState>?>(null)

    /** Database states with the device user's local consent laid over them (local wins). */
    private val _remote = MutableStateFlow<Map<String, RemotePermissionState>?>(null)
    val remoteStates: StateFlow<Map<String, RemotePermissionState>?> = _remote.asStateFlow()

    private val _checks = MutableStateFlow<Map<String, PermissionCheck>>(emptyMap())
    val checks: StateFlow<Map<String, PermissionCheck>> = _checks.asStateFlow()

    private val _consent = MutableStateFlow<RemoteConsent?>(null)
    val consent: StateFlow<RemoteConsent?> = _consent.asStateFlow()


    private val _reportError = MutableStateFlow<String?>(null)
    val reportError: StateFlow<String?> = _reportError.asStateFlow()

    private val _lastReportAt = MutableStateFlow<Long?>(null)
    val lastReportAt: StateFlow<Long?> = _lastReportAt.asStateFlow()


    @Synchronized
    fun start(uid: String) {
        if (this.uid == uid && job?.isActive == true) return
        val generation = ++lifecycleGeneration
        val pendingBackground = backgroundJob
        job?.cancel()
        this.uid = uid
        reportUseCase.reset()
        localConsents.load(uid)
        ServerClock.start()
        if (connection.isForeground) {
            backgroundJob = null
            if (pendingBackground == null) {
                presence.start(uid)
            } else {
                scope.launch {
                    pendingBackground.join()
                    synchronized(this@SessionCoordinator) {
                        if (lifecycleGeneration == generation && this@SessionCoordinator.uid == uid) {
                            presence.start(uid)
                        }
                    }
                }
            }
        }
        recheckTicks.tryEmit(Unit)

        job = scope.launch {
            launch { registerDevice(uid) }

            launch {
                registryRepo.observe()
                    .catch { e -> onListenerError(e); _registry.value = RegistryState.Failed(AppError.from(e).userMessage) }
                    .collect { _registry.value = RegistryState.Loaded(it) }
            }

            launch {
                reportRepo.observe(uid)
                    .catch { e -> onListenerError(e) }
                    .collect { _rawRemote.value = it }
            }

            launch {
                combine(_rawRemote.filterNotNull(), localConsents.consents) { raw, local -> mergeLocal(raw, local) }
                    .collect { _remote.value = it }
            }

            launch {
                users.observeConsent(uid)
                    .catch { e -> onListenerError(e) }
                    .collect { c ->
                        _consent.value = c
                        runCatching { sharing.reconcile(c.telemetryGranted) }
                    }
            }

            // Re-check and report whenever the registry, the remote states, or the app's
            // foreground/request state changes.
            launch {
                combine(registry, _rawRemote.filterNotNull(), localConsents.consents, recheckTicks) { reg, raw, local, _ ->
                    Triple(reg, raw, local)
                }
                    .collectLatest { (reg, raw, local) ->
                        if (reg !is RegistryState.Loaded) return@collectLatest
                        try {
                            val result = reportUseCase(uid, reg.entries, raw, local)
                            _checks.value = result.checks
                            features.update(result.checks, mergeLocal(raw, local))
                            _reportError.value = null
                            _lastReportAt.value = System.currentTimeMillis()
                        } catch (e: Exception) {
                            _reportError.value = AppError.from(e).userMessage
                        }
                    }
            }

        }
    }

    private suspend fun registerDevice(uid: String) {
        try {
            users.registerDevice(uid, force = true)
            users.syncFcmToken(uid)
        } catch (e: Exception) {
            SafeLog.e("Session", "device registration failed", e)
            _reportError.value = AppError.from(e).userMessage
        }
    }

    private fun onListenerError(e: Throwable) {
        if (AppError.from(e) is AppError.PermissionDenied) {
            scope.launch {
                if (!auth.validateSession()) {
                    stop()
                    auth.signOut() // The app gate signs in anonymously again.
                }
            }
        }
    }

    /** Restarts every listener, e.g. after a failure the user asked to retry. */
    fun restart() {
        val id = uid ?: return
        synchronized(this) {
            job?.cancel()
            job = null
        }
        _registry.value = RegistryState.Loading
        start(id)
    }

    fun requestRecheck() {
        recheckTicks.tryEmit(Unit)
    }

    @Synchronized
    fun onForeground() {
        val generation = ++lifecycleGeneration
        val pendingBackground = backgroundJob
        backgroundJob = null
        val id = uid
        if (id != null) {
            if (pendingBackground == null) {
                presence.start(id)
            } else {
                // Wait for the previous offline write to finish before registering presence again.
                // Otherwise its late Firebase write could overwrite the new online state.
                scope.launch {
                    pendingBackground.join()
                    synchronized(this@SessionCoordinator) {
                        if (lifecycleGeneration == generation && uid == id) {
                            presence.start(id)
                        }
                    }
                }
            }
        }
        requestRecheck()
    }

    @Synchronized
    fun onBackground() {
        val id = uid ?: return
        val generation = ++lifecycleGeneration
        backgroundJob = scope.launch {
            presence.goOffline(id)
            synchronized(this@SessionCoordinator) {
                // A rapid return to foreground invalidates this delayed background transition.
                if (lifecycleGeneration == generation && uid == id) {
                    connection.onBackground()
                    backgroundJob = null
                }
            }
        }
    }

    // ----- Actions used by the UI -----

    fun entry(permissionId: String): RegistryEntry? =
        (registry.value as? RegistryState.Loaded)?.entries?.firstOrNull { it.permissionId == permissionId }

    suspend fun setConsent(permissionId: String, consent: ConsentStatus, onSyncComplete: (AppError?) -> Unit = {}) {
        val id = uid ?: throw AppError.AuthExpired()
        val entry = entry(permissionId) ?: throw AppError.Invalid("This permission is no longer offered.")
        val raw = _rawRemote.value?.get(permissionId)
        // The local choice applies at once; the database write is direct and never awaited.
        localConsents.set(id, permissionId, consent)
        runCatching { onConsentChanged(id, permissionId, consent) }
        reportUseCase.reportConsent(id, entry, raw, consent, onSyncComplete)
        requestRecheck()
    }

    private fun mergeLocal(
        raw: Map<String, RemotePermissionState>,
        local: Map<String, ConsentStatus>,
    ): Map<String, RemotePermissionState> {
        if (local.isEmpty()) return raw
        val merged = raw.toMutableMap()
        for ((id, consent) in local) {
            merged[id] = (merged[id] ?: RemotePermissionState()).copy(consent = consent)
        }
        return merged
    }

    /** Waits for the first loaded registry (bounded), for flows that need an entry right away. */
    suspend fun awaitRegistry(): List<RegistryEntry>? =
        kotlinx.coroutines.withTimeoutOrNull(10_000) {
            (registry.first { it is RegistryState.Loaded } as RegistryState.Loaded).entries
        }

    suspend fun stop() {
        val id = uid
        synchronized(this) {
            lifecycleGeneration++
            backgroundJob = null
            job?.cancel()
            job = null
            uid = null
        }
        if (id != null) presence.goOffline(id)
        _registry.value = RegistryState.Loading
        _rawRemote.value = null
        _remote.value = null
        localConsents.unload()
        _checks.value = emptyMap()
        _consent.value = null
        _reportError.value = null
        features.clear()
    }

    /** Before account deletion: stop listeners and cancel onDisconnect so nothing is re-created. */
    suspend fun stopForDeletion() {
        val id = uid
        synchronized(this) {
            lifecycleGeneration++
            backgroundJob = null
            job?.cancel()
            job = null
            uid = null
        }
        if (id != null) presence.cancelOnDisconnect(id)
        localConsents.clear(id)
        features.clear()
    }
}
