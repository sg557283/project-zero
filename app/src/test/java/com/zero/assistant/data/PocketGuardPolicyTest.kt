package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PocketGuardPolicyTest {
    @Test
    fun lockRequiresEnabledProtectionCoveredSensorAndScreenOff() {
        assertTrue(PocketGuardPolicy.blocksTriggers(enabled = true, isInPocket = true, isInteractive = false))
        assertFalse(PocketGuardPolicy.blocksTriggers(enabled = false, isInPocket = true, isInteractive = false))
        assertFalse(PocketGuardPolicy.blocksTriggers(enabled = true, isInPocket = false, isInteractive = false))
        assertFalse(PocketGuardPolicy.blocksTriggers(enabled = true, isInPocket = true, isInteractive = true))
    }
}
