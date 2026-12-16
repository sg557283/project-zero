package com.zero.assistant.data

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class AutomaticGainControllerTest {
    @Test
    fun quietSpeechIsRaisedButDigitalSilenceIsNot() {
        val controller = AutomaticGainController()
        val quiet = ShortArray(FRAME_SIZE) { if (it % 2 == 0) 900 else -900 }
        val output = FloatArray(FRAME_SIZE)

        val inputRms = controller.process(quiet, output)
        val quietOutputRms = rms(output)

        assertTrue(inputRms < 0.05f)
        assertTrue(quietOutputRms > inputRms)
        assertTrue(quietOutputRms < 0.5f)
        assertTrue(controller.process(ShortArray(FRAME_SIZE), output) == 0f)
        assertTrue(output.all { it == 0f })
    }

    @Test
    fun loudSpeechIsCompressedBelowItsInputLevel() {
        val controller = AutomaticGainController()
        val loud = ShortArray(FRAME_SIZE) { if (it % 2 == 0) 30_000 else -30_000 }
        val output = FloatArray(FRAME_SIZE)

        controller.process(loud, output)

        assertTrue(rms(output) < 0.72f)
    }

    private fun rms(values: FloatArray): Float =
        sqrt(values.sumOf { (it * it).toDouble() } / values.size).toFloat()

    private companion object {
        const val FRAME_SIZE = 512
    }
}
