package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VadSilenceDetectorTest {
    @Test
    fun keepsSpeechOpenForEndpointGraceThenClosesAfter320Milliseconds() {
        val detector = VadSilenceDetector(speechThreshold = 0.5f)

        assertTrue(detector.update(0.8f, 1_000L))
        assertTrue(detector.update(0.1f, 1_319L))
        assertFalse(detector.update(0.1f, 1_321L))
    }

    @Test
    fun speechResetsTheSilenceEndpoint() {
        val detector = VadSilenceDetector(speechThreshold = 0.5f)

        assertTrue(detector.update(0.8f, 1_000L))
        assertTrue(detector.update(0.8f, 1_300L))
        assertTrue(detector.update(0.1f, 1_619L))
        assertFalse(detector.update(0.1f, 1_621L))
    }
}
