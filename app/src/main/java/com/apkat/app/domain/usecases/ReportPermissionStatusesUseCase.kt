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

    /** Last values this process wrote, so a write that the listener has not echoed yet is not repeated. */
    private val recentlyWritten = mutableMapOf<String, Pair<DeviceStatus, Long>>()

    data class Result(val checks: Map<String, PermissionCheck>, val writes: Int, val failures: Int)

    suspend operator fun invoke(
        uid: String,
        registry: List<RegistryEntry>,
        remote: Map<String, RemotePermissionState>,
    ): Result = mutex.withLock {
        val checks = mutableMapOf<String, PermissionCheck>()
        var writes = 0
        var failures = 0
        var lastError: Exception? = null
        for (entry in registry) {
            if (!entry.isActive || !Contract.PERMISSION_ID_PATTERN.matches(entry.permissionId)) continue
            val state = remote[entry.permissionId]
            val check = handlers.check(entry, state?.deviceStatus)
            checks[entry.permissionId] = check
            val status = check.status.toDeviceStatus()
            if (state?.deviceStatus == status) {
                recentlyWritten.remove(entry.permissionId)
                continue
            }
            val recent = recentlyWritten[entry.permissionId]
            if (recent != null && recent.first == status && System.currentTimeMillis() - recent.second < ECHO_WINDOW_MS) continue
            try {
                reports.reportPermission(
                    uid = uid,
                    permissionId = entry.permissionId,
                    status = status,
                    consent = state?.consent ?: ConsentStatus.NOT_ASKED,
                    previous = state?.deviceStatus,
                )
                recentlyWritten[entry.permissionId] = status to System.currentTimeMillis()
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
        recentlyWritten[entry.permissionId] = status to System.currentTimeMillis()
    }

    fun reset() {
        recentlyWritten.clear()
    }

    private companion object {
        const val ECHO_WINDOW_MS = 10_000L
    }
}
