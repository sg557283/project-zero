package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.charset.StandardCharsets

class WakeWordModelStoreTest {
    @Test
    fun registryMetadataRoundTrips() {
        val entries = listOf(
            WakeWordRegistryEntry(
                id = "test-id",
                displayName = "Hey Buddy",
                engineType = WakeWordEngineType.OPEN_WAKE_WORD,
                filePath = "/data/wakewords/openwakeword/hey_buddy.onnx",
                sensitivity = 0.42f,
                enabled = true,
            ),
        )
        val directory = Files.createTempDirectory("wakeword-test")
        val registryFile = directory.resolve("registry.json")
        try {
            Files.write(registryFile, WakeWordRegistry.encode(entries).toByteArray(StandardCharsets.UTF_8))
            val restored = WakeWordRegistry.parse(
                Files.readAllBytes(registryFile).toString(StandardCharsets.UTF_8),
            )

            assertEquals(entries, restored)
        } finally {
            Files.deleteIfExists(registryFile)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun modelValidationRejectsMissingAndEmptyFiles() {
        val directory = Files.createTempDirectory("wakeword-model-test").toFile()
        val files = (0 until 7).map { File(directory, "model-$it") }
        try {
            files.forEach { it.writeBytes(byteArrayOf(1)) }
            val models = WakeWordModelFiles(
                encoder = files[0],
                decoder = files[1],
                joiner = files[2],
                tokens = files[3],
                keywords = files[4],
                bpe = files[5],
                vad = files[6],
            )
            assertTrue(models.isValid())

            files[3].writeBytes(byteArrayOf())
            assertFalse(models.isValid())

            files[3].writeBytes(byteArrayOf(1))
            files[6].delete()
            assertFalse(models.isValid())
        } finally {
            directory.deleteRecursively()
        }
    }
}
