package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WhatsAppActionHandlerTest {
    @Test
    fun normalizesIndianPhoneNumbers() {
        assertEquals("919876543210", WhatsAppActionHandler.normalizeIndianNumberPure("98765 43210"))
        assertEquals("919876543210", WhatsAppActionHandler.normalizeIndianNumberPure("+91 98765-43210"))
        assertEquals("919876543210", WhatsAppActionHandler.normalizeIndianNumberPure("09876543210"))
    }
}
