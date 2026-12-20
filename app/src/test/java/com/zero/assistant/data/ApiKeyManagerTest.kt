package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ApiKeyManagerTest {
    @Test
    fun detectsSupportedProviderPrefixes() {
        assertEquals(ApiKeyManager.Provider.GEMINI, ApiKeyManager.detectProvider("AIza-test"))
        assertEquals(ApiKeyManager.Provider.GROQ, ApiKeyManager.detectProvider("gsk_test"))
        assertEquals(ApiKeyManager.Provider.OPEN_ROUTER, ApiKeyManager.detectProvider("sk-or-test"))
        assertEquals(ApiKeyManager.Provider.OPENAI, ApiKeyManager.detectProvider("sk-test"))
    }

    @Test
    fun rejectsUnknownPrefixes() {
        assertThrows(IllegalArgumentException::class.java) {
            ApiKeyManager.detectProvider("unknown-key")
        }
    }
}
