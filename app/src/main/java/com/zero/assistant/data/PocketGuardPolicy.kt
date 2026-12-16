package com.zero.assistant.data

internal object PocketGuardPolicy {
    fun blocksTriggers(enabled: Boolean, isInPocket: Boolean, isInteractive: Boolean): Boolean =
        enabled && isInPocket && !isInteractive

    fun sleepCondition(enabled: Boolean, isInPocket: Boolean, isFaceDown: Boolean): Boolean =
        enabled && (isInPocket || isFaceDown)
}

internal class PocketSleepDebouncer(private val debounceMillis: Long) {
    private var conditionSinceMillis: Long? = null
    private var paused = false

    fun update(condition: Boolean, nowMillis: Long): Boolean {
        if (!condition) {
            reset()
            return false
        }
        if (paused) return true
        val startedAt = conditionSinceMillis ?: nowMillis.also { conditionSinceMillis = it }
        if (nowMillis - startedAt >= debounceMillis) paused = true
        return paused
    }

    fun remainingMillis(nowMillis: Long): Long? =
        conditionSinceMillis?.takeIf { !paused }?.let { (debounceMillis - (nowMillis - it)).coerceAtLeast(0L) }

    fun reset() {
        conditionSinceMillis = null
        paused = false
    }
}
