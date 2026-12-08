package com.apkat.app.data.repository

import com.apkat.app.BuildConfig
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.utils.AppError
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.models.Profile
import com.apkat.app.domain.models.RemoteConsent
import com.apkat.app.domain.models.RemoteDevice
import com.apkat.app.utils.DeviceInfoProvider
import com.apkat.app.utils.SafeLog
import com.google.firebase.database.ServerValue
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class GateInfo(val termsAccepted: Boolean, val hasProfile: Boolean, val profile: Profile?)

/** Profile, device registration, terms consent, FCM token and account deletion (contract §2, §9, §10). */
class UserRepository(
    private val localStore: LocalStore,
    private val deviceInfo: DeviceInfoProvider,
) {
    fun observeProfile(uid: String): Flow<Profile?> =
        Db.user(uid).child(UserPaths.PROFILE).valueFlow().map { Parsers.profile(it) }

    fun observeDevice(uid: String): Flow<RemoteDevice?> =
        Db.user(uid).child(UserPaths.DEVICE).valueFlow().map { Parsers.device(it) }

    fun observeConsent(uid: String): Flow<RemoteConsent> =
        Db.user(uid).child(UserPaths.CONSENT).valueFlow().map { Parsers.consent(it) }

    /** One-shot read used by the start-up gate (terms accepted? profile present?). */
    suspend fun fetchGateInfo(uid: String): GateInfo {
        val user = Db.user(uid)
        val consent = Parsers.consent(user.child(UserPaths.CONSENT).get().awaitOrThrow())
        val profile = Parsers.profile(user.child(UserPaths.PROFILE).get().awaitOrThrow())
        return GateInfo(
            termsAccepted = consent.termsAcceptedAt != null &&
                consent.privacyPolicyVersion == BuildConfig.PRIVACY_POLICY_VERSION,
            hasProfile = profile != null,
            profile = profile,
        )
    }

    /** consent/termsAcceptedAt and consent/privacyPolicyVersion, as leaf writes. */
    suspend fun acceptTerms(uid: String) {
        Db.user(uid).child(UserPaths.CONSENT).updateChildren(
            mapOf(
                "termsAcceptedAt" to ServerValue.TIMESTAMP,
                "privacyPolicyVersion" to BuildConfig.PRIVACY_POLICY_VERSION,
            )
        ).awaitOrThrow()
    }

    /**
     * Saves the profile with leaf writes (contract §2). profile/createdAt is immutable and is
     * written only when absent. Blank email/phone are removed rather than stored empty.
     */
    suspend fun saveProfile(uid: String, name: String, email: String?, phone: String?) {
        val ref = Db.user(uid)
        val existing = ref.child("${UserPaths.PROFILE}/createdAt").get().awaitOrThrow()
        val now = ServerValue.TIMESTAMP
        val update = mutableMapOf<String, Any?>(
            "profile/name" to name.trim().take(Contract.NAME_MAX),
            "profile/email" to email?.trim()?.takeIf { it.isNotEmpty() }?.take(Contract.EMAIL_MAX),
            "profile/phone" to phone?.trim()?.takeIf { it.isNotEmpty() }?.take(Contract.PHONE_MAX),
            "profile/updatedAt" to now,
        )
        if (!existing.exists()) update["profile/createdAt"] = now
        ref.updateChildren(update).awaitOrThrow()
    }

    /**
     * Registers or refreshes this device (contract §2). Writes only device/ leaf keys. On the
     * first registration it also sets device/registeredAt and appends DEVICE_REGISTERED.
     * Returns true if a write was made.
     */
    suspend fun registerDevice(uid: String, force: Boolean): Boolean {
        val deviceId = localStore.stableDeviceId()
        val fingerprint = deviceInfo.fingerprint(deviceId)
        val alreadyRegisteredHere = localStore.registeredUid() == uid && localStore.deviceFingerprint() == fingerprint
        if (alreadyRegisteredHere && !force) return false

        val user = Db.user(uid)
        val registeredAt = user.child(UserPaths.DEVICE).child("registeredAt").get().awaitOrThrow()
        val snap = deviceInfo.snapshot(deviceId)
        val d = UserPaths.DEVICE
        val update = mutableMapOf<String, Any>(
            "$d/deviceId" to deviceId.take(Contract.DEVICE_ID_MAX),
            "$d/manufacturer" to snap.manufacturer,
            "$d/model" to snap.model,
            "$d/androidVersion" to snap.androidVersion,
            "$d/sdkInt" to snap.sdkInt,
            "$d/appVersion" to snap.appVersion,
            "$d/appVersionCode" to snap.appVersionCode,
            "$d/updatedAt" to ServerValue.TIMESTAMP,
        )
        if (!registeredAt.exists()) {
            // First registration: the device record and its DEVICE_REGISTERED history entry are
            // written in one atomic multi-location update, so neither can exist without the other.
            update["$d/registeredAt"] = ServerValue.TIMESTAMP
            val historyKey = user.child(UserPaths.HISTORY).push().key ?: throw AppError.Unknown()
            update["${UserPaths.HISTORY}/$historyKey"] =
                mapOf("type" to HistoryType.DEVICE_REGISTERED.name, "at" to ServerValue.TIMESTAMP)
        }
        user.updateChildren(update).awaitOrThrow()
        localStore.setRegistered(uid, fingerprint)
        return true
    }

    /** Fetches the current FCM token and stores it in device/fcmToken (contract §9). */
    suspend fun syncFcmToken(uid: String) {
        val token = localStore.pendingFcmToken() ?: runCatching {
            withTimeoutOrNull(15_000) { FirebaseMessaging.getInstance().token.await() }
        }.onFailure { SafeLog.w("FCM", "token unavailable (${it.javaClass.simpleName})") }.getOrNull()
        if (token.isNullOrEmpty()) return
        saveFcmToken(uid, token)
    }

    /** Called from onNewToken. Saved right away when registered, otherwise kept until registration. */
    suspend fun onNewFcmToken(uid: String?, token: String) {
        if (uid == null || localStore.registeredUid() != uid) {
            localStore.setPendingFcmToken(token)
            return
        }
        runCatching { saveFcmToken(uid, token) }.onFailure { localStore.setPendingFcmToken(token) }
    }

    private suspend fun saveFcmToken(uid: String, token: String) {
        if (token.length > 4096) return
        Db.user(uid).child(UserPaths.DEVICE).updateChildren(
            mapOf("fcmToken" to token, "fcmTokenUpdatedAt" to ServerValue.TIMESTAMP)
        ).awaitOrThrow()
        localStore.setPendingFcmToken(null)
    }

    /**
     * In-app account deletion (contract §10): removes users/{uid} and commands/{uid}. The caller
     * then deletes the Firebase Auth account.
     */
    suspend fun deleteAccountData(uid: String) {
        // One atomic multi-location delete: users/{uid} and commands/{uid} go together, so a
        // failure never leaves half an account behind.
        Db.db.getReference(Db.ROOT).updateChildren(
            mapOf<String, Any?>("users/$uid" to null, "commands/$uid" to null)
        ).awaitOrThrow()
        localStore.clearAccountState()
    }
}
