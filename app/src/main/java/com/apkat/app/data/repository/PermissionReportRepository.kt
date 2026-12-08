package com.apkat.app.data.repository

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.DeviceStatus
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.models.RemotePermissionState
import com.apkat.app.utils.AppError
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Reports permission status and consent (contract §5).
 * Status reconciliation remains server-acknowledged; direct user consent changes are queued
 * locally and reported asynchronously so the permission UI never waits on a slow server.
 */
class PermissionReportRepository(private val connection: ConnectionManager) {

    fun observe(uid: String): Flow<Map<String, RemotePermissionState>> =
        Db.user(uid).child(UserPaths.PERMISSIONS).valueFlow().map { Parsers.permissionStates(it) }

    suspend fun fetch(uid: String): Map<String, RemotePermissionState> = connection.withConnection {
        Parsers.permissionStates(Db.user(uid).child(UserPaths.PERMISSIONS).get().awaitOrThrow())
    }

    private suspend fun writeState(
        uid: String,
        permissionId: String,
        status: DeviceStatus,
        consent: ConsentStatus,
        previousStatus: DeviceStatus?,
        previousConsent: ConsentStatus?,
        recordStatusChange: Boolean,
        recordConsentChange: Boolean,
        waitForServerAck: Boolean,
        onComplete: (AppError?) -> Unit = {},
    ) {
        require(Contract.PERMISSION_ID_PATTERN.matches(permissionId)) {
            "Invalid permission identifier"
        }

        val permissionPath = "${Db.ROOT}/users/$uid/permissions/$permissionId"
        val updates = mutableMapOf<String, Any>(
            "$permissionPath/deviceStatus" to status.name,
            "$permissionPath/consent" to consent.name,
            "$permissionPath/updatedAt" to ServerValue.TIMESTAMP,
            "$permissionPath/reportedBy" to Contract.REPORTED_BY_DEVICE,
        )

        fun addHistory(type: HistoryType, from: String, to: String) {
            val historyId = Db.user(uid).child(UserPaths.HISTORY).push().key
                ?: error("Unable to allocate history entry")
            updates["${Db.ROOT}/users/$uid/history/$historyId"] = mapOf(
                "type" to type.name,
                "permissionId" to permissionId.take(Contract.HISTORY_PERMISSION_ID_MAX),
                "from" to from.take(Contract.HISTORY_VALUE_MAX),
                "to" to to.take(Contract.HISTORY_VALUE_MAX),
                "at" to ServerValue.TIMESTAMP,
            )
        }

        if (recordStatusChange && previousStatus != status) {
            addHistory(
                HistoryType.PERMISSION_CHANGE,
                previousStatus?.name ?: DeviceStatus.NOT_REQUESTED.name,
                status.name,
            )
        }
        if (recordConsentChange && previousConsent != consent) {
            addHistory(
                HistoryType.CONSENT_CHANGE,
                previousConsent?.name ?: ConsentStatus.NOT_ASKED.name,
                consent.name,
            )
        }

        val task = Db.db.getReference().updateChildren(updates)
        if (waitForServerAck) {
            connection.withConnection { task.awaitOrThrow() }
            onComplete(null)
        } else {
            connection.trackWrite(task, onComplete)
        }
    }

    /** Status reconciliation; the caller needs server confirmation before recording a sync pass. */
    suspend fun reportPermission(
        uid: String,
        permissionId: String,
        status: DeviceStatus,
        consent: ConsentStatus,
        previous: DeviceStatus?,
    ) {
        writeState(
            uid = uid,
            permissionId = permissionId,
            status = status,
            consent = consent,
            previousStatus = previous,
            previousConsent = null,
            recordStatusChange = true,
            recordConsentChange = false,
            waitForServerAck = true,
        )
    }

    /** Consent action from the user: local queue immediately, server result arrives asynchronously. */
    suspend fun reportConsent(
        uid: String,
        permissionId: String,
        status: DeviceStatus,
        consent: ConsentStatus,
        previousConsent: ConsentStatus?,
        onComplete: (AppError?) -> Unit = {},
    ) {
        writeState(
            uid = uid,
            permissionId = permissionId,
            status = status,
            consent = consent,
            previousStatus = null,
            previousConsent = previousConsent,
            recordStatusChange = false,
            recordConsentChange = true,
            waitForServerAck = false,
            onComplete = onComplete,
        )
    }

    /** Reports a simultaneous OS status and in-app consent change in one atomic operation. */
    suspend fun reportPermissionAndConsent(
        uid: String,
        permissionId: String,
        status: DeviceStatus,
        consent: ConsentStatus,
        previousStatus: DeviceStatus?,
        previousConsent: ConsentStatus?,
        onComplete: (AppError?) -> Unit = {},
    ) {
        writeState(
            uid = uid,
            permissionId = permissionId,
            status = status,
            consent = consent,
            previousStatus = previousStatus,
            previousConsent = previousConsent,
            recordStatusChange = true,
            recordConsentChange = true,
            waitForServerAck = false,
            onComplete = onComplete,
        )
    }
}
