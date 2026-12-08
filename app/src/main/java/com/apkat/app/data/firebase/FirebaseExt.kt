package com.apkat.app.data.firebase

import com.apkat.app.utils.AppError
import com.google.android.gms.tasks.Task
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Realtime Database writes wait for server acknowledgement while offline or on a weak mobile
 * connection. Disk persistence is enabled in Db before any reference is created, so timing out
 * this wait does not discard the queued write; Firebase replays it after reconnecting.
 */
const val DEFAULT_DB_TIMEOUT_MS = 30_000L

private class Box<T>(val value: T)

/**
 * Awaits a Firebase task with a bounded UI wait. A timeout is deliberately not treated as a
 * cancelled/rejected database write: Realtime Database may still have it queued locally. Callers
 * must not blindly repeat non-idempotent writes; observe/reload the server state before retrying.
 */
suspend fun <T> Task<T>.awaitOrThrow(timeoutMs: Long = DEFAULT_DB_TIMEOUT_MS): T {
    val boxed = try {
        withTimeoutOrNull(timeoutMs) { Box(await()) }
    } catch (e: CancellationException) {
        // The caller was cancelled (screen closed, worker stopped): never turn that into an error.
        throw e
    } catch (e: Exception) {
        throw AppError.from(e)
    }
    return boxed?.value ?: throw AppError.Timeout()
}

/** Listens to a query as a Flow. Cancelling the collector removes the listener. */
fun Query.valueFlow(): Flow<DataSnapshot> = callbackFlow {
    val listener = object : ValueEventListener {
        override fun onDataChange(snapshot: DataSnapshot) {
            trySend(snapshot)
        }

        override fun onCancelled(error: DatabaseError) {
            close(AppError.from(error.toException()))
        }
    }
    addValueEventListener(listener)
    awaitClose { removeEventListener(listener) }
}

fun DataSnapshot.str(key: String): String? = child(key).value as? String
fun DataSnapshot.long(key: String): Long? = (child(key).value as? Number)?.toLong()
fun DataSnapshot.int(key: String): Int? = (child(key).value as? Number)?.toInt()
fun DataSnapshot.bool(key: String): Boolean? = child(key).value as? Boolean
