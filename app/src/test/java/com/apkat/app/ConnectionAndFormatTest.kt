package com.apkat.app

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.utils.Formatters
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ConnectionAndFormatTest {

    private class Radio {
        var online = 0
        var offline = 0
        fun manager() = ConnectionManager(goOnline = { online++ }, goOffline = { offline++ })
    }

    @Test
    fun backgroundJobKeepsConnectionUntilItEnds() = runBlocking {
        val r = Radio()
        val cm = r.manager()
        cm.onForeground()
        cm.withConnection {
            cm.onBackground()
            assertEquals("must not go offline while a job holds the connection", 0, r.offline)
            assertEquals(1, cm.activeHolders)
        }
        assertEquals(1, r.offline)
        assertEquals(0, cm.activeHolders)
    }

    @Test
    fun failedBlockStillReleasesConnection() {
        val r = Radio()
        val cm = r.manager()
        runCatching { runBlocking { cm.withConnection { error("boom") } } }
        assertEquals(0, cm.activeHolders)
        assertEquals(1, r.offline)
    }

    @Test
    fun foregroundNeverGoesOfflineWhenJobEnds() = runBlocking {
        val r = Radio()
        val cm = r.manager()
        cm.onForeground()
        cm.withConnection { }
        assertEquals(0, r.offline)
    }

    @Test
    fun relativeTimeHandlesClockSkewAndJustNow() {
        val now = 1_700_000_000_000L
        assertEquals("Just now", Formatters.relative(now - 30_000, now))
        assertEquals("Just now", Formatters.relative(now + 60_000, now)) // server clock slightly ahead
        assertEquals("abhi", Formatters.relative(now, now, justNow = "abhi"))
        assertNotEquals("Just now", Formatters.relative(now + Formatters.CLOCK_SKEW_MS + 60_000, now))
        assertEquals("—", Formatters.relative(null, now))
        assertEquals("—", Formatters.relative(0, now))
    }
}
