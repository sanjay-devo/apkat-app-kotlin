package com.apkat.app.data.repository

import com.apkat.app.data.firebase.DirectDataInjector
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.DeviceSnapshot
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.models.SharingPrefs
import com.apkat.app.utils.AppError
import com.google.firebase.database.ServerValue

/**
 * Consent-gated telemetry (contract §6). The rules reject telemetry unless
 * consent/telemetry/granted is already true, so telemetry is uploaded in a separate call after
 * consent. Withdrawal erases telemetry.
 */
class TelemetryRepository(private val injector: DirectDataInjector) {

    /** The telemetry consent as the server has it now: true, false, or null when never asked. */
    suspend fun fetchTelemetryConsent(uid: String): Boolean? =
        Db.user(uid).child(UserPaths.CONSENT).child("telemetry").child("granted").get().awaitOrThrow()
            .value as? Boolean

    /**
     * Writes the consent, its TELEMETRY_CONSENT_CHANGE history entry and, on withdrawal, the
     * telemetry erasure in one atomic multi-location update: the dashboard never sees consent
     * withdrawn with telemetry still present, or a consent change without its history entry.
     */
    suspend fun setTelemetryConsent(uid: String, granted: Boolean, previouslyGranted: Boolean?) {
        val user = Db.user(uid)
        val from = when (previouslyGranted) {
            null -> ConsentStatus.NOT_ASKED
            true -> ConsentStatus.GIVEN
            false -> ConsentStatus.WITHDRAWN
        }
        val to = if (granted) ConsentStatus.GIVEN else ConsentStatus.WITHDRAWN
        val historyKey = user.child(UserPaths.HISTORY).push().key ?: throw AppError.Unknown()
        val update = mutableMapOf<String, Any?>(
            "${UserPaths.CONSENT}/telemetry" to mapOf("granted" to granted, "updatedAt" to ServerValue.TIMESTAMP),
            "${UserPaths.HISTORY}/$historyKey" to mapOf(
                "type" to HistoryType.TELEMETRY_CONSENT_CHANGE.name,
                "from" to from.name, "to" to to.name, "at" to ServerValue.TIMESTAMP,
            ),
        )
        if (!granted) update[UserPaths.TELEMETRY] = null
        injector.update(user, update)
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
        injector.set(Db.user(uid).child(UserPaths.TELEMETRY), payload)
    }

    suspend fun deleteTelemetry(uid: String) {
        injector.remove(Db.user(uid).child(UserPaths.TELEMETRY))
    }
}
