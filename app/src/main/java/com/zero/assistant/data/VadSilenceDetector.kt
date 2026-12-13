package com.zero.assistant.data

internal class VadSilenceDetector(
    private val speechThreshold: Float,
    private val endpointSilenceMillis: Long = DEFAULT_ENDPOINT_SILENCE_MS,
) {
    private var speechUntilMillis = Long.MIN_VALUE

    init {
        require(speechThreshold in 0f..1f) { "Speech probability threshold must be between zero and one." }
        require(endpointSilenceMillis > 0) { "Endpoint silence duration must be positive." }
    }

    fun update(speechProbability: Float, nowMillis: Long): Boolean {
        if (speechProbability >= speechThreshold) {
            speechUntilMillis = nowMillis + endpointSilenceMillis
        }
        return nowMillis <= speechUntilMillis
    }

    companion object {
        const val DEFAULT_ENDPOINT_SILENCE_MS = 450L
    }
}
