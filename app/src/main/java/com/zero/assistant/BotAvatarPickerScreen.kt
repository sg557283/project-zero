package com.zero.assistant

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun BotAvatarPickerScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var selectedStyle by remember { mutableStateOf(BotAvatarPreferences.style(context)) }

    Column(
        modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Bot Face & Design Style", style = MaterialTheme.typography.titleLarge)
        Text(
            "The same style is used on the Home hero and the 60.dp floating bot coin.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        BotAvatarFace(
            style = selectedStyle,
            state = BotOverlayState.IDLE,
            modifier = Modifier.align(Alignment.CenterHorizontally).size(112.dp),
        )
        BotAvatarStyle.entries.forEach { style ->
            Surface(
                modifier = Modifier.fillMaxWidth().clickable {
                    selectedStyle = style
                    BotAvatarPreferences.saveStyle(context, style)
                },
                shape = RoundedCornerShape(18.dp),
                color = if (selectedStyle == style) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (selectedStyle == style) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = selectedStyle == style,
                        onClick = {
                            selectedStyle = style
                            BotAvatarPreferences.saveStyle(context, style)
                        },
                    )
                    Column(Modifier.weight(1f)) {
                        Text(style.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            style.description,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BotAvatarFace(
    style: BotAvatarStyle,
    state: BotOverlayState,
    modifier: Modifier = Modifier,
    amplitude: Float = 0f,
    reduceMotion: Boolean = false,
) {
    val context = LocalContext.current
    var spec by remember(context) { mutableStateOf<BotAvatarSpec?>(null) }
    LaunchedEffect(context) {
        spec = withContext(Dispatchers.IO) { BotAvatarSpecRepository.load(context) }
    }
    val avatar = remember(spec, style) { spec?.avatars?.firstOrNull { it.id == style.specId() } }
    val transition = rememberInfiniteTransition(label = "mandala-avatar-motion")
    val animation = avatar?.animation ?: BotAvatarAnimation()
    val scale by transition.animateFloat(
        initialValue = animation?.breathingMinScale ?: animation?.idle_zoom_min ?: 0.96f,
        targetValue = animation?.breathingMaxScale ?: animation?.idle_zoom_max ?: 1.04f,
        animationSpec = infiniteRepeatable(
            tween(
                (animation?.breathingPeriodMs ?: animation?.idle_pulse_duration_ms ?: 2_400) / 2,
                easing = LinearEasing,
            ),
            RepeatMode.Reverse,
        ),
        label = "mandala-breathing",
    )
    val outerRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart),
        label = "mandala-rotation",
    )
    val innerRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = -360f,
        animationSpec = infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart),
        label = "mandala-counter-rotation",
    )

    if (avatar == null) {
        MandalaFallback(modifier, reduceMotion, outerRotation)
        return
    }
    when (style) {
        BotAvatarStyle.MANDALA_GEOMETRIC_ORB -> Canvas(
            modifier.graphicsLayer {
                val speakingScale = if (state == BotOverlayState.SPEAKING) {
                    amplitude.coerceIn(0f, 1f) * ((animation.speaking_zoom_max ?: 1.10f) - scale)
                } else 0f
                val appliedScale = if (reduceMotion) 1f else scale + speakingScale
                scaleX = appliedScale
                scaleY = appliedScale
            },
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.43f
            val colors = avatar.colors
            drawCircle(Color(colorInt(colors.base, "#080A0F")), radius * 1.12f, center)
            val rings = avatar.concentric_rings ?: 6
            val petals = avatar.petals_per_ring ?: 12
            val ringColors = listOf(
                colors.inner_lotus ?: "#F43F5E",
                colors.mid_scallops ?: "#00E5D4",
                colors.outer_petals ?: "#8B5CF6",
            )
            val audioExpansion = if (state == BotOverlayState.SPEAKING) {
                amplitude.coerceIn(0f, 1f) * radius * 0.06f
            } else 0f
            for (ring in 1..rings) {
                val ringRadius = radius * ring / rings + if (ring == rings) audioExpansion else 0f
                val colorHex = ringColors[(ring - 1) % ringColors.size]
                val color = Color(colorInt(colorHex, "#00E5D4"))
                val ringRotation = if (reduceMotion) 0f else {
                    outerRotation * if (ring % 2 == 0) -1f else 1f
                }
                drawCircle(
                    color.copy(alpha = 0.84f),
                    ringRadius,
                    center,
                    style = Stroke((1.1f + ring * 0.24f).dp.toPx()),
                )
                val petalRadius = radius * (0.36f + 0.56f * ring / rings)
                repeat(petals) { index ->
                    val angle = (
                        index * (360f / petals) + ringRotation +
                            (ring % 2) * (180f / petals)
                        ) * PI.toFloat() / 180f
                    val point = Offset(
                        center.x + cos(angle) * petalRadius,
                        center.y + sin(angle) * petalRadius,
                    )
                    val innerRadius = petalRadius - radius * 0.10f
                    drawLine(
                        color.copy(alpha = 0.72f),
                        Offset(center.x + cos(angle) * innerRadius, center.y + sin(angle) * innerRadius),
                        point,
                        strokeWidth = (0.8f + ring * 0.12f).dp.toPx(),
                    )
                    val nodeColor = when (ring) {
                        1 -> colors.center_core ?: "#FFFFFF"
                        rings -> colors.mirror_dots ?: "#FACC15"
                        else -> colorHex
                    }
                    drawCircle(Color(colorInt(nodeColor, "#FFFFFF")), (1f + ring * 0.15f).dp.toPx(), point)
                    if (ring == rings) {
                        drawArc(
                            color.copy(alpha = 0.76f),
                            startAngle = index * (360f / petals) + ringRotation - 360f / petals * 0.34f,
                            sweepAngle = 360f / petals * 0.68f,
                            useCenter = false,
                            topLeft = Offset(center.x - petalRadius, center.y - petalRadius),
                            size = androidx.compose.ui.geometry.Size(petalRadius * 2f, petalRadius * 2f),
                            style = Stroke(1.2f.dp.toPx()),
                        )
                    }
                }
            }
            drawCircle(
                Color(colorInt(colors.inner_lotus, "#F43F5E")).copy(alpha = 0.9f),
                radius * 0.20f,
                center,
                style = Stroke(1.3f.dp.toPx()),
            )
            drawCircle(Color(colorInt(colors.center_core, "#FFFFFF")), radius * 0.11f, center)
        }
        BotAvatarStyle.SACRED_MANDALA -> SacredMandalaCanvas(
            avatar = avatar,
            modifier = modifier,
            state = state,
            amplitude = amplitude,
            reduceMotion = reduceMotion,
            scale = scale,
            outerRotation = outerRotation,
            innerRotation = innerRotation,
        )
        BotAvatarStyle.ARC_REACTOR_3D_CORE -> ArcReactor3dCanvas(
            avatar = avatar,
            modifier = modifier,
            phase = if (reduceMotion) 0f else outerRotation * 6f,
            state = state,
            amplitude = amplitude,
            reduceMotion = reduceMotion,
        )
    }
}

@Composable
private fun SacredMandalaCanvas(
    avatar: BotAvatarDefinition,
    modifier: Modifier,
    state: BotOverlayState,
    amplitude: Float,
    reduceMotion: Boolean,
    scale: Float,
    outerRotation: Float,
    innerRotation: Float,
) {
    val colors = avatar.colors
    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                val speakingBoost = if (state == BotOverlayState.SPEAKING) {
                    amplitude.coerceIn(0f, 1f) * (avatar.animation.speakingBoostMultiplier ?: 1.6f)
                } else 0f
                val pulse = if (reduceMotion) 1f else scale
                scaleX = pulse + speakingBoost * 0.025f
                scaleY = pulse + speakingBoost * 0.025f
                rotationZ = if (reduceMotion) 0f else outerRotation *
                    (avatar.animation.outerRotationDegPerSec ?: 8f) / 6f
            },
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.44f
            drawCircle(Color(colorInt(colors.softPinkBase, "#F8BBD0")), radius * 1.12f, center)
            val ringColors = listOf(
                colors.magentaRing ?: "#FF1E6E",
                colors.violetRing ?: "#B388FF",
                colors.cyanWave ?: "#00B4D8",
                colors.outerPetal ?: "#7EC8E3",
            )
            for (ring in 1..7) {
                val fraction = ring / 7f
                val ringRadius = radius * fraction
                val colorIndex = when (ring) {
                    1, 3 -> 0
                    2, 5 -> 1
                    4 -> 2
                    else -> 3
                }
                val color = Color(colorInt(ringColors[colorIndex], "#00B4D8"))
                drawCircle(color.copy(alpha = 0.75f), ringRadius, center, style = Stroke((1.1f + ring * 0.2f).dp.toPx()))
                val petals = 16 + ring * 2
                repeat(petals) { index ->
                    val angle = (
                        index * (360f / petals) + (ring % 2) * 180f / petals
                        ) * PI.toFloat() / 180f
                    val outerRadius = radius * (0.30f + fraction * 0.66f)
                    val innerRadius = outerRadius - radius * 0.14f
                    val outer = Offset(
                        center.x + cos(angle) * outerRadius,
                        center.y + sin(angle) * outerRadius,
                    )
                    val inner = Offset(
                        center.x + cos(angle) * innerRadius,
                        center.y + sin(angle) * innerRadius,
                    )
                    drawLine(color.copy(alpha = 0.75f), inner, outer, strokeWidth = (0.8f + ring * 0.12f).dp.toPx())
                    val nodeColor = when (ring) {
                        1 -> colors.centerSilver ?: "#E2E8F0"
                        7 -> colors.goldAccent ?: "#FFD60A"
                        else -> colors.mirrorTint ?: "#E0F7FA"
                    }
                    if (ring == 7) {
                        drawCircle(
                            Color(colorInt(colors.goldAccent, "#FFD60A")),
                            (1.3f + ring * 0.12f).dp.toPx(),
                            Offset(
                                center.x + cos(angle) * radius * 0.72f,
                                center.y + sin(angle) * radius * 0.72f,
                            ),
                        )
                    }
                    drawCircle(Color(colorInt(nodeColor, "#E0F7FA")), (1f + ring * 0.16f).dp.toPx(), outer)
                    if (ring == 7) {
                        val petalColor = if (index % 2 == 0) colors.outerPetal else colors.violetRing
                        val petalCenter = Offset(
                            center.x + cos(angle) * radius * 0.86f,
                            center.y + sin(angle) * radius * 0.86f,
                        )
                        drawCircle(Color(colorInt(petalColor, "#7EC8E3")).copy(alpha = 0.88f), radius * 0.045f, petalCenter)
                    }
                }
            }
            val wavePath = androidx.compose.ui.graphics.Path()
            val waveRadius = radius * 0.56f
            repeat(181) { index ->
                val angle = index * 2f * PI.toFloat() / 180f
                val modulatedRadius = waveRadius + sin(angle * 18f) * radius * 0.018f
                val point = Offset(
                    center.x + cos(angle) * modulatedRadius,
                    center.y + sin(angle) * modulatedRadius,
                )
                if (index == 0) wavePath.moveTo(point.x, point.y) else wavePath.lineTo(point.x, point.y)
            }
            wavePath.close()
            drawPath(wavePath, Color(colorInt(colors.cyanWave, "#00B4D8")), style = Stroke(1.7f.dp.toPx()))
            repeat(16) { index ->
                val angle = index * 2f * PI.toFloat() / 16f
                val motif = Offset(
                    center.x + cos(angle) * radius * 0.39f,
                    center.y + sin(angle) * radius * 0.39f,
                )
                drawCircle(Color(colorInt(colors.magentaRing, "#FF1E6E")), radius * 0.018f, motif)
                drawCircle(
                    Color(colorInt(colors.mirrorTint, "#E0F7FA")),
                    radius * 0.009f,
                    Offset(motif.x, motif.y - radius * 0.032f),
                )
            }
            val centerRadius = radius * 0.19f
            drawCircle(
                Color(colorInt(colors.omStroke, "#111827")).copy(alpha = 0.75f),
                centerRadius,
                center,
                style = Stroke(1.6f.dp.toPx()),
            )
            drawCircle(Color(colorInt(colors.centerSilver, "#E2E8F0")), radius * 0.075f, center)
        }
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                rotationZ = if (reduceMotion) 0f else innerRotation *
                    (avatar.animation.innerCounterRotationDegPerSec ?: -5f) / -6f
            },
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val centerRadius = size.minDimension * 0.44f * 0.19f
            repeat(8) { index ->
                val angle = index * 45f * PI.toFloat() / 180f
                drawLine(
                    Color(colorInt(colors.omStroke, "#111827")),
                    Offset(center.x + cos(angle) * centerRadius * 0.35f, center.y + sin(angle) * centerRadius * 0.35f),
                    Offset(center.x + cos(angle) * centerRadius * 0.88f, center.y + sin(angle) * centerRadius * 0.88f),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Color(colorInt(colors.centerSilver, "#E2E8F0")),
                size.minDimension * 0.44f * 0.083f,
                Offset(size.width / 2f, size.height / 2f),
            )
        }
        Text(
            text = "ॐ",
            modifier = Modifier.align(Alignment.Center),
            color = Color(colorInt(colors.omStroke, "#111827")),
            fontSize = 20.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun MandalaFallback(modifier: Modifier, reduceMotion: Boolean, rotation: Float) {
    Canvas(
        modifier.graphicsLayer {
            rotationZ = if (reduceMotion) 0f else rotation
        },
    ) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = size.minDimension * 0.43f
        drawCircle(Color(0xFF080A0F), radius * 1.12f, center)
        for (ring in 1..6) {
            val ringRadius = radius * ring / 6f
            val color = if (ring % 2 == 0) Color(0xFF00E5D4) else Color(0xFF8B5CF6)
            drawCircle(color.copy(alpha = 0.8f), ringRadius, center, style = Stroke(1.dp.toPx()))
            repeat(12) { index ->
                val angle = index * 2f * PI.toFloat() / 12f
                val point = Offset(
                    center.x + cos(angle) * ringRadius,
                    center.y + sin(angle) * ringRadius,
                )
                drawCircle(Color.White, (1f + ring * 0.15f).dp.toPx(), point)
            }
        }
        drawCircle(Color.White, radius * 0.11f, center)
    }
}

private fun colorInt(hex: String?, fallback: String): Int =
    try {
        android.graphics.Color.parseColor(hex ?: fallback)
    } catch (_: IllegalArgumentException) {
        android.graphics.Color.parseColor(fallback)
    }
