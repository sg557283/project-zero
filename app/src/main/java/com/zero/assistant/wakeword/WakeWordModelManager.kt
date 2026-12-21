package com.zero.assistant.wakeword

import android.util.Log
import com.zero.assistant.core.WakePhrase
import com.zero.assistant.core.WakeWord
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

object WakeWordModelManager {
    private const val TAG = "ZERO-Wake"

    fun tokenizePhrase(phrase: String, vocabulary: Set<String>): List<String>? {
        val normalized = WakeWord.normalizePhrase(phrase).uppercase(Locale.ROOT)
        if (normalized.isBlank()) return null
        val tokens = vocabulary.filter(String::isNotEmpty)
        val pieces = mutableListOf<String>()
        for (word in normalized.split(' ')) {
            var remaining = "▁$word"
            while (remaining.isNotEmpty()) {
                val piece = tokens.asSequence()
                    .filter { remaining.startsWith(it) }
                    .maxByOrNull(String::length)
                    ?: return null
                pieces += piece
                remaining = remaining.substring(piece.length)
            }
        }
        return pieces.takeIf { it.isNotEmpty() }
    }

    @Synchronized
    fun writeValidatedKeywords(
        tokensFile: File,
        keywordsFile: File,
        phrases: List<WakePhrase>,
    ): List<String> {
        val vocabulary = readVocabulary(tokensFile)
        val validLines = mutableListOf<String>()
        phrases.asSequence().filter(WakePhrase::enabled).forEach { phrase ->
            val normalized = WakeWord.normalizePhrase(phrase.phrase).uppercase(Locale.ROOT)
            val tokens = tokenizePhrase(phrase.phrase, vocabulary)
            if (tokens == null) {
                Log.w(TAG, "Skipping wake phrase that is not representable by the bundled BPE vocabulary: ${phrase.phrase}")
            } else {
                validLines += "${tokens.joinToString(" ")} @$normalized"
            }
        }
        check(validLines.isNotEmpty()) {
            "No enabled wake phrase can be represented by the bundled BPE vocabulary."
        }
        validateKeywordLines(validLines, vocabulary)

        val temporary = File(keywordsFile.parentFile, "${keywordsFile.name}.tmp")
        try {
            check(temporary.parentFile?.isDirectory == true || temporary.parentFile?.mkdirs() == true) {
                "Could not create wake-word keyword directory."
            }
            FileOutputStream(temporary).use { output ->
                output.write(validLines.joinToString(separator = "\n", postfix = "\n").toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            Files.move(
                temporary.toPath(),
                keywordsFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
            )
        } finally {
            temporary.delete()
        }
        return validLines
    }

    fun validateKeywordLines(lines: List<String>, vocabulary: Set<String>) {
        check(lines.isNotEmpty()) { "Wake-word keywords file is empty." }
        lines.forEach { line ->
            val separator = line.indexOf('@')
            check(separator > 0 && separator < line.lastIndex && separator == line.lastIndexOf('@')) {
                "Wake-word keyword line has an invalid format."
            }
            val pieces = line.substring(0, separator).trim().split(Regex("\\s+"))
            check(pieces.isNotEmpty() && pieces.all(vocabulary::contains)) {
                "Wake-word keyword line contains a token missing from tokens.txt."
            }
        }
    }

    fun validateKeywordFile(tokensFile: File, keywordsFile: File) {
        validateKeywordLines(keywordsFile.readLines(), readVocabulary(tokensFile))
    }

    private fun readVocabulary(tokensFile: File): Set<String> {
        check(tokensFile.isFile && tokensFile.length() > 0L) {
            "Wake-word tokens.txt is missing or empty."
        }
        val vocabulary = tokensFile.useLines { lines ->
            lines.mapNotNull { line ->
                val separator = line.lastIndexOf(' ')
                if (separator <= 0 || line.substring(separator + 1).toIntOrNull() == null) {
                    null
                } else {
                    line.substring(0, separator)
                }
            }.toSet()
        }
        check(vocabulary.isNotEmpty()) { "Wake-word tokens.txt has no valid vocabulary entries." }
        return vocabulary
    }
}
