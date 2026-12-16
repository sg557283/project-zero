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
import kotlin.math.abs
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
    var image by remember(imageUri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(imageUri) {
        image = imageUri?.let { uri ->
            withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }
        }
    }
    val transition = rememberInfiniteTransition(label = "bot-avatar-motion")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (style == BotAvatarStyle.PARTICLE_STIPPLE_FACE) 7_000 else 3_600), RepeatMode.Reverse),
        label = "avatar-phase",
    )
    val scale by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(3_200), RepeatMode.Reverse),
        label = "avatar-breathe",
    )

    when (style) {
        BotAvatarStyle.CLASSIC_LED_BOT -> DotMatrixBotFace(
            state = state,
            reduceMotion = reduceMotion,
            modifier = modifier,
            amplitude = amplitude,
        )
        BotAvatarStyle.HALFTONE_PORTRAIT_FACE -> Canvas(modifier) {
            val step = minOf(size.width, size.height) / 17f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(Color(0xFF080A0F), minOf(size.width, size.height) * 0.49f, center)
            for (row in 0..16) for (column in 0..16) {
                val x = center.x + (column - 8) * step
                val y = center.y + (row - 8) * step
                val nx = (column - 8) / 8f
                val ny = (row - 8) / 8f
                if (nx * nx + ny * ny > 0.88f) continue
                val eyeBand = row in 5..7 && (column in 3..6 || column in 10..13)
                val mouthBand = row in 11..13 && column in 5..11
                val nose = column in 7..9 && row in 7..11
                val faceShade = (1f - abs(nx) * 0.38f - abs(ny) * 0.22f).coerceIn(0.35f, 1f)
                val pulse = if (state == BotOverlayState.SPEAKING && mouthBand) amplitude.coerceIn(0f, 1f) * 0.45f else 0f
                val radius = step * (if (eyeBand) 0.31f else if (mouthBand) 0.23f + pulse else 0.11f + faceShade * 0.09f)
                val color = when {
                    eyeBand || mouthBand -> Color(0xFFE9FFFF)
                    nose -> Color(0xFF42E8E3)
                    (row + column) % 4 == 0 -> Color(0xFF36D7D1)
                    else -> Color.White
                }
                drawCircle(color.copy(alpha = if (eyeBand || mouthBand) 0.98f else 0.58f), radius, Offset(x, y))
            }
            drawCircle(Color(0xFF34E5E1).copy(alpha = 0.45f), minOf(size.width, size.height) * 0.47f, center, style = Stroke(step * 0.16f))
        }
        BotAvatarStyle.PARTICLE_STIPPLE_FACE -> Canvas(modifier) {
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(Color(0xFF090B13), minOf(size.width, size.height) * 0.49f, center)
            for (index in 0 until 210) {
                val t = index / 209f
                val angle = index * 2.399963f + phase * if (reduceMotion) 0f else 0.2f
                val radius = minOf(size.width, size.height) * (0.08f + (index % 37) / 48f)
                val x = center.x + cos(angle) * radius * 0.62f
                val y = center.y + sin(angle) * radius * 0.82f
                val profileX = center.x + (if (y < center.y) -0.13f else 0.08f) * size.width
                val profile = abs(x - profileX) + abs(y - center.y) * 0.19f
                val face = profile < size.width * (0.15f + 0.015f * sin(angle * 2f))
                val color = if (face) Color(0xFFECFFFF) else Color(0xFF00D8C8).lerpTo(Color(0xFF9B6BFF), t)
                drawCircle(color.copy(alpha = if (face) 0.9f else 0.64f), size.minDimension * (0.0025f + (index % 4) * 0.001f), Offset(x, y))
            }
        }
        BotAvatarStyle.MANDALA_GEOMETRIC_ORB -> Canvas(
            modifier.graphicsLayer {
                val appliedScale = if (reduceMotion) 1f else scale
                scaleX = appliedScale
                scaleY = appliedScale
            },
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = minOf(size.width, size.height) * 0.43f
            drawCircle(Color(0xFF080A0F), radius * 1.12f, center)
            val breathing = if (state == BotOverlayState.SPEAKING) amplitude.coerceIn(0f, 1f) * radius * 0.08f else 0f
            for (ring in 1..5) {
                val ringRadius = radius * ring / 5f + if (ring == 5) breathing else 0f
                val color = listOf(Color(0xFF29E2D6), Color(0xFF9B6BFF), Color.White)[ring % 3]
                drawCircle(color.copy(alpha = 0.68f), ringRadius, center, style = Stroke((1.1f + ring * 0.28f).dp.toPx()))
                val ringRotation = if (reduceMotion) 0f else phase * if (ring % 2 == 0) -24f else 24f
                drawArc(
                    color = color.copy(alpha = 0.88f),
                    startAngle = ringRotation + ring * 17f,
                    sweepAngle = 76f,
                    useCenter = false,
                    topLeft = Offset(center.x - ringRadius, center.y - ringRadius),
                    size = androidx.compose.ui.geometry.Size(ringRadius * 2f, ringRadius * 2f),
                    style = Stroke((2.2f).dp.toPx()),
                )
            }
            for (index in 0 until 24) {
                val angle = index * (2f * PI.toFloat() / 24f) + if (reduceMotion) 0f else phase * 0.5f
                val inner = radius * 0.28f
                val outer = radius * (0.88f + if (state == BotOverlayState.SPEAKING) amplitude.coerceIn(0f, 1f) * 0.06f else 0f)
                val point = Offset(center.x + cos(angle) * outer, center.y + sin(angle) * outer)
                val innerPoint = Offset(center.x + cos(angle + PI.toFloat() / 12f) * inner, center.y + sin(angle + PI.toFloat() / 12f) * inner)
                val tint = if (index % 2 == 0) Color(0xFF27E3D7) else Color(0xFF9B6BFF)
                drawLine(tint.copy(alpha = 0.72f), innerPoint, point, strokeWidth = 1.dp.toPx())
                drawCircle(Color.White.copy(alpha = 0.82f), 1.7.dp.toPx(), point)
            }
            drawCircle(Color.White.copy(alpha = 0.8f), radius * 0.13f, center)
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

private fun Color.lerpTo(other: Color, amount: Float): Color =
    Color(
        red = red + (other.red - red) * amount,
        green = green + (other.green - green) * amount,
        blue = blue + (other.blue - blue) * amount,
        alpha = alpha + (other.alpha - alpha) * amount,
    )
