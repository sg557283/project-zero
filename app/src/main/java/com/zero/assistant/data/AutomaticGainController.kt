package com.zero.assistant.data

import kotlin.math.sqrt
import kotlin.math.tanh

internal class AutomaticGainController {
    private var gain = 1f

    fun process(input: ShortArray, output: FloatArray): Float {
        require(output.size >= input.size) { "Output buffer must fit the PCM frame." }
        if (input.isEmpty()) return 0f

        var energy = 0.0
        input.forEach { sample ->
            val normalized = sample / PCM_SCALE
            energy += normalized * normalized
        }
        val rms = sqrt(energy / input.size).toFloat()
        val targetGain = targetGain(rms)
        val smoothing = if (targetGain < gain) FAST_ATTACK else SLOW_RELEASE
        gain += (targetGain - gain) * smoothing

        for (index in input.indices) {
            val sample = input[index] / PCM_SCALE
            val gated = if (kotlin.math.abs(sample) < NOISE_GATE) 0f else sample
            output[index] = tanh((gated * gain).toDouble()).toFloat()
        }
        return rms
    }

    private fun targetGain(rms: Float): Float = when {
        rms < NOISE_FLOOR_RMS -> 1f
        rms < WHISPER_RMS -> {
            val normalized = ((rms - NOISE_FLOOR_RMS) / (WHISPER_RMS - NOISE_FLOOR_RMS)).coerceIn(0f, 1f)
            val knee = normalized * normalized * (3f - 2f * normalized)
            val whisperLift = (MAX_WHISPER_GAIN - NOMINAL_GAIN) * 4f * normalized * (1f - normalized)
            (1f + (NOMINAL_GAIN - 1f) * knee + whisperLift).coerceAtMost(MAX_WHISPER_GAIN)
        }
        rms <= LOUD_RMS -> NOMINAL_GAIN
        else -> {
            val compression = (rms - LOUD_RMS) / (1f - LOUD_RMS)
            val knee = compression * compression * (3f - 2f * compression)
            val compressedTarget = (LOUD_TARGET_RMS / rms).coerceAtMost(1f)
            NOMINAL_GAIN + (compressedTarget - NOMINAL_GAIN) * knee
        }
    }

    private companion object {
        const val PCM_SCALE = 32_768f
        const val NOISE_GATE = 0.0025f
        const val NOISE_FLOOR_RMS = 0.008f
        const val WHISPER_RMS = 0.05f
        const val LOUD_RMS = 0.75f
        const val LOUD_TARGET_RMS = 0.66f
        const val NOMINAL_GAIN = 1.6f
        const val MAX_WHISPER_GAIN = 4f
        const val FAST_ATTACK = 0.72f
        const val SLOW_RELEASE = 0.55f
    }
}
