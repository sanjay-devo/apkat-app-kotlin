package com.apkat.app.data.repository

import android.content.Context
import com.apkat.app.domain.models.ConsentStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The device user's consent choice for every permission, kept on the device.
 *
 * Direct-write model: the choice the user made on this device is the source of truth for the
 * app. It is written straight to the database, but the app never waits for, or depends on, the
 * server's response: a slow, offline or rejecting server can't flip a feature off or revert the
 * choice shown on screen. Keyed by Firebase uid so a different account starts clean.
 */
class LocalConsentStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _consents = MutableStateFlow<Map<String, ConsentStatus>>(emptyMap())
    val consents: StateFlow<Map<String, ConsentStatus>> = _consents.asStateFlow()

    @Volatile
    private var uid: String? = null

    @Synchronized
    fun load(uid: String) {
        this.uid = uid
        _consents.value = snapshot(uid)
    }

    /** The saved choices for [uid], read straight from storage (works from background workers). */
    fun snapshot(uid: String): Map<String, ConsentStatus> {
        val prefix = "$uid/"
        return prefs.all.mapNotNull { (k, v) ->
            if (!k.startsWith(prefix) || v !is String) null
            else ConsentStatus.parse(v)?.let { k.removePrefix(prefix) to it }
        }.toMap()
    }

    @Synchronized
    fun set(uid: String, permissionId: String, consent: ConsentStatus) {
        prefs.edit().putString("$uid/$permissionId", consent.name).apply()
        if (this.uid == uid) _consents.value = _consents.value + (permissionId to consent)
    }

    @Synchronized
    fun clear(uid: String?) {
        val editor = prefs.edit()
        if (uid == null) editor.clear() else prefs.all.keys.filter { it.startsWith("$uid/") }.forEach { editor.remove(it) }
        editor.apply()
        if (uid == null || this.uid == uid) _consents.value = emptyMap()
    }

    fun unload() {
        uid = null
        _consents.value = emptyMap()
    }

    private companion object {
        const val PREFS = "apkat_local_consent"
    }
}
