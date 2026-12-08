package com.apkat.app.domain.usecases

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.PresenceManager
import com.apkat.app.data.firebase.ServerClock
import com.apkat.app.data.repository.AuthRepository
import com.apkat.app.data.repository.CommandRepository
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.PermissionReportRepository
import com.apkat.app.data.repository.RegistryRepository
import com.apkat.app.data.repository.UserRepository
import com.apkat.app.domain.models.Command
import com.apkat.app.domain.models.CommandStatus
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
import kotlinx.coroutines.delay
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
 * status reporting, command delivery, feature flags, telemetry consent reconciliation and the FCM
 * token. Started by the app gate when the user reaches the main screen; stopped when the session
 * is reset or the account is deleted.
 */
class SessionCoordinator(
    private val scope: CoroutineScope,
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val registryRepo: RegistryRepository,
    private val reportRepo: PermissionReportRepository,
    private val commandRepo: CommandRepository,
    private val reportUseCase: ReportPermissionStatusesUseCase,
    private val features: FeatureController,
    private val sharing: DataSharingManager,
    private val presence: PresenceManager,
    private val connection: ConnectionManager,
    private val localStore: LocalStore,
) {
    private var job: Job? = null

    @Volatile
    var uid: String? = null
        private set

    private val recheckTicks = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    private val _registry = MutableStateFlow<RegistryState>(RegistryState.Loading)
    val registry: StateFlow<RegistryState> = _registry.asStateFlow()

    private val _remote = MutableStateFlow<Map<String, RemotePermissionState>?>(null)
    val remoteStates: StateFlow<Map<String, RemotePermissionState>?> = _remote.asStateFlow()

    private val _checks = MutableStateFlow<Map<String, PermissionCheck>>(emptyMap())
    val checks: StateFlow<Map<String, PermissionCheck>> = _checks.asStateFlow()

    private val _consent = MutableStateFlow<RemoteConsent?>(null)
    val consent: StateFlow<RemoteConsent?> = _consent.asStateFlow()

    private val _commands = MutableStateFlow<List<Command>>(emptyList())
    /** Active commands to show, oldest first, already delivered and not expired. */
    val activeCommands: StateFlow<List<Command>> = _commands.asStateFlow()

    private val _reportError = MutableStateFlow<String?>(null)
    val reportError: StateFlow<String?> = _reportError.asStateFlow()

    private val _lastReportAt = MutableStateFlow<Long?>(null)
    val lastReportAt: StateFlow<Long?> = _lastReportAt.asStateFlow()

    private val handledReceipts = mutableSetOf<String>()

    @Synchronized
    fun start(uid: String) {
        if (this.uid == uid && job?.isActive == true) return
        job?.cancel()
        this.uid = uid
        handledReceipts.clear()
        reportUseCase.reset()
        ServerClock.start()
        if (connection.isForeground) presence.start(uid)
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
                combine(registry, remoteStates.filterNotNull(), recheckTicks) { reg, remote, _ -> reg to remote }
                    .collectLatest { (reg, remote) ->
                        if (reg !is RegistryState.Loaded) return@collectLatest
                        try {
                            val result = reportUseCase(uid, reg.entries, remote)
                            _checks.value = result.checks
                            features.update(result.checks, remote)
                            _reportError.value = null
                            _lastReportAt.value = System.currentTimeMillis()
                        } catch (e: Exception) {
                            _reportError.value = AppError.from(e).userMessage
                        }
                    }
            }

            launch {
                commandRepo.observeActive(uid)
                    .catch { e -> onListenerError(e) }
                    .collect { list -> onCommands(uid, list) }
            }

            // Re-evaluate displayed commands as they pass their expiry time.
            launch {
                while (true) {
                    delay(30_000)
                    val now = ServerClock.now()
                    val current = _commands.value
                    current.filter { it.isExpired(now) }.forEach { c -> runCatching { commandRepo.expire(uid, c.id) } }
                    _commands.value = current.filterNot { it.isExpired(now) }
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

    /** Contract §8 step 1: on receipt, expire if past expiresAt, else mark delivered. */
    private suspend fun onCommands(uid: String, list: List<Command>) {
        val now = ServerClock.now()
        val visible = mutableListOf<Command>()
        for (c in list) {
            if (c.isExpired(now)) {
                if (handledReceipts.add("exp:${c.id}")) runCatching { commandRepo.expire(uid, c.id) }
                continue
            }
            if (c.status == CommandStatus.PENDING && handledReceipts.add("del:${c.id}")) {
                runCatching { commandRepo.markDelivered(uid, c.id) }
                    .onFailure { handledReceipts.remove("del:${c.id}") }
            }
            // Unknown command types are left untouched for a newer app version.
            if (c.type != null) visible += c
        }
        _commands.value = visible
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

    fun onForeground() {
        uid?.let { presence.start(it) }
        requestRecheck()
    }

    fun onBackground() {
        val id = uid ?: return
        scope.launch {
            presence.goOffline(id)
            connection.onBackground()
        }
    }

    // ----- Actions used by the UI -----

    fun entry(permissionId: String): RegistryEntry? =
        (registry.value as? RegistryState.Loaded)?.entries?.firstOrNull { it.permissionId == permissionId }

    suspend fun setConsent(permissionId: String, consent: ConsentStatus, onSyncComplete: (AppError?) -> Unit = {}) {
        val id = uid ?: throw AppError.AuthExpired()
        val entry = entry(permissionId) ?: throw AppError.Invalid("This permission is no longer offered.")
        reportUseCase.reportConsent(id, entry, remoteStates.value?.get(permissionId), consent, onSyncComplete)
        requestRecheck()
    }

    suspend fun respondToCommand(
        command: Command,
        approved: Boolean,
        onSyncComplete: (AppError?) -> Unit = {},
    ) {
        val id = uid ?: throw AppError.AuthExpired()
        if (command.isExpired(ServerClock.now())) {
            runCatching { commandRepo.expire(id, command.id) }
            _commands.value = _commands.value.filterNot { it.id == command.id }
            throw AppError.Invalid("This request has expired.")
        }
        // Queue locally and dismiss immediately; Firebase reports the eventual server result
        // through the callback without holding this UI coroutine open.
        commandRepo.respond(id, command.id, approved, onSyncComplete)
        _commands.value = _commands.value.filterNot { it.id == command.id }
    }

    /** Waits for the first loaded registry (bounded), for flows that need an entry right away. */
    suspend fun awaitRegistry(): List<RegistryEntry>? =
        kotlinx.coroutines.withTimeoutOrNull(10_000) {
            (registry.first { it is RegistryState.Loaded } as RegistryState.Loaded).entries
        }

    suspend fun stop() {
        val id = uid
        synchronized(this) {
            job?.cancel()
            job = null
            uid = null
        }
        if (id != null) presence.goOffline(id)
        _registry.value = RegistryState.Loading
        _remote.value = null
        _checks.value = emptyMap()
        _commands.value = emptyList()
        _consent.value = null
        _reportError.value = null
        features.clear()
    }

    /** Before account deletion: stop listeners and cancel onDisconnect so nothing is re-created. */
    suspend fun stopForDeletion() {
        val id = uid
        synchronized(this) {
            job?.cancel()
            job = null
            uid = null
        }
        if (id != null) presence.cancelOnDisconnect(id)
        features.clear()
    }
}
