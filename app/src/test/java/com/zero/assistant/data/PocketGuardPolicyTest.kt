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

    @Test
    fun smartSleepRespondsToPocketOrFaceDownOnlyWhenEnabled() {
        assertTrue(PocketGuardPolicy.sleepCondition(enabled = true, isInPocket = true, isFaceDown = false))
        assertTrue(PocketGuardPolicy.sleepCondition(enabled = true, isInPocket = false, isFaceDown = true))
        assertFalse(PocketGuardPolicy.sleepCondition(enabled = true, isInPocket = false, isFaceDown = false))
        assertFalse(PocketGuardPolicy.sleepCondition(enabled = false, isInPocket = true, isFaceDown = true))
    }

    @Test
    fun smartSleepDebouncesEntryAndResumesImmediatelyOnExit() {
        val debouncer = PocketSleepDebouncer(debounceMillis = 3_000L)
        assertFalse(debouncer.update(condition = true, nowMillis = 1_000L))
        assertFalse(debouncer.update(condition = true, nowMillis = 3_999L))
        assertTrue(debouncer.update(condition = true, nowMillis = 4_000L))
        assertTrue(debouncer.update(condition = true, nowMillis = 4_500L))
        assertFalse(debouncer.update(condition = false, nowMillis = 4_501L))
        assertFalse(debouncer.update(condition = true, nowMillis = 5_000L))
    }

    @Test
    fun turningSaverOffCancelsPendingSleep() {
        val debouncer = PocketSleepDebouncer(debounceMillis = 3_000L)
        assertFalse(debouncer.update(condition = true, nowMillis = 0L))
        assertFalse(debouncer.update(condition = false, nowMillis = 2_999L))
        assertFalse(debouncer.update(condition = true, nowMillis = 3_000L))
    }
}
