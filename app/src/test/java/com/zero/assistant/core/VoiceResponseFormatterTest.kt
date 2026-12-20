package com.zero.assistant.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.zero.assistant.voice.VoiceResponseFormatter

class VoiceResponseFormatterTest {
    @Test
    fun detectsExplanationIntentsCaseInsensitively() {
        assertTrue(VoiceResponseFormatter.isExplanationRequest("Please explain this"))
        assertTrue(VoiceResponseFormatter.isExplanationRequest("DETAIL MEIN samjhao"))
        assertTrue(VoiceResponseFormatter.isExplanationRequest("Why does this happen?"))
        assertFalse(VoiceResponseFormatter.isExplanationRequest("What is the weather?"))
    }

    @Test
    fun formatsLocalDeviceActionsAsMicroReplies() {
        assertEquals(
            "Torch on.",
            VoiceResponseFormatter.formatLocalResponse(
                "turn on flashlight",
                "Flashlight is now on after opening the camera permissions.",
            ),
        )
        assertEquals(
            "Wi-Fi off.",
            VoiceResponseFormatter.formatLocalResponse(
                "turn off Wi-Fi",
                "Opening Android Wi-Fi settings so you can confirm the change.",
            ),
        )
        assertEquals(
            "Permission needed.",
            VoiceResponseFormatter.formatLocalResponse(
                "open camera",
                "Camera permission was denied by Android.",
            ),
        )
    }

    @Test
    fun removesMarkdownAndEmojisForSpeech() {
        assertEquals(
            "Hello. This is short!",
            VoiceResponseFormatter.formatForSpeech("**Hello.**\n- This is short! 🙂"),
        )
    }
}
