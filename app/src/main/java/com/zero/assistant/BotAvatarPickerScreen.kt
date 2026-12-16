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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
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
        initialValue = avatarSpec?.animation?.idle_zoom_min ?: 0.96f,
        targetValue = avatarSpec?.animation?.idle_zoom_max ?: 1.05f,
        animationSpec = infiniteRepeatable(
            tween((avatarSpec?.animation?.idle_pulse_duration_ms ?: 3_200) / 2),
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
            drawCircle(Color(android.graphics.Color.parseColor(colors.base ?: "#080A0F")), diameter * 0.49f, center)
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
