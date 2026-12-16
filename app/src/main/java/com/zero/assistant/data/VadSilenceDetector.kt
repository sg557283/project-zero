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

    fun update(speechProbability: Float, nowMillis: Long, inputRms: Float = Float.POSITIVE_INFINITY): Boolean {
        val softSpeech = inputRms in MIN_WHISPER_RMS..WHISPER_RMS &&
            speechProbability >= speechThreshold * SOFT_SPEECH_THRESHOLD_SCALE
        if (speechProbability >= speechThreshold || softSpeech) {
            val holdMillis = if (softSpeech && speechProbability < speechThreshold) {
                SOFT_SPEECH_HOLD_MILLIS
            } else {
                endpointSilenceMillis
            }
            speechUntilMillis = nowMillis + holdMillis
        }
        return nowMillis <= speechUntilMillis
    }

    companion object {
        const val DEFAULT_ENDPOINT_SILENCE_MS = 320L
        private const val MIN_WHISPER_RMS = 0.008f
        private const val WHISPER_RMS = 0.05f
        private const val SOFT_SPEECH_THRESHOLD_SCALE = 0.68f
        private const val SOFT_SPEECH_HOLD_MILLIS = 520L
    }
}
