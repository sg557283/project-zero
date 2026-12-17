package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSessionManagerTest {
    @Test
    fun followUpWindowExpiresAfterTwelveSecondsAndCanBeCompletedEarly() {
        var now = 1_000L
        val manager = ConversationSessionManager(clockMillis = { now })

        assertEquals(13_000L, manager.openFollowUpWindow())
        assertTrue(manager.acceptsFollowUp())
        now = 12_999L
        assertEquals(1L, manager.remainingMillis())
        assertTrue(manager.acceptsFollowUp())
        now = 13_000L
        assertFalse(manager.acceptsFollowUp())
        assertEquals(0L, manager.remainingMillis())

        manager.openFollowUpWindow()
        manager.completeIntent()
        assertFalse(manager.acceptsFollowUp())
    }

    @Test
    fun stopCommandsRecognizeEnglishAndHinglishPhrases() {
        val manager = ConversationSessionManager()

        assertTrue(manager.isStopCommand("Stop"))
        assertTrue(manager.isStopCommand("Band karo!"))
        assertTrue(manager.isStopCommand("Bye"))
        assertFalse(manager.isStopCommand("Please stop the music"))
    }
}
