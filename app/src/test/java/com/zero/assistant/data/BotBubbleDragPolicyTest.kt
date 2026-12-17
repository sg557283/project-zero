package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BotBubbleDragPolicyTest {
    @Test
    fun keepsBubbleOnScreenAndDismissesOnlyWhenMoreThanHalfIsOffscreen() {
        assertFalse(BotBubbleDragPolicy.isMoreThanHalfOffScreen(100, 100, 60, 400, 800))
        assertFalse(BotBubbleDragPolicy.isMoreThanHalfOffScreen(-30, 100, 60, 400, 800))
        assertTrue(BotBubbleDragPolicy.isMoreThanHalfOffScreen(-31, 100, 60, 400, 800))
        assertTrue(BotBubbleDragPolicy.isMoreThanHalfOffScreen(371, 400, 60, 400, 800))
    }

    @Test
    fun dismissZoneRequiresExplicitDropNearTheBottomTarget() {
        assertTrue(BotBubbleDragPolicy.isInDismissZone(170f, 690f, 60f, 200f, 720f, 48f))
        assertFalse(BotBubbleDragPolicy.isInDismissZone(0f, 0f, 60f, 200f, 720f, 48f))
    }
}
