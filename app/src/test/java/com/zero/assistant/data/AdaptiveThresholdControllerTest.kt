package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveThresholdControllerTest {
    @Test
    fun lowersThresholdInQuietRoomsAndRaisesItInLoudNoise() {
        val quiet = AdaptiveThresholdController()
        quiet.observe(inputRms = 0.004f, speechProbability = 0.01f, speechThreshold = 0.35f, nowMillis = 0L)
        val quietThreshold = quiet.effectiveSpeechThreshold(0.35f)

        val noisy = AdaptiveThresholdController()
        repeat(5) { index ->
            noisy.observe(inputRms = 0.12f, speechProbability = 0.01f, speechThreshold = 0.35f, nowMillis = index * 32L)
        }
        val noisyThreshold = noisy.effectiveSpeechThreshold(0.35f)

        assertTrue(quietThreshold < 0.35f)
        assertTrue(noisyThreshold > 0.35f)
        assertTrue(noisy.noiseFloorRms > quiet.noiseFloorRms)
    }

    @Test
    fun dropsNoiseSamplesOutsideTheFiveSecondWindow() {
        val controller = AdaptiveThresholdController(windowMillis = 1_000L, frameDurationMillis = 32L)
        controller.observe(inputRms = 0.2f, speechProbability = 0f, speechThreshold = 0.35f, nowMillis = 0L)
        assertEquals(0.2f, controller.noiseFloorRms, 0.0001f)

        controller.observe(inputRms = 0f, speechProbability = 1f, speechThreshold = 0.35f, nowMillis = 1_000L)

        assertEquals(AdaptiveThresholdController.INITIAL_NOISE_FLOOR_RMS, controller.noiseFloorRms, 0.0001f)
    }
}
