package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordConfidenceFilterTest {
    @Test
    fun confirmsTwoOfThreeFramesAfterEmaSmoothing() {
        val filter = WakeWordConfidenceFilter()

        assertFalse(filter.update(score = 0.8f, threshold = 0.6f))
        assertFalse(filter.update(score = 0.1f, threshold = 0.6f))
        assertTrue(filter.update(score = 0.9f, threshold = 0.6f))
    }

    @Test
    fun rejectsRapidRepeatTriggersForTheCooldownWindow() {
        val filter = WakeWordConfidenceFilter()

        assertTrue(filter.acceptTrigger(1_000L))
        assertFalse(filter.acceptTrigger(2_199L))
        assertTrue(filter.acceptTrigger(2_200L))
    }

    @Test
    fun evidenceResetRequiresFreshConfirmationFrames() {
        val filter = WakeWordConfidenceFilter()
        filter.update(score = 0.9f, threshold = 0.5f)
        filter.resetEvidence()

        assertFalse(filter.update(score = 0.9f, threshold = 0.5f))
    }
}
