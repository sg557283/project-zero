package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Test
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
}
