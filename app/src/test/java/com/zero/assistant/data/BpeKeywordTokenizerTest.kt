package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BpeKeywordTokenizerTest {
    @Test
    fun formatsSherpaKeywordLine() {
        val entry = BpeKeywordTokenizer.BpeWakeWordEntry(
            tokens = "▁HE Y ▁J A R V I S",
            score = 2.0f,
            threshold = 0.35f,
            tag = "HEY_JARVIS",
            rawPhrase = "Hey Jarvis",
        )

        assertEquals("▁HE Y ▁J A R V I S :2.0 #0.35 @HEY_JARVIS", entry.line())
    }
}
