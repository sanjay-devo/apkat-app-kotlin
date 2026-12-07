package com.apkat.app.data.firebase

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** serverNow = System.currentTimeMillis() + offset from .info/serverTimeOffset (contract §8). */
object ServerClock {
    private val offset = AtomicLong(0)
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        Db.serverTimeOffset.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                offset.set((snapshot.value as? Number)?.toLong() ?: 0L)
            }

            override fun onCancelled(error: DatabaseError) {
                started.set(false)
            }
        })
    }

    fun now(): Long = System.currentTimeMillis() + offset.get()

    val offsetMillis: Long get() = offset.get()
}
