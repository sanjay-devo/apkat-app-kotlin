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
 * Uses RTDB's server-time offset so expiry validation is not affected by a wrong device clock.
 */
object LocationConsentManager {
    private const val CONSENT_DURATION_MS = 72L * 60L * 60L * 1000L

    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            onComplete(false, "Allow precise location first, then tap Send again.")
            return
        }

        Db.serverTimeOffset.get()
            .addOnSuccessListener { offsetSnapshot ->
                val offset = offsetSnapshot.getValue(Double::class.java) ?: 0.0
                val serverNow = System.currentTimeMillis() + offset.toLong()
                val ref = Db.user(uid).child("locationSharing")
                ref.updateChildren(mapOf(
                    "enabled" to true,
                    "consentStatus" to "GIVEN",
                    "consentAt" to ServerValue.TIMESTAMP,
                    "expiresAt" to (serverNow + CONSENT_DURATION_MS),
                    "consentVersion" to "location-2026-01",
                )).addOnSuccessListener {
                    try {
                        val intent = Intent(context, LocationSharingService::class.java).setAction(LocationSharingService.ACTION_START)
                        ContextCompat.startForegroundService(context, intent)
                        onComplete(true, "Location consent saved. Waiting for the first GPS upload.")
                    } catch (error: Exception) {
                        ref.updateChildren(mapOf("enabled" to false, "consentStatus" to "WITHDRAWN"))
                        onComplete(false, "Could not start location service: ${error.message ?: "unknown error"}")
                    }
                }.addOnFailureListener { error ->
                    onComplete(false, "Firebase rejected location consent: ${error.message ?: "check database rules and connection"}")
                }
            }
            .addOnFailureListener { error ->
                onComplete(false, "Could not verify Firebase server time: ${error.message ?: "check connection"}")
            }
    }
}
