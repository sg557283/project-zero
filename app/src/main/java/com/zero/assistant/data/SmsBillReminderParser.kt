package com.zero.assistant.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import com.zero.assistant.core.PlannerReminder
import com.zero.assistant.core.ReminderRepository
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

data class BillDueReminder(
    val billerName: String,
    val amount: String?,
    val dueDate: LocalDate,
    val reminder: PlannerReminder,
)

data class BillSmsCandidate(
    val sender: String,
    val body: String,
    val receivedAtMillis: Long,
)

class SmsBillReminderParser(
    private val context: Context,
    private val reminderRepository: ReminderRepository,
) {
    private val appContext = context.applicationContext
    private val zone = ZoneId.systemDefault()

    fun parse(candidate: BillSmsCandidate, today: LocalDate = LocalDate.now(zone)): BillDueReminder? =
        BillSmsReminderExtractor.parse(candidate, today, zone)

    fun scanInboxAndSchedule(): List<BillDueReminder> {
        check(
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED,
        ) { "Allow SMS access in Offline Smart Actions to scan due-date messages. ZERO works without this permission." }
        val cutoff = System.currentTimeMillis() - SMS_LOOKBACK_MILLIS
        val candidates = mutableListOf<BillSmsCandidate>()
        try {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?",
                arrayOf(cutoff.toString()),
                "${Telephony.Sms.DATE} DESC",
            )?.use { cursor ->
                val addressIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
                val bodyIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
                val dateIndex = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
                var inspected = 0
                while (cursor.moveToNext() && inspected < MAX_SMS_TO_INSPECT) {
                    inspected += 1
                    candidates += BillSmsCandidate(
                        sender = cursor.getString(addressIndex).orEmpty(),
                        body = cursor.getString(bodyIndex).orEmpty(),
                        receivedAtMillis = cursor.getLong(dateIndex),
                    )
                }
            }
        } catch (failure: SecurityException) {
            throw IllegalStateException("Android denied SMS inbox access. ZERO will not scan messages.", failure)
        }

        val existingIds = reminderRepository.all().mapTo(mutableSetOf()) { it.id }
        val parsed = candidates.mapNotNull { parse(it) }
        val newReminders = parsed.filterNot { it.reminder.id in existingIds }
        newReminders.forEach { due ->
            reminderRepository.save(due.reminder)
            ReminderScheduler(appContext, reminderRepository).schedule(due.reminder)
        }
        return parsed
    }

    companion object {
        private const val MAX_SMS_TO_INSPECT = 1_000
        private const val SMS_LOOKBACK_MILLIS = 120L * 24L * 60L * 60L * 1_000L
    }
}

internal object BillSmsReminderExtractor {
    fun parse(
        candidate: BillSmsCandidate,
        today: LocalDate,
        zone: ZoneId,
    ): BillDueReminder? {
        val text = candidate.body.lowercase(Locale.ROOT)
        if (text.isBlank() || isOtpOrPromotion(text) || !DUE_TERMS.containsMatchIn(text)) return null
        val dueDate = extractDueDate(candidate.body, today) ?: return null
        val biller = extractBiller(candidate.sender, text)
        val amount = AMOUNT_PATTERN.find(candidate.body)?.groupValues?.get(1)?.replace(",", "")
        val reminderAt = dueDate.minusDays(1).atTime(REMINDER_TIME).atZone(zone)
        val now = Instant.now().atZone(zone)
        val scheduleAt = if (reminderAt.isAfter(now)) reminderAt else now.plusMinutes(1)
        val reminder = PlannerReminder(
            id = stableReminderId(candidate.sender, amount, dueDate),
            title = buildString {
                append("$biller due")
                amount?.let { append(" · ₹$it") }
                append(" · $dueDate")
            }.take(160),
            localDateTime = LocalDateTime.ofInstant(scheduleAt.toInstant(), zone).toString(),
        )
        return BillDueReminder(biller, amount, dueDate, reminder)
    }

    private fun extractDueDate(body: String, today: LocalDate): LocalDate? {
        for (match in NUMERIC_DATE.findAll(body)) {
            val first = match.groupValues[1].toIntOrNull() ?: continue
            val second = match.groupValues[2].toIntOrNull() ?: continue
            var year = match.groupValues[3].toIntOrNull() ?: continue
            if (year < 100) year += 2_000
            val candidates = listOf(
                runCatching { LocalDate.of(year, second, first) }.getOrNull(),
                runCatching { LocalDate.of(year, first, second) }.getOrNull(),
            ).filterNotNull()
            candidates.firstOrNull { !it.isBefore(today) }?.let { return it }
        }
        for (match in TEXT_DATE.findAll(body)) {
            val day = match.groupValues[1].toIntOrNull() ?: continue
            val month = MONTHS[match.groupValues[2].take(3).lowercase(Locale.ROOT)] ?: continue
            val year = match.groupValues[3].toIntOrNull()?.let { if (it < 100) it + 2_000 else it } ?: today.year
            val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: continue
            if (!date.isBefore(today)) return date
        }
        return when {
            body.contains("tomorrow", ignoreCase = true) -> today.plusDays(1)
            body.contains("today", ignoreCase = true) -> today
            else -> null
        }
    }

    private fun extractBiller(sender: String, text: String): String {
        val source = "$sender $text"
        return when {
            source.contains("jio") -> "Jio"
            source.contains("airtel") -> "Airtel"
            source.contains("vodafone") || Regex("\\bvi\\b").containsMatchIn(source) -> "Vi"
            source.contains("electricity") || source.contains("power bill") || source.contains("electric board") -> "Electricity bill"
            source.contains("hdfc") -> "HDFC Bank"
            source.contains("icici") -> "ICICI Bank"
            source.contains("sbi") || source.contains("state bank") -> "SBI"
            source.contains("emi") -> "EMI"
            else -> sender.trim().take(40).ifBlank { "Bill" }
        }
    }

    private fun isOtpOrPromotion(text: String): Boolean =
        OTP_TERMS.containsMatchIn(text) || PROMOTION_TERMS.containsMatchIn(text)

    private fun stableReminderId(sender: String, amount: String?, dueDate: LocalDate): String {
        val bytes = "$sender|${amount.orEmpty()}|$dueDate".toByteArray()
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        return "bill-" + digest.take(12).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private val REMINDER_TIME = LocalTime.of(9, 0)
    private val DUE_TERMS = Regex("\\b(?:due|payable|last date|pay by|bill date|emi|recharge expires|expires on|valid till)\\b")
    private val OTP_TERMS = Regex("\\b(?:otp|one[ -]?time password|verification code|login code|authenticate)\\b")
    private val PROMOTION_TERMS = Regex("\\b(?:offer|cashback|discount|sale|promotion|promo|win|reward|claim now|coupon|deal)\\b")
    private val AMOUNT_PATTERN = Regex("(?:₹|rs\\.?|inr)\\s*([\\d,]+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
    private val NUMERIC_DATE = Regex("\\b(\\d{1,2})[./-](\\d{1,2})[./-](\\d{2,4})\\b")
    private val TEXT_DATE = Regex("\\b(\\d{1,2})(?:st|nd|rd|th)?\\s+([A-Za-z]{3,9})(?:,)?\\s*(\\d{4})?\\b", RegexOption.IGNORE_CASE)
    private val MONTHS = mapOf(
        "jan" to java.time.Month.JANUARY,
        "feb" to java.time.Month.FEBRUARY,
        "mar" to java.time.Month.MARCH,
        "apr" to java.time.Month.APRIL,
        "may" to java.time.Month.MAY,
        "jun" to java.time.Month.JUNE,
        "jul" to java.time.Month.JULY,
        "aug" to java.time.Month.AUGUST,
        "sep" to java.time.Month.SEPTEMBER,
        "oct" to java.time.Month.OCTOBER,
        "nov" to java.time.Month.NOVEMBER,
        "dec" to java.time.Month.DECEMBER,
    )
}
