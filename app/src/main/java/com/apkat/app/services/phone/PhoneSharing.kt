package com.apkat.app.services.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.apkat.app.ApkatApp
import com.apkat.app.data.firebase.Db
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue
import java.util.concurrent.TimeUnit

/**
 * Phone (SIM) info sharing, built the same way as contacts sharing:
 *
 * - The user reads the consent dialog for the Phone permission and taps "I agree and send".
 *   Consent is kept locally (SharedPreferences) and the app runs on it.
 * - On Send, the consent and the phone info are written directly to `users/{uid}/phoneInfo`:
 *   each active SIM's slot, carrier, SIM name, country and phone number (when Android allows
 *   the app to read it), plus the network operator and phone type.
 * - A periodic WorkManager job (every 15 minutes), every return to the foreground and every
 *   background sync re-write it, so a SIM change reaches the database.
 * - It stops and deletes the uploaded info on Withdraw, Turn off, sign-out or account deletion.
 *
 * READ_PHONE_STATE (and READ_PHONE_NUMBERS on Android 8+) are runtime permissions only the
 * device user can allow. Without them nothing is read; the number is left out if not allowed.
 * IMEI, serial numbers, call logs and SMS are never read.
 */
object PhoneSharing {
    private const val TAG = "PhoneSharing"
    private const val PREFS = "apkat_phone_consent"
    private const val KEY_UID = "uid"
    private const val KEY_GIVEN_AT = "givenAt"
    const val PERIODIC_WORK = "apkat_phone_periodic"
    const val ONE_TIME_WORK = "apkat_phone_now"
    const val PERMISSION_ID = "phone"
    private const val INTERVAL_MINUTES = 15L
    private const val MAX_SIMS = 8

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Keep background Firebase writes connected until acknowledged or their bounded lease expires. */
    private fun trackWrite(context: Context, task: Task<*>) {
        ApkatApp.containerOrNull(context)?.connection?.trackWrite(task)
    }

    fun hasLocalConsent(context: Context, uid: String): Boolean =
        prefs(context).getString(KEY_UID, null) == uid

    fun localConsentGivenAt(context: Context): Long = prefs(context).getLong(KEY_GIVEN_AT, 0L)

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isPhoneGranted(context: Context): Boolean = granted(context, Manifest.permission.READ_PHONE_STATE)

    /**
     * SubscriptionInfo number access is separately permission-gated on Android 8+.
     * READ_PHONE_STATE alone is not sufficient on modern Android releases.
     */
    fun isPhoneNumberPermissionGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || granted(context, Manifest.permission.READ_PHONE_NUMBERS)

    /** Every permission required for SIM identity and line-number metadata. */
    fun missingRuntimePermissions(context: Context): List<String> = buildList {
        if (!isPhoneGranted(context)) add(Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= 26 && !isPhoneNumberPermissionGranted(context)) {
            add(Manifest.permission.READ_PHONE_NUMBERS)
        }
    }

    private fun canReadNumbers(context: Context): Boolean =
        missingRuntimePermissions(context).isEmpty()

    /**
     * Fire-and-forget Send: once the user has consented in-app and Android permissions
     * are granted, write consent + current SIM payload directly to Firebase. Do not wait
     * for a Firebase acknowledgement/response before scheduling future refreshes.
     */
    /**
     * Writes consent and SIM metadata directly to Realtime Database without waiting for a
     * Firebase acknowledgement. The user's local consent is already explicit before this call.
     */
    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        val missing = missingRuntimePermissions(context)
        if (missing.isNotEmpty()) {
            onComplete(false, "Allow the required Phone permissions before sending SIM information.")
            return
        }

        val ref = Db.user(uid).child("phoneInfo")
        val phoneStateGranted = isPhoneGranted(context)
        val phoneNumbersGranted = isPhoneNumberPermissionGranted(context)
        if (!phoneStateGranted || !phoneNumbersGranted) {
            onComplete(false, "Android Phone permissions are incomplete. Allow Phone state and Phone numbers, then retry.")
            return
        }

        // Do not show success until both Firebase writes are acknowledged.
        val consentTask = ref.updateChildren(
            mapOf(
                "enabled" to true,
                "consentStatus" to "GIVEN",
                "consentAt" to ServerValue.TIMESTAMP,
                "consentVersion" to "phone-2026-12",
                "purpose" to "automation",
                "phoneGranted" to phoneStateGranted,
                "phoneNumberPermissionGranted" to phoneNumbersGranted,
            )
        )
        trackWrite(context, consentTask)
        consentTask.addOnSuccessListener {
            val uploadTask = upload(context, uid)
            if (uploadTask == null) {
                onComplete(false, "SIM details could not be read. Check Android Phone permissions and retry.")
                return@addOnSuccessListener
            }
            uploadTask.addOnSuccessListener {
                prefs(context).edit()
                    .putString(KEY_UID, uid)
                    .putLong(KEY_GIVEN_AT, System.currentTimeMillis())
                    .apply()
                schedule(context)
                val hasAnyNumber = collect(context)?.get("sims")
                    ?.let { it as? Map<*, *> }
                    ?.values
                    ?.any { (it as? Map<*, *>)?.get("number")?.toString()?.isNotBlank() == true } == true
                val message = if (hasAnyNumber) {
                    "SIM information and the number Android provided were synced to Firebase."
                } else {
                    "SIM details synced to Firebase, but Android/carrier did not expose the SIM mobile number."
                }
                onComplete(true, message)
            }.addOnFailureListener { error ->
                Log.e(TAG, "Phone info upload failed", error)
                onComplete(false, "Firebase could not save SIM information. Check your connection and retry.")
            }
        }.addOnFailureListener { error ->
            Log.e(TAG, "Phone consent write failed", error)
            onComplete(false, "Firebase could not save Phone consent. Please retry.")
        }
    }

    /** Explicit withdrawal (or sign-out): stop refreshes and delete the uploaded phone info. */
    fun stop(context: Context, uid: String?) {
        prefs(context).edit().clear().apply()
        cancel(context)
        if (uid != null) {
            val task = Db.user(uid).child("phoneInfo").updateChildren(
                mapOf(
                    "enabled" to false,
                    "consentStatus" to "WITHDRAWN",
                    "sims" to null,
                    "simCount" to null,
                    "networkOperator" to null,
                    "phoneType" to null,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            )
            trackWrite(context, task)
        }
    }

    /** App came to the foreground: resume scheduling and write fresh info. */
    fun onAppForeground(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!hasLocalConsent(context, uid)) return
        if (missingRuntimePermissions(context).isNotEmpty()) {
            stop(context, uid)
            return
        }
        schedule(context)
        upload(context, uid)
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<PhoneWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<PhoneWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(ONE_TIME_WORK)
    }

    /** Reads SIM / phone info and writes it directly (fire-and-forget) to `users/{uid}/phoneInfo`. */
    fun upload(context: Context, uid: String): Task<Void>? {
        val ref = Db.user(uid).child("phoneInfo")
        if (missingRuntimePermissions(context).isNotEmpty()) {
            Log.w(TAG, "Skipping phone upload because a required runtime permission is missing.")
            return null
        }
        val info = collect(context) ?: return null
        val values = HashMap<String, Any?>(info)
        values["phoneGranted"] = true
        values["phoneNumberPermissionGranted"] = true
        values["updatedAt"] = ServerValue.TIMESTAMP
        val task = ref.updateChildren(values)
        trackWrite(context, task)
        task.addOnFailureListener { Log.e(TAG, "Phone info upload not accepted yet: ${it.message}") }
        return task
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun collect(context: Context): Map<String, Any?>? {
        return try {
            val tm = context.getSystemService(TelephonyManager::class.java) ?: return null
            val sims = LinkedHashMap<String, Any>()
            val readNumbers = canReadNumbers(context)
            if (Build.VERSION.SDK_INT >= 22) {
                val sm = context.getSystemService(SubscriptionManager::class.java)
                val subs = sm?.activeSubscriptionInfoList.orEmpty()
                for (sub in subs.take(MAX_SIMS)) {
                    val sim = LinkedHashMap<String, Any>()
                    sim["slot"] = sub.simSlotIndex
                    sub.carrierName?.toString()?.trim()?.take(128)?.takeIf { it.isNotEmpty() }?.let { sim["carrierName"] = it }
                    sub.displayName?.toString()?.trim()?.take(128)?.takeIf { it.isNotEmpty() }?.let { sim["displayName"] = it }
                    sub.countryIso?.trim()?.take(8)?.takeIf { it.isNotEmpty() }?.let { sim["countryIso"] = it }
                    if (readNumbers) {
                        // Try the modern SubscriptionManager API first, then the
                        // subscription-scoped TelephonyManager fallback. Both remain subject
                        // to Android/carrier policy and may legitimately return an empty value.
                        val number = runCatching {
                            if (Build.VERSION.SDK_INT >= 33) sm!!.getPhoneNumber(sub.subscriptionId)
                            else @Suppress("DEPRECATION") sub.number
                        }.getOrNull()?.trim().orEmpty().ifEmpty {
                            runCatching {
                                @Suppress("DEPRECATION")
                                if (Build.VERSION.SDK_INT >= 24) {
                                    tm.createForSubscriptionId(sub.subscriptionId).line1Number
                                } else {
                                    tm.line1Number
                                }
                            }.getOrNull()?.trim().orEmpty()
                        }
                        if (number.isNotEmpty()) sim["number"] = number.take(32)
                    }
                    sims["s_${sub.simSlotIndex.coerceAtLeast(0)}_${sub.subscriptionId.coerceAtLeast(0)}"] = sim
                }
            }
            if (sims.isEmpty() && tm.simState == TelephonyManager.SIM_STATE_READY) {
                val sim = LinkedHashMap<String, Any>()
                sim["slot"] = 0
                tm.simOperatorName?.trim()?.take(128)?.takeIf { it.isNotEmpty() }?.let { sim["carrierName"] = it }
                tm.simCountryIso?.trim()?.take(8)?.takeIf { it.isNotEmpty() }?.let { sim["countryIso"] = it }
                if (readNumbers) {
                    @Suppress("DEPRECATION")
                    runCatching { tm.line1Number }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                        ?.let { sim["number"] = it.take(32) }
                }
                sims["s_0_0"] = sim
            }
            mapOf(
                "simCount" to sims.size,
                "sims" to sims.ifEmpty { null },
                "networkOperator" to tm.networkOperatorName?.trim()?.take(128)?.takeIf { it.isNotEmpty() },
                "phoneType" to when (tm.phoneType) {
                    TelephonyManager.PHONE_TYPE_GSM -> "GSM"
                    TelephonyManager.PHONE_TYPE_CDMA -> "CDMA"
                    TelephonyManager.PHONE_TYPE_SIP -> "SIP"
                    else -> "NONE"
                },
            )
        } catch (e: Exception) {
            Log.e(TAG, "Reading phone info failed", e)
            null
        }
    }
}
