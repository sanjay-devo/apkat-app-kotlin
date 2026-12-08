package com.apkat.app.data.firebase

import com.apkat.app.BuildConfig
import com.apkat.app.domain.models.Contract
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase

/**
 * Database entry points, exactly as docs/ANDROID_INTEGRATION.md §0 defines them.
 * The app writes only under users/{auth.uid} and status fields under commands/{auth.uid}.
 */
object Db {
    const val ROOT = Contract.ROOT
    const val URL = BuildConfig.RTDB_URL

    /**
     * Enable disk persistence before creating any DatabaseReference. Pending writes then survive
     * process death and are replayed when the Realtime Database reconnects. This is essential for
     * first-run terms/profile and permission-consent writes on unstable mobile networks.
     */
    val db: FirebaseDatabase by lazy {
        FirebaseDatabase.getInstance(URL).apply {
            setPersistenceEnabled(true)
        }
    }

    fun user(uid: String): DatabaseReference = db.getReference("$ROOT/users/$uid")
    fun commands(uid: String): DatabaseReference = db.getReference("$ROOT/commands/$uid")
    val registry: DatabaseReference get() = db.getReference("$ROOT/permissionRegistry")
    val publicSettings: DatabaseReference get() = db.getReference("$ROOT/systemSettings/public")
    val connected: DatabaseReference get() = db.getReference(".info/connected")
    val serverTimeOffset: DatabaseReference get() = db.getReference(".info/serverTimeOffset")
}

/** Child keys under users/{uid}, mirroring DATABASE.md. */
object UserPaths {
    const val PROFILE = "profile"
    const val DEVICE = "device"
    const val PRESENCE = "presence"
    const val CONSENT = "consent"
    const val PERMISSIONS = "permissions"
    const val TELEMETRY = "telemetry"
    const val HISTORY = "history"
}
