package com.zero.assistant

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class CachedAvatarDot(
    val dot: AvatarDot,
    val color: Color,
    val radiusPx: Float,
)

@Composable
internal fun BotAvatarPickerScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var selectedStyle by remember { mutableStateOf(BotAvatarPreferences.style(context)) }
    var customMotion by remember { mutableStateOf(BotAvatarPreferences.customMotion(context)) }
    var selectedImage by remember { mutableStateOf(BotAvatarPreferences.imageUri(context)) }
    var pickerError by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }.onFailure { pickerError = "Gallery image access may not persist: ${it.message ?: "permission error"}" }
            BotAvatarPreferences.saveImage(context, uri)
            selectedImage = uri
            selectedStyle = BotAvatarStyle.CUSTOM_IMAGE_AVATAR
        }
    }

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
            imageUri = selectedImage,
            customMotion = customMotion,
        )
        BotAvatarStyle.entries.forEach { style ->
            Surface(
                modifier = Modifier.fillMaxWidth().clickable {
                    selectedStyle = style
                    BotAvatarPreferences.saveStyle(context, style)
                    if (style == BotAvatarStyle.CUSTOM_IMAGE_AVATAR && selectedImage == null) {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                },
                shape = RoundedCornerShape(18.dp),
                color = if (selectedStyle == style) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    if (selectedStyle == style) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selectedStyle == style, onClick = {
                        selectedStyle = style
                        BotAvatarPreferences.saveStyle(context, style)
                        if (style == BotAvatarStyle.CUSTOM_IMAGE_AVATAR && selectedImage == null) {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    })
                    Column(Modifier.weight(1f)) {
                        Text(style.title, style = MaterialTheme.typography.titleSmall)
                        Text(style.description, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        if (selectedStyle == BotAvatarStyle.CUSTOM_IMAGE_AVATAR) {
            pickerError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            androidx.compose.material3.OutlinedButton(
                onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (selectedImage == null) "Choose gallery image" else "Change gallery image") }
            Text("Custom image behavior", style = MaterialTheme.typography.titleSmall)
            CustomAvatarMotion.entries.forEach { motion ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        customMotion = motion
                        BotAvatarPreferences.saveCustomMotion(context, motion)
                    }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(customMotion == motion, onClick = {
                        customMotion = motion
                        BotAvatarPreferences.saveCustomMotion(context, motion)
                    })
                    Text(
                        if (motion == CustomAvatarMotion.TALKING_FACE) "Interactive Talking Face" else "Pumping Design",
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
    imageUri: Uri? = null,
    customMotion: CustomAvatarMotion = CustomAvatarMotion.TALKING_FACE,
    amplitude: Float = 0f,
    reduceMotion: Boolean = false,
) {
    val context = LocalContext.current
    var spec by remember(context) { mutableStateOf<BotAvatarSpec?>(null) }
    LaunchedEffect(context) {
        spec = withContext(Dispatchers.IO) { BotAvatarSpecRepository.load(context) }
    }
    val avatarSpec = remember(spec, style) { spec?.avatar(style.specId()) }
    var image by remember(imageUri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(imageUri) {
        image = imageUri?.let { uri ->
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }
        }
    }
    val transition = rememberInfiniteTransition(label = "bot-avatar-motion")
    val animationSeconds by transition.animateFloat(
        initialValue = 0f,
        targetValue = 60f,
        animationSpec = infiniteRepeatable(
            tween(60_000, easing = androidx.compose.animation.core.LinearEasing),
            RepeatMode.Restart,
        ),
        label = "avatar-clock",
    )
    val scale by transition.animateFloat(
        initialValue = avatarSpec?.animation?.breathingMinScale
            ?: avatarSpec?.animation?.idle_zoom_min ?: 0.96f,
        targetValue = avatarSpec?.animation?.breathingMaxScale
            ?: avatarSpec?.animation?.idle_zoom_max ?: 1.05f,
        animationSpec = infiniteRepeatable(
            tween((avatarSpec?.animation?.breathingPeriodMs
                ?: avatarSpec?.animation?.idle_pulse_duration_ms ?: 3_200) / 2),
            RepeatMode.Reverse,
        ),
        label = "avatar-breathe",
    )
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(60_000, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart),
        label = "mandala-rotation",
    )
    val innerRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = -360f,
        animationSpec = infiniteRepeatable(tween(60_000, easing = androidx.compose.animation.core.LinearEasing), RepeatMode.Restart),
        label = "mandala-inner-rotation",
    )
    var museWinking by remember(avatarSpec) { mutableStateOf(false) }
    LaunchedEffect(style, avatarSpec, reduceMotion) {
        museWinking = false
        if (style == BotAvatarStyle.HALFTONE_MUSE && !reduceMotion && avatarSpec != null) {
            val minInterval = avatarSpec.animation.winkMinIntervalMs ?: 3_400
            val maxInterval = avatarSpec.animation.winkMaxIntervalMs ?: 6_200
            val duration = avatarSpec.animation.winkDurationMs ?: 190
            while (true) {
                delay(Random.nextLong(minInterval.toLong(), maxInterval.toLong() + 1L))
                museWinking = true
                delay(duration.toLong())
                museWinking = false
            }
        }
    }

    if (avatarSpec == null) {
        DotMatrixBotFace(
            state = state,
            reduceMotion = reduceMotion,
            modifier = modifier,
            amplitude = amplitude,
        )
    } else when (style) {
        BotAvatarStyle.CLASSIC_LED_BOT -> DotMatrixBotFace(
            state = state,
            reduceMotion = reduceMotion,
            modifier = modifier,
            amplitude = amplitude,
        )
        BotAvatarStyle.HALFTONE_PORTRAIT_FACE,
        BotAvatarStyle.HALFTONE_SIDE_DISSOLVE,
        BotAvatarStyle.CLASSIC_HALFTONE_PORTRAIT,
        BotAvatarStyle.EXPRESSIVE_HALFTONE_MOON,
        -> Canvas(modifier) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val diameter = minOf(size.width, size.height)
            val colors = avatarSpec.colors
            val baseColor = if (style == BotAvatarStyle.HALFTONE_MUSE) {
                colors.background ?: "#070B14"
            } else {
                colors.base ?: "#080A0F"
            }
            drawCircle(Color(android.graphics.Color.parseColor(baseColor)), diameter * 0.49f, center)
            colors.halo_gradient?.let { halo ->
                drawCircle(
                    Brush.sweepGradient(halo.map { Color(android.graphics.Color.parseColor(it)) }),
                    diameter * 0.48f,
                    center,
                    style = Stroke(diameter * 0.018f),
                )
            }
            colors.aura_glow?.let { aura ->
                drawCircle(
                    Color(android.graphics.Color.parseColor(aura)).copy(alpha = 0.5f),
                    diameter * 0.47f,
                    center,
                    style = Stroke(diameter * 0.012f),
                )
            }
            val dots = BotAvatarArtwork.dots(
                avatarSpec,
                diameter,
                if (reduceMotion) 0f else animationSeconds,
                amplitude,
                state == BotOverlayState.SPEAKING,
                state.avatarEmotion(),
            )
            dots.forEach { dot ->
                drawCircle(
                    Color(android.graphics.Color.parseColor(dot.color)).copy(alpha = dot.alpha),
                    dot.radiusDp.dp.toPx(),
                    Offset(center.x + dot.x * diameter * 0.45f, center.y + dot.y * diameter * 0.45f),
                )
            }
            colors.ring_stroke?.let { ring ->
                drawCircle(
                    Color(android.graphics.Color.parseColor(ring)).copy(alpha = 0.78f),
                    diameter * 0.47f,
                    center,
                    style = Stroke(diameter * 0.012f),
                )
            }
        }
        BotAvatarStyle.HALFTONE_MUSE -> Canvas(
            modifier.drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val diameter = minOf(size.width, size.height)
                val colors = avatarSpec.colors
                val background = Color(android.graphics.Color.parseColor(colors.background ?: "#070B14"))
                val aura = Color(android.graphics.Color.parseColor(colors.auraGlow ?: "#0284C7"))
                val speed = avatarSpec.animation.hairWaveSpeed ?: 1.8f
                val amplitudePx = (avatarSpec.animation.hairWaveAmplitudeDp ?: 2.6f).dp.toPx()
                val dots = BotAvatarArtwork.dots(
                    avatarSpec,
                    diameter,
                    phase = 0.25f,
                    amplitude = 0f,
                    speaking = false,
                ).map { dot ->
                    CachedAvatarDot(
                        dot = dot,
                        color = Color(android.graphics.Color.parseColor(dot.color)),
                        radiusPx = dot.radiusDp.dp.toPx(),
                    )
                }
                onDrawBehind {
                    drawCircle(background, diameter * 0.49f, center)
                    drawCircle(aura.copy(alpha = 0.38f), diameter * 0.47f, center, style = Stroke(diameter * 0.035f))
                    dots.forEach { cached ->
                        val dot = cached.dot
                        val hairOffset = if (reduceMotion || !dot.isHair) 0f else {
                            sin(animationSeconds * speed + dot.hairPhase) * amplitudePx /
                                (diameter * 0.45f).coerceAtLeast(1f)
                        }
                        val alpha = if (museWinking && dot.isLeftEye) 0.12f else dot.alpha
                        drawCircle(
                            cached.color.copy(alpha = alpha),
                            cached.radiusPx,
                            Offset(center.x + (dot.x + hairOffset) * diameter * 0.45f, center.y + dot.y * diameter * 0.45f),
                        )
                    }
                }
            },
        ) { }
        BotAvatarStyle.PARTICLE_STIPPLE_FACE -> Canvas(modifier) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val diameter = minOf(size.width, size.height)
            drawCircle(Color(android.graphics.Color.parseColor(avatarSpec.colors.base ?: "#080A0F")), diameter * 0.49f, center)
            BotAvatarArtwork.dots(
                avatarSpec, diameter, if (reduceMotion) 0f else animationSeconds,
                amplitude, state == BotOverlayState.SPEAKING, state.avatarEmotion(),
            ).forEach { dot ->
                drawCircle(
                    Color(android.graphics.Color.parseColor(dot.color)).copy(alpha = dot.alpha),
                    dot.radiusDp.dp.toPx(),
                    Offset(center.x + dot.x * diameter * 0.45f, center.y + dot.y * diameter * 0.45f),
                )
            }
        }
        BotAvatarStyle.MANDALA_GEOMETRIC_ORB -> Canvas(
            modifier.graphicsLayer {
                val speakingScale = if (state == BotOverlayState.SPEAKING) {
                    amplitude.coerceIn(0f, 1f) * ((avatarSpec.animation.speaking_zoom_max ?: 1.10f) - scale)
                } else 0f
                val appliedScale = if (reduceMotion) 1f else (scale + speakingScale)
                scaleX = appliedScale
                scaleY = appliedScale
            },
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = minOf(size.width, size.height) * 0.43f
            val colors = avatarSpec.colors
            val bg = Color(android.graphics.Color.parseColor(colors.base ?: "#080A0F"))
            drawCircle(bg, radius * 1.12f, center)
            val rings = avatarSpec.concentric_rings ?: 6
            val petals = avatarSpec.petals_per_ring ?: 12
            val ringColors = listOf(
                colors.inner_lotus ?: "#F43F5E",
                colors.mid_scallops ?: "#00E5D4",
                colors.outer_petals ?: "#8B5CF6",
            )
            val audioExpansion = if (state == BotOverlayState.SPEAKING) amplitude.coerceIn(0f, 1f) * radius * 0.06f else 0f
            for (ring in 1..rings) {
                val ringRadius = radius * ring / rings + if (ring == rings) audioExpansion else 0f
                val colorHex = ringColors[(ring - 1) % ringColors.size]
                val color = Color(android.graphics.Color.parseColor(colorHex))
                val ringRotation = if (reduceMotion) 0f else rotation * if (ring % 2 == 0) -1f else 1f
                drawCircle(color.copy(alpha = 0.84f), ringRadius, center, style = Stroke((1.1f + ring * 0.24f).dp.toPx()))
                val petalRadius = radius * (0.36f + 0.56f * ring / rings)
                repeat(petals) { index ->
                    val angle = index * (360f / petals) + ringRotation + (ring % 2) * (180f / petals)
                    val radians = angle * PI.toFloat() / 180f
                    val point = Offset(center.x + cos(radians) * petalRadius, center.y + sin(radians) * petalRadius)
                    val innerRadius = petalRadius - radius * 0.10f
                    val inner = Offset(center.x + cos(radians) * innerRadius, center.y + sin(radians) * innerRadius)
                    drawLine(color.copy(alpha = 0.72f), inner, point, strokeWidth = (0.8f + ring * 0.12f).dp.toPx())
                    val nodeColor = when (ring) {
                        1 -> colors.center_core ?: "#FFFFFF"
                        rings -> colors.mirror_dots ?: "#FACC15"
                        else -> colorHex
                    }
                    drawCircle(Color(android.graphics.Color.parseColor(nodeColor)), (1f + ring * 0.15f).dp.toPx(), point)
                    if (ring == rings) {
                        drawArc(
                            color = color.copy(alpha = 0.76f),
                            startAngle = angle - 360f / petals * 0.34f,
                            sweepAngle = 360f / petals * 0.68f,
                            useCenter = false,
                            topLeft = Offset(center.x - petalRadius, center.y - petalRadius),
                            size = androidx.compose.ui.geometry.Size(petalRadius * 2f, petalRadius * 2f),
                            style = Stroke((1.2f).dp.toPx()),
                        )
                    }
                }
            }
            drawCircle(Color(android.graphics.Color.parseColor(colors.inner_lotus ?: "#F43F5E")).copy(alpha = 0.9f), radius * 0.20f, center, style = Stroke(1.3.dp.toPx()))
            drawCircle(Color(android.graphics.Color.parseColor(colors.center_core ?: "#FFFFFF")), radius * 0.11f, center)
        }
        BotAvatarStyle.SACRED_MANDALA -> Box(modifier) {
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    val speakingBoost = if (state == BotOverlayState.SPEAKING) {
                        amplitude.coerceIn(0f, 1f) * (avatarSpec.animation.speakingBoostMultiplier ?: 1.6f)
                    } else 0f
                    val pulse = if (reduceMotion) 1f else scale
                    scaleX = pulse + speakingBoost * 0.025f
                    scaleY = pulse + speakingBoost * 0.025f
                    rotationZ = if (reduceMotion) 0f else rotation *
                        (avatarSpec.animation.outerRotationDegPerSec ?: 8f) / 6f
                    compositingStrategy = CompositingStrategy.Offscreen
                },
            ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = minOf(size.width, size.height) * 0.44f
            val colors = avatarSpec.colors
            val base = Color(android.graphics.Color.parseColor(colors.softPinkBase ?: "#F8BBD0"))
            drawCircle(base, radius * 1.12f, center)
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
                val color = Color(android.graphics.Color.parseColor(ringColors[colorIndex]))
                drawCircle(color.copy(alpha = 0.75f), ringRadius, center, style = Stroke((1.1f + ring * 0.2f).dp.toPx()))
                val petals = 16 + ring * 2
                repeat(petals) { index ->
                    val angle = (index * 360f / petals + (ring % 2) * 180f / petals) * PI.toFloat() / 180f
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
                            Color(android.graphics.Color.parseColor(colors.goldAccent ?: "#FFD60A")),
                            (1.3f + ring * 0.12f).dp.toPx(),
                            Offset(
                                center.x + cos(angle) * radius * 0.72f,
                                center.y + sin(angle) * radius * 0.72f,
                            ),
                        )
                    }
                    drawCircle(
                        Color(android.graphics.Color.parseColor(nodeColor)),
                        (1f + ring * 0.16f).dp.toPx(),
                        outer,
                    )
                    if (ring == 7) {
                        val petalCenter = Offset(
                            center.x + cos(angle) * radius * 0.86f,
                            center.y + sin(angle) * radius * 0.86f,
                        )
                        drawCircle(
                            Color(android.graphics.Color.parseColor(if (index % 2 == 0) {
                                colors.outerPetal ?: "#7EC8E3"
                            } else {
                                colors.violetRing ?: "#B388FF"
                            })).copy(alpha = 0.88f),
                            radius * 0.045f,
                            petalCenter,
                        )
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
            drawPath(
                wavePath,
                Color(android.graphics.Color.parseColor(colors.cyanWave ?: "#00B4D8")),
                style = Stroke(1.7.dp.toPx()),
            )
            repeat(16) { index ->
                val angle = index * 2f * PI.toFloat() / 16f
                val motif = Offset(
                    center.x + cos(angle) * radius * 0.39f,
                    center.y + sin(angle) * radius * 0.39f,
                )
                drawCircle(
                    Color(android.graphics.Color.parseColor(colors.magentaRing ?: "#FF1E6E")),
                    radius * 0.018f,
                    motif,
                )
                drawCircle(
                    Color(android.graphics.Color.parseColor(colors.mirrorTint ?: "#E0F7FA")),
                    radius * 0.009f,
                    Offset(motif.x, motif.y - radius * 0.032f),
                )
            }
            val centerRadius = radius * 0.19f
            drawCircle(
                Color(android.graphics.Color.parseColor(colors.omStroke ?: "#111827")).copy(alpha = 0.75f),
                centerRadius,
                center,
                style = Stroke(1.6.dp.toPx()),
            )
            drawCircle(
                Color(android.graphics.Color.parseColor(colors.centerSilver ?: "#E2E8F0")),
                radius * 0.075f,
                center,
            )
            }
            Canvas(
                Modifier.fillMaxSize().graphicsLayer {
                    rotationZ = if (reduceMotion) 0f else innerRotation *
                        (avatarSpec.animation.innerCounterRotationDegPerSec ?: -5f) / -6f
                    compositingStrategy = CompositingStrategy.Offscreen
                },
            ) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = minOf(size.width, size.height) * 0.44f
                val centerRadius = radius * 0.19f
                repeat(8) { index ->
                    val angle = index * 45f * PI.toFloat() / 180f
                    val inner = Offset(
                        center.x + cos(angle) * centerRadius * 0.35f,
                        center.y + sin(angle) * centerRadius * 0.35f,
                    )
                    val outer = Offset(
                        center.x + cos(angle) * centerRadius * 0.88f,
                        center.y + sin(angle) * centerRadius * 0.88f,
                    )
                    drawLine(
                        Color(android.graphics.Color.parseColor(avatarSpec.colors.omStroke ?: "#111827")),
                        inner,
                        outer,
                        strokeWidth = 1.dp.toPx(),
                    )
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    Color(android.graphics.Color.parseColor(avatarSpec.colors.centerSilver ?: "#E2E8F0")),
                    minOf(size.width, size.height) * 0.083f,
                    center,
                )
            }
            Text(
                text = "ॐ",
                modifier = Modifier.align(Alignment.Center),
                color = Color(android.graphics.Color.parseColor(avatarSpec.colors.omStroke ?: "#111827")),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        BotAvatarStyle.CUSTOM_IMAGE_AVATAR -> {
            if (image == null) {
                DotMatrixBotFace(state, reduceMotion, modifier, amplitude)
            } else {
                val motionScale = if (customMotion == CustomAvatarMotion.PUMPING_DESIGN && !reduceMotion) scale else 1f
                Canvas(modifier.clip(CircleShape).graphicsLayer { scaleX = motionScale; scaleY = motionScale }) {
                    val diameter = minOf(size.width, size.height)
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(Color(0xFF080A0F), diameter * 0.49f, center)
                    val imageBitmap = image ?: return@Canvas
                    val srcSize = minOf(imageBitmap.width, imageBitmap.height)
                    val srcOffset = androidx.compose.ui.unit.IntOffset((imageBitmap.width - srcSize) / 2, (imageBitmap.height - srcSize) / 2)
                    val src = androidx.compose.ui.unit.IntSize(srcSize, srcSize)
                    val dst = androidx.compose.ui.unit.IntOffset((center.x - diameter * 0.46f).toInt(), (center.y - diameter * 0.46f).toInt())
                    val dstSize = androidx.compose.ui.unit.IntSize((diameter * 0.92f).toInt(), (diameter * 0.92f).toInt())
                    drawImage(imageBitmap, srcOffset, src, dst, dstSize)
                    drawCircle(Color(0xFF28DFD5).copy(alpha = 0.8f), diameter * 0.47f, center, style = Stroke(2.dp.toPx()))
                    if (customMotion == CustomAvatarMotion.TALKING_FACE && state == BotOverlayState.SPEAKING) {
                        val radius = diameter * (0.11f + amplitude.coerceIn(0f, 1f) * 0.07f)
                        drawCircle(Color(0xFF27E3D7).copy(alpha = 0.22f), radius * 2f, Offset(center.x, center.y + diameter * 0.17f))
                        drawCircle(Color.White.copy(alpha = 0.45f), radius, Offset(center.x, center.y + diameter * 0.17f), style = Stroke(2.dp.toPx()))
                    }
                }
            }
        }
    }
}

private fun BotOverlayState.avatarEmotion(): String? = when (this) {
    BotOverlayState.SURPRISED -> "SURPRISED"
    BotOverlayState.SAD -> "SAD"
    BotOverlayState.OFFLINE_ACTION_SUCCESS -> "LAUGH"
    else -> null
}
