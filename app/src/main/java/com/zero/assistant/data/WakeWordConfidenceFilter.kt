package com.zero.assistant.data

internal class WakeWordConfidenceFilter(
    private val cooldownMillis: Long = DEFAULT_COOLDOWN_MILLIS,
    private val emaAlpha: Float = DEFAULT_EMA_ALPHA,
) {
    private val recentScores = FloatArray(CONFIRMATION_WINDOW_FRAMES)
    private var nextIndex = 0
    private var scoreCount = 0
    private var hasEma = false
    private var ema = 0f
    private var lastTriggerAt = Long.MIN_VALUE

    init {
        require(cooldownMillis >= 0L) { "Wake-word cooldown cannot be negative." }
        require(emaAlpha in 0f..1f) { "EMA smoothing factor must be between zero and one." }
    }

    fun update(score: Float, threshold: Float): Boolean {
        require(score.isFinite() && threshold.isFinite()) { "Wake-word confidence values must be finite." }
        require(threshold in 0f..1f) { "Wake-word confidence threshold must be between zero and one." }
        val boundedScore = score.coerceIn(0f, 1f)
        ema = if (hasEma) emaAlpha * boundedScore + (1f - emaAlpha) * ema else boundedScore
        hasEma = true
        recentScores[nextIndex] = boundedScore
        nextIndex = (nextIndex + 1) % recentScores.size
        scoreCount = (scoreCount + 1).coerceAtMost(recentScores.size)

        var framesAboveThreshold = 0
        for (index in 0 until scoreCount) {
            if (recentScores[index] >= threshold) framesAboveThreshold += 1
        }
        return scoreCount >= MIN_CONFIRMATION_FRAMES &&
            framesAboveThreshold >= MIN_CONFIRMATION_FRAMES &&
            ema >= threshold
    }

    fun acceptTrigger(nowMillis: Long): Boolean {
        if (lastTriggerAt != Long.MIN_VALUE && nowMillis - lastTriggerAt < cooldownMillis) return false
        lastTriggerAt = nowMillis
        return true
    }

    fun resetEvidence() {
        recentScores.fill(0f)
        nextIndex = 0
        scoreCount = 0
        hasEma = false
        ema = 0f
    }

    companion object {
        const val DEFAULT_COOLDOWN_MILLIS = 1_200L
        const val CONFIRMATION_WINDOW_FRAMES = 3
        const val MIN_CONFIRMATION_FRAMES = 2
        const val DEFAULT_EMA_ALPHA = 0.65f
    }
}
