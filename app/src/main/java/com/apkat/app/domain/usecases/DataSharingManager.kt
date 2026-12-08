package com.apkat.app.domain.usecases

import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.TelemetryRepository
import com.apkat.app.domain.models.DataSharingCategory
import com.apkat.app.domain.models.SharingPrefs
import com.apkat.app.utils.DeviceInfoProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Optional data sharing (contract §6). Battery/storage and Network map onto the consent-gated
 * telemetry node: consent (with its history entry) is written first, atomically; turning a category off removes its
 * data immediately; turning the last one off withdraws consent and erases telemetry.
 * The remote write happens first, and the local choice is saved only when it succeeded.
 */
class DataSharingManager(
    private val localStore: LocalStore,
    private val telemetry: TelemetryRepository,
    private val deviceInfo: DeviceInfoProvider,
) {
    private val mutex = Mutex()

    val sharing: Flow<SharingPrefs> = localStore.sharing

    suspend fun setCategory(uid: String, category: DataSharingCategory, on: Boolean, remoteGranted: Boolean?) =
        mutex.withLock {
            require(category.isTelemetry) { "Only optional telemetry categories can be toggled" }
            val current = localStore.sharing.first()
            if (current.isOn(category) == on) return@withLock
            val next = current.with(category, on, System.currentTimeMillis())
            // The cached session value can be stale or not loaded yet; decide on the server's value
            // so consent is neither written twice nor left granted. Falls back to the cache offline.
            val serverGranted = serverConsentOr(uid, offlineDefault = remoteGranted)
            val wasGranted = serverGranted == true
            when {
                next.anyTelemetry && !wasGranted -> {
                    telemetry.setTelemetryConsent(uid, true, serverGranted)
                    telemetry.reportTelemetry(uid, deviceInfo.snapshot(localStore.stableDeviceId()), next)
                }
                !next.anyTelemetry && wasGranted -> telemetry.setTelemetryConsent(uid, false, true)
                next.anyTelemetry -> telemetry.reportTelemetry(uid, deviceInfo.snapshot(localStore.stableDeviceId()), next)
                else -> Unit
            }
            localStore.setSharing(next)
        }

    /** Revokes every optional category at once (the "Stop all sharing" action). */
    suspend fun revokeAll(uid: String, remoteGranted: Boolean?) = mutex.withLock {
        // Read the server's consent: a stale or unloaded cache must never leave consent granted.
        val serverGranted = serverConsentOr(uid, offlineDefault = remoteGranted ?: true)
        if (serverGranted == true) telemetry.setTelemetryConsent(uid, false, true)
        else telemetry.deleteTelemetry(uid)
        val now = System.currentTimeMillis()
        localStore.setSharing(SharingPrefs(false, false, now, now))
    }

    /**
     * The server's telemetry consent. When it can't be read (offline), [offlineDefault] is used:
     * Stop all sharing passes "granted" when unknown, so a withdrawal is always written.
     */
    private suspend fun serverConsentOr(uid: String, offlineDefault: Boolean?): Boolean? = try {
        telemetry.fetchTelemetryConsent(uid)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        offlineDefault
    }

    /** Uploads telemetry only while consent is granted remotely and at least one category is on. */
    suspend fun reportIfConsented(uid: String, remoteGranted: Boolean?): Boolean {
        val prefs = localStore.sharing.first()
        if (remoteGranted != true || !prefs.anyTelemetry) return false
        telemetry.reportTelemetry(uid, deviceInfo.snapshot(localStore.stableDeviceId()), prefs)
        return true
    }

    /**
     * Keeps local choices consistent with the server: if consent was withdrawn or deleted
     * remotely, local sharing turns off. If consent exists remotely but local choices were lost
     * (reinstall), both categories, which that consent covered, are restored as on.
     */
    suspend fun reconcile(remoteGranted: Boolean?) = mutex.withLock {
        val prefs = localStore.sharing.first()
        when {
            remoteGranted != true && prefs.anyTelemetry -> {
                val now = System.currentTimeMillis()
                localStore.setSharing(SharingPrefs(false, false, now, now))
            }
            remoteGranted == true && !prefs.anyTelemetry && prefs.batteryStorageAt == null && prefs.networkAt == null -> {
                val now = System.currentTimeMillis()
                localStore.setSharing(SharingPrefs(true, true, now, now))
            }
        }
    }
}
