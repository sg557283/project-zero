package com.zero.assistant.data

internal data class BotBubbleMenuPosition(
    val coinX: Int,
    val coinY: Int,
    val windowX: Int,
    val windowY: Int,
    val windowWidth: Int,
    val menuOffsetX: Int,
    val coinOffsetX: Int,
    val menuAbove: Boolean,
)

internal object BotBubbleMenuPositioning {
    fun calculate(
        bubbleX: Int,
        bubbleY: Int,
        bubbleSize: Int,
        menuWidth: Int,
        menuHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        padding: Int,
    ): BotBubbleMenuPosition {
        require(bubbleSize > 0 && menuWidth >= bubbleSize && menuHeight > 0)
        require(screenWidth > 0 && screenHeight > 0 && padding >= 0)

        val safePaddingX = padding.coerceAtMost((screenWidth - menuWidth).coerceAtLeast(0) / 2)
        val safePaddingY = padding.coerceAtMost((screenHeight - menuHeight).coerceAtLeast(0) / 2)
        val safeBubbleX = bubbleX.coerceIn(0, (screenWidth - bubbleSize).coerceAtLeast(0))
        val safeBubbleY = bubbleY.coerceIn(0, (screenHeight - bubbleSize).coerceAtLeast(0))

        val maxMenuX = (screenWidth - menuWidth - safePaddingX).coerceAtLeast(safePaddingX)
        val desiredMenuX = safeBubbleX - (menuWidth - bubbleSize) / 2
        val menuX = desiredMenuX.coerceIn(safePaddingX, maxMenuX)
        val windowX = minOf(safeBubbleX, menuX)
        val menuOffsetX = menuX - windowX
        val coinOffsetX = safeBubbleX - windowX
        val windowWidth = maxOf(menuX + menuWidth, safeBubbleX + bubbleSize) - windowX

        val totalHeight = bubbleSize + menuHeight
        val belowFits = safeBubbleY + totalHeight <= screenHeight - safePaddingY
        val aboveFits = safeBubbleY - menuHeight >= safePaddingY
        val menuAbove = when {
            !belowFits && aboveFits -> true
            belowFits -> false
            aboveFits -> true
            else -> safeBubbleY - safePaddingY >
                screenHeight - safePaddingY - (safeBubbleY + bubbleSize)
        }
        val menuY = if (menuAbove) {
            (safeBubbleY - menuHeight).coerceIn(
                safePaddingY,
                (screenHeight - menuHeight - safePaddingY).coerceAtLeast(safePaddingY),
            )
        } else {
            safeBubbleY
        }

        return BotBubbleMenuPosition(
            coinX = safeBubbleX,
            coinY = safeBubbleY,
            windowX = windowX,
            windowY = minOf(safeBubbleY, menuY),
            windowWidth = windowWidth,
            menuOffsetX = menuOffsetX,
            coinOffsetX = coinOffsetX,
            menuAbove = menuAbove,
        )
    }
}
