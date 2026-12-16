package com.zero.assistant.core

class ConversationSessionManager(
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val followUpWindowMillis: Long = DEFAULT_FOLLOW_UP_WINDOW_MILLIS,
) {
    private var expiresAtMillis: Long? = null

    fun openFollowUpWindow(): Long {
        require(followUpWindowMillis > 0) { "Follow-up window must be positive." }
        return (clockMillis() + followUpWindowMillis).also { expiresAtMillis = it }
    }

    fun acceptsFollowUp(): Boolean {
        val expiresAt = expiresAtMillis ?: return false
        if (clockMillis() >= expiresAt) {
            expiresAtMillis = null
            return false
        }
        return true
    }

    fun completeIntent() {
        expiresAtMillis = null
    }

    fun remainingMillis(): Long {
        val expiresAt = expiresAtMillis ?: return 0L
        return (expiresAt - clockMillis()).coerceAtLeast(0L)
    }

    companion object {
        const val DEFAULT_FOLLOW_UP_WINDOW_MILLIS = 8_000L
    }
}
