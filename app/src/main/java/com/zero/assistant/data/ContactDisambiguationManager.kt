package com.zero.assistant.data

import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import java.text.Normalizer
import java.util.Locale

class ContactDisambiguationManager(context: Context) {
    private val appContext = context.applicationContext

    data class ContactMatch(
        val displayName: String,
        val phoneNumber: String,
        val score: Int,
    )

    fun findMatches(requestedName: String, limit: Int = MAX_CHOICES): List<ContactMatch> {
        check(
            appContext.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED,
        ) { "Contacts permission is required to search for a contact." }
        val normalizedQuery = normalize(requestedName)
        if (normalizedQuery.isBlank()) return emptyList()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val matches = linkedMapOf<String, ContactMatch>()
        appContext.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE",
        )?.use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow(projection[0])
            val phoneIndex = cursor.getColumnIndexOrThrow(projection[1])
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex).orEmpty().trim()
                val phone = WhatsAppActionHandler.normalizeIndianNumberPure(cursor.getString(phoneIndex).orEmpty())
                if (name.isBlank() || phone.isBlank()) continue
                val score = nameMatchScore(normalizedQuery, normalize(name))
                if (score < MIN_MATCH_SCORE) continue
                val candidate = ContactMatch(name, phone, score)
                val current = matches[phone]
                if (current == null || candidate.score > current.score) matches[phone] = candidate
            }
        }
        return matches.values
            .sortedWith(compareByDescending<ContactMatch> { it.score }.thenBy { it.displayName.lowercase(Locale.ROOT) })
            .take(limit.coerceIn(1, MAX_CHOICES))
    }

    fun resolveSpokenChoice(spoken: String, candidates: List<ContactMatch>): ContactMatch? =
        resolveSpokenChoicePure(spoken, candidates)

    companion object {
        fun resolveSpokenChoicePure(spoken: String, candidates: List<ContactMatch>): ContactMatch? {
        val choice = normalize(spoken)
        if (choice.isBlank()) return null
        val ordinal = when (choice) {
            "first", "one", "1", "number one", "pehla", "pahla", "पहला", "एक" -> 0
            "second", "two", "2", "number two", "doosra", "dusra", "दूसरा", "दो" -> 1
            "third", "three", "3", "number three", "teesra", "तीसरा", "तीन" -> 2
            else -> null
        }
        if (ordinal != null) return candidates.getOrNull(ordinal)
        return candidates.firstOrNull { normalize(it.displayName) == choice }
            ?: candidates.filter { normalize(it.displayName).contains(choice) || choice.contains(normalize(it.displayName)) }
                .singleOrNull()
        }

        private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()

        private fun nameMatchScore(requested: String, candidate: String): Int {
            if (requested == candidate) return 100
            if (candidate.startsWith(requested) || requested.startsWith(candidate)) return 85
            if (candidate.contains(requested) || requested.contains(candidate)) return 75
            val wanted = requested.split(' ')
            val actual = candidate.split(' ')
            val matched = wanted.count { word -> actual.any { it.startsWith(word) } }
            return if (matched == wanted.size) 60 else matched * 10
        }

        private const val MAX_CHOICES = 5
        private const val MIN_MATCH_SCORE = 55
    }
}
