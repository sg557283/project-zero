package com.zero.assistant

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.sin

internal enum class BotFaceMode {
    Idle,
    Listening,
    Thinking,
    Speaking,
    ActingOnScreen,
    Success,
    Sad,
}

internal enum class BotOverlayState {
    LISTENING,
    THINKING,
    SPEAKING,
    OFFLINE_ACTION_SUCCESS,
    SURPRISED,
    SAD,
    IDLE,
}

@Composable
internal fun DotMatrixBotFace(
    mode: BotFaceMode,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    amplitude: Float = 0f,
    active: Boolean = true,
    onFaceTap: (() -> Unit)? = null,
) {
    val state = when (mode) {
        BotFaceMode.Listening -> BotOverlayState.LISTENING
        BotFaceMode.Thinking -> BotOverlayState.THINKING
        BotFaceMode.Speaking -> BotOverlayState.SPEAKING
        BotFaceMode.Success -> BotOverlayState.OFFLINE_ACTION_SUCCESS
        BotFaceMode.Sad -> BotOverlayState.SAD
        BotFaceMode.ActingOnScreen -> BotOverlayState.THINKING
        BotFaceMode.Idle -> BotOverlayState.IDLE
    }
    DotMatrixBotFace(state, reduceMotion, modifier, amplitude, active, onFaceTap)
}

@Composable
internal fun DotMatrixBotFace(
    state: BotOverlayState,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    amplitude: Float = 0f,
    active: Boolean = true,
    onFaceTap: (() -> Unit)? = null,
) {
    val transition = rememberInfiniteTransition(label = "living-dot-face")
    val breathe by transition.animateFloat(
        initialValue = if (reduceMotion || !active) 0.5f else 0f,
        targetValue = if (reduceMotion || !active) 0.5f else 1f,
        animationSpec = infiniteRepeatable(tween(2_400), RepeatMode.Reverse),
        label = "face-breathe",
    )
    val motion by transition.animateFloat(
        initialValue = if (reduceMotion || !active) 0.5f else 0f,
        targetValue = if (reduceMotion || !active) 0.5f else 1f,
        animationSpec = infiniteRepeatable(tween(4_200), RepeatMode.Restart),
        label = "face-motion",
    )

    val tapModifier = if (onFaceTap != null) {
        Modifier.clickable(onClick = onFaceTap)
    } else Modifier

    Box(
        modifier
            .then(tapModifier)
            .semantics { contentDescription = "ZERO dot-matrix robot face, ${state.name}" }
            .shadow(16.dp, RoundedCornerShape(18.dp))
            .background(Color(0xE60D0F14), RoundedCornerShape(18.dp))
            .border(
                1.dp,
                Brush.horizontalGradient(
                    listOf(
                        Color(0xFF00E5FF).copy(alpha = 0.82f),
                        Color(0xFF4DE8A7).copy(alpha = 0.70f),
                        Color(0xFF00E676).copy(alpha = 0.58f),
                    ),
                ),
                RoundedCornerShape(18.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val columns = 12
            val rows = 12
            val spacingX = size.width / (columns + 1)
            val spacingY = size.height / (rows + 1)
            val dotRadius = minOf(spacingX, spacingY) * 0.20f
            val breatheOffset = if (reduceMotion) 0f else sin(breathe * Math.PI.toFloat()) * 2.dp.toPx()

            val eyeShift = if (!reduceMotion && state == BotOverlayState.LISTENING) {
                ((motion * 2f - 1f) * 1.2f).toInt()
            } else if (!reduceMotion && state == BotOverlayState.THINKING) {
                ((motion * 2f - 1f) * 3f).toInt()
            } else 0

            val blinkDistance = abs(((motion * 4_200f) % 4_200f) - 3_260f)
            val blink = if (!reduceMotion && blinkDistance < 140f) {
                val pulse = 1f - (blinkDistance / 140f)
                0.12f + pulse * 0.88f
            } else 1f

            val activeDots = mutableSetOf<Pair<Int, Int>>()
            fun setDot(column: Int, row: Int) {
                activeDots.add(column to row)
            }

            fun eyeWide(left: Boolean) {
                val center = if (left) 3 else 9
                for (row in 4..8) {
                    if (!reduceMotion && blink < 0.35f && row in 5..7) continue
                    for (column in center - 2..center + 2) {
                        val edge = abs(column - center)
                        if (row == 4 || row == 8 || edge == 2) setDot(column + eyeShift, row)
                    }
                }
                setDot(center + eyeShift, 6)
            }

            when (state) {
                BotOverlayState.LISTENING -> {
                    eyeWide(true)
                    eyeWide(false)
                    val mouthCenter = 6
                    val level = (amplitude.coerceIn(0f, 1f) * 4f).toInt()
                    for (column in 4..8) {
                        val distance = abs(column - mouthCenter)
                        val height = if (amplitude > 0.02f) (level - distance / 2).coerceIn(1, 3) else 1
                        for (row in (8 - height)..(8 + height)) setDot(column, row)
                    }
                }
                BotOverlayState.THINKING -> {
                    eyeWide(true)
                    eyeWide(false)
                    for (row in 3..9) {
                        val column = ((row + motion * 8f).toInt() % 8) + 2
                        setDot(column, row)
                    }
                    setDot(5, 9)
                    setDot(6, 9)
                    setDot(7, 9)
                }
                BotOverlayState.SPEAKING -> {
                    setDot(3, 4)
                    setDot(4, 3)
                    setDot(5, 4)
                    setDot(8, 3)
                    setDot(9, 4)
                    setDot(10, 4)
                    val mouthLevel = (amplitude.coerceIn(0f, 1f) * 3f).toInt().coerceIn(1, 3)
                    for (bar in 0..4) {
                        val column = 4 + bar
                        val height = ((sin((motion * 8f + bar) * 1.1f) * 0.5f + 0.5f) * mouthLevel).toInt().coerceIn(1, 3)
                        for (row in (9 - height)..9) setDot(column, row)
                    }
                }
                BotOverlayState.OFFLINE_ACTION_SUCCESS -> {
                    setDot(3, 4)
                    setDot(4, 3)
                    setDot(9, 4)
                    setDot(10, 3)
                    for (column in 4..8) setDot(column, 9 - abs(column - 6) / 3)
                }
                BotOverlayState.SURPRISED -> {
                    eyeWide(true)
                    eyeWide(false)
                    setDot(6, 7)
                    setDot(6, 8)
                    setDot(6, 9)
                }
                BotOverlayState.SAD -> {
                    setDot(3, 5)
                    setDot(4, 6)
                    setDot(9, 6)
                    setDot(10, 5)
                    for (column in 4..8) setDot(column, 9 + abs(column - 6) / 3)
                }
                BotOverlayState.IDLE -> {
                    eyeWide(true)
                    eyeWide(false)
                    setDot(5, 9)
                    setDot(6, 9)
                    setDot(7, 9)
                }
            }

            for (row in 1..rows - 1) {
                for (column in 1..columns - 1) {
                    val nx = column - (columns / 2f)
                    val ny = row - (rows / 2f)
                    val circle = (nx * nx) / 24f + (ny * ny) / 24f
                    if (circle > 1f) continue
                    val x = (column * spacingX)
                    val y = (row * spacingY) + breatheOffset
                    val activeDot = activeDots.contains(column to row)
                    val accent = (column + row) % 5 == 0
                    val baseColor = when (state) {
                        BotOverlayState.OFFLINE_ACTION_SUCCESS -> if (accent) Color(0xFF00E5FF) else Color(0xFF00E676)
                        BotOverlayState.SPEAKING -> if (accent) Color(0xFF00E5FF) else Color(0xFF79F2C0)
                        BotOverlayState.SAD -> if (accent) Color(0xFF8B5CF6) else Color(0xFF94A3B8)
                        else -> if (accent) Color(0xFF8B5CF6) else Color(0xFF22D3EE)
                    }
                    val alpha = if (activeDot) 0.96f else 0.08f
                    val radiusScale = if (activeDot) {
                        1f + (if (state == BotOverlayState.THINKING) sin((row + column + motion * 8f) * 0.8f) * 0.12f else 0f)
                    } else 0.74f

                    if (activeDot) {
                        drawCircle(baseColor.copy(alpha = 0.16f), dotRadius * 2.4f * radiusScale, Offset(x, y))
                    }
                    drawCircle(baseColor.copy(alpha = alpha), dotRadius * radiusScale, Offset(x, y))
                }
            }
        }
    }
}
