package com.zero.assistant.data

import kotlin.math.sqrt

internal class AdaptiveThresholdController(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    frameDurationMillis: Long = FRAME_DURATION_MILLIS,
    initialNoiseFloorRms: Float = INITIAL_NOISE_FLOOR_RMS,
) {
    private val capacity = ((windowMillis + frameDurationMillis - 1L) / frameDurationMillis + 1L).toInt()
    private val noiseRms = FloatArray(capacity)
    private val timestamps = LongArray(capacity)
    private var oldestIndex = 0
    private var sampleCount = 0
    private var sumSquares = 0.0
    private val initialFloor = initialNoiseFloorRms

    init {
        require(windowMillis > 0L && frameDurationMillis > 0L) { "Noise-floor window and frame duration must be positive." }
        require(initialNoiseFloorRms.isFinite() && initialNoiseFloorRms >= 0f) {
            "Initial ambient noise floor must be finite and non-negative."
        }
    }

    val noiseFloorRms: Float
        get() = if (sampleCount == 0) initialFloor else sqrt(sumSquares / sampleCount).toFloat()

    fun observe(
        inputRms: Float,
        speechProbability: Float,
        speechThreshold: Float,
        nowMillis: Long,
    ) {
        require(inputRms.isFinite() && speechProbability.isFinite() && speechThreshold.isFinite()) {
            "Audio RMS and speech confidence must be finite."
        }
        require(speechProbability in 0f..1f) { "Speech confidence must be between zero and one." }
        require(speechThreshold in 0f..1f) { "Speech threshold must be between zero and one." }
        expireOldSamples(nowMillis)
        if (speechProbability >= speechThreshold) return

        val rms = inputRms.coerceIn(0f, 1f)
        if (sampleCount == capacity) removeOldest()
        val insertionIndex = (oldestIndex + sampleCount) % capacity
        noiseRms[insertionIndex] = rms
        timestamps[insertionIndex] = nowMillis
        sumSquares += rms.toDouble() * rms
        sampleCount += 1
    }

    fun effectiveSpeechThreshold(baseThreshold: Float): Float {
        require(baseThreshold.isFinite() && baseThreshold in 0f..1f) {
            "Base speech threshold must be between zero and one."
        }
        val floor = noiseFloorRms
        val quietBoost = ((QUIET_REFERENCE_RMS - floor) / QUIET_REFERENCE_RMS)
            .coerceIn(0f, 1f) * MAX_QUIET_THRESHOLD_REDUCTION
        val noisePenalty = ((floor - NOISY_REFERENCE_RMS) / (LOUD_NOISE_RMS - NOISY_REFERENCE_RMS))
            .coerceIn(0f, 1f) * MAX_NOISE_THRESHOLD_INCREASE
        return (baseThreshold - quietBoost + noisePenalty).coerceIn(MIN_THRESHOLD, MAX_THRESHOLD)
    }

    fun reset() {
        noiseRms.fill(0f)
        timestamps.fill(0L)
        oldestIndex = 0
        sampleCount = 0
        sumSquares = 0.0
    }

    private fun expireOldSamples(nowMillis: Long) {
        while (sampleCount > 0 && nowMillis - timestamps[oldestIndex] >= windowMillis) {
            removeOldest()
        }
    }

    private fun removeOldest() {
        val rms = noiseRms[oldestIndex]
        sumSquares = (sumSquares - rms.toDouble() * rms).coerceAtLeast(0.0)
        noiseRms[oldestIndex] = 0f
        timestamps[oldestIndex] = 0L
        oldestIndex = (oldestIndex + 1) % capacity
        sampleCount -= 1
    }

    companion object {
        const val DEFAULT_WINDOW_MILLIS = 5_000L
        const val FRAME_DURATION_MILLIS = 32L
        const val INITIAL_NOISE_FLOOR_RMS = 0.012f
        const val QUIET_REFERENCE_RMS = 0.025f
        const val NOISY_REFERENCE_RMS = 0.035f
        const val LOUD_NOISE_RMS = 0.16f
        const val MAX_QUIET_THRESHOLD_REDUCTION = 0.06f
        const val MAX_NOISE_THRESHOLD_INCREASE = 0.15f
        const val MIN_THRESHOLD = 0.12f
        const val MAX_THRESHOLD = 0.85f
    }
}
