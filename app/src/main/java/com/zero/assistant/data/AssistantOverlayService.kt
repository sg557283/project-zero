package com.zero.assistant.data

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.util.Log
import com.zero.assistant.wakeword.WakeWordSettings
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.core.content.ContextCompat
import com.zero.assistant.BotFaceMode
import com.zero.assistant.BotBubbleOverlay
import com.zero.assistant.BotBubbleMenuMetrics
import com.zero.assistant.data.BotBubblePositionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.mutableStateOf
import com.zero.assistant.DismissTargetOverlay
import com.zero.assistant.data.OverlayVisibilityMode
import com.zero.assistant.data.OverlayVisibilityPreferences

internal class AssistantOverlayService(private val service: AccessibilityService) {
    private val windowManager = service.getSystemService(WindowManager::class.java)
        ?: throw IllegalStateException("Android window service is unavailable.")
    private val handler = Handler(Looper.getMainLooper())
    private var view: ComposeView? = null
    private var owner: OverlayLifecycleOwner? = null
    private var attached = false
    private var attachedWindowType: Int? = null
    private var sensitiveAppActive = false
    private var resumeAfterSensitiveApp = false
    private var presentation by mutableStateOf(OverlayPresentation())
    private val dismissRunnable = Runnable { dismiss() }
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) hideOverlay()
        }
    }
    private val positionStore = BotBubblePositionStore(service)
    private val visibilityPreferences = OverlayVisibilityPreferences(service)
    @Volatile private var visibilityMode = OverlayVisibilityMode.ON_DEMAND
    private val inactivitySleepRunnable = Runnable { presentation = presentation.copy(faceMode = BotFaceMode.Idle) }
    private val bubbleScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleX = dp(12)
    private var bubbleY = dp(180)
    private var dragging = false
    private var dragNearDismiss = false
    private var menuExpanded = false
    private var menuAbove by mutableStateOf(false)
    private var menuOffsetXPx by mutableStateOf(0)
    private var coinOffsetXPx by mutableStateOf(0)
    private var expandedWindowWidthPx by mutableStateOf(dp(60))
    private var dismissTargetVisible by mutableStateOf(false)
    private var imeInsetPx by mutableStateOf(0)
    private var lastBubbleYBeforeIme = bubbleY

    init {
        ContextCompat.registerReceiver(
            service,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_EXPORTED,
        )
        bubbleScope.launch {
            visibilityPreferences.mode.collectLatest { mode ->
                visibilityMode = mode
                if (mode == OverlayVisibilityMode.PERMANENT) {
                    wakeBubble()
                } else if (visibilityMode == OverlayVisibilityMode.ON_DEMAND && !dragging) {
                    dismiss()
                }
            }
        }
        bubbleScope.launch {
            val saved = positionStore.position.first()
            bubbleX = (service.resources.displayMetrics.widthPixels * saved.xFraction).toInt()
                .coerceIn(-dp(30), service.resources.displayMetrics.widthPixels - dp(30))
            bubbleY = (service.resources.displayMetrics.heightPixels * saved.yFraction).toInt()
                .coerceIn(-dp(30), service.resources.displayMetrics.heightPixels - dp(30))
        }
    }

    private fun wakeBubble() {
        if (sensitiveAppActive || SensitiveAppPolicy.sensitiveForegroundApp) return
        presentation = presentation.copy(faceMode = BotFaceMode.Listening)
        handler.removeCallbacks(inactivitySleepRunnable)
        handler.postDelayed(inactivitySleepRunnable, 15_000L)
        if (!attached) {
            val composeView = view ?: createView().also { view = it }
            if (attach(composeView)) {
                attached = true
                overlayAttachedCount.incrementAndGet()
            }
        }
    }

    fun showOverlay() {
        handler.removeCallbacks(dismissRunnable)
        wakeBubble()
    }

    fun hideOverlay() {
        dismiss()
    }

    fun toggleOverlay() {
        if (attached) hideOverlay() else showOverlay()
    }

    fun show(
        message: String,
        dismissAfterMillis: Long,
        preview: Boolean = false,
        pendingText: String? = null,
        faceMode: BotFaceMode = BotFaceMode.Listening,
        transcription: String? = null,
        amplitude: Float = 0f,
    ) {
        if (sensitiveAppActive || SensitiveAppPolicy.sensitiveForegroundApp) return
        presentation = OverlayPresentation(
            message = message,
            dismissAfterMillis = dismissAfterMillis,
            preview = preview,
            pendingText = pendingText,
            faceMode = faceMode,
            transcription = transcription,
            amplitude = amplitude.coerceIn(0f, 1f),
        )
        val composeView = view ?: createView().also { view = it }
        if (!attached) {
            if (!attach(composeView)) return
            attached = true
            overlayAttachedCount.incrementAndGet()
        } else {
            val updatedParams = layoutParams(attachedWindowType).also {
                if (menuExpanded) updateExpandedMenuPosition(it)
                bubbleParams = it
            }
            val updateFailure = runCatching { windowManager.updateViewLayout(composeView, updatedParams) }.exceptionOrNull()
            if (updateFailure != null) {
                Log.e(TAG, "Could not update the assistant overlay window.", updateFailure)
                dismiss()
                return
            }
        }
        if (visibilityMode == OverlayVisibilityMode.ON_DEMAND) {
            handler.removeCallbacks(dismissRunnable)
            if (dismissAfterMillis > 0L) handler.postDelayed(dismissRunnable, dismissAfterMillis)
            else handler.postDelayed(dismissRunnable, 3_000L)
        } else {
            wakeBubble()
        }
    }

    fun setSensitiveAppActive(sensitive: Boolean) {
        if (sensitiveAppActive == sensitive) return
        sensitiveAppActive = sensitive
        if (sensitive) {
            resumeAfterSensitiveApp = attached
            hideOverlay()
            return
        }

        if (!resumeAfterSensitiveApp) return
        resumeAfterSensitiveApp = false
        wakeBubble()
        if (visibilityMode == OverlayVisibilityMode.ON_DEMAND) {
            handler.postDelayed(dismissRunnable, 3_000L)
        }
    }

    fun dismiss() {
        handler.removeCallbacks(dismissRunnable)
        handler.removeCallbacks(inactivitySleepRunnable)
        val current = view
        if (attached && current != null) {
            runCatching { windowManager.removeView(current) }
                .onFailure { Log.e(TAG, "Could not remove the assistant overlay window.", it) }
            attached = false
            overlayAttachedCount.updateAndGet { (it - 1).coerceAtLeast(0) }
            attachedWindowType = null
        }
        owner?.destroy()
        owner = null
        view = null
        bubbleParams = null
        menuExpanded = false
        menuAbove = false
        menuOffsetXPx = 0
        coinOffsetXPx = 0
        expandedWindowWidthPx = dp(60)
    }

    fun destroy() {
        handler.removeCallbacksAndMessages(null)
        bubbleScope.cancel()
        runCatching { service.unregisterReceiver(screenOffReceiver) }
            .onFailure { Log.w(TAG, "Screen-off broadcast receiver could not be unregistered.", it) }
        dismiss()
    }

    fun updateSignal(transcription: String?, amplitude: Float) {
        if (!attached) return
        presentation = presentation.copy(
            transcription = transcription ?: presentation.transcription,
            amplitude = amplitude.coerceIn(0f, 1f),
        )
    }

    private fun createView(): ComposeView {
        val lifecycleOwner = OverlayLifecycleOwner().also { owner = it }
        return ComposeView(service).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            setViewTreeLifecycleOwner(lifecycleOwner)
            setViewTreeSavedStateRegistryOwner(lifecycleOwner)
            setViewTreeViewModelStoreOwner(lifecycleOwner)
            setContent {
                val currentImeBottom = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)
                LaunchedEffect(currentImeBottom) {
                    imeInsetPx = currentImeBottom
                    if (imeInsetPx > dp(100) && lastBubbleYBeforeIme == bubbleY) {
                        lastBubbleYBeforeIme = bubbleY
                        bubbleY = (bubbleY - imeInsetPx).coerceAtLeast(dp(12))
                    } else if (imeInsetPx <= dp(100) && lastBubbleYBeforeIme != bubbleY) {
                        bubbleY = lastBubbleYBeforeIme
                        lastBubbleYBeforeIme = bubbleY
                    }
                    bubbleParams?.let { params ->
                        if (menuExpanded) updateExpandedMenuPosition(params) else params.y = bubbleY
                        runCatching { windowManager.updateViewLayout(this@apply, params) }
                            .onFailure { Log.w(TAG, "Overlay position could not follow the keyboard.", it) }
                    }
                }
                val current = presentation
                val caption = when {
                    !current.transcription.isNullOrBlank() -> current.transcription
                    current.faceMode == BotFaceMode.Speaking -> current.message
                    else -> null
                }
                val bubbleState = when (current.faceMode) {
                    BotFaceMode.Listening -> com.zero.assistant.BotOverlayState.LISTENING
                    BotFaceMode.Thinking -> com.zero.assistant.BotOverlayState.THINKING
                    BotFaceMode.Speaking -> com.zero.assistant.BotOverlayState.SPEAKING
                    BotFaceMode.Success -> com.zero.assistant.BotOverlayState.OFFLINE_ACTION_SUCCESS
                    BotFaceMode.ActingOnScreen -> com.zero.assistant.BotOverlayState.THINKING
                    BotFaceMode.Sad -> com.zero.assistant.BotOverlayState.SAD
                    BotFaceMode.Idle -> com.zero.assistant.BotOverlayState.IDLE
                }
                androidx.compose.foundation.layout.Box(
                    Modifier.pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = {
                                dragging = true
                                dismissTargetVisible = true
                            },
                            onDrag = { _, dragAmount ->
                                bubbleParams?.let { params ->
                                    val bubbleSize = dp(60)
                                    val screenWidth = service.resources.displayMetrics.widthPixels
                                    val screenHeight = service.resources.displayMetrics.heightPixels
                                    bubbleX = (bubbleX + dragAmount.x).toInt().coerceIn(-bubbleSize, screenWidth)
                                    bubbleY = (bubbleY + dragAmount.y).toInt().coerceIn(-bubbleSize, screenHeight)
                                    if (menuExpanded) {
                                        updateExpandedMenuPosition(params)
                                    } else {
                                        params.x = bubbleX
                                        params.y = bubbleY
                                    }
                                    val targetY = screenHeight - dp(80)
                                    val targetX = screenWidth / 2f
                                    val nearDismiss = BotBubbleDragPolicy.isInDismissZone(
                                        bubbleX.toFloat(),
                                        bubbleY.toFloat(),
                                        bubbleSize.toFloat(),
                                        targetX,
                                        targetY.toFloat(),
                                        dp(48).toFloat(),
                                    )
                                    val wasNearDismiss = dragNearDismiss
                                    dragNearDismiss = nearDismiss
                                    if (dragNearDismiss && !wasNearDismiss) {
                                        view?.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                    }
                                    runCatching { windowManager.updateViewLayout(this@apply, params) }
                                        .onFailure { Log.w(TAG, "Overlay could not follow the drag position.", it) }
                                }
                            },
                            onDragEnd = {
                                dragging = false
                                dismissTargetVisible = false
                                if (dragNearDismiss) {
                                    dragNearDismiss = false
                                    dismiss()
                                } else if (BotBubbleDragPolicy.isMoreThanHalfOffScreen(
                                        bubbleX,
                                        bubbleY,
                                        dp(60),
                                        service.resources.displayMetrics.widthPixels,
                                        service.resources.displayMetrics.heightPixels,
                                    )
                                ) {
                                    dismiss()
                                } else saveBubblePosition()
                            },
                            onDragCancel = {
                                dragging = false
                                dismissTargetVisible = false
                                dragNearDismiss = false
                                saveBubblePosition()
                            },
                        )
                    },
                ) {
                    androidx.compose.foundation.layout.Box {
                        DismissTargetOverlay(dismissTargetVisible, dragNearDismiss)
                    }
                    BotBubbleOverlay(
                        state = bubbleState,
                        amplitude = current.amplitude,
                        caption = caption,
                        reduceMotion = service.getSharedPreferences("zero_accessibility", Context.MODE_PRIVATE)
                            .getBoolean("reduced_motion", false),
                        onDoubleTap = {},
                        onLongPressAction = { action ->
                            when (action) {
                                com.zero.assistant.RadialBubbleAction.READ_SCREEN -> {
                                    when (val result = com.zero.assistant.data.IntentActionExecutor(service).execute(
                                        com.zero.assistant.core.AssistantIntent.SummarizeScreen(),
                                    )) {
                                        is com.zero.assistant.data.IntentActionResult.Completed ->
                                            WakeWordSettings.updateAssistantPanel(service, result.message)
                                        is com.zero.assistant.data.IntentActionResult.NeedsUserAction ->
                                            WakeWordSettings.updateAssistantPanel(
                                                service,
                                                result.message,
                                                faceMode = com.zero.assistant.BotFaceMode.Idle.name,
                                            )
                                        is com.zero.assistant.data.IntentActionResult.ScreenRequestStarted -> Unit
                                    }
                                }
                                com.zero.assistant.RadialBubbleAction.TRANSLATE_SCREEN -> {
                                    com.zero.assistant.data.IntentActionExecutor(service).execute(
                                        com.zero.assistant.core.AssistantIntent.SummarizeScreen("English"),
                                    )
                                }
                                com.zero.assistant.RadialBubbleAction.VOICE_LISTEN -> {
                                    com.zero.assistant.data.ForegroundServiceGuard.startMicrophone(
                                        service,
                                        android.content.Intent(service, com.zero.assistant.wakeword.ZeroWakeWordService::class.java)
                                            .setAction(WakeWordSettings.ACTION_ONE_SHOT_COMMAND),
                                    ).onFailure {
                                        WakeWordSettings.updateAssistantPanel(service, it.message ?: "ZERO could not start voice input.")
                                    }
                                }
                                com.zero.assistant.RadialBubbleAction.VIP_ALERTS -> {
                                    WakeWordSettings.updateAssistantPanel(service, "Important VIP alerts are available in ZERO.")
                                }
                                com.zero.assistant.RadialBubbleAction.CLOSE -> dismiss()
                            }
                        },
                        menuAbove = menuAbove,
                        menuOffsetXPx = menuOffsetXPx,
                        coinOffsetXPx = coinOffsetXPx,
                        expandedWindowWidthPx = expandedWindowWidthPx,
                        onMenuExpandedChange = ::setMenuExpanded,
                        sensitiveAppForeground = sensitiveAppActive,
                    )
                }
            }
        }
    }

    private fun attach(composeView: ComposeView): Boolean {
        val parameters = layoutParams().also { bubbleParams = it }
        val overlayPermissionGranted = runCatching { Settings.canDrawOverlays(service) }
            .onFailure { Log.w(TAG, "Overlay permission could not be checked.", it) }
            .getOrDefault(false)
        if (parameters.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY && !overlayPermissionGranted) {
            parameters.type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }
        val firstAttempt = runCatching { windowManager.addView(composeView, parameters) }
        if (firstAttempt.isSuccess) {
            attachedWindowType = parameters.type
            return true
        }
        Log.w(TAG, "Could not attach the assistant overlay using window type ${parameters.type}.", firstAttempt.exceptionOrNull())
        if (parameters.type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) {
            parameters.type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            val fallbackAttempt = runCatching { windowManager.addView(composeView, parameters) }
            if (fallbackAttempt.isSuccess) {
                attachedWindowType = parameters.type
                return true
            }
            Log.e(TAG, "Could not attach the assistant accessibility overlay.", fallbackAttempt.exceptionOrNull())
        }
        owner?.destroy()
        owner = null
        view = null
        return false
    }

    private fun layoutParams(windowType: Int? = null): WindowManager.LayoutParams {
        val overlayType = windowType ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Settings.canDrawOverlays(service)) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        }
        val showOnLockscreen = service.getSharedPreferences("zero_lockscreen", android.content.Context.MODE_PRIVATE)
            .getBoolean("show_bot", false)
        val lockscreenFlags = if (isDeviceLocked() && showOnLockscreen) {
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        } else 0
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or lockscreenFlags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bubbleX
            y = bubbleY
        }
    }

    private fun isDeviceLocked(): Boolean =
        service.getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true

    private fun onPanelAction(action: String) {
        when (action) {
            "pause music" -> WakeWordSettings.requestOnScreenAction(service, action)
            "tap-help" -> show("Say “tap [button]” to choose a visible control.", 6_000L, faceMode = BotFaceMode.ActingOnScreen)
            "type-help" -> show("Say “type [text]” to enter text into the focused field.", 6_000L, faceMode = BotFaceMode.ActingOnScreen)
            "confirm-type", "cancel-type" -> WakeWordSettings.requestOnScreenAction(service, action)
            "barge-in" -> WakeWordSettings.requestBargeIn(service)
        }
    }

    private fun saveBubblePosition() {
        if (bubbleParams == null && bubbleParamsForCurrentView() == null) return
        val screenWidth = service.resources.displayMetrics.widthPixels
        val screenHeight = service.resources.displayMetrics.heightPixels
        bubbleScope.launch {
            positionStore.save(
                bubbleX.toFloat() / screenWidth.toFloat(),
                bubbleY.toFloat() / screenHeight.toFloat(),
            )
        }
    }

    private fun bubbleParamsForCurrentView(): WindowManager.LayoutParams? {
        bubbleParams = bubbleParams ?: view?.let { composeView ->
            val params = layoutParams(attachedWindowType)
            params.x = bubbleX
            params.y = bubbleY
            bubbleParams = params
            params
        }
        return bubbleParams
    }

    private fun setMenuExpanded(expanded: Boolean) {
        if (menuExpanded == expanded) return
        menuExpanded = expanded
        val composeView = view ?: return
        val params = bubbleParamsForCurrentView() ?: return
        if (expanded) {
            updateExpandedMenuPosition(params)
        } else {
            menuAbove = false
            menuOffsetXPx = 0
            coinOffsetXPx = 0
            expandedWindowWidthPx = dp(60)
            params.x = bubbleX
            params.y = bubbleY
        }
        runCatching { windowManager.updateViewLayout(composeView, params) }
            .onFailure {
                Log.e(TAG, "Could not reposition the assistant overlay menu.", it)
                dismiss()
            }
    }

    private fun updateExpandedMenuPosition(params: WindowManager.LayoutParams) {
        val metrics = service.resources.displayMetrics
        val position = BotBubbleMenuPositioning.calculate(
            bubbleX = bubbleX,
            bubbleY = bubbleY,
            bubbleSize = dp(60),
            menuWidth = dp(BotBubbleMenuMetrics.WIDTH_DP),
            menuHeight = dp(BotBubbleMenuMetrics.HEIGHT_DP),
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            padding = dp(12),
        )
        bubbleX = position.coinX
        bubbleY = position.coinY
        params.x = position.windowX
        params.y = position.windowY
        expandedWindowWidthPx = position.windowWidth
        menuOffsetXPx = position.menuOffsetX
        coinOffsetXPx = position.coinOffsetX
        menuAbove = position.menuAbove
    }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()

    internal companion object {
        private val overlayAttachedCount = java.util.concurrent.atomic.AtomicInteger(0)
        fun isAnyOverlayAttached(): Boolean = overlayAttachedCount.get() > 0

        const val TAG = "ZERO-Overlay"
    }
}

private data class OverlayPresentation(
    val message: String = "ZERO is listening.",
    val dismissAfterMillis: Long = 0L,
    val preview: Boolean = false,
    val pendingText: String? = null,
    val faceMode: BotFaceMode = BotFaceMode.Listening,
    val transcription: String? = null,
    val amplitude: Float = 0f,
)

/* OverlayPanel removed: coin-sized bot bubble is the only overlay UI. */
/*
@Composable
private fun OverlayPanel(
    message: String,
    faceMode: BotFaceMode,
    style: OverlayDesignStyle,
    locked: Boolean,
    reduceMotion: Boolean,
    preview: Boolean,
    pendingText: String?,
    transcription: String?,
    amplitude: Float,
    onAction: (String) -> Unit,
    onFaceTap: () -> Unit,
    onDismiss: () -> Unit,
) {
    val rightEdge = style == OverlayDesignStyle.RightEdge
    Box(
        Modifier.fillMaxSize(),
        contentAlignment = if (rightEdge) Alignment.CenterEnd else Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = true,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(start = 25.dp).pointerInput(onDismiss) {
                var downDistance = 0f
                detectVerticalDragGestures(
                    onVerticalDrag = { _, dragAmount -> downDistance += dragAmount },
                    onDragEnd = { if (downDistance > 64f) onDismiss() },
                )
            },
            shape = OverlayBridgeShape(),
            color = Color(0xF2090A0F),
            shadowElevation = 14.dp,
            border = androidx.compose.foundation.BorderStroke(
                1.dp,
                androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(Color(0xFF22D3EE).copy(alpha = 0.62f), Color(0xFFF43F9E).copy(alpha = 0.48f)),
                ),
            ),
        ) {
            Column(
                Modifier.fillMaxSize().padding(start = 34.dp, end = 8.dp, top = 7.dp, bottom = 5.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (!locked) {
                    val overlayState = when (faceMode) {
                        BotFaceMode.Listening -> com.zero.assistant.BotOverlayState.LISTENING
                        BotFaceMode.Thinking -> com.zero.assistant.BotOverlayState.THINKING
                        BotFaceMode.Speaking -> com.zero.assistant.BotOverlayState.SPEAKING
                        BotFaceMode.Success -> com.zero.assistant.BotOverlayState.OFFLINE_ACTION_SUCCESS
                        BotFaceMode.ActingOnScreen -> com.zero.assistant.BotOverlayState.THINKING
                        BotFaceMode.Idle -> com.zero.assistant.BotOverlayState.IDLE
                    }
                }
                if (locked) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Unlock to review or use screen actions.",
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                        )
                        TextButton(onClick = onDismiss, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                            Text("×", maxLines = 1, softWrap = false, fontSize = 19.sp)
                        }
                    }
                } else if (pendingText != null) {
                    Text(
                        message,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        pendingText,
                        color = Color(0xFFB8C2D8),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 12.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { onAction("confirm-type") }) {
                            Text("Insert", maxLines = 1, softWrap = false)
                        }
                        TextButton(onClick = { onAction("cancel-type") }) {
                            Text("Cancel", maxLines = 1, softWrap = false)
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            message,
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (!locked) OverlayWaveform(amplitude, reduceMotion)
                        if (!locked) {
                            TextButton(onClick = { onAction("pause music") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Text("▶/Ⅱ", maxLines = 1, softWrap = false, fontSize = 11.sp)
                            }
                            TextButton(onClick = { onAction("tap-help") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Text("TAP", maxLines = 1, softWrap = false, fontSize = 10.sp)
                            }
                            TextButton(onClick = { onAction("type-help") }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                Text("TYPE", maxLines = 1, softWrap = false, fontSize = 10.sp)
                            }
                        }
                        TextButton(onClick = onDismiss, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                            Text("×", maxLines = 1, softWrap = false, fontSize = 19.sp)
                        }
                    }
                    if (!transcription.isNullOrBlank()) {
                        Text(
                            transcription,
                            color = Color(0xFFB8C2D8),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 11.sp,
                        )
                    }
                    if (preview) {
                        Text("Preview overlay", color = Color(0xFF22D3EE), fontSize = 10.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun OverlayWaveform(amplitude: Float, reduceMotion: Boolean) {
    val transition = rememberInfiniteTransition(label = "overlay-waveform")
    val phase by transition.animateFloat(
        initialValue = if (reduceMotion) 0.5f else 0f,
        targetValue = if (reduceMotion) 0.5f else 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse),
        label = "waveform-phase",
    )
    Canvas(Modifier.size(width = 22.dp, height = 16.dp).padding(horizontal = 3.dp)) {
        val barWidth = size.width / 7f
        for (index in 0 until 5) {
            val wave = if (reduceMotion) 0.5f else (phase + index * 0.21f) % 1f
            val barHeight = size.height * (0.12f + amplitude.coerceIn(0f, 1f) * (0.38f + wave * 0.5f))
            val x = index * barWidth * 1.5f + barWidth / 2f
            drawLine(
                color = if (index % 2 == 0) Color(0xFF22D3EE) else Color(0xFFF43F9E),
                start = Offset(x, (size.height - barHeight) / 2f),
                end = Offset(x, (size.height + barHeight) / 2f),
                strokeWidth = barWidth,
                cap = StrokeCap.Round,
            )
        }
    }
}

*/

private class OverlayLifecycleOwner :
    LifecycleOwner,
    SavedStateRegistryOwner,
    ViewModelStoreOwner {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    init {
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun destroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        viewModelStore.clear()
    }
}
