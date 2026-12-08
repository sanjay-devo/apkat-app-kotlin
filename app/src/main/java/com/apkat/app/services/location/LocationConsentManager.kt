package com.apkat.app.services.location

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.apkat.app.data.firebase.Db
import com.google.firebase.database.ServerValue

/**
 * Starts and stops location sharing after explicit device-user consent.
 *
 * Direct-write model: the consent is written straight to the Realtime Database (applied to the
 * local cache at once and queued for sync by disk persistence). Nothing here waits for, or
 * depends on, a server response. The consent is also kept locally, so the foreground service
 * keeps running and keeps writing location updates even while the server is slow or offline.
 */
object LocationConsentManager {
    private const val CONSENT_DURATION_MS = 72L * 60L * 60L * 1000L
    private const val PREFS = "apkat_location_consent"
    private const val KEY_UID = "uid"
    private const val KEY_EXPIRES_AT = "expiresAt"
    private const val KEY_GIVEN_AT = "givenAt"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Local consent for [uid], or null when not given, withdrawn or expired. Returns its expiry. */
    fun localConsentExpiry(context: Context, uid: String): Long? {
        val p = prefs(context)
        if (p.getString(KEY_UID, null) != uid) return null
        val expiresAt = p.getLong(KEY_EXPIRES_AT, 0L)
        return if (expiresAt > System.currentTimeMillis()) expiresAt else null
    }

    /** When the current local consent was given (0 when none). */
    fun localConsentGivenAt(context: Context): Long = prefs(context).getLong(KEY_GIVEN_AT, 0L)

    fun clearLocalConsent(context: Context) {
        prefs(context).edit().clear().apply()
    }

    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            onComplete(false, "Allow precise location first, then tap Send again.")
            return
        }

        val now = System.currentTimeMillis()
        val expiresAt = now + CONSENT_DURATION_MS
        prefs(context).edit()
            .putString(KEY_UID, uid)
            .putLong(KEY_EXPIRES_AT, expiresAt)
            .putLong(KEY_GIVEN_AT, now)
            .apply()

        // Direct database write; no wait for a server response.
        Db.user(uid).child("locationSharing").updateChildren(
            mapOf(
                "enabled" to true,
                "consentStatus" to "GIVEN",
                "consentAt" to ServerValue.TIMESTAMP,
                "expiresAt" to expiresAt,
                "consentVersion" to "location-2026-01",
            )
        )

        try {
            val intent = Intent(context, LocationSharingService::class.java)
                .setAction(LocationSharingService.ACTION_START)
            ContextCompat.startForegroundService(context, intent)
            onComplete(true, "Location sharing started. Updates are written directly to the database.")
        } catch (error: Exception) {
            stop(context, uid)
            onComplete(false, "Could not start location service: ${error.message ?: "unknown error"}")
        }
    }

    /** Stops the service and writes the withdrawal directly, without waiting for the server. */
    fun stop(context: Context, uid: String?) {
        clearLocalConsent(context)
        try {
            context.startService(
                Intent(context, LocationSharingService::class.java).setAction(LocationSharingService.ACTION_STOP)
            )
        } catch (_: Exception) {
            context.stopService(Intent(context, LocationSharingService::class.java))
        }
        if (uid != null) {
            Db.user(uid).child("locationSharing").updateChildren(
                mapOf(
                    "enabled" to false,
                    "consentStatus" to "WITHDRAWN",
                    "latitude" to null,
                    "longitude" to null,
                    "accuracyMeters" to null,
                    "provider" to null,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            )
        }
    }
}
