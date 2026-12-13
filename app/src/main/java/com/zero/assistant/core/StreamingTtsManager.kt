package com.zero.assistant.core

class StreamingTtsManager(
    private val onSentenceReady: (String) -> Unit,
) {
    private val pending = StringBuilder()

    fun accept(text: String) {
        pending.append(text)
        emitCompletedSentences()
    }

    fun finish() {
        val remainder = pending.toString().trim()
        pending.clear()
        if (remainder.isNotEmpty()) onSentenceReady(remainder)
    }

    private fun emitCompletedSentences() {
        var sentenceStart = 0
        var index = 0
        while (index < pending.length) {
            val character = pending[index]
            val decimalPoint = character == '.' &&
                index > 0 && index + 1 < pending.length &&
                pending[index - 1].isDigit() && pending[index + 1].isDigit()
            val hasFollowingWhitespace = index + 1 < pending.length && pending[index + 1].isWhitespace()
            val terminalPunctuation = character in IMMEDIATE_ENDINGS &&
                (index + 1 == pending.length || hasFollowingWhitespace)
            val isBoundary = character in SENTENCE_ENDINGS && !decimalPoint &&
                (hasFollowingWhitespace || terminalPunctuation)
            if (isBoundary) {
                val sentence = pending.substring(sentenceStart, index + 1).trim()
                if (sentence.isNotEmpty()) onSentenceReady(sentence)
                sentenceStart = index + 1
                while (sentenceStart < pending.length && pending[sentenceStart].isWhitespace()) {
                    sentenceStart += 1
                }
                index = sentenceStart
            } else {
                index += 1
            }
        }
        if (sentenceStart > 0) pending.delete(0, sentenceStart)
    }

    private companion object {
        val SENTENCE_ENDINGS = setOf('.', '?', '!', '।')
        val IMMEDIATE_ENDINGS = setOf('?', '!', '।')
    }
}
