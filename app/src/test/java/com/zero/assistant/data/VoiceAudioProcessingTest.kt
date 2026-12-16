package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAudioProcessingTest {
    @Test
    fun softSpeechExtendsVadEnvelopeWhileNormalCommandsUseFastEndpoint() {
        val detector = VadSilenceDetector(speechThreshold = 0.5f)

        assertTrue(detector.update(0.4f, 1_000L, inputRms = 0.02f))
        assertTrue(detector.update(0f, 1_400L, inputRms = 0f))
        assertTrue(detector.update(0.8f, 2_000L))
        assertFalse(detector.update(0f, 2_321L))
    }
}
