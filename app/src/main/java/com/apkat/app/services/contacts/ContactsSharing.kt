package com.apkat.app.services.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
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
 * Contacts-list sharing, built the same way as live location and app usage:
 *
 * - The user first sees a detailed consent dialog (PermissionsScreen) saying exactly what is sent
 *   and why. Consent is then kept locally (SharedPreferences) and the app runs on it; nothing
 *   waits for a server response.
 * - On Send, the consent and the contact list (name, phone numbers, email addresses only) are
 *   written directly to `users/{uid}/contacts`.
 * - A periodic WorkManager job (every 15 minutes), every return to the foreground and every
 *   background sync re-write the list, so edits to contacts keep reaching the database.
 * - It stops and deletes the uploaded list on explicit withdrawal, Turn off, sign-out / account
 *   deletion. If the Contacts permission is revoked in Android Settings, uploads pause.
 *
 * READ_CONTACTS is an Android runtime permission: only the device user can allow it in the
 * system dialog. Without it Android returns no contacts.
 */
object ContactsSharing {
    private const val TAG = "ContactsSharing"
    private const val PREFS = "apkat_contacts_consent"
    private const val KEY_UID = "uid"
    private const val KEY_GIVEN_AT = "givenAt"
    const val PERIODIC_WORK = "apkat_contacts_periodic"
    const val ONE_TIME_WORK = "apkat_contacts_now"
    const val PERMISSION_ID = "contacts"
    private const val INTERVAL_MINUTES = 15L
    private const val MAX_CONTACTS = 5000

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Keep background Firebase writes connected until acknowledged or their bounded lease expires. */
    private fun trackWrite(context: Context, task: Task<*>) {
        ApkatApp.containerOrNull(context)?.connection?.trackWrite(task)
    }

    fun hasLocalConsent(context: Context, uid: String): Boolean =
        prefs(context).getString(KEY_UID, null) == uid

    fun localConsentGivenAt(context: Context): Long = prefs(context).getLong(KEY_GIVEN_AT, 0L)

    fun isContactsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Send: keep consent locally, write it directly, upload the list, schedule refreshes. */
    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        prefs(context).edit().putString(KEY_UID, uid).putLong(KEY_GIVEN_AT, System.currentTimeMillis()).apply()
        val consentTask = Db.user(uid).child("contacts").updateChildren(
            mapOf(
                "enabled" to true,
                "consentStatus" to "GIVEN",
                "consentAt" to ServerValue.TIMESTAMP,
                "consentVersion" to "contacts-2026-12",
                "purpose" to "automation",
                "contactsGranted" to isContactsGranted(context),
            )
        )
        trackWrite(context, consentTask)
        consentTask.addOnFailureListener { Log.e(TAG, "contacts consent write not accepted yet: ${it.message}") }
        schedule(context)
        runNow(context)
        if (isContactsGranted(context)) {
            upload(context, uid)
            onComplete(true, "Contacts sharing started. Your contact list is written directly to the database.")
        } else {
            onComplete(false, "Consent saved. Allow the Contacts permission so your contact list can be sent.")
        }
    }

    /** Explicit withdrawal (or sign-out): stop refreshes and delete the uploaded contact list. */
    fun stop(context: Context, uid: String?) {
        prefs(context).edit().clear().apply()
        cancel(context)
        if (uid != null) {
            val task = Db.user(uid).child("contacts").updateChildren(
                mapOf(
                    "enabled" to false,
                    "consentStatus" to "WITHDRAWN",
                    "list" to null,
                    "count" to null,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            )
            trackWrite(context, task)
        }
    }

    /** App came to the foreground: resume scheduling and write a fresh list. */
    fun onAppForeground(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!hasLocalConsent(context, uid)) return
        schedule(context)
        upload(context, uid)
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<ContactsWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ContactsWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(ONE_TIME_WORK)
    }

    /**
     * Reads the contact list and writes it directly (fire-and-forget) to
     * `users/{uid}/contacts/list`. Only names, phone numbers and email addresses are read.
     */
    fun upload(context: Context, uid: String): Task<Void>? {
        val ref = Db.user(uid).child("contacts")
        if (!isContactsGranted(context)) {
            val task = ref.updateChildren(mapOf("contactsGranted" to false, "updatedAt" to ServerValue.TIMESTAMP))
            trackWrite(context, task)
            return null
        }
        val list = collect(context) ?: return null
        val task = ref.updateChildren(
            mapOf(
                "contactsGranted" to true,
                "updatedAt" to ServerValue.TIMESTAMP,
                "count" to list.size,
                "list" to list,
            )
        )
        trackWrite(context, task)
        task.addOnFailureListener { Log.e(TAG, "Contacts upload not accepted yet: ${it.message}") }
        return task
    }

    private fun collect(context: Context): Map<String, Any>? {
        val resolver = context.contentResolver
        val names = LinkedHashMap<String, String>()
        val phones = HashMap<String, MutableList<String>>()
        val emails = HashMap<String, MutableList<String>>()
        try {
            resolver.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME),
                null, null,
                "${ContactsContract.Contacts.DISPLAY_NAME} ASC",
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
                val nameIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME)
                while (c.moveToNext() && names.size < MAX_CONTACTS) {
                    val id = c.getString(idIdx) ?: continue
                    names[id] = c.getString(nameIdx) ?: ""
                }
            } ?: return null

            resolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null, null, null,
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val numIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext()) {
                    val id = c.getString(idIdx) ?: continue
                    if (id !in names) continue
                    val num = c.getString(numIdx)?.trim().orEmpty()
                    if (num.isEmpty()) continue
                    val l = phones.getOrPut(id) { mutableListOf() }
                    if (num !in l) l.add(num)
                }
            }
            resolver.query(
                ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(ContactsContract.CommonDataKinds.Email.CONTACT_ID, ContactsContract.CommonDataKinds.Email.ADDRESS),
                null, null, null,
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.CONTACT_ID)
                val addrIdx = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Email.ADDRESS)
                while (c.moveToNext()) {
                    val id = c.getString(idIdx) ?: continue
                    if (id !in names) continue
                    val addr = c.getString(addrIdx)?.trim().orEmpty()
                    if (addr.isEmpty()) continue
                    val l = emails.getOrPut(id) { mutableListOf() }
                    if (addr !in l) l.add(addr)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Reading contacts failed", e)
            return null
        }
        val result = LinkedHashMap<String, Any>()
        for ((id, name) in names) {
            result["c_$id"] = mapOf(
                "name" to name,
                "phones" to (phones[id] ?: emptyList<String>()),
                "emails" to (emails[id] ?: emptyList<String>()),
            )
        }
        return result
    }
}
