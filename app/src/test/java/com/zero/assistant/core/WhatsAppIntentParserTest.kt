package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppIntentParserTest {
    private val parser = LocalIntentParser()

    @Test
    fun parsesEnglishWhatsAppPhrase() {
        val intent = parser.parse("WhatsApp Rahul saying I'll be 15 minutes late")
        assertTrue(intent is AssistantIntent.SendWhatsAppMessage)
        intent as AssistantIntent.SendWhatsAppMessage
        assertEquals("Rahul", intent.recipientName)
        assertEquals("I'll be 15 minutes late", intent.messageBody)
    }

    @Test
    fun parsesHinglishWhatsAppPhrase() {
        val intent = parser.parse("Rahul ko WhatsApp par message bhejo ki main 15 minute late hoon")
        assertTrue(intent is AssistantIntent.SendWhatsAppMessage)
        intent as AssistantIntent.SendWhatsAppMessage
        assertEquals("Rahul", intent.recipientName)
        assertEquals("main 15 minute late hoon", intent.messageBody)
    }

    @Test
    fun parsesTypeAndSendPhrase() {
        val intent = parser.parse("Type message See you soon and send it to Priya on WhatsApp")
        assertTrue(intent is AssistantIntent.SendWhatsAppMessage)
        intent as AssistantIntent.SendWhatsAppMessage
        assertEquals("Priya", intent.recipientName)
        assertEquals("See you soon", intent.messageBody)
    }
}
