package com.zero.assistant

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

internal class DottedBotFaceView(
    context: Context,
    private val onExpandedChanged: (Boolean) -> Unit,
    private val onBubbleSelected: (BotBubbleAction) -> Unit,
    private val onTap: () -> Unit,
    private val onDragBy: (Float) -> Unit,
) : View(context) {
    private val density = resources.displayMetrics.density
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bubbleTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 10f * density
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
    }
    private val longPressHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var actionList = BotBubbleConfigManager.actions(context)
    private var expanded = false
    private var selectedActionIndex = -1
    private var trackingTouch = false
    private var movedTouch = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var entrance = 1f
    private var exit = 0f
    private var expression = BotFaceMode.Idle
    private var avatarStyle = BotAvatarStyle.SACRED_MANDALA
    private var avatarSpec = BotAvatarSpecRepository.load(context).avatar(avatarStyle.specId())
    private var arcReactorRenderer: ArcReactor3dRenderer? = null
    private var arcTiltTracker: ArcReactorTiltTracker? = null
    private var arcTiltX = 0f
    private var arcTiltY = 0f
    private var animation: ValueAnimator? = null
    private val longPressRunnable = Runnable {
        if (trackingTouch && !movedTouch && !expanded) {
            setExpanded(true)
            onExpandedChanged(true)
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    fun setExpanded(value: Boolean) {
        expanded = value
        selectedActionIndex = -1
        invalidate()
    }

    fun setBubbleActions(actions: List<BotBubbleAction>) {
        actionList = actions
        selectedActionIndex = -1
        invalidate()
    }

    fun setExpression(mode: BotFaceMode) {
        expression = mode
        invalidate()
    }

    fun setAvatar(style: BotAvatarStyle) {
        avatarStyle = style
        avatarSpec = BotAvatarSpecRepository.load(context).avatar(style.specId())
        arcReactorRenderer = if (style == BotAvatarStyle.ARC_REACTOR_3D_CORE) {
            ArcReactor3dRenderer(avatarSpec)
        } else {
            null
        }
        updateArcTiltTracker()
        invalidate()
    }

    fun animateEntrance() {
        animation?.cancel()
        entrance = 0.72f
        exit = 0f
        animation = ValueAnimator.ofFloat(0.72f, 1f).apply {
            duration = 520L
            interpolator = OvershootInterpolator(1.25f)
            addUpdateListener {
                entrance = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun animateExit(onEnd: () -> Unit) {
        animation?.cancel()
        animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                exit = it.animatedValue as Float
                invalidate()
            }
            doOnEnd(onEnd)
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val now = SystemClock.elapsedRealtime()
        val alpha = ((1f - exit).coerceIn(0f, 1f) * 255).toInt()
        val saveCount = canvas.save()
        canvas.scale(entrance, entrance, width / 2f, height / 2f)
        if (expanded) drawActionBubbles(canvas, now, alpha)
        drawFace(canvas, now, alpha)
        canvas.restoreToCount(saveCount)
        if (isAttachedToWindow) {
            postInvalidateDelayed(16L)
        }
    }

    private fun drawFace(canvas: Canvas, now: Long, alpha: Int) {
        val centerX = if (expanded) width - dp(45f) else width / 2f
        val centerY = height / 2f
        val radius = dp(33f)
        val phase = now / 1_000f
        drawAvatarDesign(canvas, centerX, centerY, radius, phase, alpha, now)
    }

    private fun drawAvatarDesign(canvas: Canvas, cx: Float, cy: Float, radius: Float, phase: Float, alpha: Int, now: Long) {
        bubblePaint.color = android.graphics.Color.rgb(8, 10, 15)
        bubblePaint.alpha = alpha
        canvas.drawCircle(cx, cy, radius * 1.08f, bubblePaint)
        when (avatarStyle) {
            BotAvatarStyle.MANDALA_GEOMETRIC_ORB,
            BotAvatarStyle.SACRED_MANDALA,
            -> {
                val animation = avatarSpec.animation
                val newMandala = avatarStyle == BotAvatarStyle.SACRED_MANDALA
                val minZoom = animation.breathingMinScale ?: animation.idle_zoom_min ?: 0.96f
                val maxZoom = animation.breathingMaxScale ?: animation.idle_zoom_max ?: 1.04f
                val pulseDuration = animation.breathingPeriodMs ?: animation.idle_pulse_duration_ms ?: 2_400
                val cycle = (now % pulseDuration) / pulseDuration.toFloat()
                val breathing = minZoom + (maxZoom - minZoom) * (0.5f - 0.5f * cos(cycle * Math.PI * 2).toFloat())
                val audioAmplitude = if (expression == BotFaceMode.Speaking) (sin(now / 90f) * 0.5f + 0.5f) else 0f
                val speakingZoom = animation.speaking_zoom_max
                    ?: (breathing * (animation.speakingBoostMultiplier ?: 1f))
                canvas.save()
                canvas.scale(
                    breathing + audioAmplitude * (speakingZoom - breathing),
                    breathing + audioAmplitude * (speakingZoom - breathing),
                    cx,
                    cy,
                )
                val colors = avatarSpec.colors
                bubblePaint.color = Color.parseColor(
                    if (newMandala) colors.softPinkBase ?: "#F8BBD0" else colors.base ?: "#080A0F",
                )
                bubblePaint.alpha = alpha
                canvas.drawCircle(cx, cy, radius * 1.08f, bubblePaint)
                val ringCount = avatarSpec.concentric_rings ?: 6
                val petalsPerRing = avatarSpec.petals_per_ring ?: 12
                val rotationSpeed = if (newMandala) {
                    animation.outerRotationDegPerSec ?: 8f
                } else {
                    animation.ring_counter_rotation_deg_per_sec ?: 6f
                }
                for (ring in 1..ringCount) {
                    val ringRotation = if (newMandala && ring < ringCount / 2) {
                        phase * (animation.innerCounterRotationDegPerSec ?: -5f)
                    } else {
                        phase * rotationSpeed * if (ring % 2 == 0) -1f else 1f
                    }
                    val ringRadius = radius * ring / ringCount
                    facePaint.style = Paint.Style.STROKE
                    facePaint.strokeWidth = dp(0.65f + ring * 0.13f)
                    facePaint.color = Color.parseColor(
                        when {
                            ring == 1 -> if (newMandala) colors.magentaRing ?: "#FF1E6E" else colors.inner_lotus ?: "#F43F5E"
                            newMandala && ring % 3 == 0 -> colors.cyanWave ?: "#00B4D8"
                            newMandala && ring % 2 == 0 -> colors.violetRing ?: "#B388FF"
                            newMandala -> colors.outerPetal ?: "#7EC8E3"
                            ring % 2 == 0 -> colors.mid_scallops ?: "#00E5D4"
                            else -> colors.outer_petals ?: "#8B5CF6"
                        },
                    )
                    facePaint.alpha = (alpha * 0.84f).toInt()
                    canvas.drawCircle(cx, cy, ringRadius, facePaint)
                    facePaint.style = Paint.Style.FILL
                    val petalRadius = radius * (0.36f + 0.56f * ring / ringCount)
                    repeat(petalsPerRing) { index ->
                        val angle = Math.toRadians(
                            index * (360.0 / petalsPerRing) + ringRotation + (ring % 2) * (180.0 / petalsPerRing),
                        )
                        val pointX = cx + cos(angle).toFloat() * petalRadius
                        val pointY = cy + sin(angle).toFloat() * petalRadius
                        val innerRadius = petalRadius - radius * 0.10f
                        facePaint.color = Color.parseColor(
                            when {
                                ring == 1 -> if (newMandala) colors.magentaRing ?: "#FF1E6E" else colors.inner_lotus ?: "#F43F5E"
                                newMandala && ring % 3 == 0 -> colors.cyanWave ?: "#00B4D8"
                                newMandala && ring % 2 == 0 -> colors.violetRing ?: "#B388FF"
                                newMandala -> colors.outerPetal ?: "#7EC8E3"
                                ring % 2 == 0 -> colors.mid_scallops ?: "#00E5D4"
                                else -> colors.outer_petals ?: "#8B5CF6"
                            },
                        )
                        facePaint.alpha = (alpha * 0.76f).toInt()
                        facePaint.strokeWidth = dp(0.7f + ring * 0.1f)
                        canvas.drawLine(
                            cx + cos(angle).toFloat() * innerRadius,
                            cy + sin(angle).toFloat() * innerRadius,
                            pointX,
                            pointY,
                            facePaint,
                        )
                        facePaint.color = Color.parseColor(
                            when {
                                ring == 1 -> if (newMandala) colors.centerSilver ?: "#E2E8F0" else colors.center_core ?: "#FFFFFF"
                                newMandala && ring == ringCount -> colors.goldAccent ?: "#FFD60A"
                                newMandala -> colors.mirrorTint ?: "#E0F7FA"
                                ring == ringCount -> colors.mirror_dots ?: "#FACC15"
                                ring % 2 == 0 -> colors.mid_scallops ?: "#00E5D4"
                                else -> colors.outer_petals ?: "#8B5CF6"
                            },
                        )
                        canvas.drawCircle(pointX, pointY, dp(0.75f + ring * 0.12f), facePaint)
                    }
                }
                facePaint.color = Color.parseColor(if (newMandala) colors.omStroke ?: "#111827" else colors.inner_lotus ?: "#F43F5E")
                facePaint.style = Paint.Style.STROKE
                facePaint.strokeWidth = dp(1.1f)
                canvas.drawCircle(cx, cy, radius * 0.20f, facePaint)
                facePaint.style = Paint.Style.FILL
                facePaint.color = Color.parseColor(if (newMandala) colors.centerSilver ?: "#E2E8F0" else colors.center_core ?: "#FFFFFF")
                canvas.drawCircle(cx, cy, radius * 0.11f, facePaint)
                canvas.restore()
            }
            BotAvatarStyle.ARC_REACTOR_3D_CORE -> {
                val renderer = arcReactorRenderer ?: ArcReactor3dRenderer(avatarSpec).also {
                    arcReactorRenderer = it
                }
                val activity = when (expression) {
                    BotFaceMode.Speaking -> BotOverlayState.SPEAKING
                    BotFaceMode.Thinking -> BotOverlayState.THINKING
                    BotFaceMode.Sad -> BotOverlayState.SAD
                    else -> BotOverlayState.IDLE
                }
                canvas.save()
                canvas.translate(cx - radius, cy - radius)
                renderer.draw(
                    canvas = canvas,
                    width = radius * 2f,
                    height = radius * 2f,
                    density = density,
                    phase = phase,
                    state = activity,
                    amplitude = if (activity == BotOverlayState.SPEAKING) (sin(now / 90f) * 0.5f + 0.5f) else 0f,
                    reduceMotion = false,
                    tiltX = arcTiltX,
                    tiltY = arcTiltY,
                    alpha = alpha,
                )
                canvas.restore()
            }
        }
        facePaint.style = Paint.Style.STROKE
        facePaint.color = Color.rgb(38, 222, 211)
        facePaint.alpha = (alpha * 0.55f).toInt()
        facePaint.strokeWidth = dp(1.1f)
        canvas.drawCircle(cx, cy, radius, facePaint)
        facePaint.style = Paint.Style.FILL
    }

    private fun drawActionBubbles(canvas: Canvas, now: Long, alpha: Int) {
        if (actionList.isEmpty()) return
        val centerX = width - dp(45f)
        val centerY = height / 2f
        val orbitRadius = dp(104f)
        val bubbleRadius = dp(22f)
        val textColor = if (isNightMode()) Color.WHITE else Color.BLACK
        actionList.forEachIndexed { index, action ->
            val angle = if (actionList.size == 1) 0f else Math.toRadians(
                -90.0 + index * 180.0 / (actionList.size - 1),
            ).toFloat()
            val x = centerX - cos(angle) * orbitRadius
            val y = centerY + sin(angle) * orbitRadius
            val selected = index == selectedActionIndex
            val scale = if (selected) 1.25f else 1f + sin(now / 400f + index) * 0.025f
            val radius = bubbleRadius * scale
            val accent = if (isNightMode()) Color.rgb(49, 176, 195) else Color.rgb(223, 229, 232)
            bubblePaint.color = if (selected) {
                if (isNightMode()) Color.rgb(39, 120, 139) else Color.rgb(190, 218, 223)
            } else accent
            bubblePaint.alpha = alpha
            canvas.drawCircle(x, y, radius, bubblePaint)
            bubbleTextPaint.color = textColor
            bubbleTextPaint.alpha = alpha
            val metrics = bubbleTextPaint.fontMetrics
            canvas.drawText(action.label, x, y - (metrics.ascent + metrics.descent) / 2f, bubbleTextPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val local = toLocal(event.rawX, event.rawY)
                if (!expanded && !insideFace(local.first, local.second)) return false
                trackingTouch = true
                movedTouch = false
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawY = event.rawY
                longPressHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!trackingTouch) return false
                val totalDistance = max(abs(event.rawX - downRawX), abs(event.rawY - downRawY))
                if (!expanded && totalDistance > touchSlop) {
                    movedTouch = true
                    longPressHandler.removeCallbacks(longPressRunnable)
                }
                if (expanded) {
                    updateSelectedBubble(hitTestBubble(toLocal(event.rawX, event.rawY)))
                } else if (movedTouch) {
                    onDragBy(event.rawY - lastRawY)
                }
                lastRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!trackingTouch) return false
                longPressHandler.removeCallbacks(longPressRunnable)
                val wasExpanded = expanded
                val selected = if (wasExpanded && event.actionMasked == MotionEvent.ACTION_UP) {
                    hitTestBubble(toLocal(event.rawX, event.rawY))
                } else -1
                trackingTouch = false
                if (wasExpanded) {
                    setExpanded(false)
                    onExpandedChanged(false)
                    if (selected >= 0) onBubbleSelected(actionList[selected])
                } else if (!movedTouch && event.actionMasked == MotionEvent.ACTION_UP) {
                    onTap()
                }
                return true
            }
        }
        return false
    }

    private fun updateSelectedBubble(index: Int) {
        if (index == selectedActionIndex) return
        selectedActionIndex = index
        if (index >= 0) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        invalidate()
    }

    private fun hitTestBubble(point: Pair<Float, Float>): Int {
        val centerX = width - dp(45f)
        val centerY = height / 2f
        val radius = dp(104f)
        val hitRadius = dp(30f)
        return actionList.indices.firstOrNull { index ->
            val angle = if (actionList.size == 1) 0f else Math.toRadians(
                -90.0 + index * 180.0 / (actionList.size - 1),
            ).toFloat()
            val x = centerX - cos(angle) * radius
            val y = centerY + sin(angle) * radius
            val dx = point.first - x
            val dy = point.second - y
            dx * dx + dy * dy <= hitRadius * hitRadius
        } ?: -1
    }

    private fun insideFace(x: Float, y: Float): Boolean {
        val cx = width / 2f
        val cy = height / 2f
        val r = dp(42f)
        val dx = x - cx
        val dy = y - cy
        return dx * dx + dy * dy <= r * r
    }

    private fun toLocal(rawX: Float, rawY: Float): Pair<Float, Float> {
        val location = IntArray(2)
        getLocationOnScreen(location)
        return rawX - location[0] to rawY - location[1]
    }

    private fun isNightMode(): Boolean =
        resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    private fun dp(value: Float): Float = value * density

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateArcTiltTracker()
    }

    override fun onDetachedFromWindow() {
        arcTiltTracker?.stop()
        arcTiltTracker = null
        longPressHandler.removeCallbacksAndMessages(null)
        animation?.cancel()
        animation = null
        super.onDetachedFromWindow()
    }

    private fun updateArcTiltTracker() {
        arcTiltTracker?.stop()
        arcTiltTracker = null
        if (!isAttachedToWindow || avatarStyle != BotAvatarStyle.ARC_REACTOR_3D_CORE) return
        arcTiltTracker = ArcReactorTiltTracker(context) { x, y ->
            arcTiltX = x
            arcTiltY = y
            invalidate()
        }.also(ArcReactorTiltTracker::start)
    }

    private fun ValueAnimator.doOnEnd(block: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = block()
        })
    }
}
