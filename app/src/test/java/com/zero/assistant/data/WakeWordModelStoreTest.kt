package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordModelStoreTest {
    @Test
    fun registryMetadataRoundTrips() {
        val json = """[{"id":"test-id","displayName":"Hey Buddy","engineType":"OPEN_WAKE_WORD","filePath":"/data/wakewords/openwakeword/hey_buddy.onnx","sensitivity":0.42,"enabled":true}]"""
        val restored = WakeWordRegistry.parse(json)

        assertEquals(
            listOf(
                WakeWordRegistryEntry(
                    id = "test-id",
                    displayName = "Hey Buddy",
                    engineType = WakeWordEngineType.OPEN_WAKE_WORD,
                    filePath = "/data/wakewords/openwakeword/hey_buddy.onnx",
                    sensitivity = 0.42f,
                    enabled = true,
                ),
            ),
            restored,
        )
    }
}
