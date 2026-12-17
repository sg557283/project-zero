package com.zero.assistant.data

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeuralVoiceGatekeeperTest {
    @Test
    fun bandpassRejectsRumbleAndHissWhilePassingSpeechBand() {
        assertTrue(amplitudeRatio(frequencyHz = 50) < 0.4f)
        assertTrue(amplitudeRatio(frequencyHz = 1_000) > 0.8f)
        assertTrue(amplitudeRatio(frequencyHz = 6_000) < 0.2f)
    }

    @Test
    fun keepsSpeechFramesForSixHundredMillisecondHangover() {
        val gate = SpeechHangoverGate()

        assertFalse(gate.update(probability = 0f, threshold = 0.35f, nowMillis = Long.MIN_VALUE))
        assertTrue(gate.update(probability = 0.7f, threshold = 0.35f, nowMillis = 1_000L))
        assertTrue(gate.update(probability = 0f, threshold = 0.35f, nowMillis = 1_600L))
        assertFalse(gate.update(probability = 0f, threshold = 0.35f, nowMillis = 1_601L))
    }

    private fun amplitudeRatio(frequencyHz: Int): Float {
        val frameSize = 8_192
        val input = FloatArray(frameSize) { index ->
            (0.3 * sin(2.0 * PI * frequencyHz * index / NeuralVoiceGatekeeper.SAMPLE_RATE_HZ)).toFloat()
        }
        val output = FloatArray(frameSize)
        HumanSpeechBandpassFilter(NeuralVoiceGatekeeper.SAMPLE_RATE_HZ).process(input, output)
        var inputEnergy = 0.0
        var outputEnergy = 0.0
        for (index in frameSize / 2 until frameSize) {
            inputEnergy += input[index] * input[index]
            outputEnergy += output[index] * output[index]
        }
        return sqrt(outputEnergy / inputEnergy).toFloat()
    }
}
