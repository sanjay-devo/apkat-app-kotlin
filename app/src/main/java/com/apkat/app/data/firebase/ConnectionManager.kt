package com.apkat.app.data.firebase

import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the Realtime Database socket open only while the app is in the foreground, or while a
 * short background job (WorkManager sync, an FCM message) needs it. No persistent connection
 * is held in the background.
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
