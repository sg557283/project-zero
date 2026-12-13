package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GeminiRouterRepositoryTest {
    @Test
    fun memoryRetainsOnlyTheLatestFiveUserAssistantTurns() {
        val memory = ShortTermConversationMemory()
        repeat(7) { index -> memory.remember("question $index", "answer $index") }

        val messages = memory.snapshot()
        assertEquals(10, messages.size)
        assertEquals("question 2", messages.first().text)
        assertEquals("answer 6", messages.last().text)
        assertEquals(listOf("user", "model"), messages.takeLast(2).map { it.role })
    }

    @Test
    fun memoryIsNotPersistedBetweenInstances() {
        val first = ShortTermConversationMemory().apply { remember("local question", "local answer") }
        val second = ShortTermConversationMemory()

        assertEquals(2, first.snapshot().size)
        assertEquals(emptyList<ConversationMessage>(), second.snapshot())
    }
}