package com.apkat.app.data.repository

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
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Reports permission status and consent (contract §5). Only the device's leaf keys are written
 * (deviceStatus, consent, updatedAt, reportedBy). featureEnabled belongs to the admin and is
 * only ever read.
 */
class PermissionReportRepository {

    fun observe(uid: String): Flow<Map<String, RemotePermissionState>> =
        Db.user(uid).child(UserPaths.PERMISSIONS).valueFlow().map { Parsers.permissionStates(it) }

    suspend fun fetch(uid: String): Map<String, RemotePermissionState> =
        Parsers.permissionStates(Db.user(uid).child(UserPaths.PERMISSIONS).get().awaitOrThrow())

    private suspend fun writeLeaves(uid: String, permissionId: String, status: DeviceStatus, consent: ConsentStatus) {
        require(Contract.PERMISSION_ID_PATTERN.matches(permissionId))
        Db.user(uid).child(UserPaths.PERMISSIONS).child(permissionId).updateChildren(
            mapOf(
                "deviceStatus" to status.name,
                "consent" to consent.name,
                "updatedAt" to ServerValue.TIMESTAMP,
                "reportedBy" to Contract.REPORTED_BY_DEVICE,
            )
        ).awaitOrThrow()
    }

    private suspend fun appendHistory(uid: String, type: HistoryType, permissionId: String, from: String, to: String) {
        Db.user(uid).child(UserPaths.HISTORY).push().setValue(
            mapOf(
                "type" to type.name,
                "permissionId" to permissionId.take(Contract.HISTORY_PERMISSION_ID_MAX),
                "from" to from.take(Contract.HISTORY_VALUE_MAX),
                "to" to to.take(Contract.HISTORY_VALUE_MAX),
                "at" to ServerValue.TIMESTAMP,
            )
        ).awaitOrThrow()
    }

    /** Status report; a PERMISSION_CHANGE history entry is appended when the status changed. */
    suspend fun reportPermission(
        uid: String,
        permissionId: String,
        status: DeviceStatus,
        consent: ConsentStatus,
        previous: DeviceStatus?,
    ) {
        writeLeaves(uid, permissionId, status, consent)
        if (previous != status) {
            appendHistory(
                uid, HistoryType.PERMISSION_CHANGE, permissionId,
                previous?.name ?: DeviceStatus.NOT_REQUESTED.name, status.name,
            )
        }
    }

    /** Consent report; a CONSENT_CHANGE history entry is appended when consent changed. */
    suspend fun reportConsent(
        uid: String,
        permissionId: String,
        status: DeviceStatus,
        consent: ConsentStatus,
        previousConsent: ConsentStatus?,
    ) {
        writeLeaves(uid, permissionId, status, consent)
        if (previousConsent != consent) {
            appendHistory(
                uid, HistoryType.CONSENT_CHANGE, permissionId,
                previousConsent?.name ?: ConsentStatus.NOT_ASKED.name, consent.name,
            )
        }
    }
}
