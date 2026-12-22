package com.zero.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun ArcReactor3dCanvas(
    avatar: BotAvatarDefinition,
    modifier: Modifier = Modifier,
    phase: Float,
    state: BotOverlayState,
    amplitude: Float,
    reduceMotion: Boolean,
) {
    val renderer = remember(avatar) { ArcReactor3dRenderer(avatar) }
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    var tiltX by remember { mutableFloatStateOf(0f) }
    var tiltY by remember { mutableFloatStateOf(0f) }
    DisposableEffect(context, avatar.id, reduceMotion, lifecycleOwner) {
        if (reduceMotion || avatar.stipple_arc_reactor != null || avatar.physics_3d?.gyroscope_parallax_enabled != true) {
            tiltX = 0f
            tiltY = 0f
            onDispose { }
        } else {
            val tracker = ArcReactorTiltTracker(context) { x, y ->
                tiltX = x
                tiltY = y
            }
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> tracker.start()
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> tracker.stop()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                tracker.start()
            }
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                tracker.stop()
            }
        }
    }
    Canvas(modifier) {
        drawIntoCanvas { canvas ->
            renderer.draw(
                canvas.nativeCanvas,
                size.width,
                size.height,
                density,
                phase,
                state,
                amplitude,
                reduceMotion,
                tiltX,
                tiltY,
            )
        }
    }
}

internal class ArcReactorTiltTracker(
    context: Context,
    private val onTilt: (Float, Float) -> Unit,
) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val rotationMatrix = FloatArray(9)
    private val orientation = FloatArray(3)
    private var active = false

    fun start() {
        if (!active && sensor != null && manager != null) {
            active = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        manager?.unregisterListener(this)
        active = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
        SensorManager.getOrientation(rotationMatrix, orientation)
        val x = Math.toDegrees(orientation[1].toDouble()).toFloat().coerceIn(-12f, 12f)
        val y = Math.toDegrees(orientation[2].toDouble()).toFloat().coerceIn(-12f, 12f)
        onTilt(x, y)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

internal class ArcReactor3dRenderer(private val avatar: BotAvatarDefinition) {
    private val staticReactor = avatar.stipple_arc_reactor
    private val physics = avatar.physics_3d ?: ArcReactorPhysics()
    private val palette = avatar.palette
    private val layers = avatar.layers
    private val camera = Camera()
    private val cameraMatrix = Matrix()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val clipPath = Path()
    private val bounds = RectF()
    private val staticBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val colors = palette.mapValues { (_, hex) -> AndroidColor.parseColor(hex) }
    private val stars = List(physics.ambient_star_particles) { index ->
        val x = ((index * 73 + 19) % 101) / 100f
        val y = ((index * 47 + 61) % 97) / 96f
        val radius = 0.45f + ((index * 13) % 8) * 0.11f
        Triple(x, y, radius)
    }
    private var cachedShaderRadius = 0f
    private var cachedShaderCenterX = Float.NaN
    private var cachedShaderCenterY = Float.NaN
    private var chassisGradient: Shader? = null
    private var coilGradient: Shader? = null
    private var ventGradient: Shader? = null
    private var coreGlowShader: Shader? = null
    private var coreMidShader: Shader? = null
    private var staticBitmap: Bitmap? = null
    private var staticBitmapWidth = 0
    private var staticBitmapHeight = 0
    private var staticBitmapDensity = 0f

    fun draw(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        density: Float,
        phase: Float,
        state: BotOverlayState,
        amplitude: Float,
        reduceMotion: Boolean,
        tiltX: Float = 0f,
        tiltY: Float = 0f,
        alpha: Int = 255,
    ) {
        if (staticReactor != null) {
            drawStaticReactor(canvas, width, height, density, alpha, staticReactor)
            return
        }
        val diameter = minOf(width, height)
        if (diameter <= 0f || layers.isEmpty()) return
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = diameter * 0.49f
        val speaking = state == BotOverlayState.SPEAKING
        val thinking = state == BotOverlayState.THINKING
        val motionSpeed = if (thinking) physics.thinking_speed_multiplier else 1f
        val motionPhase = phase % 360f
        val wave = if (reduceMotion) 0f else {
            0.5f - 0.5f * cos((motionPhase % 3.6f) * 2f * PI.toFloat() / 3.6f)
        }
        val idlePump = physics.idle_pump_scale_min +
            (physics.idle_pump_scale_max - physics.idle_pump_scale_min) * wave
        val targetPump = if (speaking) {
            idlePump + (physics.speaking_pump_scale_max - idlePump) * amplitude.coerceIn(0f, 1f)
        } else {
            idlePump
        }
        val pump = if (reduceMotion) 1f else targetPump
        ensureShaders(cx, cy, radius)
        clipPath.reset()
        clipPath.addCircle(cx, cy, radius, Path.Direction.CW)
        val canvasSave = canvas.save()
        canvas.clipPath(clipPath)
        fillPaint.color = color("void_bg", "#06090F")
        fillPaint.alpha = alpha
        canvas.drawRect(cx - radius, cy - radius, cx + radius, cy + radius, fillPaint)
        drawAmbientStars(canvas, cx, cy, radius, density, motionPhase, alpha, reduceMotion)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(pump, pump)
        canvas.translate(-cx, -cy)
        applyPerspective(canvas, cx, cy, radius, reduceMotion, tiltX, tiltY)
        layers.forEach { layer ->
            val elevation = layer.z_elevation_dp ?: 0f
            val zScale = (1f + elevation * density / (radius * physics.perspective_camera_distance * 4f))
                .coerceIn(0.96f, 1.12f)
            canvas.save()
            canvas.translate(cx, cy + elevation * density * 0.12f)
            canvas.scale(zScale, zScale)
            canvas.translate(-cx, -cy)
            if (!reduceMotion && layer.rotation_deg_per_sec != null) {
                canvas.rotate(motionPhase * motionSpeed * layer.rotation_deg_per_sec, cx, cy)
            }
            when (layer.name) {
                "outer_violet_chassis" -> drawChassis(canvas, cx, cy, radius, layer, density, alpha, motionPhase)
                "electromagnetic_coil_turbine" -> drawCoils(canvas, cx, cy, radius, layer, density, alpha, motionPhase)
                "oval_vent_ring" -> drawVents(canvas, cx, cy, radius, layer, density, alpha)
                "inner_containment_clamps" -> drawClamps(canvas, cx, cy, radius, layer, density, alpha)
                "plasma_energy_core" -> drawCore(canvas, cx, cy, radius, layer, density, alpha, motionPhase)
            }
            drawStipple(canvas, cx, cy, radius, layer, density, alpha, motionPhase)
            canvas.restore()
        }
        canvas.restore()
        drawOuterAura(canvas, cx, cy, radius, density, alpha, amplitude, speaking)
        canvas.restoreToCount(canvasSave)
    }

    private fun drawStaticReactor(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        density: Float,
        alpha: Int,
        spec: StaticArcReactorSpec,
    ) {
        val bitmapWidth = width.toInt().coerceAtLeast(1)
        val bitmapHeight = height.toInt().coerceAtLeast(1)
        if (staticBitmap == null || bitmapWidth != staticBitmapWidth || bitmapHeight != staticBitmapHeight || density != staticBitmapDensity) {
            staticBitmap?.recycle()
            staticBitmapWidth = bitmapWidth
            staticBitmapHeight = bitmapHeight
            staticBitmapDensity = density
            staticBitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888).also { bitmap ->
                drawStaticArtwork(AndroidCanvas(bitmap), bitmapWidth.toFloat(), bitmapHeight.toFloat(), density, spec)
            }
        }
        staticBitmapPaint.alpha = alpha.coerceIn(0, 255)
        canvas.drawBitmap(staticBitmap!!, null, RectF(0f, 0f, width, height), staticBitmapPaint)
    }

    private fun drawStaticArtwork(
        canvas: AndroidCanvas,
        width: Float,
        height: Float,
        density: Float,
        spec: StaticArcReactorSpec,
    ) {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val radius = minOf(width, height) * spec.canvas.radiusScale
        val layer = spec.layers
        val colorMap = spec.palette
        val scale = spec.animation.scale
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        canvas.translate(-cx, -cy)

        fillPaint.style = Paint.Style.FILL
        fillPaint.color = parseColor(spec.canvas.background)
        fillPaint.alpha = 255
        canvas.drawCircle(cx, cy, radius, fillPaint)
        drawStaticAura(canvas, cx, cy, radius, layer.ambientAura)
        drawStaticStars(canvas, cx, cy, radius, density, layer.starField)
        drawStaticArmor(canvas, cx, cy, radius, density, layer.outerArmorRing)
        drawStaticCoils(canvas, cx, cy, radius, density, layer.turbineCoilRing)
        drawStaticCapsuleTrack(canvas, cx, cy, radius, density, layer.capsuleAndBullseyeTrack)
        drawStaticBridgeAssembly(canvas, cx, cy, radius, density, layer.innerBridgeAssembly)
        drawStaticCore(canvas, cx, cy, radius, layer.centralCore)
        drawStaticStipple(canvas, cx, cy, radius, density, layer.stippleTextureOverlay, colorMap)
        canvas.restore()
    }

    private fun drawStaticAura(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, aura: ReactorAura) {
        if (aura.stops.isEmpty()) return
        val colors = aura.stops.map { colorWithAlpha(it.color, it.alpha) }.toIntArray()
        val positions = aura.stops.indices.map { it.toFloat() / (aura.stops.size - 1).coerceAtLeast(1) }.toFloatArray()
        fillPaint.shader = RadialGradient(cx, cy, radius * aura.radiusMultiplier, colors, positions, Shader.TileMode.CLAMP)
        fillPaint.alpha = 255
        canvas.drawCircle(cx, cy, radius * aura.radiusMultiplier, fillPaint)
        fillPaint.shader = null
    }

    private fun drawStaticStars(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, density: Float, field: ReactorStarField) {
        val random = Random(field.seed)
        val distance = field.distanceRange.floatRange(0.88f, 1.3f)
        val size = field.radiusRangePx.floatRange(0.7f, 1.8f)
        val alpha = field.alphaRange.floatRange(0.25f, 0.9f)
        repeat(field.count) {
            val angle = random.nextFloat() * (2f * PI.toFloat())
            val radial = distance.first + random.nextFloat() * (distance.second - distance.first)
            particlePaint.color = parseColor(field.colors.getOrElse(it % field.colors.size.coerceAtLeast(1)) { "#3CE8C3" })
            particlePaint.alpha = (255f * (alpha.first + random.nextFloat() * (alpha.second - alpha.first))).toInt()
            val starRadius = (size.first + random.nextFloat() * (size.second - size.first)) * density
            canvas.drawCircle(cx + cos(angle) * radius * radial, cy + sin(angle) * radius * radial, starRadius, particlePaint)
        }
    }

    private fun drawStaticArmor(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, density: Float, ring: ReactorOuterArmorRing) {
        val outer = radius * ring.outerRadius
        val inner = radius * ring.innerRadius
        fillPaint.shader = radialGradient(cx, cy, outer, ring.gradient)
        canvas.drawCircle(cx, cy, outer, fillPaint)
        fillPaint.shader = null
        fillPaint.color = parseColor("#0A1018")
        canvas.drawCircle(cx, cy, inner, fillPaint)
        drawStaticStrokeCircle(canvas, cx, cy, outer, ring.outerRimStroke, density)
        drawStaticStrokeCircle(canvas, cx, cy, inner, ring.innerRimStroke, density)

        val notches = ring.notches
        val pitch = 2f * PI.toFloat() * outer / notches.count
        val notchWidth = pitch * notches.widthRatio
        val notchHeight = (outer - inner) * notches.heightRatio
        repeat(notches.count) { index ->
            canvas.save()
            canvas.rotate(notches.angleOffsetDeg + index * 360f / notches.count, cx, cy)
            bounds.set(cx + outer - notchHeight - notches.topInsetPx * density, cy - notchWidth * 0.5f, cx + outer - notches.topInsetPx * density, cy + notchWidth * 0.5f)
            fillPaint.color = parseColor(notches.fillColor)
            canvas.drawRoundRect(bounds, notchWidth * 0.18f, notchWidth * 0.18f, fillPaint)
            strokePaint.color = parseColor(notches.strokeColor)
            strokePaint.alpha = (notches.strokeAlpha * 255f).toInt()
            strokePaint.strokeWidth = notches.strokeWidthPx * density
            canvas.drawRoundRect(bounds, notchWidth * 0.18f, notchWidth * 0.18f, strokePaint)
            canvas.restore()
        }
    }

    private fun drawStaticCoils(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, density: Float, ring: ReactorTurbineCoilRing) {
        val outer = radius * ring.outerRadius
        val inner = radius * ring.innerRadius
        fillPaint.color = parseColor(ring.chamberColor)
        canvas.drawCircle(cx, cy, outer, fillPaint)
        canvas.drawCircle(cx, cy, inner, fillPaint)
        val pitch = 2f * PI.toFloat() * (outer + inner) * 0.5f / ring.coilCount
        val coilWidth = pitch * ring.coilWidthCircumferenceRatio
        val coilHeight = (outer - inner) * ring.coilHeightSpanRatio
        val coilCenter = (outer + inner) * 0.5f
        repeat(ring.coilCount) { index ->
            canvas.save()
            canvas.rotate(index * 360f / ring.coilCount, cx, cy)
            bounds.set(cx + coilCenter - coilHeight * 0.5f, cy - coilWidth * 0.5f, cx + coilCenter + coilHeight * 0.5f, cy + coilWidth * 0.5f)
            fillPaint.shader = linearGradient(bounds.left, bounds.top, bounds.left, bounds.bottom, ring.coilGradientTopToBottom)
            canvas.drawRoundRect(bounds, ring.cornerRadiusPx * density, ring.cornerRadiusPx * density, fillPaint)
            fillPaint.shader = null
            strokePaint.color = parseColor(ring.wireWindings.color)
            strokePaint.alpha = (ring.wireWindings.alpha * 255f).toInt()
            strokePaint.strokeWidth = ring.wireWindings.strokeWidthPx * density
            repeat(ring.wireWindings.divisions) { division ->
                val x = bounds.left + bounds.width() * (division + 1f) / (ring.wireWindings.divisions + 1f)
                canvas.drawLine(x, bounds.top, x, bounds.bottom, strokePaint)
            }
            strokePaint.color = parseColor(ring.coilOutline.color)
            strokePaint.alpha = (ring.coilOutline.alpha * 255f).toInt()
            strokePaint.strokeWidth = ring.coilOutline.strokeWidthPx * density
            canvas.drawRoundRect(bounds, ring.cornerRadiusPx * density, ring.cornerRadiusPx * density, strokePaint)
            canvas.restore()
        }
        val dividers = ring.dividerBars
        val dividerWidth = coilWidth * dividers.widthToCoilRatio
        repeat(ring.coilCount) { index ->
            canvas.save()
            canvas.rotate(dividers.angleOffsetDeg + index * 360f / ring.coilCount, cx, cy)
            bounds.set(cx + inner, cy - dividerWidth * 0.5f, cx + outer, cy + dividerWidth * 0.5f)
            fillPaint.shader = linearGradient(bounds.left, bounds.top, bounds.left, bounds.bottom, dividers.gradientTopToBottom)
            canvas.drawRoundRect(bounds, dividerWidth * 0.3f, dividerWidth * 0.3f, fillPaint)
            fillPaint.shader = null
            canvas.restore()
        }
    }

    private fun drawStaticCapsuleTrack(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, density: Float, track: ReactorCapsuleTrack) {
        val outer = radius * track.outerRadius
        val inner = radius * track.innerRadius
        fillPaint.shader = radialGradient(cx, cy, outer, track.trackGradient)
        canvas.drawCircle(cx, cy, outer, fillPaint)
        fillPaint.shader = null
        fillPaint.color = parseColor("#0A1018")
        canvas.drawCircle(cx, cy, inner, fillPaint)
        drawStaticStrokeCircle(canvas, cx, cy, outer, track.rimStroke, density)
        drawStaticStrokeCircle(canvas, cx, cy, inner, track.rimStroke, density)
        val trackWidth = outer - inner
        val centerRadius = (outer + inner) * 0.5f
        val slots = track.capsuleSlots
        val slotRadial = trackWidth * slots.heightToTrackRatio
        val slotTangential = trackWidth * slots.widthToTrackRatio
        val groupSize = slots.perQuadrant.coerceAtLeast(1)
        repeat(slots.totalCount) { index ->
            val quadrant = index / groupSize
            val position = index % groupSize
            val angle = quadrant * 90f + slots.stepDeg * 0.75f + position * slots.stepDeg
            canvas.save()
            canvas.rotate(angle, cx, cy)
            bounds.set(cx + centerRadius - slotRadial * 0.5f, cy - slotTangential * 0.5f, cx + centerRadius + slotRadial * 0.5f, cy + slotTangential * 0.5f)
            fillPaint.color = parseColor(slots.fillColor)
            canvas.drawRoundRect(bounds, slotTangential * 0.5f, slotTangential * 0.5f, fillPaint)
            strokePaint.color = parseColor(slots.strokeColor)
            strokePaint.alpha = (slots.strokeAlpha * 255f).toInt()
            strokePaint.strokeWidth = slots.strokeWidthPx * density
            canvas.drawRoundRect(bounds, slotTangential * 0.5f, slotTangential * 0.5f, strokePaint)
            canvas.restore()
        }
        val bullseyes = track.cardinalBullseyes
        val bullseyeRadius = trackWidth * bullseyes.radiusToTrackRatio
        bullseyes.anglesDeg.forEach { degrees ->
            val angle = degrees * PI.toFloat() / 180f
            val x = cx + cos(angle) * centerRadius
            val y = cy + sin(angle) * centerRadius
            fillPaint.color = parseColor(bullseyes.fillColor)
            canvas.drawCircle(x, y, bullseyeRadius, fillPaint)
            strokePaint.color = parseColor(bullseyes.ringColor)
            strokePaint.alpha = 255
            strokePaint.strokeWidth = bullseyes.ringWidthPx * density
            canvas.drawCircle(x, y, bullseyeRadius, strokePaint)
            fillPaint.color = parseColor(bullseyes.ringColor)
            canvas.drawCircle(x, y, bullseyeRadius * bullseyes.centerDotRatio, fillPaint)
        }
    }

    private fun drawStaticBridgeAssembly(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, density: Float, assembly: ReactorInnerBridgeAssembly) {
        val outer = radius * assembly.ringOuterRadius
        val inner = radius * assembly.ringInnerRadius
        fillPaint.color = colorWithAlpha(assembly.ringFill.color, assembly.ringFill.alpha)
        canvas.drawCircle(cx, cy, outer, fillPaint)
        fillPaint.color = parseColor(assembly.moatColor)
        canvas.drawCircle(cx, cy, inner, fillPaint)
        drawStaticStrokeCircle(canvas, cx, cy, outer, assembly.rimStroke, density)
        drawStaticStrokeCircle(canvas, cx, cy, inner, assembly.rimStroke, density)
        val bridges = assembly.bridges
        val coreRadius = radius * assembly.coreRadius
        val bridgeWidth = coreRadius * bridges.widthToCoreRatio
        val bridgeLength = (inner - coreRadius) * bridges.heightSpanMultiplier
        repeat(bridges.count) { index ->
            val angle = bridges.angleOffsetDeg + index * bridges.angleStepDeg
            val center = coreRadius + (inner - coreRadius) * 0.5f
            canvas.save()
            canvas.rotate(angle, cx, cy)
            bounds.set(cx + center - bridgeLength * 0.5f, cy - bridgeWidth * 0.5f, cx + center + bridgeLength * 0.5f, cy + bridgeWidth * 0.5f)
            fillPaint.color = parseColor(bridges.fillColor)
            canvas.drawRoundRect(bounds, bridges.cornerRadiusPx * density, bridges.cornerRadiusPx * density, fillPaint)
            strokePaint.color = parseColor(bridges.strokeColor)
            strokePaint.alpha = (bridges.strokeAlpha * 255f).toInt()
            strokePaint.strokeWidth = bridges.strokeWidthPx * density
            canvas.drawRoundRect(bounds, bridges.cornerRadiusPx * density, bridges.cornerRadiusPx * density, strokePaint)
            canvas.restore()
        }
    }

    private fun drawStaticCore(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, core: ReactorCentralCore) {
        val coreRadius = radius * core.radius * core.scale
        val colors = core.stops.map { colorWithAlpha(it.color, it.alpha) }.toIntArray()
        val positions = core.stops.indices.map { it.toFloat() / (core.stops.size - 1).coerceAtLeast(1) }.toFloatArray()
        fillPaint.shader = RadialGradient(cx, cy, coreRadius * core.glowRadiusMultiplier, colors, positions, Shader.TileMode.CLAMP)
        fillPaint.alpha = 255
        canvas.drawCircle(cx, cy, coreRadius * core.glowRadiusMultiplier, fillPaint)
        canvas.drawCircle(cx, cy, coreRadius, fillPaint)
        fillPaint.shader = null
    }

    private fun drawStaticStipple(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        texture: ReactorStippleTexture,
        palette: Map<String, String>,
    ) {
        val random = Random(texture.seed)
        val size = texture.dotSizeRangePx.floatRange(0.8f, 1.95f)
        val alpha = texture.alphaRange.floatRange(0.35f, 1f)
        val bands = texture.radialColorBands
        repeat(texture.count) {
            val angle = random.nextFloat() * 2f * PI.toFloat()
            val distance = if (texture.radialDistribution == "sqrt_uniform") sqrt(random.nextFloat()) else random.nextFloat()
            val grain = random.nextFloat() < texture.darkGrainProbability
            val color = if (grain) {
                palette["darkGroove"] ?: "#0A1018"
            } else {
                radialBandColor(bands, distance)
            }
            particlePaint.color = parseColor(color)
            val alphaMultiplier = if (grain) texture.darkGrainAlphaMultiplier else radialBandAlpha(bands, distance)
            particlePaint.alpha = (255f * (alpha.first + random.nextFloat() * (alpha.second - alpha.first)) * alphaMultiplier).toInt().coerceIn(0, 255)
            val dotRadius = (size.first + random.nextFloat() * (size.second - size.first)) * density * 0.5f
            canvas.drawCircle(cx + cos(angle) * radius * distance, cy + sin(angle) * radius * distance, dotRadius, particlePaint)
        }
    }

    private fun radialBandColor(bands: List<ReactorRadialColorBand>, distance: Float): String {
        val bandIndex = bands.indexOfFirst { distance <= it.maxNormR }.let { if (it < 0) bands.lastIndex else it }
        val band = bands.getOrNull(bandIndex) ?: return "#A8FFEE"
        if (!band.lerpFrom.isNullOrBlank() && !band.lerpTo.isNullOrBlank()) {
            val start = bands.getOrNull(bandIndex - 1)?.maxNormR ?: 0f
            val fraction = ((distance - start) / (band.maxNormR - start).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
            return interpolateColor(band.lerpFrom, band.lerpTo, fraction)
        }
        return band.color ?: "#A8FFEE"
    }

    private fun radialBandAlpha(bands: List<ReactorRadialColorBand>, distance: Float): Float =
        bands.firstOrNull { distance <= it.maxNormR }?.alphaMultiplier ?: bands.lastOrNull()?.alphaMultiplier ?: 1f

    private fun drawStaticStrokeCircle(canvas: AndroidCanvas, cx: Float, cy: Float, radius: Float, stroke: ReactorStroke, density: Float) {
        strokePaint.color = parseColor(stroke.color)
        strokePaint.alpha = (stroke.alpha * 255f).toInt().coerceIn(0, 255)
        strokePaint.strokeWidth = stroke.widthPx * density
        canvas.drawCircle(cx, cy, radius, strokePaint)
    }

    private fun radialGradient(cx: Float, cy: Float, radius: Float, stops: List<ReactorColorStop>): Shader? {
        if (stops.isEmpty()) return null
        val colors = stops.map { colorWithAlpha(it.color, it.alpha) }.toIntArray()
        val positions = stops.indices.map { it.toFloat() / (stops.size - 1).coerceAtLeast(1) }.toFloatArray()
        return RadialGradient(cx, cy, radius, colors, positions, Shader.TileMode.CLAMP)
    }

    private fun linearGradient(x0: Float, y0: Float, x1: Float, y1: Float, colors: List<String>): Shader? {
        if (colors.isEmpty()) return null
        return LinearGradient(x0, y0, x1, y1, colors.map(::parseColor).toIntArray(), null, Shader.TileMode.CLAMP)
    }

    private fun List<Float>.floatRange(defaultMin: Float, defaultMax: Float): Pair<Float, Float> =
        (getOrNull(0) ?: defaultMin) to (getOrNull(1) ?: defaultMax)

    private fun parseColor(value: String): Int = runCatching { AndroidColor.parseColor(value) }.getOrDefault(AndroidColor.BLACK)

    private fun colorWithAlpha(value: String, alpha: Float): Int {
        val color = parseColor(value)
        return AndroidColor.argb((alpha * 255f).toInt().coerceIn(0, 255), AndroidColor.red(color), AndroidColor.green(color), AndroidColor.blue(color))
    }

    private fun interpolateColor(from: String, to: String, fraction: Float): String {
        val start = parseColor(from)
        val end = parseColor(to)
        val red = (AndroidColor.red(start) + (AndroidColor.red(end) - AndroidColor.red(start)) * fraction).toInt()
        val green = (AndroidColor.green(start) + (AndroidColor.green(end) - AndroidColor.green(start)) * fraction).toInt()
        val blue = (AndroidColor.blue(start) + (AndroidColor.blue(end) - AndroidColor.blue(start)) * fraction).toInt()
        return "#%02X%02X%02X".format(red, green, blue)
    }

    private fun applyPerspective(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        reduceMotion: Boolean,
        tiltX: Float,
        tiltY: Float,
    ) {
        val idleX = if (reduceMotion) 0f else physics.idle_tilt_x_deg * 0.68f
        val idleY = if (reduceMotion) 0f else physics.idle_tilt_y_deg * 0.68f
        val dynamicX = if (reduceMotion || !physics.gyroscope_parallax_enabled) 0f else tiltX
        val dynamicY = if (reduceMotion || !physics.gyroscope_parallax_enabled) 0f else tiltY
        camera.save()
        camera.setLocation(0f, 0f, -physics.perspective_camera_distance * radius * 0.7f)
        camera.rotateX((idleX + dynamicX).coerceIn(-20f, 20f))
        camera.rotateY((idleY + dynamicY).coerceIn(-20f, 20f))
        camera.getMatrix(cameraMatrix)
        camera.restore()
        cameraMatrix.preTranslate(-cx, -cy)
        cameraMatrix.postTranslate(cx, cy)
        canvas.concat(cameraMatrix)
    }

    private fun drawChassis(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: ArcReactorLayer,
        density: Float,
        alpha: Int,
        phase: Float,
    ) {
        val outer = radius * (layer.radius_ratio ?: 0.96f)
        val inner = radius * (layer.inner_ratio ?: 0.84f)
        strokePaint.strokeWidth = 2.4f * density
        strokePaint.shader = chassisGradient
        strokePaint.alpha = alpha
        canvas.drawCircle(cx, cy, (outer + inner) * 0.5f, strokePaint)
        strokePaint.shader = null
        strokePaint.color = color("color_end", "#5B21B6")
        strokePaint.alpha = (alpha * 0.82f).toInt()
        strokePaint.strokeWidth = (outer - inner) * 0.86f
        canvas.drawCircle(cx, cy, (outer + inner) * 0.5f, strokePaint)

        path.reset()
        val segments = layer.segments ?: 24
        repeat(segments * 4) { index ->
            val angle = (index * 2f * PI.toFloat() / (segments * 4))
            val scallop = if (index % 4 < 2) 1f else 0.94f
            val r = outer * scallop
            val x = cx + cos(angle) * r
            val y = cy + sin(angle) * r
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        strokePaint.style = Paint.Style.STROKE
        strokePaint.color = color("stipple_spark", "#67E8F9")
        strokePaint.alpha = (alpha * 0.7f).toInt()
        strokePaint.strokeWidth = 0.8f * density
        canvas.drawPath(path, strokePaint)
        strokePaint.style = Paint.Style.FILL

        val rivets = layer.rivet_dots ?: 8
        repeat(rivets) { index ->
            val angle = index * 2f * PI.toFloat() / rivets + phase * 0.02f
            fillPaint.color = color(if (index % 2 == 0) "outer_violet" else "stipple_spark", "#8B5CF6")
            fillPaint.alpha = alpha
            canvas.drawCircle(cx + cos(angle) * outer * 0.9f, cy + sin(angle) * outer * 0.9f, 1.25f * density, fillPaint)
        }
    }

    private fun drawCoils(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: ArcReactorLayer,
        density: Float,
        alpha: Int,
        phase: Float,
    ) {
        val coilCount = layer.coil_count ?: 16
        val striations = layer.coil_wire_striations ?: 9
        val outer = radius * (layer.radius_ratio ?: 0.82f)
        val inner = radius * (layer.inner_ratio ?: 0.62f)
        strokePaint.shader = coilGradient
        strokePaint.alpha = alpha
        strokePaint.style = Paint.Style.STROKE
        for (coil in 0 until coilCount) {
            val angle = coil * 360f / coilCount
            val centerRadius = (outer + inner) * 0.5f
            val coilRadius = (outer - inner) * (0.25f + (coil % 3) * 0.045f)
            canvas.save()
            canvas.rotate(angle, cx, cy)
            bounds.set(cx + centerRadius - coilRadius, cy - coilRadius * 0.58f, cx + centerRadius + coilRadius, cy + coilRadius * 0.58f)
            strokePaint.strokeWidth = 2f * density
            canvas.drawOval(bounds, strokePaint)
            strokePaint.color = color(if (coil % 2 == 0) "coil_cyan_blue" else "outer_violet", "#38BDF8")
            strokePaint.alpha = (alpha * 0.72f).toInt()
            strokePaint.strokeWidth = 0.55f * density
            repeat(striations) { stripe ->
                val x = bounds.left + bounds.width() * (stripe + 1f) / (striations + 1f)
                canvas.drawLine(x, bounds.top + density, x, bounds.bottom - density, strokePaint)
            }
            canvas.restore()
        }
        strokePaint.shader = null
        strokePaint.style = Paint.Style.FILL
        fillPaint.color = color("mid_indigo", "#6366F1")
        fillPaint.alpha = (alpha * 0.85f).toInt()
        canvas.drawCircle(cx, cy, inner * 0.97f, fillPaint)
    }

    private fun drawVents(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: ArcReactorLayer,
        density: Float,
        alpha: Int,
    ) {
        val pills = (layer.oval_pills_per_quadrant ?: 5) * 4
        val ring = radius * ((layer.radius_ratio ?: 0.59f) + (layer.inner_ratio ?: 0.46f)) * 0.5f
        val pillLength = radius * 0.085f
        repeat(pills) { index ->
            val angle = index * 360f / pills
            canvas.save()
            canvas.rotate(angle, cx, cy)
            bounds.set(cx + ring - pillLength * 0.5f, cy - 1.65f * density, cx + ring + pillLength * 0.5f, cy + 1.65f * density)
            fillPaint.shader = ventGradient
            fillPaint.alpha = alpha
            canvas.drawRoundRect(bounds, 2f * density, 2f * density, fillPaint)
            fillPaint.shader = null
            canvas.restore()
        }
        val anchors = layer.quadrant_anchor_nodes ?: 4
        repeat(anchors) { index ->
            val angle = (45f + index * 360f / anchors) * PI.toFloat() / 180f
            fillPaint.color = color("core_white_mint", "#E0FFF9")
            fillPaint.alpha = alpha
            canvas.drawCircle(cx + cos(angle) * ring, cy + sin(angle) * ring, 1.6f * density, fillPaint)
        }
    }

    private fun drawClamps(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: ArcReactorLayer,
        density: Float,
        alpha: Int,
    ) {
        val count = layer.radial_struts ?: 6
        val outer = radius * (layer.radius_ratio ?: 0.44f)
        val inner = radius * (layer.inner_ratio ?: 0.28f)
        fillPaint.color = color("color", "#00F5D4")
        fillPaint.alpha = alpha
        repeat(count) { index ->
            val angle = index * 360f / count
            canvas.save()
            canvas.rotate(angle, cx, cy)
            bounds.set(cx + inner, cy - 2f * density, cx + outer, cy + 2f * density)
            canvas.drawRoundRect(bounds, 2f * density, 2f * density, fillPaint)
            canvas.restore()
            canvas.drawCircle(
                cx + cos(angle * PI.toFloat() / 180f) * outer,
                cy + sin(angle * PI.toFloat() / 180f) * outer,
                2f * density,
                fillPaint,
            )
        }
    }

    private fun drawCore(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: ArcReactorLayer,
        density: Float,
        alpha: Int,
        phase: Float,
    ) {
        val coreRadius = radius * (layer.radius_ratio ?: 0.26f)
        fillPaint.shader = coreGlowShader
        fillPaint.alpha = (alpha * 0.48f).toInt()
        canvas.drawCircle(cx, cy, coreRadius * 1.75f, fillPaint)
        fillPaint.shader = coreMidShader
        fillPaint.alpha = alpha
        canvas.drawCircle(cx, cy, coreRadius, fillPaint)
        fillPaint.shader = null

        if (layer.stipple_grain == true) {
            val grainCount = 44
            repeat(grainCount) { index ->
                val fraction = ((index * 29) % 47 + 1) / 48f
                val angle = index * 2.3999632f + phase * 0.06f
                val distance = coreRadius * kotlin.math.sqrt(fraction)
                fillPaint.color = color(if (index % 4 == 0) "stipple_spark" else "core_white_mint", "#67E8F9")
                fillPaint.alpha = (alpha * (0.3f + ((index * 17) % 60) / 100f)).toInt()
                canvas.drawCircle(
                    cx + cos(angle) * distance,
                    cy + sin(angle) * distance,
                    (0.45f + (index % 3) * 0.22f) * density,
                    fillPaint,
                )
            }
        }
        strokePaint.color = color("core_white_mint", "#E0FFF9")
        strokePaint.alpha = (alpha * 0.85f).toInt()
        strokePaint.strokeWidth = 0.8f * density
        canvas.drawCircle(cx, cy, coreRadius * 0.92f, strokePaint)
    }

    private fun drawStipple(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        layer: ArcReactorLayer,
        density: Float,
        alpha: Int,
        phase: Float,
    ) {
        val stippleDensity = layer.stipple_density ?: 0f
        if (stippleDensity <= 0f) return
        val inner = layer.inner_ratio ?: 0f
        val outer = layer.radius_ratio ?: 0f
        val count = (36 + stippleDensity * 96).toInt()
        repeat(count) { index ->
            val fraction = ((index * 37 + 11) % 101) / 100f
            val radial = inner + (outer - inner) * fraction
            val angle = index * 2.3999632f + phase * (layer.rotation_deg_per_sec ?: 0f) * PI.toFloat() / 180f
            val flicker = 0.58f + ((index * 19) % 41) / 100f
            particlePaint.color = color(if (index % 3 == 0) "stipple_spark" else "core_white_mint", "#67E8F9")
            particlePaint.alpha = (alpha * flicker).toInt()
            canvas.drawCircle(
                cx + cos(angle) * radius * radial,
                cy + sin(angle) * radius * radial,
                (0.34f + ((index * 23) % 45) / 100f) * density * (0.65f + stippleDensity * 0.35f),
                particlePaint,
            )
        }
    }

    private fun drawAmbientStars(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        phase: Float,
        alpha: Int,
        reduceMotion: Boolean,
    ) {
        stars.forEachIndexed { index, (x, y, size) ->
            val flicker = if (reduceMotion) 0.65f else 0.35f + (0.5f + 0.5f * sin(phase * 1.8f + index)) * 0.55f
            particlePaint.color = color(if (index % 3 == 0) "stipple_spark" else "coil_cyan_blue", "#67E8F9")
            particlePaint.alpha = (alpha * flicker).toInt()
            canvas.drawCircle(
                cx - radius + x * radius * 2f,
                cy - radius + y * radius * 2f,
                size * density,
                particlePaint,
            )
        }
    }

    private fun drawOuterAura(
        canvas: AndroidCanvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        alpha: Int,
        amplitude: Float,
        speaking: Boolean,
    ) {
        strokePaint.color = color("plasma_teal", "#00F5D4")
        strokePaint.alpha = (alpha * if (speaking) 0.62f + amplitude.coerceIn(0f, 1f) * 0.25f else 0.38f).toInt()
        strokePaint.strokeWidth = 1.2f * density
        canvas.drawCircle(cx, cy, radius * (0.965f + if (speaking) amplitude.coerceIn(0f, 1f) * 0.018f else 0f), strokePaint)
    }

    private fun ensureShaders(cx: Float, cy: Float, radius: Float) {
        if (cachedShaderRadius == radius && cachedShaderCenterX == cx && cachedShaderCenterY == cy) return
        cachedShaderRadius = radius
        cachedShaderCenterX = cx
        cachedShaderCenterY = cy
        chassisGradient = LinearGradient(
            cx - radius, cy - radius, cx + radius, cy + radius,
            color("outer_violet", "#8B5CF6"),
            color("deep_purple_rim", "#5B21B6"),
            Shader.TileMode.CLAMP,
        )
        coilGradient = LinearGradient(
            cx - radius, cy, cx + radius, cy,
            color("coil_cyan_blue", "#38BDF8"),
            color("outer_violet", "#8B5CF6"),
            Shader.TileMode.CLAMP,
        )
        ventGradient = LinearGradient(
            cx - radius * 0.6f, cy, cx + radius * 0.6f, cy,
            color("plasma_teal", "#00F5D4"),
            color("coil_cyan_blue", "#38BDF8"),
            Shader.TileMode.CLAMP,
        )
        coreGlowShader = RadialGradient(
            cx, cy, radius * 0.26f * 1.75f,
            color("core_white_mint", "#E0FFF9"),
            color("deep_teal", "#0D9488"),
            Shader.TileMode.CLAMP,
        )
        coreMidShader = RadialGradient(
            cx, cy, radius * 0.26f,
            intArrayOf(
                color("core_white_mint", "#E0FFF9"),
                color("plasma_teal", "#00F5D4"),
                color("deep_teal", "#0D9488"),
            ),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    private fun color(key: String, fallback: String): Int =
        colors[key] ?: AndroidColor.parseColor(fallback)
}
