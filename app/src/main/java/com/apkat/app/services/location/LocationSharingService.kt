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
import com.apkat.app.data.firebase.Db
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue

/**
 * User-consented location sharing. Started only from the visible app after the user agrees.
 * A foreground notification remains visible while location updates are active.
 */
class LocationSharingService : Service() {
    private val fused by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private var callback: LocationCallback? = null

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
        if (callback != null) return START_STICKY

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, UPDATE_INTERVAL_MS)
            .setMinUpdateIntervalMillis(UPDATE_INTERVAL_MS)
            .setMaxUpdateDelayMillis(UPDATE_INTERVAL_MS)
            .build()
        callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                val location = result.lastLocation ?: return
                val currentUid = FirebaseAuth.getInstance().currentUser?.uid
                if (currentUid.isNullOrBlank()) {
                    stopLocationUpdates()
                    stopSelf()
                    return
                }
                val payload = mapOf(
                    "enabled" to true,
                    "latitude" to location.latitude,
                    "longitude" to location.longitude,
                    "accuracyMeters" to location.accuracy.toDouble(),
                    "updatedAt" to ServerValue.TIMESTAMP,
                    "provider" to "fused",
                )
                Db.user(currentUid).child("locationSharing").updateChildren(payload)
            }
        }
        try {
            fused.requestLocationUpdates(request, callback!!, mainLooper)
        } catch (_: SecurityException) {
            stopLocationUpdates()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun stopLocationUpdates() {
        callback?.let { fused.removeLocationUpdates(it) }
        callback = null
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
            .setContentText("Your location is being updated approximately every 5 seconds. Open Apkat to stop.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()

    override fun onDestroy() {
        stopLocationUpdates()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.apkat.app.location.START"
        const val ACTION_STOP = "com.apkat.app.location.STOP"
        const val UPDATE_INTERVAL_MS = 5_000L
        private const val CHANNEL_ID = "apkat_location_sharing"
        private const val NOTIFICATION_ID = 5107
    }
}