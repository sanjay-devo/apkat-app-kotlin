package com.apkat.app.services.telemetry

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.apkat.app.ApkatApp
import com.apkat.app.R
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * User-consented live device-health reporting. One combined RTDB snapshot is written per tick.
 * This is intentionally a visible foreground service; it never starts without local opt-in.
 */
class TelemetrySharingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopReporting()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        val container = ApkatApp.containerOrNull(this) ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(NOTIFICATION_ID, notification())
        if (loop?.isActive == true) return START_STICKY

        loop = serviceScope.launch {
            try {
                while (isActive) {
                    val prefs = container.localStore.sharing.first()
                    val consent = container.session.consent.value?.telemetryGranted
                    if (!prefs.anyTelemetry || consent == false || FirebaseAuth.getInstance().currentUser?.uid != uid) {
                        stopSelf()
                        break
                    }
                    if (consent == null) {
                        delay(INTERVAL_MS)
                        continue
                    }
                    try {
                        // A single atomic telemetry node write contains battery/storage/network.
                        container.dataSharing.reportIfConsented(uid, true)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Telemetry tick failed; Firebase will retry queued writes when connected", e)
                    }
                    delay(INTERVAL_MS)
                }
            } catch (e: CancellationException) {
                throw e
            }
        }
        return START_STICKY
    }

    private fun stopReporting() {
        loop?.cancel()
        loop = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Live device telemetry", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Visible while you share battery, storage and network status"
                }
            )
        }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_apkat)
            .setContentTitle("Live device telemetry is active")
            .setContentText("Battery, storage and network status are shared once per second. Open Apkat to stop.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()

    override fun onDestroy() {
        stopReporting()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.apkat.app.telemetry.START"
        const val ACTION_STOP = "com.apkat.app.telemetry.STOP"
        const val INTERVAL_MS = 1_000L
        private const val CHANNEL_ID = "apkat_live_telemetry"
        private const val NOTIFICATION_ID = 5108
        private const val TAG = "TelemetrySharing"
    }
}
