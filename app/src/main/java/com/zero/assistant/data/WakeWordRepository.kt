package com.zero.assistant.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

class WakeWordRepository(context: Context) {
    private val appContext = context.applicationContext
    private val fileManager = WakeWordFileManager(appContext)
    private val tokenizer = BpeKeywordTokenizer(appContext)

    init { fileManager.ensureWritableFiles() }

    suspend fun addCustomWakeWord(
        phrase: String,
        score: Float = 2.0f,
        threshold: Float = 0.35f,
    ): Result<WakeWordKeywordEntry> = withContext(Dispatchers.IO) {
        runCatching {
            val safeScore = score.coerceIn(0.1f, 5.0f)
            val safeThreshold = threshold.coerceIn(0.05f, 0.95f)
            val entry = tokenizer.tokenize(phrase).getOrThrow()
                .copy(score = safeScore, threshold = safeThreshold)
            synchronized(KEYWORDS_LOCK) {
                val entries = readEntries()
                require(entries.none { it.tag == entry.tag }) { "That wake word is already configured." }
                require(entries.count { it.custom } < 3) { "At most three custom wake phrases are supported." }
                val updated = readLines().toMutableList().apply { add(entry.line()) }
                fileManager.rewriteAtomically(updated)
            }
            broadcastReload()
            WakeWordKeywordEntry(entry.tag, entry.rawPhrase, entry.tokens, entry.score, entry.threshold, custom = true)
        }
    }

    suspend fun removeWakeWord(tag: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val lineRemoved = synchronized(KEYWORDS_LOCK) {
                val existing = readLines()
                val filtered = existing.filterNot { line -> parseLine(line)?.tag == tag }
                val changed = filtered.size != existing.size
                if (changed) fileManager.rewriteAtomically(filtered)
                changed
            }
            if (lineRemoved) broadcastReload()
            lineRemoved
        }
    }

    fun entries(): List<WakeWordKeywordEntry> = readEntries()

    fun readLines(): List<String> {
        return synchronized(KEYWORDS_LOCK) {
            fileManager.ensureWritableFiles()
            fileManager.keywordsFile.readLines().filter(String::isNotBlank)
        }
    }

    private fun readEntries(): List<WakeWordKeywordEntry> = readLines().mapNotNull(::parseLine)

    private fun parseLine(line: String): WakeWordKeywordEntry? {
        val trimmed = line.trim()
        val tagIndex = trimmed.lastIndexOf('@')
        if (tagIndex < 0) return null
        val tag = trimmed.substring(tagIndex + 1).trim()
        val body = trimmed.substring(0, tagIndex).trim()
        val scoreMatch = Regex(":([0-9]+(?:\\.[0-9]+)?)").find(body)
        val thresholdMatch = Regex("#([0-9]+(?:\\.[0-9]+)?)").find(body)
        val rawPhrase = tag.replace('_', ' ')
            .split(Regex("\\s+")).joinToString(" ") { word ->
                word.lowercase(Locale.ROOT).replaceFirstChar { it.titlecase(Locale.ROOT) }
            }
        val custom = tag !in setOf("HEY_ZERO", "OK_ZERO", "HEY_SHREE")
        val prefixParts = body.substringBefore(':').trim()
        val score = scoreMatch?.groupValues?.get(1)?.toFloatOrNull() ?: 2.0f
        val threshold = thresholdMatch?.groupValues?.get(1)?.toFloatOrNull() ?: 0.35f
        return WakeWordKeywordEntry(tag, rawPhrase, prefixParts, score, threshold, custom)
    }

    private fun broadcastReload() {
        appContext.sendBroadcast(
            android.content.Intent(WakeWordSettings.ACTION_WAKE_WORDS_CHANGED).setPackage(appContext.packageName),
        )
    }

    data class WakeWordKeywordEntry(
        val tag: String,
        val rawPhrase: String,
        val tokens: String,
        val score: Float,
        val threshold: Float,
        val custom: Boolean,
    )

    private companion object {
        val KEYWORDS_LOCK = Any()
    }
}
