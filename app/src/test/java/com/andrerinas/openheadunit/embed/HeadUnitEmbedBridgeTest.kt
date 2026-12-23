package com.andrerinas.openheadunit.embed

import com.andrerinas.openheadunit.contract.SessionStateIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class HeadUnitEmbedBridgeTest {

    @Test
    fun `initial state has no attached surface`() {
        assertFalse(HeadUnitEmbedBridge.hasAttachedSurface)
    }

    @Test
    fun `notifySessionState updates currentSessionState`() {
        HeadUnitEmbedBridge.notifySessionState(SessionStateIntent.STATE_PROJECTING, "wifi")
        assertEquals(SessionStateIntent.STATE_PROJECTING, HeadUnitEmbedBridge.currentSessionState())

        HeadUnitEmbedBridge.notifySessionState(SessionStateIntent.STATE_DISCONNECTED, "unknown")
        assertEquals(SessionStateIntent.STATE_DISCONNECTED, HeadUnitEmbedBridge.currentSessionState())
    }
}
