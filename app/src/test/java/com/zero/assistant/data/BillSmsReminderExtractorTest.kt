package com.zero.assistant.data

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BillSmsReminderExtractorTest {
    private val today = LocalDate.of(2025, 1, 1)

    @Test
    fun extractsTransactionalBillAmountAndDueDate() {
        val result = BillSmsReminderExtractor.parse(
            BillSmsCandidate(
                sender = "JIOCARE",
                body = "Your Jio bill of ₹499.00 is due by 15 Jan 2030.",
                receivedAtMillis = 0L,
            ),
            today,
            ZoneOffset.UTC,
        )

        assertEquals("Jio", result?.billerName)
        assertEquals("499.00", result?.amount)
        assertEquals(LocalDate.of(2030, 1, 15), result?.dueDate)
        assertEquals("bill-", result?.reminder?.id?.take(5))
    }

    @Test
    fun ignoresOtpAndPromotionalMessagesEvenWhenTheyMentionDueDates() {
        val otp = BillSmsCandidate(
            sender = "JIOCARE",
            body = "Your OTP 123456 is for payment. Bill due 15 Jan 2030.",
            receivedAtMillis = 0L,
        )
        val promotion = BillSmsCandidate(
            sender = "AIRTEL",
            body = "Offer: bill due 15 Jan 2030. Claim cashback now!",
            receivedAtMillis = 0L,
        )

        assertNull(BillSmsReminderExtractor.parse(otp, today, ZoneOffset.UTC))
        assertNull(BillSmsReminderExtractor.parse(promotion, today, ZoneOffset.UTC))
    }
}
