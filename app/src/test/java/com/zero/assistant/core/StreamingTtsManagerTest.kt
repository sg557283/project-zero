package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamingTtsManagerTest {
    @Test
    fun emitsSentencesAsSoonAsPunctuationArrivesAcrossChunks() {
        val sentences = mutableListOf<String>()
        val manager = StreamingTtsManager { sentences.add(it) }

        manager.accept("Hello")
        manager.accept(" there. How are")
        manager.accept(" you?")

        assertEquals(listOf("Hello there.", "How are you?"), sentences)
    }

    @Test
    fun handlesHindiSentenceEndingsDecimalsAndFinalUnpunctuatedText() {
        val sentences = mutableListOf<String>()
        val manager = StreamingTtsManager { sentences.add(it) }

        manager.accept("Value 3.14। अगला!")
        manager.accept(" Final thought")
        manager.finish()

        assertEquals(listOf("Value 3.14।", "अगला!", "Final thought"), sentences)
    }

    @Test
    fun doesNotSplitDecimalWhenTheStreamEndsAChunkAfterThePoint() {
        val sentences = mutableListOf<String>()
        val manager = StreamingTtsManager { sentences.add(it) }

        manager.accept("The value is 3.")
        assertEquals(emptyList<String>(), sentences)
        manager.accept("14. Next")

        assertEquals(listOf("The value is 3.14."), sentences)
    }
}
