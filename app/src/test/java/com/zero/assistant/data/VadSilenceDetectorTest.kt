package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VadSilenceDetectorTest {
    @Test
    fun keepsSpeechOpenForEndpointGraceThenClosesAfter450Milliseconds() {
        val detector = VadSilenceDetector(speechThreshold = 0.5f)

        assertTrue(detector.update(0.8f, 1_000L))
        assertTrue(detector.update(0.1f, 1_449L))
        assertFalse(detector.update(0.1f, 1_451L))
    }

    @Test
    fun speechResetsTheSilenceEndpoint() {
        val detector = VadSilenceDetector(speechThreshold = 0.5f)

        assertTrue(detector.update(0.8f, 1_000L))
        assertTrue(detector.update(0.8f, 1_400L))
        assertTrue(detector.update(0.1f, 1_849L))
        assertFalse(detector.update(0.1f, 1_851L))
    }
}
