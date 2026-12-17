package com.zero.assistant.data

import kotlin.math.max
import kotlin.math.min

internal object BotBubbleDragPolicy {
    fun isInDismissZone(
        x: Float,
        y: Float,
        size: Float,
        targetCenterX: Float,
        targetCenterY: Float,
        targetRadius: Float,
    ): Boolean {
        val centerX = x + size / 2f
        val centerY = y + size / 2f
        val dx = centerX - targetCenterX
        val dy = centerY - targetCenterY
        return dx * dx + dy * dy <= targetRadius * targetRadius
    }

    fun isMoreThanHalfOffScreen(
        x: Int,
        y: Int,
        size: Int,
        screenWidth: Int,
        screenHeight: Int,
    ): Boolean {
        if (size <= 0 || screenWidth <= 0 || screenHeight <= 0) return false
        val visibleWidth = (min(x + size, screenWidth) - max(x, 0)).coerceAtLeast(0)
        val visibleHeight = (min(y + size, screenHeight) - max(y, 0)).coerceAtLeast(0)
        return visibleWidth.toLong() * visibleHeight < size.toLong() * size / 2L
    }
}
