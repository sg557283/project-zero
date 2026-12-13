package com.zero.assistant.data

import android.content.Context
import java.util.Locale

class BpeKeywordTokenizer(context: Context) {
    private val appContext = context.applicationContext
    private val fileManager = WakeWordFileManager(appContext)

    fun tokenize(rawPhrase: String): Result<BpeWakeWordEntry> = runCatching {
        fileManager.ensureWritableFiles()
        val phrase = rawPhrase.trim().replace(Regex("\\s+"), " ")
        require(phrase.length in 2..40) { "Wake phrases must contain 2 to 40 characters." }
        require(phrase.any { it.isLetterOrDigit() }) { "Wake phrases must include at least one letter or number." }

        val vocabulary = fileManager.tokensFile.readLines().mapNotNull { line ->
            line.trim().takeIf(String::isNotEmpty)?.substringBefore(' ')
        }.toSet()
        val words = phrase.uppercase(Locale.ROOT).split(' ').filter(String::isNotEmpty)
        val unknown = mutableListOf<String>()
        val validated = buildList {
            words.forEach { word ->
                val prefixedWord = "▁$word"
                val matched = greedyMatch(prefixedWord, vocabulary)
                if (matched.isEmpty() || matched.any { it !in vocabulary }) unknown += word
                else addAll(matched)
            }
        }
        require(unknown.isEmpty()) {
            "Cannot tokenize '${unknown.joinToString()}'. Try a phonetic spelling with only letters used by the installed English model."
        }

        val tag = phrase.uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9]+"), "_")
            .trim('_')
            .ifBlank { "CUSTOM_WAKE_WORD" }
        BpeWakeWordEntry(validated.joinToString(" "), 2.0f, 0.35f, tag, phrase)
    }

    private fun greedyMatch(word: String, vocabulary: Set<String>): List<String> {
        val result = mutableListOf<String>()
        var position = 0
        while (position < word.length) {
            var match: String? = null
            for (end in word.length downTo position + 1) {
                val candidate = word.substring(position, end)
                if (candidate in vocabulary) {
                    match = candidate
                    break
                }
            }
            if (match == null) {
                val charCandidate = word.substring(position, position + 1)
                if (charCandidate in vocabulary) {
                    match = charCandidate
                } else {
                    return emptyList()
                }
            }
            result += match
            position += match.length
        }
        return result
    }

    data class BpeWakeWordEntry(
        val tokens: String,
        val score: Float,
        val threshold: Float,
        val tag: String,
        val rawPhrase: String,
    ) {
        fun line(): String = "$tokens :$score #$threshold @$tag"
    }
}
