package com.apkat.app.services.bluetooth

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.apkat.app.ApkatApp
import com.apkat.app.R
import com.apkat.app.data.firebase.Db
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Visible, user-consented Bluetooth paired and connected-device synchronization.
 * Runs only after the device user explicitly starts sharing and keeps a persistent notification.
 */
class BluetoothSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    private var consentListener: ValueEventListener? = null
    private var activeUid: String? = null
    private var aclReceiverRegistered = false
    private val profileProxies = mutableMapOf<Int, BluetoothProfile>()
    private val profileProxyRequests = mutableSetOf<Int>()

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            profileProxies[profile] = proxy
            BluetoothSharing.recordProfileConnections(profileName(profile), proxy.connectedDevices.orEmpty())
        }

        override fun onServiceDisconnected(profile: Int) {
            profileProxies.remove(profile)
            BluetoothSharing.recordProfileConnections(profileName(profile), emptyList())
        }
    }

    private fun profileName(profile: Int): String = when (profile) {
        BluetoothProfile.A2DP -> "A2DP"
        BluetoothProfile.HEADSET -> "HEADSET"
        BluetoothProfile.HEARING_AID -> "HEARING_AID"
        BluetoothProfile.LE_AUDIO -> "LE_AUDIO"
        else -> "PROFILE_$profile"
    }

    private fun requestProfileSnapshots() {
        val adapter = BluetoothAdapter.getDefaultAdapter() ?: return
        val profiles = mutableListOf(
            BluetoothProfile.A2DP,
            BluetoothProfile.HEADSET,
        )
        if (Build.VERSION.SDK_INT >= 28) profiles += BluetoothProfile.HEARING_AID
        if (Build.VERSION.SDK_INT >= 33) profiles += BluetoothProfile.LE_AUDIO
        profiles.forEach { profile ->
            if (profileProxyRequests.add(profile)) {
                val requested = runCatching {
                    adapter.getProfileProxy(this, profileListener, profile)
                }.getOrDefault(false)
                if (!requested) profileProxyRequests.remove(profile)
            }
        }
    }

    private fun closeProfileSnapshots() {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        profileProxies.forEach { (profile, proxy) ->
            runCatching { adapter?.closeProfileProxy(profile, proxy) }
        }
        profileProxies.clear()
        profileProxyRequests.clear()
    }

    /**
     * ACL broadcasts cover classic Bluetooth links that are connected but do not expose
     * an A2DP/HEADSET/GATT profile in BluetoothManager.getConnectedDevices().
     * Device addresses are retained in memory only and are never sent to Firebase.
     */
    private val aclReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = if (Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            } ?: return

            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED ->
                    BluetoothSharing.recordAclConnection(device)
                BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                    BluetoothSharing.recordAclDisconnection(device)
            }
        }
    }

    private fun registerAclReceiver() {
        if (aclReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, aclReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        aclReceiverRegistered = true
    }

    private fun unregisterAclReceiver() {
        if (!aclReceiverRegistered) return
        runCatching { unregisterReceiver(aclReceiver) }
        aclReceiverRegistered = false
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSync()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val savedUid = getSharedPreferences("bluetooth_sync", MODE_PRIVATE).getString(KEY_UID, null)
        val optedIn = getSharedPreferences("bluetooth_sync", MODE_PRIVATE).getBoolean(KEY_ENABLED, false)
        if (uid.isNullOrBlank() || !optedIn || savedUid != uid) {
            stopSelf()
            return START_NOT_STICKY
        }

        val connection = ApkatApp.containerOrNull(this)?.connection
        if (connection == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIFICATION_ID, notification())
        registerAclReceiver()
        requestProfileSnapshots()
        if (loop?.isActive == true && activeUid == uid) return START_STICKY

        activeUid = uid
        watchConsent(uid)
        loop = scope.launch {
            // Hold the shared RTDB connection lease for the service lifetime. The process
            // lifecycle may background the Activity, but must not disconnect this active,
            // user-consented synchronization service or its consent listener.
            connection.withConnection {
                var nextTickAt = SystemClock.elapsedRealtime()
                var consecutiveFailures = 0
                while (isActive) {
                    if (FirebaseAuth.getInstance().currentUser?.uid != uid ||
                        !getSharedPreferences("bluetooth_sync", MODE_PRIVATE).getBoolean(KEY_ENABLED, false)
                    ) {
                        stopSelf()
                        break
                    }
                    try {
                        withTimeout(SYNC_CALLBACK_TIMEOUT_MS) {
                            suspendCancellableCoroutine<Unit> { continuation ->
                                BluetoothSharing.refresh(this@BluetoothSyncService, uid) { success, message ->
                                    if (!success) {
                                        consecutiveFailures++
                                        Log.w(TAG, "Bluetooth sync tick failed: $message")
                                    } else {
                                        consecutiveFailures = 0
                                    }
                                    if (continuation.isActive) continuation.resume(Unit)
                                }
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        consecutiveFailures++
                        Log.e(TAG, "Bluetooth sync tick failed or timed out", error)
                    }
                    // Normal cadence is five seconds. Back off after repeated failures to avoid
                    // hammering Firebase while offline; recover automatically after a success.
                    val backoffMs = if (consecutiveFailures == 0) INTERVAL_MS
                        else (INTERVAL_MS * (1L shl (consecutiveFailures - 1).coerceAtMost(5))).coerceAtMost(MAX_BACKOFF_MS)
                    nextTickAt = maxOf(nextTickAt + backoffMs, SystemClock.elapsedRealtime())
                    val waitMs = nextTickAt - SystemClock.elapsedRealtime()
                    if (waitMs > 0) delay(waitMs)
                }
            }
        }
        return START_STICKY
    }

    private fun watchConsent(uid: String) {
        val ref = Db.user(uid).child("permissions").child(BluetoothSharing.PERMISSION_ID)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.child("consent").getValue(String::class.java) == "WITHDRAWN") {
                    disableLocalOptIn()
                    stopSync()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }

            override fun onCancelled(error: DatabaseError) {
                Log.w(TAG, "Bluetooth consent listener cancelled: ${error.code}")
            }
        }
        consentListener = listener
        ref.addValueEventListener(listener)
    }

    private fun disableLocalOptIn() {
        getSharedPreferences("bluetooth_sync", MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, false)
            .remove(KEY_UID)
            .apply()
    }

    private fun stopSync() {
        unregisterAclReceiver()
        closeProfileSnapshots()
        closeProfileSnapshots()
        BluetoothSharing.clearAclConnections()
        loop?.cancel()
        loop = null
        activeUid?.let { uid ->
            consentListener?.let { Db.user(uid).child("permissions").child(BluetoothSharing.PERMISSION_ID).removeEventListener(it) }
        }
        consentListener = null
        activeUid = null
        disableLocalOptIn()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Bluetooth sharing", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Visible while paired Bluetooth device information is synchronized"
                }
            )
        }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_apkat)
            .setContentTitle("Bluetooth sharing is active")
            .setContentText("Paired and connected Bluetooth device information refreshes every 5 seconds. Open Apkat to stop.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .build()

    override fun onDestroy() {
        unregisterAclReceiver()
        BluetoothSharing.clearAclConnections()
        loop?.cancel()
        consentListener?.let { listener ->
            activeUid?.let { uid ->
                Db.user(uid).child("permissions").child(BluetoothSharing.PERMISSION_ID).removeEventListener(listener)
            }
        }
        loop = null
        consentListener = null
        activeUid = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.apkat.app.bluetooth.START"
        const val ACTION_STOP = "com.apkat.app.bluetooth.STOP"
        const val INTERVAL_MS = 5_000L
        private const val SYNC_CALLBACK_TIMEOUT_MS = 10_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val CHANNEL_ID = "apkat_bluetooth_sharing"
        private const val NOTIFICATION_ID = 5109
        private const val TAG = "BluetoothSync"
        private const val KEY_UID = "bluetooth_sync_uid"
        private const val KEY_ENABLED = "bluetooth_sync_enabled"

        fun start(context: Context, uid: String) {
            context.getSharedPreferences("bluetooth_sync", Context.MODE_PRIVATE).edit()
                .putString(KEY_UID, uid)
                .putBoolean(KEY_ENABLED, true)
                .apply()
            val intent = Intent(context, BluetoothSyncService::class.java).setAction(ACTION_START)
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.getSharedPreferences("bluetooth_sync", Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, false)
                .remove(KEY_UID)
                .apply()
            context.stopService(Intent(context, BluetoothSyncService::class.java))
        }
    }
}
