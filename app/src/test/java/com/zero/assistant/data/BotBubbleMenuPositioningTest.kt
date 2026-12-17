package com.zero.assistant.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BotBubbleMenuPositioningTest {
    @Test
    fun keepsCoinAtItsPositionAndMenuInsideRightScreenEdge() {
        val placement = BotBubbleMenuPositioning.calculate(
            bubbleX = 360,
            bubbleY = 180,
            bubbleSize = 60,
            menuWidth = 160,
            menuHeight = 216,
            screenWidth = 420,
            screenHeight = 840,
            padding = 12,
        )

        assertEquals(360, placement.coinX)
        assertEquals(180, placement.coinY)
        assertEquals(248, placement.windowX)
        assertEquals(172, placement.windowWidth)
        assertEquals(0, placement.menuOffsetX)
        assertEquals(112, placement.coinOffsetX)
        assertTrue(placement.windowX + placement.menuOffsetX >= 12)
        assertTrue(placement.windowX + placement.menuOffsetX + 160 <= 408)
        assertTrue(placement.coinX >= 0 && placement.coinX + 60 <= 420)
    }

    @Test
    fun opensMenuAboveCoinWhenThereIsNotEnoughRoomBelow() {
        val placement = BotBubbleMenuPositioning.calculate(
            bubbleX = 180,
            bubbleY = 720,
            bubbleSize = 60,
            menuWidth = 160,
            menuHeight = 216,
            screenWidth = 420,
            screenHeight = 840,
            padding = 12,
        )

        assertTrue(placement.menuAbove)
        assertEquals(180, placement.coinX)
        assertEquals(720, placement.coinY)
        assertTrue(placement.windowY >= 12)
    }

    @Test
    fun keepsLeftEdgeCoinVisibleWhileMenuRespectsScreenPadding() {
        val placement = BotBubbleMenuPositioning.calculate(
            bubbleX = 0,
            bubbleY = 180,
            bubbleSize = 60,
            menuWidth = 160,
            menuHeight = 216,
            screenWidth = 420,
            screenHeight = 840,
            padding = 12,
        )

        assertEquals(0, placement.coinX)
        assertEquals(0, placement.windowX)
        assertEquals(12, placement.menuOffsetX)
        assertTrue(placement.windowX + placement.menuOffsetX >= 12)
        assertTrue(placement.windowX + placement.menuOffsetX + 160 <= 408)
    }
}
