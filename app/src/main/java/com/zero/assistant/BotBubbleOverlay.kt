package com.zero.assistant

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.Alignment.Companion.TopStart

@Composable
internal fun BotBubbleOverlay(
    state: BotOverlayState,
    amplitude: Float,
    caption: String?,
    reduceMotion: Boolean,
    onSingleTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onLongPressAction: (RadialBubbleAction) -> Unit = {},
) {
    val transition = rememberInfiniteTransition(label = "bubble-glow")
    val glowPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_800, easing = LinearEasing), RepeatMode.Restart),
        label = "bubble-glow-phase",
    )

    val stateColors = when (state) {
        BotOverlayState.LISTENING -> listOf(Color(0xFF00E5D4), Color(0xFF00E5D4))
        BotOverlayState.THINKING, BotOverlayState.SURPRISED -> listOf(Color(0xFF00E5D4), Color(0xFF8B5CF6))
        BotOverlayState.OFFLINE_ACTION_SUCCESS -> listOf(Color(0xFF00E5D4), Color(0xFF8B5CF6))
        BotOverlayState.SPEAKING -> listOf(Color(0xFFFFFFFF), Color(0xFF00E5D4))
        BotOverlayState.IDLE -> listOf(Color(0xFF00E5D4), Color(0xFF8B5CF6))
    }

    val radialExpanded = remember { mutableStateOf(false) }
    val hoverAction = remember { mutableStateOf<RadialBubbleAction?>(null) }

    Box {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(60.dp)
                .shadow(16.dp, CircleShape, spotColor = stateColors.first().copy(alpha = 0.35f))
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onSingleTap() },
                        onDoubleTap = { onDoubleTap() },
                        onLongPress = { radialExpanded.value = true },
                        onPress = {
                            val released = tryAwaitRelease()
                            if (released && radialExpanded.value) {
                                hoverAction.value?.let(onLongPressAction)
                            }
                            radialExpanded.value = false
                        },
                    )
                }
                .background(Color(0xFF080A0F), CircleShape)
                .border(
                    BorderStroke(2.dp, Brush.sweepGradient(stateColors)),
                    CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            DotMatrixBotFace(
                state = state,
                reduceMotion = reduceMotion,
                active = true,
                amplitude = amplitude,
                modifier = Modifier.size(52.dp),
            )
            Canvas(Modifier.fillMaxSize()) {
                val pulse = if (reduceMotion) 0.5f else glowPhase
                val radius = size.minDimension * (0.42f + pulse * 0.035f)
                drawCircle(
                    stateColors.first().copy(alpha = 0.10f),
                    radius = radius,
                    center = Offset(size.width / 2f, size.height / 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx()),
                )
            }
        }

        if (radialExpanded.value) {
            RadialActionButton("UPI", 0, 86f, modifier = this@Box.run { Modifier.align(Alignment.TopStart) }, hoverAction)
            RadialActionButton("TORCH", 1, 86f, modifier = this@Box.run { Modifier.align(Alignment.TopStart) }, hoverAction)
            RadialActionButton("SLEEP", 2, 86f, modifier = this@Box.run { Modifier.align(Alignment.TopStart) }, hoverAction)
            RadialActionButton("SCAN SCREEN", 3, 92f, modifier = this@Box.run { Modifier.align(Alignment.TopStart) }, hoverAction)
        }

        if (!caption.isNullOrBlank()) {
            Surface(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .widthIn(max = 180.dp)
                    .heightIn(min = 28.dp),
                shape = RoundedCornerShape(20.dp),
                color = Color(0xF2080A0F),
                border = BorderStroke(1.dp, Color(0xFF00E5D4).copy(alpha = 0.3f)),
                shadowElevation = 8.dp,
            ) {
                Text(
                    caption,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 11.sp,
                    color = Color.White,
                )
            }
        }
    }
    }
}

internal enum class RadialBubbleAction { UPI_SCANNER, FLASHLIGHT, SLEEP_SETTINGS, SCAN_SCREEN }

@Composable
private fun RadialActionButton(
    label: String,
    index: Int,
    radius: Float,
    modifier: Modifier,
    hoverAction: androidx.compose.runtime.MutableState<RadialBubbleAction?>,
) {
    val angle = (-150f + index * 60f) * (Math.PI.toFloat() / 180f)
    val x = kotlin.math.cos(angle) * radius
    val y = kotlin.math.sin(angle) * radius
    val action = when (index) {
        0 -> RadialBubbleAction.UPI_SCANNER
        1 -> RadialBubbleAction.FLASHLIGHT
        2 -> RadialBubbleAction.SLEEP_SETTINGS
        else -> RadialBubbleAction.SCAN_SCREEN
    }
    Box(
        modifier
            .offset(x.dp, y.dp)
            .size(if (action == RadialBubbleAction.SCAN_SCREEN) 54.dp else 36.dp)
            .background(Color(0xF2080A0F), CircleShape)
            .border(BorderStroke(1.dp, Color(0xFF00E5D4).copy(alpha = 0.55f)), CircleShape)
            .pointerInput(action) {
                detectTapGestures(onTap = { hoverAction.value = action })
            },
        contentAlignment = Alignment.Center,
    ) { Text(label, fontSize = if (action == RadialBubbleAction.SCAN_SCREEN) 6.sp else 8.sp, maxLines = 1) }
}
