package com.apkat.app.data.firebase

import com.apkat.app.utils.AppError
import com.google.android.gms.tasks.Task
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the Realtime Database socket open while the app is foregrounded or while an
 * acknowledged operation is still in flight. Backgrounding must never cut off an active write.
 */
class ConnectionManager {
    @Volatile
    var isForeground: Boolean = false
        private set

    private val backgroundUsers = AtomicInteger(0)

    fun onForeground() {
        isForeground = true
        Db.db.goOnline()
    }

    fun onBackground() {
        isForeground = false
        if (backgroundUsers.get() == 0) Db.db.goOffline()
    }

    /**
     * Tracks a fire-and-forget Realtime Database write. Firebase applies it optimistically to its
     * local cache and queues it durably (disk persistence is enabled in Db); this lease keeps the
     * socket online until the server acknowledges or rejects the operation.
     */
    fun trackWrite(task: Task<*>, onComplete: (AppError?) -> Unit = {}) {
        backgroundUsers.incrementAndGet()
        Db.db.goOnline()
        task.addOnCompleteListener { completed ->
            val error = if (completed.isSuccessful) null else
                AppError.from(completed.exception ?: IllegalStateException("Firebase write failed"))
            try {
                onComplete(error)
            } finally {
                if (backgroundUsers.decrementAndGet() == 0 && !isForeground) {
                    Db.db.goOffline()
                }
            }
        }
    }

    /** Keeps the socket online for a bounded background operation such as WorkManager sync. */
    suspend fun <T> withConnection(block: suspend () -> T): T {
        backgroundUsers.incrementAndGet()
        Db.db.goOnline()
        try {
            return block()
        } finally {
            if (backgroundUsers.decrementAndGet() == 0 && !isForeground) Db.db.goOffline()
        }
    }
}
