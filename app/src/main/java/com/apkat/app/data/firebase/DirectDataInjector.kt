package com.apkat.app.data.firebase

import com.apkat.app.utils.AppError
import com.google.android.gms.tasks.Task
import com.google.firebase.database.DatabaseReference

/**
 * Single fire-and-forget gateway for ordinary Realtime Database data writes.
 *
 * RTDB applies writes optimistically to its local cache. With Db disk persistence enabled,
 * queued writes survive process death and are replayed when connectivity returns. This class
 * never suspends for a server acknowledgement; callbacks are diagnostic only.
 *
 * Security rules remain authoritative. A queued/local write is NOT proof that the server accepted it.
 */
class DirectDataInjector(private val connection: ConnectionManager) {
    fun set(ref: DatabaseReference, value: Any?, onComplete: (AppError?) -> Unit = {}) {
        enqueue(ref.setValue(value), onComplete)
    }

    fun update(ref: DatabaseReference, values: Map<String, Any?>, onComplete: (AppError?) -> Unit = {}) {
        enqueue(ref.updateChildren(values), onComplete)
    }

    fun remove(ref: DatabaseReference, onComplete: (AppError?) -> Unit = {}) {
        enqueue(ref.removeValue(), onComplete)
    }

    fun updateRoot(values: Map<String, Any?>, onComplete: (AppError?) -> Unit = {}) {
        enqueue(Db.db.reference.updateChildren(values), onComplete)
    }

    private fun enqueue(task: Task<Void>, onComplete: (AppError?) -> Unit) {
        connection.trackWrite(task, onComplete)
    }
}
