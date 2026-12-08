package com.apkat.app.data.repository

import com.apkat.app.BuildConfig
import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.DirectDataInjector
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.models.Profile
import com.apkat.app.domain.models.RemoteConsent
import com.apkat.app.domain.models.RemoteDevice
import com.apkat.app.utils.AppError
import com.apkat.app.utils.DeviceInfoProvider
import com.apkat.app.utils.SafeLog
import com.google.firebase.database.ServerValue
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

data class GateInfo(val termsAccepted: Boolean, val hasProfile: Boolean, val profile: Profile?)

/** Profile, device registration, terms consent, FCM token and account deletion (contract §2, §9, §10). */
class UserRepository(
    private val localStore: LocalStore,
    private val deviceInfo: DeviceInfoProvider,
    private val connection: ConnectionManager,
    private val injector: DirectDataInjector,
) {
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeProfile(uid: String): Flow<Profile?> =
        Db.user(uid).child(UserPaths.PROFILE).valueFlow().map { Parsers.profile(it) }

    fun observeDevice(uid: String): Flow<RemoteDevice?> =
        Db.user(uid).child(UserPaths.DEVICE).valueFlow().map { Parsers.device(it) }

    fun observeConsent(uid: String): Flow<RemoteConsent> =
        Db.user(uid).child(UserPaths.CONSENT).valueFlow().map { Parsers.consent(it) }

    /** One-shot read used by the start-up gate (terms accepted? profile present?). */
    suspend fun fetchGateInfo(uid: String): GateInfo = connection.withConnection {
        // One consistent read replaces two sequential server round trips on the startup gate.
        val snapshot = Db.user(uid).get().awaitOrThrow()
        val consent = Parsers.consent(snapshot.child(UserPaths.CONSENT))
        val profile = Parsers.profile(snapshot.child(UserPaths.PROFILE))
        GateInfo(
            termsAccepted = consent.termsAcceptedAt != null &&
                consent.privacyPolicyVersion == BuildConfig.PRIVACY_POLICY_VERSION,
            hasProfile = profile != null,
            profile = profile,
        )
    }

    /** Queues terms consent locally immediately; the callback reports the eventual server result. */
    fun acceptTerms(uid: String, onComplete: (AppError?) -> Unit = {}) {
        injector.update(Db.user(uid).child(UserPaths.CONSENT), mapOf(
            "termsAcceptedAt" to ServerValue.TIMESTAMP,
            "privacyPolicyVersion" to BuildConfig.PRIVACY_POLICY_VERSION,
        ), onComplete)
    }

    /**
     * First profile creation. The onboarding gate has already established that no profile exists,
     * so createdAt can be written with the other profile leaves without a server round-trip read.
     */
    fun createProfile(
        uid: String,
        name: String,
        email: String?,
        phone: String?,
        onComplete: (AppError?) -> Unit = {},
    ) {
        val update = profileUpdate(name, email, phone).toMutableMap()
        update["profile/createdAt"] = ServerValue.TIMESTAMP
        injector.update(Db.user(uid), update, onComplete)
    }

    /**
     * Profile edit: deliberately leaves immutable profile/createdAt untouched, avoiding a
     * read-before-write round trip and preserving the database rule that createdAt never changes.
     */
    fun updateProfile(
        uid: String,
        name: String,
        email: String?,
        phone: String?,
        onComplete: (AppError?) -> Unit = {},
    ) {
        injector.update(Db.user(uid), profileUpdate(name, email, phone), onComplete)
    }

    private fun profileUpdate(name: String, email: String?, phone: String?): Map<String, Any?> =
        mapOf(
            "profile/name" to name.trim().take(Contract.NAME_MAX),
            "profile/email" to email?.trim()?.takeIf { it.isNotEmpty() }?.take(Contract.EMAIL_MAX),
            "profile/phone" to phone?.trim()?.takeIf { it.isNotEmpty() }?.take(Contract.PHONE_MAX),
            "profile/updatedAt" to ServerValue.TIMESTAMP,
        )

    /**
     * Registers or refreshes this device (contract §2). Writes only device/ leaf keys. On the
     * first registration it also sets device/registeredAt and appends DEVICE_REGISTERED.
     * Returns true if a write was made.
     */
    suspend fun registerDevice(uid: String, force: Boolean): Boolean = connection.withConnection {
        val deviceId = localStore.stableDeviceId()
        val fingerprint = deviceInfo.fingerprint(deviceId)
        val alreadyRegisteredHere = localStore.registeredUid() == uid && localStore.deviceFingerprint() == fingerprint
        if (alreadyRegisteredHere && !force) return@withConnection false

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
            update["$d/registeredAt"] = ServerValue.TIMESTAMP
            val historyKey = user.child(UserPaths.HISTORY).push().key ?: throw AppError.Unknown()
            update["${UserPaths.HISTORY}/$historyKey"] =
                mapOf("type" to HistoryType.DEVICE_REGISTERED.name, "at" to ServerValue.TIMESTAMP)
        }
        injector.update(user, update)
        localStore.setRegistered(uid, fingerprint)
        true
    }

    /** Fetches the current FCM token and stores it in device/fcmToken (contract §9). */
    suspend fun syncFcmToken(uid: String) = connection.withConnection {
        val token = localStore.pendingFcmToken() ?: runCatching {
            withTimeoutOrNull(15_000) { FirebaseMessaging.getInstance().token.await() }
        }.onFailure { SafeLog.w("FCM", "token unavailable (${it.javaClass.simpleName})") }.getOrNull()
        if (token.isNullOrEmpty()) return@withConnection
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

    private suspend fun saveFcmToken(uid: String, token: String) = connection.withConnection {
        if (token.length > 4096) return@withConnection
        injector.update(
            Db.user(uid).child(UserPaths.DEVICE),
            mapOf("fcmToken" to token, "fcmTokenUpdatedAt" to ServerValue.TIMESTAMP),
        ) { error ->
                if (error == null) repositoryScope.launch { localStore.setPendingFcmToken(null) }
            }
    }

    /**
     * In-app account deletion (contract §10): removes users/{uid} and commands/{uid}. The caller
     * then deletes the Firebase Auth account.
     */
    suspend fun deleteAccountData(uid: String) = connection.withConnection {
        Db.db.getReference(Db.ROOT).updateChildren(
            mapOf<String, Any?>("users/$uid" to null, "commands/$uid" to null)
        ).awaitOrThrow()
        localStore.clearAccountState()
    }
}
