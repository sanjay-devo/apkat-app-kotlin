package com.apkat.app.domain.usecases

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.models.Parsers
import com.apkat.app.data.repository.AuthRepository
import com.apkat.app.data.repository.LocalConsentStore
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.PermissionReportRepository
import com.apkat.app.data.repository.RegistryRepository
import com.apkat.app.data.repository.UserRepository
import com.apkat.app.utils.AppError
import kotlinx.coroutines.CancellationException

/**
 * One background sync pass (WorkManager). Syncs only what is approved and only what changed:
 * permission statuses that differ from the server, device fields when the app/OS version
 * changed, and telemetry only while the user's telemetry consent is granted.
 */
class SyncNowUseCase(
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val registryRepo: RegistryRepository,
    private val reportRepo: PermissionReportRepository,
    private val reportUseCase: ReportPermissionStatusesUseCase,
    private val sharing: DataSharingManager,
    private val connection: ConnectionManager,
    private val localStore: LocalStore,
    private val localConsents: LocalConsentStore,
) {
    sealed interface Outcome {
        data class Synced(val statusWrites: Int, val telemetrySent: Boolean) : Outcome
        data object SignedOut : Outcome
        data object NotRegistered : Outcome
    }

    suspend operator fun invoke(): Outcome {
        val uid = auth.currentUid ?: return Outcome.SignedOut
        if (localStore.registeredUid() != uid) return Outcome.NotRegistered
        return try {
            val outcome = connection.withConnection {
                users.registerDevice(uid, force = false)
                val registry = registryRepo.fetch()
                val remote = reportRepo.fetch(uid)
                val result = reportUseCase(uid, registry, remote, localConsents.snapshot(uid))
                val consent = Parsers.consent(Db.user(uid).child(UserPaths.CONSENT).get().awaitOrThrow())
                sharing.reconcile(consent.telemetryGranted)
                val sent = sharing.reportIfConsented(uid, consent.telemetryGranted)
                users.syncFcmToken(uid)
                Outcome.Synced(result.writes, sent)
            }
            localStore.recordSync(ok = true, message = null)
            outcome
        } catch (e: CancellationException) {
            throw e // WorkManager stopped the work: not a sync failure.
        } catch (e: Exception) {
            val err = AppError.from(e)
            localStore.recordSync(ok = false, message = err.userMessage)
            throw err
        }
    }
}
