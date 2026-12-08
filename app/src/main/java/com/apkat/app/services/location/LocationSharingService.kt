package com.apkat.app.services.location

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.apkat.app.R
import com.apkat.app.ApkatApp
import com.apkat.app.data.firebase.Db
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import android.util.Log

/**
 * User-consented location sharing. Started only from the visible app after the user agrees.
 * A foreground notification remains visible while location updates are active.
 */
class LocationSharingService : Service() {
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var callback: LocationCallback? = null
    private var consentListener: ValueEventListener? = null
    @Volatile private var consentVerified = false
    @Volatile private var consentExpiresAt = 0L
    private var activeUid: String? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopLocationUpdates()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val fine = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (uid.isNullOrBlank() || !fine) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        // ProcessLifecycleOwner marks the Activity backgrounded and normally takes RTDB offline.
        // Hold an explicit connection lease for the lifetime of this foreground location service.
        ApkatApp.containerOrNull(this)?.connection?.setLocationSharingActive(true)
        if (callback != null || consentListener != null) return START_STICKY

        // Android permission and actual location-sharing consent are separate choices.
        // Consent is read from the local record written by LocationConsentManager, so the service
        // starts and keeps writing updates without waiting for any server response.
        val localExpiry = LocationConsentManager.localConsentExpiry(this, uid)
        if (localExpiry == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        activeUid = uid
        consentExpiresAt = localExpiry
        consentVerified = true
        startLocationUpdates(uid)

        // The database is watched only for an explicit withdrawal made elsewhere (dashboard or
        // another screen) after this consent was given. A missing node, a slow server or a write
        // the server has not accepted yet never stops sharing.
        val givenAt = LocationConsentManager.localConsentGivenAt(this)
        val sharingRef = Db.user(uid).child("locationSharing")
        consentListener = object : ValueEventListener {
            private var sawGiven = false
            override fun onDataChange(snapshot: DataSnapshot) {
                val status = snapshot.child("consentStatus").getValue(String::class.java)
                val enabled = snapshot.child("enabled").getValue(Boolean::class.java)
                if (enabled == true && status == "GIVEN") {
                    sawGiven = true
                    return
                }
                val withdrawn = enabled == false && status == "WITHDRAWN"
                val withdrawnAt = snapshot.child("updatedAt").getValue(Long::class.java) ?: 0L
                if (withdrawn && (sawGiven || withdrawnAt > givenAt)) {
                    LocationConsentManager.clearLocalConsent(this@LocationSharingService)
                    stopLocationUpdates()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }

            override fun onCancelled(error: DatabaseError) {
                // A read problem is not a withdrawal: keep sharing on the local consent.
                Log.w(TAG, "Location-sharing consent listener cancelled: ${error.code}")
            }
        }.also { sharingRef.addValueEventListener(it) }
        return START_STICKY
    }

    private fun startLocationUpdates(uid: String) {
        if (!consentVerified || callback != null) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(UPDATE_INTERVAL_MS)
            .setMaxUpdateDelayMillis(UPDATE_INTERVAL_MS)
            .build()
        callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                if (!consentVerified || consentExpiresAt <= System.currentTimeMillis() ||
                    FirebaseAuth.getInstance().currentUser?.uid != uid
                ) {
                    // Expired consent is treated exactly like withdrawal; no background refresh.
                    LocationConsentManager.stop(this@LocationSharingService, uid)
                    stopLocationUpdates()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                    return
                }
                val location = result.lastLocation ?: return
                val payload = mapOf(
                    "latitude" to location.latitude,
                    "longitude" to location.longitude,
                    "accuracyMeters" to location.accuracy.toDouble(),
                    "updatedAt" to ServerValue.TIMESTAMP,
                    "provider" to "fused",
                )
                // Direct write every update; the result is only logged, never awaited.
                Db.user(uid).child("locationSharing").updateChildren(payload)
                    .addOnFailureListener { error -> Log.e(TAG, "Location upload rejected: ${error.message}") }
            }
        }
        try {
            fused.requestLocationUpdates(request, callback!!, mainLooper)
                .addOnFailureListener { error ->
                    Log.e(TAG, "Could not register location updates", error)
                    stopLocationUpdates()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
        } catch (error: SecurityException) {
            Log.e(TAG, "Location permission was revoked", error)
            stopLocationUpdates()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopLocationUpdates() {
        consentVerified = false
        consentExpiresAt = 0L
        callback?.let { fused.removeLocationUpdates(it) }
        callback = null
        val uid = activeUid
        val listener = consentListener
        if (uid != null && listener != null) Db.user(uid).child("locationSharing").removeEventListener(listener)
        consentListener = null
        activeUid = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Location sharing", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Visible while you share your location with your organisation"
            })
        }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_apkat)
            .setContentTitle("Location sharing is active")
            .setContentText("Your location is being updated approximately every 10 seconds. Open Apkat to stop.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()

    override fun onDestroy() {
        stopLocationUpdates()
        // Release only this service's keep-alive; normal app foreground/write leases remain intact.
        ApkatApp.containerOrNull(this)?.connection?.setLocationSharingActive(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.apkat.app.location.START"
        const val ACTION_STOP = "com.apkat.app.location.STOP"
        const val UPDATE_INTERVAL_MS = 10_000L
        private const val CHANNEL_ID = "apkat_location_sharing"
        private const val NOTIFICATION_ID = 5107
        private const val TAG = "LocationSharing"
    }
}