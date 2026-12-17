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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput

internal object BotBubbleMenuMetrics {
    const val WIDTH_DP = 160
    const val HEIGHT_DP = 216
}

@Composable
internal fun BotBubbleOverlay(
    state: BotOverlayState,
    amplitude: Float,
    caption: String?,
    reduceMotion: Boolean,
    onDoubleTap: () -> Unit,
    onLongPressAction: (RadialBubbleAction) -> Unit = {},
    menuAbove: Boolean = false,
    menuOffsetXPx: Int = 0,
    coinOffsetXPx: Int = 0,
    expandedWindowWidthPx: Int = 0,
    onMenuExpandedChange: (Boolean) -> Unit = {},
    sensitiveAppForeground: Boolean = false,
) {
    if (sensitiveAppForeground) return
    val context = LocalContext.current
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
        BotOverlayState.SAD -> listOf(Color(0xFF94A3B8), Color(0xFF8B5CF6))
        BotOverlayState.IDLE -> listOf(Color(0xFF00E5D4), Color(0xFF8B5CF6))
    }
    val radialExpanded = remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val menuOffset = with(density) { menuOffsetXPx.toDp() }
    val coinOffset = with(density) { coinOffsetXPx.toDp() }
    val expandedWidth = with(density) { expandedWindowWidthPx.toDp() }

    Box {
    Column(
        modifier = if (radialExpanded.value) Modifier.width(expandedWidth) else Modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (radialExpanded.value && menuAbove) {
            Box(Modifier.width(expandedWidth).height(BotBubbleMenuMetrics.HEIGHT_DP.dp)) {
                QuickActionPill(
                    menuAbove = true,
                    modifier = Modifier.offset(x = menuOffset),
                    onAction = {
                        radialExpanded.value = false
                        onMenuExpandedChange(false)
                        onLongPressAction(it)
                    },
                )
            }
        }
        Box(
            if (radialExpanded.value) Modifier.width(expandedWidth).height(60.dp) else Modifier.size(60.dp),
        ) {
            Box(
                Modifier
                    .offset(x = if (radialExpanded.value) coinOffset else 0.dp)
                    .size(60.dp)
                    .shadow(16.dp, CircleShape, spotColor = stateColors.first().copy(alpha = 0.35f))
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = {
                                radialExpanded.value = true
                                onMenuExpandedChange(true)
                            },
                            onDoubleTap = { onDoubleTap() },
                            onLongPress = {
                                radialExpanded.value = true
                                onMenuExpandedChange(true)
                            },
                            onPress = { tryAwaitRelease() },
                        )
                    }
                    .background(Color(0xFF080A0F), CircleShape)
                    .border(
                        BorderStroke(2.dp, Brush.sweepGradient(stateColors)),
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                BotAvatarFace(
                    style = BotAvatarPreferences.style(context),
                    state = state,
                    amplitude = amplitude,
                    reduceMotion = reduceMotion,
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
        }
        if (radialExpanded.value && !menuAbove) {
            Box(Modifier.width(expandedWidth).height(BotBubbleMenuMetrics.HEIGHT_DP.dp)) {
                QuickActionPill(
                    menuAbove = false,
                    modifier = Modifier.offset(x = menuOffset),
                    onAction = {
                        radialExpanded.value = false
                        onMenuExpandedChange(false)
                        onLongPressAction(it)
                    },
                )
            }
        }

        if (!radialExpanded.value && !caption.isNullOrBlank()) {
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

internal enum class RadialBubbleAction {
    READ_SCREEN,
    TRANSLATE_SCREEN,
    VOICE_LISTEN,
    VIP_ALERTS,
    CLOSE,
}

@Composable
private fun QuickActionPill(
    menuAbove: Boolean,
    modifier: Modifier,
    onAction: (RadialBubbleAction) -> Unit,
) {
    Surface(
        modifier = modifier
            .then(if (menuAbove) Modifier.padding(bottom = 8.dp) else Modifier.padding(top = 8.dp))
            .width(BotBubbleMenuMetrics.WIDTH_DP.dp),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF2080A0F),
        border = BorderStroke(
            1.dp,
            Brush.linearGradient(
                listOf(Color(0xFF00E5D4).copy(alpha = 0.5f), Color(0xFF8B5CF6).copy(alpha = 0.5f)),
            ),
        ),
        shadowElevation = 10.dp,
    ) {
        Column(
            Modifier.padding(8.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "Read Screen" to RadialBubbleAction.READ_SCREEN,
                "Translate" to RadialBubbleAction.TRANSLATE_SCREEN,
                "Listen" to RadialBubbleAction.VOICE_LISTEN,
                "VIP Alerts" to RadialBubbleAction.VIP_ALERTS,
                "Close (X)" to RadialBubbleAction.CLOSE,
            ).forEach { (label, action) ->
                Surface(
                    onClick = { onAction(action) },
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    shape = CircleShape,
                    color = Color(0xFF121621),
                    border = BorderStroke(
                        1.dp,
                        Brush.linearGradient(
                            listOf(Color(0xFF00E5D4).copy(alpha = 0.35f), Color(0xFF8B5CF6).copy(alpha = 0.35f)),
                        ),
                    ),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, color = Color.White, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}
