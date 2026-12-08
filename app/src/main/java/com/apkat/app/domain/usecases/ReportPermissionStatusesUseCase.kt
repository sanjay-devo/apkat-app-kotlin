package com.apkat.app.domain.usecases

import com.apkat.app.data.repository.PermissionReportRepository
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.DeviceStatus
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.models.RemotePermissionState
import com.apkat.app.utils.AppError
import com.apkat.app.utils.SafeLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Checks every active registry entry and reports the real status (contract §5): on start, on
 * resume, after each request, and when the registry changes. A write happens only when the
 * status differs from what is stored, and each change appends a history entry.
 */
class ReportPermissionStatusesUseCase(
    private val handlers: PermissionHandlers,
    private val reports: PermissionReportRepository,
) {
    private val mutex = Mutex()

    private data class Written(val status: DeviceStatus, val consent: ConsentStatus?, val at: Long)

    /** Last values this process wrote, so a write that the listener has not echoed yet is not repeated. */
    private val recentlyWritten = mutableMapOf<String, Written>()

    data class Result(val checks: Map<String, PermissionCheck>, val writes: Int, val failures: Int)

    /**
     * [local] holds the consent the device user chose on this device. It is the source of truth:
     * whenever the database shows a different consent (a write the server has not taken yet, or
     * rejected and reverted), the local choice is written directly again. Nothing waits for the
     * server; repeats are throttled by [RETRY_WINDOW_MS].
     */
    suspend operator fun invoke(
        uid: String,
        registry: List<RegistryEntry>,
        remote: Map<String, RemotePermissionState>,
        local: Map<String, ConsentStatus> = emptyMap(),
    ): Result = mutex.withLock {
        val checks = mutableMapOf<String, PermissionCheck>()
        var writes = 0
        var failures = 0
        var lastError: Exception? = null
        val now = System.currentTimeMillis()
        for (entry in registry) {
            if (!entry.isActive || !Contract.PERMISSION_ID_PATTERN.matches(entry.permissionId)) continue
            val state = remote[entry.permissionId]
            val check = handlers.check(entry, state?.deviceStatus)
            checks[entry.permissionId] = check
            val status = check.status.toDeviceStatus()
            val localConsent = local[entry.permissionId]
            val consentDiffers = localConsent != null && state?.consent != localConsent
            val statusDiffers = state?.deviceStatus != status
            if (!statusDiffers && !consentDiffers) {
                recentlyWritten.remove(entry.permissionId)
                continue
            }
            val consent = localConsent ?: state?.consent ?: ConsentStatus.NOT_ASKED
            val recent = recentlyWritten[entry.permissionId]
            val window = if (statusDiffers) ECHO_WINDOW_MS else RETRY_WINDOW_MS
            if (recent != null && recent.status == status && recent.consent == consent && now - recent.at < window) continue
            try {
                if (consentDiffers) {
                    reports.reportPermissionAndConsent(
                        uid = uid,
                        permissionId = entry.permissionId,
                        status = status,
                        consent = consent,
                        previousStatus = state?.deviceStatus,
                        previousConsent = state?.consent,
                    )
                } else {
                    reports.reportPermission(
                        uid = uid,
                        permissionId = entry.permissionId,
                        status = status,
                        consent = consent,
                        previous = state?.deviceStatus,
                    )
                }
                recentlyWritten[entry.permissionId] = Written(status, consent, now)
                writes++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                lastError = e
                SafeLog.e("Report", "status report failed", e)
            }
        }
        if (failures > 0 && writes == 0 && lastError != null) throw lastError
        Result(checks, writes, failures)
    }

    /** Consent and any simultaneous OS status change are committed in one database update. */
    suspend fun reportConsent(
        uid: String,
        entry: RegistryEntry,
        remote: RemotePermissionState?,
        consent: ConsentStatus,
        onSyncComplete: (AppError?) -> Unit = {},
    ) = mutex.withLock {
        if (remote?.consent == consent) return@withLock
        val check = handlers.check(entry, remote?.deviceStatus)
        val status = check.status.toDeviceStatus()

        // A single atomic write avoids saving consent successfully and then failing a second
        // status/history write, which previously surfaced as a misleading error to the user.
        reports.reportPermissionAndConsent(
            uid = uid,
            permissionId = entry.permissionId,
            status = status,
            consent = consent,
            previousStatus = remote?.deviceStatus,
            previousConsent = remote?.consent,
            onComplete = onSyncComplete,
        )
        recentlyWritten[entry.permissionId] = Written(status, consent, System.currentTimeMillis())
    }

    fun reset() {
        recentlyWritten.clear()
    }

    private companion object {
        const val ECHO_WINDOW_MS = 10_000L
        const val RETRY_WINDOW_MS = 30_000L
    }
}
