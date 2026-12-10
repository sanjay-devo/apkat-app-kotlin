package com.apkat.app.data.firebase

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionManagerTest {

    @Test
    fun backgroundServiceLeasePreventsRealtimeDatabaseDisconnect() = runBlocking {
        val events = mutableListOf<String>()
        val manager = ConnectionManager(
            goOnline = { events += "online" },
            goOffline = { events += "offline" },
        )

        manager.onForeground()
        manager.withConnection {
            manager.onBackground()

            assertFalse(manager.isForeground)
            assertEquals(1, manager.activeHolders)
            assertEquals(listOf("online", "online"), events)
        }

        assertEquals(0, manager.activeHolders)
        assertEquals(listOf("online", "online", "offline"), events)
    }

    @Test
    fun foregroundTransitionKeepsConnectionOnlineAfterLeaseRelease() = runBlocking {
        val events = mutableListOf<String>()
        val manager = ConnectionManager(
            goOnline = { events += "online" },
            goOffline = { events += "offline" },
        )

        manager.onBackground()
        manager.withConnection {
            assertTrue(manager.activeHolders > 0)
            manager.onForeground()
        }

        assertTrue(manager.isForeground)
        assertEquals(listOf("offline", "online", "online"), events)
    }
}
