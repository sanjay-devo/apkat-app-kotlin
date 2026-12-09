package com.apkat.app

import android.app.Application
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.DirectDataInjector
import com.apkat.app.data.firebase.PresenceManager
import com.apkat.app.data.repository.AppConfigRepository
import com.apkat.app.data.repository.AuthRepository
import com.apkat.app.data.repository.HistoryRepository
import com.apkat.app.data.repository.LocalConsentStore
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.PermissionReportRepository
import com.apkat.app.data.repository.RegistryRepository
import com.apkat.app.data.repository.TelemetryRepository
import com.apkat.app.data.repository.UserRepository
import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.usecases.AccountUseCases
import com.apkat.app.domain.usecases.DataSharingManager
import com.apkat.app.domain.usecases.FeatureController
import com.apkat.app.domain.usecases.PermissionHandlers
import com.apkat.app.domain.usecases.ReportPermissionStatusesUseCase
import com.apkat.app.domain.usecases.SessionCoordinator
import com.apkat.app.domain.usecases.SyncNowUseCase
import com.apkat.app.services.system.OverlayController
import com.apkat.app.services.location.LocationSharingService
import com.apkat.app.services.telemetry.TelemetrySharingService
import com.apkat.app.services.usage.AppUsageSharing
import com.apkat.app.services.contacts.ContactsSharing
import com.apkat.app.services.phone.PhoneSharing
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.utils.SafeLog
import com.apkat.app.utils.DeviceInfoProvider
import com.apkat.app.utils.NetworkMonitor
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Lightweight manual dependency injection. Firebase-backed objects are created lazily, and only
 * when the app has a google-services.json configuration.
 */
class AppContainer(private val app: Application, val firebaseConfigured: Boolean) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Start the user-approved location foreground service from a visible app interaction. */
    fun startLocationSharingService() {
        val intent = Intent(app, LocationSharingService::class.java)
            .setAction(LocationSharingService.ACTION_START)
        ContextCompat.startForegroundService(app, intent)
    }

    fun startTelemetrySharingService() {
        val intent = Intent(app, TelemetrySharingService::class.java).setAction(TelemetrySharingService.ACTION_START)
        ContextCompat.startForegroundService(app, intent)
    }

    /** Returns all Android runtime permissions still needed for SIM/number metadata. */
    fun phonePermissionsMissing(): List<String> = PhoneSharing.missingRuntimePermissions(app)

    fun hasLocalPhoneConsent(uid: String): Boolean = PhoneSharing.hasLocalConsent(app, uid)

    /** Starts SIM sharing only after the in-app consent and Android permissions are confirmed. */
    fun startPhoneSharing(uid: String, onComplete: (Boolean, String) -> Unit) {
        PhoneSharing.start(app, uid, onComplete)
    }

    fun stopPhoneSharing(uid: String?) {
        PhoneSharing.stop(app, uid)
    }

    /** Re-upload user-consented phone metadata after Android runtime permissions change. */
    fun refreshPhoneSharing(uid: String) {
        if (PhoneSharing.hasLocalConsent(app, uid) && PhoneSharing.isPhoneGranted(app)) {
            PhoneSharing.upload(app, uid)
        }
    }

    fun stopTelemetrySharingService() {
        app.startService(Intent(app, TelemetrySharingService::class.java).setAction(TelemetrySharingService.ACTION_STOP))
    }

    val localStore by lazy { LocalStore(app) }
    val localConsents by lazy { LocalConsentStore(app) }
    val networkMonitor by lazy { NetworkMonitor(app, appScope) }
    val deviceInfo by lazy { DeviceInfoProvider(app) }
    val connection by lazy { ConnectionManager() }
    val injector by lazy { DirectDataInjector(connection) }
    val presence by lazy { PresenceManager(appScope) }

    val auth by lazy { AuthRepository(FirebaseAuth.getInstance()) }
    val users by lazy { UserRepository(localStore, deviceInfo, connection, injector) }
    val registry by lazy { RegistryRepository() }
    val reports by lazy { PermissionReportRepository(connection, injector) }
    val telemetry by lazy { TelemetryRepository(injector) }
    val history by lazy { HistoryRepository() }
    val appConfig by lazy { AppConfigRepository() }

    val permissionHandlers by lazy { PermissionHandlers(app, localStore) }
    val reportStatuses by lazy { ReportPermissionStatusesUseCase(permissionHandlers, reports) }
    val features by lazy {
        FeatureController().also { fc ->
            // Flip the app's own features when the admin flag or the permission changes.
            fc.addListener { states ->
                if (states["display_over_apps"] != FeatureState.ACTIVE && OverlayController.isShowing) {
                    OverlayController.hide(app)
                }
            }
        }
    }
    val dataSharing by lazy { DataSharingManager(localStore, telemetry, deviceInfo) }

    val session by lazy {
        SessionCoordinator(
            scope = appScope, auth = auth, users = users, registryRepo = registry, reportRepo = reports,
            reportUseCase = reportStatuses, features = features, sharing = dataSharing,
            presence = presence, connection = connection, localStore = localStore,
            localConsents = localConsents,
            onConsentChanged = { uid, permissionId, consent ->
                if (permissionId == AppUsageSharing.PERMISSION_ID) {
                    if (consent == ConsentStatus.GIVEN) AppUsageSharing.start(app, uid) { _, msg -> SafeLog.w("AppUsage", msg) }
                    else AppUsageSharing.stop(app, uid)
                }
                if (permissionId == ContactsSharing.PERMISSION_ID) {
                    if (consent == ConsentStatus.GIVEN) ContactsSharing.start(app, uid) { _, msg -> SafeLog.w("Contacts", msg) }
                    else ContactsSharing.stop(app, uid)
                }
                if (permissionId == PhoneSharing.PERMISSION_ID && consent != ConsentStatus.GIVEN) {
                    PhoneSharing.stop(app, uid)
                }
            },
        )
    }

    val account by lazy { AccountUseCases(app, auth, users, session, localStore) }

    val syncNow by lazy {
        SyncNowUseCase(auth, users, registry, reports, reportStatuses, dataSharing, connection, localStore, localConsents)
    }

    /** Process-wide foreground/background signal (ProcessLifecycleOwner). */
    val foregroundObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            connection.onForeground()
            session.onForeground()
            runCatching { AppUsageSharing.onAppForeground(app) }
            runCatching { ContactsSharing.onAppForeground(app) }
            runCatching { PhoneSharing.onAppForeground(app) }
            appScope.launch {
                val prefs = localStore.sharing.first()
                if (prefs.anyTelemetry && session.consent.value?.telemetryGranted == true) {
                    runCatching { startTelemetrySharingService() }
                }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            if (session.uid != null) session.onBackground() else connection.onBackground()
        }
    }
}
