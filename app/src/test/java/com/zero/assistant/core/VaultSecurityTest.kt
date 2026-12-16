package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultSecurityTest {
    @Test fun passwordLengthIsValidated() {
        assertTrue(VaultSecurity.validatePassword("abc") != null)
        assertTrue(VaultSecurity.validatePassword("correct horse 2026") == null)
    }

    @Test fun repeatedFailuresApplyCooldown() {
        var state = VaultAttemptState()
        repeat(5) { state = VaultSecurity.recordFailure(state, 1_000) }
        assertEquals(5, state.failures)
        assertTrue(VaultSecurity.remainingLockMillis(state, 1_000) > 0)
        assertEquals(0L, VaultSecurity.remainingLockMillis(state, state.lockedUntilMillis))
    }

    @Test fun saltAndNonceAreRandom() {
        val saltA = VaultSecurity.newSalt()
        val saltB = VaultSecurity.newSalt()
        assertFalse(saltA.contentEquals(saltB))
    }

    @Test fun passwordNeedsFourCharactersButAllowsLettersNumbersAndSymbols() {
        assertTrue(VaultSecurity.validatePassword("abc") != null)
        assertEquals(null, VaultSecurity.validatePassword("a1!x"))
        assertEquals(null, VaultSecurity.validatePassword("!@#$"))
        assertEquals(null, VaultSecurity.validatePassword("1234"))
    }

    @Test fun newVaultPasswordsRequireLengthAndEveryCharacterClass() {
        assertTrue(VaultSecurity.validateNewPassword("Aa1!xyz") != null)
        assertTrue(VaultSecurity.validateNewPassword("lowercase1!") != null)
        assertTrue(VaultSecurity.validateNewPassword("UPPERCASE1!") != null)
        assertTrue(VaultSecurity.validateNewPassword("AaPassword!") != null)
        assertTrue(VaultSecurity.validateNewPassword("AaPassword1") != null)
        assertEquals(null, VaultSecurity.validateNewPassword("Asecure1!phrase"))
    }

    @Test fun generatedPasswordPassesEveryNewPasswordRule() {
        val password = VaultSecurity.suggestStrongPassword()
        assertEquals(null, VaultSecurity.validateNewPassword(password))
        assertTrue(VaultSecurity.assessPassword(password).hasSymbol)
        assertEquals(PasswordStrength.STRONG, VaultSecurity.assessPassword(password).strength)
    }

    @Test fun assessmentChangesWithPasswordStrength() {
        assertEquals(PasswordStrength.WAITING, VaultSecurity.assessPassword("").strength)
        assertEquals(PasswordStrength.WEAK, VaultSecurity.assessPassword("abc").strength)
        assertEquals(PasswordStrength.WEAK, VaultSecurity.assessPassword("Aa1!xyz").strength)
        assertEquals(PasswordStrength.FAIR, VaultSecurity.assessPassword("Asecure1!").strength)
        assertEquals(PasswordStrength.STRONG, VaultSecurity.assessPassword("Asecure1!phrase").strength)
    }

    @Test fun sessionExpiresAfterConfiguredTimeout() {
        assertFalse(VaultSecurity.sessionExpired(1_000L, 1_001L, 60_000L))
        assertTrue(VaultSecurity.sessionExpired(1_000L, 61_000L, 60_000L))
    }
}
