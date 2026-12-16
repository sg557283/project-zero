package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactDisambiguationManagerTest {
    private val matches = listOf(
        ContactDisambiguationManager.ContactMatch("Rahul Jio", "919999999991", 85),
        ContactDisambiguationManager.ContactMatch("Rahul Office", "919999999992", 85),
    )

    @Test
    fun resolvesOrdinalAndSpokenNameChoicesWithoutGuessing() {
        assertEquals(
            matches[0],
            ContactDisambiguationManager.resolveSpokenChoicePure("First", matches),
        )
        assertEquals(
            matches[1],
            ContactDisambiguationManager.resolveSpokenChoicePure("Rahul Office", matches),
        )
        assertNull(ContactDisambiguationManager.resolveSpokenChoicePure("Rahul", matches))
    }
}
