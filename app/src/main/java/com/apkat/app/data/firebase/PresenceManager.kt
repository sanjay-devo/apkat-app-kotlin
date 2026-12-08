package com.apkat.app.data.firebase

import com.apkat.app.utils.SafeLog
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Presence with onDisconnect (contract §3). Active only while the app is in the foreground. */
class PresenceManager(private val scope: CoroutineScope) {
    private var listener: ValueEventListener? = null
    private var uid: String? = null
    private var heartbeat: Job? = null

    @Synchronized
    fun start(uid: String) {
        if (this.uid == uid && listener != null) return
        stopListening()
        this.uid = uid
        val presence = Db.user(uid).child(UserPaths.PRESENCE)
        val l = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.getValue(Boolean::class.java) != true) return
                presence.onDisconnect().setValue(mapOf("online" to false, "lastActive" to ServerValue.TIMESTAMP))
                presence.setValue(mapOf("online" to true, "lastActive" to ServerValue.TIMESTAMP))
            }

            override fun onCancelled(error: DatabaseError) {
                SafeLog.w("Presence", "connected listener cancelled: ${error.code}")
            }
        }
        Db.connected.addValueEventListener(l)
        listener = l
        // Refresh lastActive at most every few minutes while the app is in use.
        heartbeat = scope.launch {
            while (isActive) {
                delay(HEARTBEAT_MS)
                runCatching {
                    presence.child("lastActive").setValue(ServerValue.TIMESTAMP).awaitOrThrow()
                }
            }
        }
    }

    /** Stops listening and marks the user offline. Used on background, session reset and account deletion. */
    suspend fun goOffline(uid: String) {
        stopListening()
        runCatching {
            Db.user(uid).child(UserPaths.PRESENCE)
                .setValue(mapOf("online" to false, "lastActive" to ServerValue.TIMESTAMP))
                .awaitOrThrow(5_000)
        }
    }

    /** Cancels the queued onDisconnect write, so account deletion cannot recreate the node. */
    suspend fun cancelOnDisconnect(uid: String) {
        stopListening()
        runCatching { Db.user(uid).child(UserPaths.PRESENCE).onDisconnect().cancel().awaitOrThrow(5_000) }
    }

    @Synchronized
    private fun stopListening() {
        listener?.let { Db.connected.removeEventListener(it) }
        listener = null
        heartbeat?.cancel()
        heartbeat = null
        uid = null
    }

    private companion object {
        const val HEARTBEAT_MS = 5 * 60 * 1000L
    }
}
