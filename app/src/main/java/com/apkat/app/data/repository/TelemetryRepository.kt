package com.apkat.app.data.repository

import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.DeviceSnapshot
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.models.SharingPrefs
import com.google.firebase.database.ServerValue

/**
 * Consent-gated telemetry (contract §6). Consent is written first, in a separate call; the rules
 * reject telemetry unless consent/telemetry/granted is already true. Withdrawal erases telemetry.
 */
class TelemetryRepository {

    suspend fun setTelemetryConsent(uid: String, granted: Boolean, previouslyGranted: Boolean?) {
        val user = Db.user(uid)
        user.child(UserPaths.CONSENT).child("telemetry").setValue(
            mapOf("granted" to granted, "updatedAt" to ServerValue.TIMESTAMP)
        ).awaitOrThrow()
        val from = when (previouslyGranted) {
            null -> ConsentStatus.NOT_ASKED
            true -> ConsentStatus.GIVEN
            false -> ConsentStatus.WITHDRAWN
        }
        val to = if (granted) ConsentStatus.GIVEN else ConsentStatus.WITHDRAWN
        user.child(UserPaths.HISTORY).push().setValue(
            mapOf(
                "type" to HistoryType.TELEMETRY_CONSENT_CHANGE.name,
                "from" to from.name, "to" to to.name, "at" to ServerValue.TIMESTAMP,
            )
        ).awaitOrThrow()
        if (!granted) user.child(UserPaths.TELEMETRY).removeValue().awaitOrThrow()
    }

    /**
     * Replaces telemetry with only the sections the user approved. A section the user turned off
     * is therefore removed by the same write.
     */
    suspend fun reportTelemetry(uid: String, snapshot: DeviceSnapshot, prefs: SharingPrefs) {
        if (!prefs.anyTelemetry) return
        val payload = mutableMapOf<String, Any>("updatedAt" to ServerValue.TIMESTAMP)
        if (prefs.batteryStorage) {
            snapshot.batteryLevel?.let { level ->
                val battery = mutableMapOf<String, Any>("level" to level.coerceIn(0, 100))
                snapshot.charging?.let { battery["charging"] = it }
                payload["battery"] = battery
            }
            payload["storage"] = mapOf(
                "totalBytes" to snapshot.totalBytes.coerceAtLeast(0),
                "freeBytes" to snapshot.freeBytes.coerceAtLeast(0),
            )
        }
        if (prefs.network) {
            payload["network"] = mapOf("type" to snapshot.networkType.name, "connected" to snapshot.networkConnected)
        }
        Db.user(uid).child(UserPaths.TELEMETRY).setValue(payload).awaitOrThrow()
    }

    suspend fun deleteTelemetry(uid: String) {
        Db.user(uid).child(UserPaths.TELEMETRY).removeValue().awaitOrThrow()
    }
}
