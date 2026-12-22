package com.zero.assistant.wakeword

import android.app.KeyguardManager
import android.content.Context

object ElevatedAccess {
    @Volatile var level: AccessLevel = AccessLevel.NORMAL
        private set
    @Volatile var expiresAtMs: Long = 0L
        private set

    fun grantElevated(durationMs: Long) {
        level = AccessLevel.ELEVATED
        expiresAtMs = System.currentTimeMillis() + durationMs
    }

    fun setLocked() {
        level = AccessLevel.LOCKED
        expiresAtMs = 0L
    }

    fun resetToNormal() {
        level = AccessLevel.NORMAL
        expiresAtMs = 0L
    }

    fun effective(context: Context): AccessLevel {
        if (level == AccessLevel.ELEVATED && System.currentTimeMillis() >= expiresAtMs) {
            resetToNormal()
        }
        val keyguard = context.applicationContext.getSystemService(KeyguardManager::class.java)
        return if (keyguard?.isKeyguardLocked == true && level == AccessLevel.NORMAL) {
            AccessLevel.NORMAL
        } else {
            level
        }
    }

    fun mayUseSensitiveContacts(context: Context): Boolean =
        effective(context) == AccessLevel.ELEVATED

    fun sensitiveBlockedMessage(): String = "Unlock phone or use Red ZERO."
}
