package com.apkat.app.domain.usecases

import com.apkat.app.data.repository.PermissionReportRepository
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.DeviceStatus
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.models.RemotePermissionState
import com.apkat.app.utils.SafeLog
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
            } catch (e: Exception) {
                failures++
                lastError = e
                SafeLog.e("Report", "status report failed", e)
            }
        }
        if (failures > 0 && writes == 0 && lastError != null) throw lastError
        Result(checks, writes, failures)
    }

    /** Consent change from the user (GIVEN, DECLINED or WITHDRAWN). Writes only on change. */
    suspend fun reportConsent(
        uid: String,
        entry: RegistryEntry,
        remote: RemotePermissionState?,
        consent: ConsentStatus,
    ) = mutex.withLock {
        if (remote?.consent == consent) return@withLock
        val check = handlers.check(entry, remote?.deviceStatus)
        val status = check.status.toDeviceStatus()
        reports.reportConsent(uid, entry.permissionId, status, consent, remote?.consent)
        if (remote?.deviceStatus != status) {
            // The status changed too: record that transition as well, so history stays complete.
            reports.reportPermission(uid, entry.permissionId, status, consent, remote?.deviceStatus)
        }
        recentlyWritten[entry.permissionId] = status to System.currentTimeMillis()
    }

    fun reset() {
        recentlyWritten.clear()
    }

    private companion object {
        const val ECHO_WINDOW_MS = 10_000L
    }
}
