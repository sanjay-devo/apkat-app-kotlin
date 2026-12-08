package com.apkat.app.services.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.apkat.app.data.firebase.Db
import com.google.firebase.database.ServerValue

/**
 * Starts location sharing only after explicit device-user consent.
 *
 * The Realtime Database SDK applies writes to its local cache immediately and queues them
 * for synchronization (disk persistence is enabled in Db). Do not gate a user action on
 * a separate .info/serverTimeOffset read; that read is unnecessary for a direct consent write.
 */
object LocationConsentManager {
    private const val CONSENT_DURATION_MS = 72L * 60L * 60L * 1000L

    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            onComplete(false, "Allow precise location first, then tap Send again.")
            return
        }

        val serverIndependentExpiry = System.currentTimeMillis() + CONSENT_DURATION_MS
        val ref = Db.user(uid).child("locationSharing")
        val updates = mapOf(
            "enabled" to true,
            "consentStatus" to "GIVEN",
            "consentAt" to ServerValue.TIMESTAMP,
            "expiresAt" to serverIndependentExpiry,
            "consentVersion" to "location-2026-01",
        )

        // Queue the consent write directly. RTDB local persistence keeps it pending offline;
        // there is no preliminary server-time read and no UI wait for a server-time response.
        ref.updateChildren(updates)
            .addOnFailureListener { error ->
                onComplete(false, "Firebase could not queue location consent: ${error.message ?: "check database rules and connection"}")
            }

        try {
            val intent = Intent(context, LocationSharingService::class.java)
                .setAction(LocationSharingService.ACTION_START)
            ContextCompat.startForegroundService(context, intent)
            onComplete(true, "Location consent queued for sync. Location sharing will start when the database is available.")
        } catch (error: Exception) {
            // Revoke locally as well; RTDB will synchronize this update when connectivity returns.
            ref.updateChildren(mapOf("enabled" to false, "consentStatus" to "WITHDRAWN"))
            onComplete(false, "Could not start location service: ${error.message ?: "unknown error"}")
        }
    }
}
