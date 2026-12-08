package com.apkat.app.data.firebase

import com.apkat.app.utils.AppError
import com.google.android.gms.tasks.Task
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the Realtime Database socket open while the app is foregrounded or while an
 * acknowledged operation is still in flight. Backgrounding must never cut off an active write.
 *
 * The user count and the goOnline/goOffline call are changed together under one lock, so a
 * background job starting on another thread can never be cut off by a concurrent onBackground().
 */
class ConnectionManager(
    private val writeLeaseMs: Long = WRITE_LEASE_MS,
    private val goOnline: () -> Unit = { Db.db.goOnline() },
    private val goOffline: () -> Unit = { Db.db.goOffline() },
) {
    private val lock = Any()

    @Volatile
    var isForeground: Boolean = false
        private set

    private var backgroundUsers = 0
    private var locationSharingActive = false

    /** Keeps RTDB connected while the user-consented location foreground service is active. */
    fun setLocationSharingActive(active: Boolean) = synchronized(lock) {
        locationSharingActive = active
        if (active) goOnline() else if (!isForeground && backgroundUsers == 0) goOffline()
    }

    private val scheduler: ScheduledExecutorService by lazy {
        Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "apkat-write-lease").apply { isDaemon = true } }
    }

    /** Current number of in-flight background holders (for tests). */
    val activeHolders: Int get() = synchronized(lock) { backgroundUsers }

    fun onForeground() = synchronized(lock) {
        isForeground = true
        goOnline()
    }

    fun onBackground() = synchronized(lock) {
        isForeground = false
        if (backgroundUsers == 0 && !locationSharingActive) goOffline()
    }

    private fun acquire() = synchronized(lock) {
        backgroundUsers++
        goOnline()
    }

    private fun release() = synchronized(lock) {
        if (backgroundUsers > 0) backgroundUsers--
        if (backgroundUsers == 0 && !isForeground && !locationSharingActive) goOffline()
    }

    /**
     * Tracks a fire-and-forget Realtime Database write. Firebase applies it optimistically to its
     * local cache and queues it durably (disk persistence is enabled in Db); this lease keeps the
     * socket online until the server acknowledges or rejects the operation, but never longer than
     * [writeLeaseMs] in the background, so an unreachable server cannot keep the radio on forever.
     * The queued write itself is kept by Firebase and replayed on the next connection.
     */
    fun trackWrite(task: Task<*>, onComplete: (AppError?) -> Unit = {}) {
        val released = AtomicBoolean(false)
        val releaseOnce = { if (released.compareAndSet(false, true)) release() }
        acquire()
        val timeout = scheduler.schedule({ releaseOnce() }, writeLeaseMs, TimeUnit.MILLISECONDS)
        task.addOnCompleteListener { completed ->
            timeout.cancel(false)
            val error = if (completed.isSuccessful) null else
                AppError.from(completed.exception ?: IllegalStateException("Firebase write failed"))
            try {
                onComplete(error)
            } finally {
                releaseOnce()
            }
        }
    }

    /** Keeps the socket online for a bounded background operation such as WorkManager sync. */
    suspend fun <T> withConnection(block: suspend () -> T): T {
        acquire()
        try {
            return block()
        } finally {
            release()
        }
    }

    companion object {
        /** Longest time a queued write may hold the connection open while the app is in the background. */
        const val WRITE_LEASE_MS = 120_000L
    }
}
