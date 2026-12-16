package com.zero.assistant.core

import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlin.math.ln
import kotlin.math.pow

data class VaultAttemptState(
    val failures: Int = 0,
    val lockedUntilMillis: Long = 0L,
)

object VaultSecurity {
    const val MIN_PASSWORD_LENGTH = 4
    const val MIN_NEW_PASSWORD_LENGTH = 8

    fun validatePassword(password: String): String? = when {
        password.length < MIN_PASSWORD_LENGTH -> "Use at least $MIN_PASSWORD_LENGTH characters."
        password.length > 128 -> "Use 128 characters or fewer."
        else -> null
    }

    fun validateNewPassword(password: String): String? = when {
        password.length < MIN_NEW_PASSWORD_LENGTH -> "Use at least $MIN_NEW_PASSWORD_LENGTH characters."
        password.length > 128 -> "Use 128 characters or fewer."
        password.none(Char::isUpperCase) -> "Add at least one uppercase letter."
        password.none(Char::isLowerCase) -> "Add at least one lowercase letter."
        password.none(Char::isDigit) -> "Add at least one number."
        password.none { !it.isLetterOrDigit() } -> "Add at least one symbol."
        else -> null
    }

    fun assessPassword(password: String): PasswordAssessment {
        val hasLength = password.length >= MIN_NEW_PASSWORD_LENGTH
        val hasUppercase = password.any(Char::isUpperCase)
        val hasLowercase = password.any(Char::isLowerCase)
        val hasNumber = password.any(Char::isDigit)
        val hasSymbol = password.any { !it.isLetterOrDigit() }
        val passedRules = listOf(hasLength, hasUppercase, hasLowercase, hasNumber, hasSymbol).count { it }
        val strength = when {
            password.isEmpty() -> PasswordStrength.WAITING
            !hasLength || passedRules < 3 -> PasswordStrength.WEAK
            passedRules < 5 || password.length < 12 -> PasswordStrength.FAIR
            else -> PasswordStrength.STRONG
        }
        return PasswordAssessment(
            hasLength = hasLength,
            hasUppercase = hasUppercase,
            hasLowercase = hasLowercase,
            hasNumber = hasNumber,
            hasSymbol = hasSymbol,
            strength = strength,
            estimatedCrackTime = estimateCrackTime(password, hasUppercase, hasLowercase, hasNumber, hasSymbol),
        )
    }

    fun suggestStrongPassword(length: Int = 16): String {
        require(length in MIN_NEW_PASSWORD_LENGTH..128) { "Password length must be between $MIN_NEW_PASSWORD_LENGTH and 128." }
        val random = SecureRandom()
        val uppercase = "ABCDEFGHJKLMNPQRSTUVWXYZ"
        val lowercase = "abcdefghijkmnopqrstuvwxyz"
        val digits = "23456789"
        val symbols = "!@#$%&*+-=?_"
        val all = uppercase + lowercase + digits + symbols
        val chars = mutableListOf(
            uppercase[random.nextInt(uppercase.length)],
            lowercase[random.nextInt(lowercase.length)],
            digits[random.nextInt(digits.length)],
            symbols[random.nextInt(symbols.length)],
        )
        repeat(length - chars.size) { chars += all[random.nextInt(all.length)] }
        for (index in chars.lastIndex downTo 1) {
            val swapIndex = random.nextInt(index + 1)
            val value = chars[index]
            chars[index] = chars[swapIndex]
            chars[swapIndex] = value
        }
        return chars.joinToString("")
    }

    fun recordFailure(state: VaultAttemptState, nowMillis: Long): VaultAttemptState {
        val failures = state.failures + 1
        val delaySeconds = when (failures) {
            in 1..4 -> 0L
            in 5..9 -> 30L
            else -> 300L
        }
        return VaultAttemptState(failures, if (delaySeconds == 0L) 0L else nowMillis + TimeUnit.SECONDS.toMillis(delaySeconds))
    }

    fun resetFailures(): VaultAttemptState = VaultAttemptState()

    fun remainingLockMillis(state: VaultAttemptState, nowMillis: Long): Long =
        (state.lockedUntilMillis - nowMillis).coerceAtLeast(0L)

    fun sessionExpired(unlockedAtMillis: Long, nowMillis: Long, timeoutMillis: Long): Boolean =
        unlockedAtMillis != 0L && nowMillis - unlockedAtMillis >= timeoutMillis

    fun newSalt(size: Int = 16): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }

    fun newNonce(size: Int = 12): ByteArray = ByteArray(size).also { SecureRandom().nextBytes(it) }

    private fun estimateCrackTime(
        password: String,
        hasUppercase: Boolean,
        hasLowercase: Boolean,
        hasNumber: Boolean,
        hasSymbol: Boolean,
    ): String {
        if (password.isEmpty()) return "—"
        val alphabetSize = (if (hasUppercase) 26 else 0) +
            (if (hasLowercase) 26 else 0) +
            (if (hasNumber) 10 else 0) +
            (if (hasSymbol) 33 else 0)
        if (alphabetSize < 2) return "Less than a second"
        val entropyBits = password.length * (ln(alphabetSize.toDouble()) / ln(2.0))
        val guesses = 2.0.pow(entropyBits.coerceAtMost(1_000.0) - 1.0)
        val seconds = guesses / 10_000.0
        return when {
            seconds < 1.0 -> "Less than a second"
            seconds < 60.0 -> "About ${seconds.toLong().coerceAtLeast(1)} seconds"
            seconds < 3_600.0 -> "About ${(seconds / 60.0).toLong().coerceAtLeast(1)} minutes"
            seconds < 86_400.0 -> "About ${(seconds / 3_600.0).toLong().coerceAtLeast(1)} hours"
            seconds < 31_557_600.0 -> "About ${(seconds / 86_400.0).toLong().coerceAtLeast(1)} days"
            seconds < 31_557_600.0 * 1_000_000 -> "About ${(seconds / 31_557_600.0).toLong().coerceAtLeast(1)} years"
            else -> "Millions of years"
        }
    }
}

data class PasswordAssessment(
    val hasLength: Boolean,
    val hasUppercase: Boolean,
    val hasLowercase: Boolean,
    val hasNumber: Boolean,
    val hasSymbol: Boolean,
    val strength: PasswordStrength,
    val estimatedCrackTime: String,
)

enum class PasswordStrength {
    WAITING,
    WEAK,
    FAIR,
    STRONG,
}
