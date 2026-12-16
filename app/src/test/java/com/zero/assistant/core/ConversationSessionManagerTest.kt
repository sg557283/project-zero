package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSessionManagerTest {
    @Test
    fun followUpWindowExpiresAfterEightSecondsAndCanBeCompletedEarly() {
        var now = 1_000L
        val manager = ConversationSessionManager(clockMillis = { now })

        assertEquals(9_000L, manager.openFollowUpWindow())
        assertTrue(manager.acceptsFollowUp())
        now = 8_999L
        assertEquals(1L, manager.remainingMillis())
        assertTrue(manager.acceptsFollowUp())
        now = 9_000L
        assertFalse(manager.acceptsFollowUp())
        assertEquals(0L, manager.remainingMillis())

        manager.openFollowUpWindow()
        manager.completeIntent()
        assertFalse(manager.acceptsFollowUp())
    }
}
