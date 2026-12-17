package com.zero.assistant.data

import android.content.Context
import com.zero.assistant.core.AssistantIntent
import com.zero.assistant.core.LedgerType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class ExpenseLedgerRepository(context: Context) {
    private val dao = OfflineFeatureDatabase.get(context.applicationContext).offlineFeatureDao()

    suspend fun record(intent: AssistantIntent.LogExpenseOrUdhaar): String = withContext(Dispatchers.IO) {
        require(intent.amount.isFinite() && intent.amount > 0.0) { "Enter a valid amount greater than zero." }
        require(intent.titleOrPerson.isNotBlank()) { "Add a short expense title or person's name." }
        val now = System.currentTimeMillis()
        dao.insertLedgerEntry(
            LedgerEntryEntity(
                amount = intent.amount,
                personOrTitle = intent.titleOrPerson.trim(),
                type = intent.type.name,
                category = intent.category.trim().ifBlank { "General" },
                timestamp = now,
            ),
        )
        val amount = formatAmount(intent.amount)
        when (intent.type) {
            LedgerType.EXPENSE -> {
                val today = ledgerEntriesForPeriod("TODAY", now)
                    .filter { it.type == LedgerType.EXPENSE.name }
                    .sumOf { it.amount }
                "Recorded $amount rupees for ${intent.titleOrPerson} in ${intent.category}. Today's expenses total ${formatAmount(today)} rupees."
            }
            LedgerType.UDHAAR_GIVEN -> "${intent.titleOrPerson} owes you $amount rupees. Saved to the offline ledger."
            LedgerType.UDHAAR_TAKEN -> "You owe ${intent.titleOrPerson} $amount rupees. Saved to the offline ledger."
        }
    }

    suspend fun answer(intent: AssistantIntent.QueryExpenseOrUdhaar): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val entries = ledgerEntriesForPeriod(intent.period, now)
        val person = intent.personFilter?.trim()?.takeIf(String::isNotBlank)
        if (person != null) {
            val matching = entries.filter {
                it.personOrTitle.contains(person, ignoreCase = true) &&
                    it.type in setOf(LedgerType.UDHAAR_GIVEN.name, LedgerType.UDHAAR_TAKEN.name)
            }
            val balance = matching.sumOf {
                when (it.type) {
                    LedgerType.UDHAAR_GIVEN.name -> it.amount
                    LedgerType.UDHAAR_TAKEN.name -> -it.amount
                    else -> 0.0
                }
            }
            return@withContext when {
                matching.isEmpty() -> "There is no saved udhaar balance for $person."
                balance > 0.0 -> "$person owes you ${formatAmount(balance)} rupees."
                balance < 0.0 -> "You owe $person ${formatAmount(-balance)} rupees."
                else -> "$person's saved udhaar is settled."
            }
        }

        val expenseTotal = entries.filter { it.type == LedgerType.EXPENSE.name }.sumOf { it.amount }
        val given = entries.filter { it.type == LedgerType.UDHAAR_GIVEN.name }.sumOf { it.amount }
        val taken = entries.filter { it.type == LedgerType.UDHAAR_TAKEN.name }.sumOf { it.amount }
        val periodName = when (intent.period.uppercase(Locale.ROOT)) {
            "WEEK" -> "this week"
            "MONTH" -> "this month"
            "ALL" -> "overall"
            else -> "today"
        }
        "Your $periodName expenses total ${formatAmount(expenseTotal)} rupees. Udhaar given: ${formatAmount(given)}; udhaar taken: ${formatAmount(taken)} rupees."
    }

    suspend fun recentEntries(): List<LedgerEntryEntity> = withContext(Dispatchers.IO) {
        dao.recentLedgerEntries()
    }

    fun recordBlocking(intent: AssistantIntent.LogExpenseOrUdhaar): String =
        runBlocking(Dispatchers.IO) { record(intent) }

    fun answerBlocking(intent: AssistantIntent.QueryExpenseOrUdhaar): String =
        runBlocking(Dispatchers.IO) { answer(intent) }

    fun recentEntriesBlocking(): List<LedgerEntryEntity> =
        runBlocking(Dispatchers.IO) { recentEntries() }

    private suspend fun ledgerEntriesForPeriod(period: String, nowMillis: Long): List<LedgerEntryEntity> {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val start = when (period.uppercase(Locale.ROOT)) {
            "WEEK" -> today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
            "MONTH" -> today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
            "ALL" -> Long.MIN_VALUE
            else -> today.atStartOfDay(zone).toInstant().toEpochMilli()
        }
        return dao.ledgerEntriesInRange(start, nowMillis)
    }

    private fun formatAmount(amount: Double): String =
        if (amount % 1.0 == 0.0) amount.toLong().toString()
        else String.format(Locale.ROOT, "%.2f", amount)
}
