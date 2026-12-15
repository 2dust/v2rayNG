package com.v2ray.ang.shizuku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TetheringSyncIntentTest {
    @Test
    fun savedCommandsKeepTheirModeAndStayPendingUntilReconciled() {
        val token = TetheringMode.HOTSPOT.sessionToken("session")
        val starting = checkNotNull(TetheringSyncIntent.fromStored(TetheringSyncIntent.starting(token)))
        val enabled = checkNotNull(TetheringSyncIntent.fromStored(token))
        val stopping = checkNotNull(TetheringSyncIntent.fromStored(starting.stopping()))

        for (intent in listOf(starting, enabled, stopping)) {
            assertEquals(token, intent.token)
            assertEquals(TetheringMode.HOTSPOT, TetheringMode.fromSessionToken(intent.token))
        }
        val legacy = checkNotNull(TetheringSyncIntent.fromStored("cfa07270-3255-40ed-bd60-39e9b017249a"))
        assertFalse(legacy.isPending)
        assertEquals(TetheringMode.USB, TetheringMode.fromSessionToken(legacy.token))
        assertTrue(starting.isPending)
        assertFalse(starting.isStopping)
        assertFalse(enabled.isPending)
        assertTrue(stopping.isPending)
        assertTrue(stopping.isStopping)
    }

    @Test
    fun aLateHotspotRollbackCannotClearAnotherSession() {
        val enabled = checkNotNull(TetheringSyncIntent.fromStored("session"))
        assertNull(enabled.afterHotspotRollback("old-session", stopped = true))
        assertEquals("", enabled.afterHotspotRollback("session", stopped = true))
        assertEquals(enabled.stopping(), enabled.afterHotspotRollback("session", stopped = false))
    }
}
