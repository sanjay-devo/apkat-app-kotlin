package com.apkat.app.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.apkat.app.domain.models.DataSharingCategory
import com.apkat.app.domain.models.SharingPrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.apkatDataStore: DataStore<Preferences> by preferencesDataStore(name = "apkat_prefs")

data class SyncRecord(
    val lastAttemptAt: Long? = null,
    val lastSuccessAt: Long? = null,
    val lastOk: Boolean? = null,
    val lastMessage: String? = null,
)

/** App-local state in DataStore. Contains no secrets; excluded from backup. */
class LocalStore(context: Context) {
    private val store = context.applicationContext.apkatDataStore

    private object Keys {
        val DEVICE_ID = stringPreferencesKey("device_id")
        val REQUESTED = stringSetPreferencesKey("requested_permissions")
        val PERMANENTLY_DENIED = stringSetPreferencesKey("permanently_denied_permissions")
        val SHARE_BATTERY = booleanPreferencesKey("share_battery_storage")
        val SHARE_BATTERY_AT = longPreferencesKey("share_battery_storage_at")
        val SHARE_NETWORK = booleanPreferencesKey("share_network")
        val SHARE_NETWORK_AT = longPreferencesKey("share_network_at")
        val SYNC_ATTEMPT_AT = longPreferencesKey("sync_attempt_at")
        val SYNC_SUCCESS_AT = longPreferencesKey("sync_success_at")
        val SYNC_OK = booleanPreferencesKey("sync_ok")
        val SYNC_MESSAGE = stringPreferencesKey("sync_message")
        val PENDING_FCM_TOKEN = stringPreferencesKey("pending_fcm_token")
        val DEVICE_FINGERPRINT = stringPreferencesKey("device_fingerprint")
        val REGISTERED_UID = stringPreferencesKey("registered_uid")
    }

    /** Stable, app-scoped device ID (random UUID). Never a hardware identifier. */
    suspend fun stableDeviceId(): String {
        store.edit { p -> if (p[Keys.DEVICE_ID].isNullOrBlank()) p[Keys.DEVICE_ID] = UUID.randomUUID().toString() }
        return store.data.first()[Keys.DEVICE_ID]!!
    }

    suspend fun wasRequested(permissionId: String): Boolean =
        permissionId in (store.data.first()[Keys.REQUESTED] ?: emptySet())

    suspend fun markRequested(permissionId: String) {
        store.edit { p -> p[Keys.REQUESTED] = (p[Keys.REQUESTED] ?: emptySet()) + permissionId }
    }

    suspend fun isPermanentlyDenied(permissionId: String): Boolean =
        permissionId in (store.data.first()[Keys.PERMANENTLY_DENIED] ?: emptySet())

    suspend fun setPermanentlyDenied(permissionId: String, value: Boolean) {
        store.edit { p ->
            val cur = p[Keys.PERMANENTLY_DENIED] ?: emptySet()
            p[Keys.PERMANENTLY_DENIED] = if (value) cur + permissionId else cur - permissionId
        }
    }

    val sharing: Flow<SharingPrefs> = store.data.map { p ->
        SharingPrefs(
            batteryStorage = p[Keys.SHARE_BATTERY] ?: false,
            network = p[Keys.SHARE_NETWORK] ?: false,
            batteryStorageAt = p[Keys.SHARE_BATTERY_AT],
            networkAt = p[Keys.SHARE_NETWORK_AT],
        )
    }

    suspend fun setSharing(prefs: SharingPrefs) {
        store.edit { p ->
            p[Keys.SHARE_BATTERY] = prefs.batteryStorage
            p[Keys.SHARE_NETWORK] = prefs.network
            prefs.batteryStorageAt?.let { p[Keys.SHARE_BATTERY_AT] = it } ?: p.remove(Keys.SHARE_BATTERY_AT)
            prefs.networkAt?.let { p[Keys.SHARE_NETWORK_AT] = it } ?: p.remove(Keys.SHARE_NETWORK_AT)
        }
    }

    suspend fun setSharingCategory(category: DataSharingCategory, on: Boolean, at: Long) {
        setSharing(sharing.first().with(category, on, at))
    }

    val sync: Flow<SyncRecord> = store.data.map { p ->
        SyncRecord(p[Keys.SYNC_ATTEMPT_AT], p[Keys.SYNC_SUCCESS_AT], p[Keys.SYNC_OK], p[Keys.SYNC_MESSAGE])
    }

    suspend fun recordSync(ok: Boolean, message: String?, at: Long = System.currentTimeMillis()) {
        store.edit { p ->
            p[Keys.SYNC_ATTEMPT_AT] = at
            p[Keys.SYNC_OK] = ok
            if (ok) p[Keys.SYNC_SUCCESS_AT] = at
            if (message != null) p[Keys.SYNC_MESSAGE] = message.take(200) else p.remove(Keys.SYNC_MESSAGE)
        }
    }

    suspend fun pendingFcmToken(): String? = store.data.first()[Keys.PENDING_FCM_TOKEN]

    suspend fun setPendingFcmToken(token: String?) {
        store.edit { p -> if (token == null) p.remove(Keys.PENDING_FCM_TOKEN) else p[Keys.PENDING_FCM_TOKEN] = token }
    }

    suspend fun deviceFingerprint(): String? = store.data.first()[Keys.DEVICE_FINGERPRINT]

    suspend fun registeredUid(): String? = store.data.first()[Keys.REGISTERED_UID]

    suspend fun setRegistered(uid: String?, fingerprint: String?) {
        store.edit { p ->
            if (uid == null) p.remove(Keys.REGISTERED_UID) else p[Keys.REGISTERED_UID] = uid
            if (fingerprint == null) p.remove(Keys.DEVICE_FINGERPRINT) else p[Keys.DEVICE_FINGERPRINT] = fingerprint
        }
    }

    /** Clears per-account state on session reset or deletion. The app-scoped device ID is kept. */
    suspend fun clearAccountState() {
        store.edit { p ->
            p.remove(Keys.SHARE_BATTERY)
            p.remove(Keys.SHARE_BATTERY_AT)
            p.remove(Keys.SHARE_NETWORK)
            p.remove(Keys.SHARE_NETWORK_AT)
            p.remove(Keys.SYNC_ATTEMPT_AT)
            p.remove(Keys.SYNC_SUCCESS_AT)
            p.remove(Keys.SYNC_OK)
            p.remove(Keys.SYNC_MESSAGE)
            p.remove(Keys.REGISTERED_UID)
            p.remove(Keys.DEVICE_FINGERPRINT)
        }
    }
}
