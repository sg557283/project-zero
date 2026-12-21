package com.zero.assistant.wakeword

import com.zero.assistant.core.WakePhrase
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WakeWordModelManagerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val vocabulary = setOf("▁HE", "Y", "▁", "Z", "ER", "O", "▁O", "K", "▁S", "H", "RE", "E")

    @Test
    fun greedilyTokenizesEachWordUsingOnlyVocabularyPieces() {
        assertEquals(
            listOf("▁HE", "Y", "▁", "Z", "ER", "O"),
            WakeWordModelManager.tokenizePhrase("Hey ZERO", vocabulary),
        )
        assertEquals(
            listOf("▁HE", "Y", "▁S", "H", "RE", "E"),
            WakeWordModelManager.tokenizePhrase("Hey Shree", vocabulary),
        )
        assertNull(WakeWordModelManager.tokenizePhrase("Hey unsupported", vocabulary))
    }

    @Test
    fun writesOnlyRepresentablePhrasesAndValidatesTheResultingFile() {
        val directory = temporaryFolder.newFolder()
        val tokens = File(directory, "tokens.txt").apply {
            writeText(vocabulary.joinToString("\n") { "$it ${vocabulary.indexOf(it)}" })
        }
        val keywords = File(directory, "keywords.txt")
        val phrases = listOf(
            WakePhrase("default-0", "Hey ZERO", true, true),
            WakePhrase("custom-1", "Unsupported phrase", true),
        )

        val lines = WakeWordModelManager.writeValidatedKeywords(tokens, keywords, phrases)

        assertEquals(listOf("▁HE Y ▁ Z ER O @HEY ZERO"), lines)
        assertEquals(lines, keywords.readLines())
        WakeWordModelManager.validateKeywordFile(tokens, keywords)
    }

    @Test
    fun rejectsKeywordPiecesAbsentFromTokensFile() {
        assertThrows(IllegalStateException::class.java) {
            WakeWordModelManager.validateKeywordLines(listOf("▁HE Y UNKNOWN @HEY"), vocabulary)
        }
    }
}
