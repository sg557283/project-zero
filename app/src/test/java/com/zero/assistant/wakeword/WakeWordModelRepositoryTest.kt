package com.zero.assistant.wakeword

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.rules.TemporaryFolder
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class WakeWordModelRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val vocabulary = setOf("▁HE", "Y", "▁", "Z", "ER", "O", "▁O", "K", "▁S", "H", "RE", "E")

    @Test
    fun greedilyTokenizesEachWordUsingOnlyVocabularyPieces() {
        assertEquals(
            listOf("▁HE", "Y", "▁", "Z", "ER", "O"),
            WakeWordModelRepository.tokenizePhrase("Hey ZERO", vocabulary),
        )
        assertEquals(
            listOf("▁HE", "Y", "▁S", "H", "RE", "E"),
            WakeWordModelRepository.tokenizePhrase("Hey Shree", vocabulary),
        )
        assertNull(WakeWordModelRepository.tokenizePhrase("Hey unsupported", vocabulary))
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

        val lines = WakeWordModelRepository.writeValidatedKeywords(tokens, keywords, phrases)

        assertEquals(listOf("▁HE Y ▁ Z ER O @HEY ZERO"), lines)
        assertEquals(lines, keywords.readLines())
        WakeWordModelRepository.validateKeywordFile(tokens, keywords)
    }

    @Test
    fun rejectsKeywordPiecesAbsentFromTokensFile() {
        assertThrows(IllegalStateException::class.java) {
            WakeWordModelRepository.validateKeywordLines(listOf("▁HE Y UNKNOWN @HEY"), vocabulary)
        }
    }

    @Test
    fun rejectsValidPiecesThatDoNotTokenizeTheKeywordSuffix() {
        assertThrows(IllegalStateException::class.java) {
            WakeWordModelRepository.validateKeywordLines(listOf("▁HE Y @HEY ZERO"), vocabulary)
        }
    }

    @Test
    fun ensureSherpaFilesRestoresExactBundledPreTokenizedKeywords() {
        val context = RuntimeEnvironment.getApplication()
        val bundledKeywords = context.assets.open("voice-models/sherpa-kws/keywords.txt").use { it.readBytes() }
        val files = WakeWordModelRepository.ensureSherpaFiles(context)

        assertArrayEquals(bundledKeywords, files.keywords.readBytes())
        WakeWordModelRepository.validateKeywordFile(files.tokens, files.keywords)
    }

    @Test
    fun migratesAnExistingWakeModelDirectoryIntoTheStandardRoot() {
        val context = RuntimeEnvironment.getApplication()
        val oldDirectory = File(context.filesDir, "wakewords/sherpa").apply { mkdirs() }
        val oldModel = File(oldDirectory, "encoder.int8.onnx").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val newRoot = WakeWordModelRepository.kwsRoot(context)

        assertEquals(true, File(newRoot, oldModel.name).isFile)
        assertEquals(false, oldDirectory.exists())
    }
}
