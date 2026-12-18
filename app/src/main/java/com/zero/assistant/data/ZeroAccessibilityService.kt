package com.zero.assistant.data

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.zero.assistant.FloatingBotOverlayService
import com.zero.assistant.core.OnScreenAction
import com.zero.assistant.core.OnScreenActionParser
import com.zero.assistant.BotFaceMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

open class ZeroAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val appFocusGuard by lazy { AppFocusGuardManager(applicationContext) }
    private val screenAiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screenAiRunning = AtomicBoolean(false)
    private lateinit var edgePanel: AssistantOverlayService
    private var sensitiveAppActive = false
    private var floatingOverlayWasVisibleBeforeSensitive = false
    private var pendingSensitiveText: String? = null
    private var pendingSensitivePackage: String? = null
    private var pendingSensitiveFieldId: String? = null
    private var screenReaderTts: TextToSpeech? = null
    private var screenReaderReady = false
    private var screenAiJob: Job? = null
    private var activeScreenAiRequestId: String? = null
    private var screenAiPendingUtterances = 0
    private var screenAiStreamFinished = false
    private var lastUnlockedPackage = ""
    private var trackedFocusPackage: String? = null
    private var lastFocusBlockPackage = ""
    private var lastFocusBlockElapsed = 0L
    private val focusTimerRunnable = object : Runnable {
        override fun run() {
            val packageName = trackedFocusPackage ?: return
            val remaining = appFocusGuard.remainingActiveTimer() ?: return
            if (remaining <= 0L || appFocusGuard.blockingReason(packageName) != null) {
                enforceFocusGuard(packageName, "timer")
            } else {
                mainHandler.postDelayed(this, remaining)
            }
        }
    }
    private val assistantPanelReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!::edgePanel.isInitialized) return
            val receivedIntent = intent ?: return
            if (receivedIntent.action == WakeWordSettings.ACTION_ON_SCREEN_ACTION) {
                handleOnScreenAction(receivedIntent.getStringExtra(WakeWordSettings.EXTRA_ON_SCREEN_ACTION).orEmpty())
                return
            }
            if (receivedIntent.action == WakeWordSettings.ACTION_BARGE_IN) {
                if (screenAiRunning.get()) {
                    screenReaderTts?.stop()
                    activeScreenAiRequestId = null
                    screenAiPendingUtterances = 0
                    screenAiStreamFinished = false
                    screenAiRunning.set(false)
                    screenAiJob?.cancel()
                }
                return
            }
            if (receivedIntent.getBooleanExtra(WakeWordSettings.EXTRA_PANEL_SIGNAL_ONLY, false)) {
                edgePanel.updateSignal(
                    transcription = receivedIntent.getStringExtra(WakeWordSettings.EXTRA_PANEL_TRANSCRIPTION),
                    amplitude = receivedIntent.getFloatExtra(WakeWordSettings.EXTRA_PANEL_AMPLITUDE, 0f),
                )
                return
            }
            val enabled = getSharedPreferences("zero_accessibility", Context.MODE_PRIVATE)
                .getBoolean("assistant_edge_panel", false)
            val preview = receivedIntent.getBooleanExtra(WakeWordSettings.EXTRA_PANEL_PREVIEW, false)
            if ((!enabled && !preview) || receivedIntent.getBooleanExtra(WakeWordSettings.EXTRA_PANEL_DISMISS, false)) {
                edgePanel.dismiss()
            } else {
                edgePanel.show(
                    receivedIntent.getStringExtra(WakeWordSettings.EXTRA_PANEL_MESSAGE).orEmpty(),
                    receivedIntent.getLongExtra(WakeWordSettings.EXTRA_PANEL_DISMISS_AFTER_MS, 0L),
                    preview = preview,
                    pendingText = receivedIntent.getStringExtra(WakeWordSettings.EXTRA_PANEL_PENDING_TEXT),
                    transcription = receivedIntent.getStringExtra(WakeWordSettings.EXTRA_PANEL_TRANSCRIPTION),
                    amplitude = receivedIntent.getFloatExtra(WakeWordSettings.EXTRA_PANEL_AMPLITUDE, 0f),
                    faceMode = receivedIntent.getStringExtra(WakeWordSettings.EXTRA_PANEL_FACE_MODE)
                        ?.let { runCatching { BotFaceMode.valueOf(it) }.getOrNull() }
                        ?: BotFaceMode.Listening,
                )
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        screenReaderTts = TextToSpeech(applicationContext) { status ->
            val engine = screenReaderTts ?: return@TextToSpeech
            val voice = engine.voices.orEmpty()
                .filterNot { it.isNetworkConnectionRequired }
                .firstOrNull { it.locale.language == Locale.getDefault().language }
                ?: engine.voices.orEmpty().firstOrNull { !it.isNetworkConnectionRequired }
            screenReaderReady = status == TextToSpeech.SUCCESS &&
                voice != null && runCatching { engine.voice = voice }.isSuccess
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId?.startsWith(SCREEN_AI_UTTERANCE_PREFIX) == true) {
                        mainHandler.post(::screenAiUtteranceCompleted)
                    }
                }
                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String?) {
                    if (utteranceId?.startsWith(SCREEN_AI_UTTERANCE_PREFIX) == true) {
                        mainHandler.post(::screenAiUtteranceCompleted)
                    }
                }
            })
        }
        edgePanel = AssistantOverlayService(this)
        ContextCompat.registerReceiver(
            this,
            assistantPanelReceiver,
            IntentFilter().apply {
                addAction(WakeWordSettings.ACTION_ASSISTANT_PANEL)
                addAction(WakeWordSettings.ACTION_ON_SCREEN_ACTION)
                addAction(WakeWordSettings.ACTION_BARGE_IN)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = WeakReference(this)
        val info = serviceInfo ?: AccessibilityServiceInfo()
        info.flags = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        serviceInfo = info
        rootInActiveWindow?.let { root ->
            try {
                val packageName = root.packageName?.toString().orEmpty()
                updateSensitiveAppState(packageName)
                if (!sensitiveAppActive) handleFocusGuard(packageName)
            } finally {
                root.recycle()
            }
        }
    }

    internal fun captureActiveScreenSnapshot(): ScreenSnapshot? {
        if (SensitiveAppPolicy.sensitiveForegroundApp) {
            throw IllegalStateException("Screen reading is paused in payment, bank, UPI, and wallet apps.")
        }
        if (!isScreenContextEnabled()) {
            throw IllegalStateException("Enable Assistant Edge Panel & Screen Actions before using screen context.")
        }
        if (getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) {
            throw IllegalStateException("Unlock your phone before using screen actions.")
        }

        val root = rootInActiveWindow ?: return null
        val packageName = root.packageName?.toString().orEmpty()
        if (SensitiveAppPolicy.isSensitivePackage(packageName)) {
            root.recycle()
            updateSensitiveAppState(packageName)
            throw IllegalStateException("Screen reading is paused in payment, bank, UPI, and wallet apps.")
        }
        val lockText = buildString {
            root.findAccessibilityNodeInfosByText("Enter PIN").forEach { append(it.text); it.recycle() }
            root.findAccessibilityNodeInfosByText("App lock").forEach { append(it.text); it.recycle() }
            root.findAccessibilityNodeInfosByText("Verify fingerprint").forEach { append(it.text); it.recycle() }
        }.lowercase(Locale.ROOT)
        val appLockPackage = packageName in setOf(
            "com.miui.securitycenter",
            "com.coloros.safecenter",
            "com.oplus.safecenter",
            "com.samsung.android.applock",
            "com.vivo.permissionmanager",
            "com.android.systemui",
        )
        if (appLockPackage || lockText.contains("enter pin") || lockText.contains("app lock") ||
            lockText.contains("verify fingerprint")
        ) {
            root.recycle()
            throw AppLockPendingException(lastUnlockedPackage)
        }
        lastUnlockedPackage = packageName
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val focusedFieldId = try {
            focused?.takeIf { it.isVisibleToUser && it.isEditable && !it.isPassword }?.viewIdResourceName
        } finally {
            focused?.recycle()
        }
        val text = StringBuilder()
        val seen = LinkedHashSet<String>()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        var visited = 0
        try {
            while (pending.isNotEmpty() && text.length < MAX_CONTEXT_CHARS && visited < MAX_CONTEXT_NODES) {
                val node = pending.removeFirst()
                visited++
                try {
                    if (!node.isVisibleToUser || node.isPassword) continue
                    sequenceOf(node.text, node.contentDescription)
                        .mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                        .filter(seen::add)
                        .forEach { value ->
                            if (text.isNotEmpty()) text.append('\n')
                            text.append(value.take(MAX_CONTEXT_CHARS - text.length))
                        }
                    for (index in 0 until node.childCount) {
                        node.getChild(index)?.let(pending::addLast)
                    }
                } finally {
                    node.recycle()
                }
            }
        } finally {
            pending.forEach { it.recycle() }
        }
        val screenText = text.toString().trim()
        return screenText.takeIf(String::isNotBlank)?.let {
            ScreenSnapshot(it, packageName, focusedFieldId)
        }
    }

    internal fun hasActiveWindow(): Boolean {
        if (SensitiveAppPolicy.sensitiveForegroundApp || !isScreenContextEnabled()) return false
        val root = rootInActiveWindow ?: return false
        root.recycle()
        return true
    }

    internal fun insertDraftIntoActiveField(
        text: String,
        expectedPackageName: String,
        expectedFieldId: String?,
    ): String {
        if (SensitiveAppPolicy.sensitiveForegroundApp ||
            SensitiveAppPolicy.isSensitivePackage(expectedPackageName)
        ) {
            return "Text entry is disabled in payment, bank, UPI, and wallet apps."
        }
        if (!isScreenContextEnabled()) {
            return "Enable Assistant Edge Panel & Screen Actions before using screen context."
        }
        if (getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) {
            return "Unlock your phone before inserting the reply."
        }
        val root = rootInActiveWindow ?: return "The active screen is no longer available; the reply was not inserted."
        val activePackageName = root.packageName?.toString().orEmpty()
        if (SensitiveAppPolicy.isSensitivePackage(activePackageName)) {
            root.recycle()
            updateSensitiveAppState(activePackageName)
            return "Text entry is disabled in payment, bank, UPI, and wallet apps."
        }
        if (activePackageName != expectedPackageName) {
            root.recycle()
            return "The active app changed; the reply was not inserted."
        }
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (field == null || !field.isEditable || field.isPassword ||
            (expectedFieldId != null && field.viewIdResourceName != expectedFieldId)
        ) {
            field?.recycle()
            root.recycle()
            return "The active text field changed or is protected; the reply was not inserted."
        }
        val succeeded = field.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
        )
        field.recycle()
        root.recycle()
        val message = if (succeeded) {
            "The reply was inserted in the active text field. It was not sent."
        } else {
            "The active text field rejected the reply."
        }
        return message
    }

    private fun startScreenAiRequest(request: ScreenAiRequest) {
        if (SensitiveAppPolicy.sensitiveForegroundApp ||
            SensitiveAppPolicy.isSensitivePackage(request.packageName) ||
            !isScreenContextEnabled()
        ) {
            request.close()
            screenAiRunning.set(false)
            sendBroadcast(Intent(WakeWordSettings.ACTION_SCREEN_AI_FINISHED).setPackage(packageName))
            return
        }
        activeScreenAiRequestId = request.id
        screenAiPendingUtterances = 0
        screenAiStreamFinished = false
        WakeWordSettings.updateAssistantPanel(
            this,
            "Reading the screen…",
            faceMode = BotFaceMode.Thinking.name,
        )
        WakeWordSettings.notifyScreenAiStarted(this)
        screenAiJob = screenAiScope.launch {
            try {
                val gemini = GeminiRouterRepository(applicationContext)
                check(gemini.isEnabled() && gemini.apiKeyIds().isNotEmpty()) {
                    "Enable Gemini and add an API key in ZERO settings to use screen AI."
                }
                val response = gemini.streamScreenAnswer(request.prompt()) { sentence ->
                    withContext(Dispatchers.Main.immediate) {
                        WakeWordSettings.updateAssistantPanel(
                            this@ZeroAccessibilityService,
                            sentence,
                            faceMode = BotFaceMode.Speaking.name,
                        )
                        queueScreenAiSpeech(request.id, sentence)
                    }
                }
                if (request.task == ScreenAiTask.DRAFT_REPLY) {
                    val insertionMessage = ScreenContextReader().insertDraft(
                        text = response,
                        packageName = request.packageName,
                        focusedFieldId = request.focusedFieldId,
                    )
                    withContext(Dispatchers.Main.immediate) {
                        WakeWordSettings.updateAssistantPanel(
                            this@ZeroAccessibilityService,
                            insertionMessage,
                            faceMode = if (insertionMessage.startsWith("The reply was inserted")) {
                                BotFaceMode.Success.name
                            } else {
                                BotFaceMode.Idle.name
                            },
                        )
                    }
                } else {
                    withContext(Dispatchers.Main.immediate) {
                        WakeWordSettings.updateAssistantPanel(
                            this@ZeroAccessibilityService,
                            response,
                            faceMode = if (screenAiPendingUtterances > 0) BotFaceMode.Speaking.name else BotFaceMode.Success.name,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val message = "I couldn't use Gemini for this screen request: ${failure.message ?: "request failed"}"
                withContext(Dispatchers.Main.immediate) {
                    WakeWordSettings.updateAssistantPanel(
                        this@ZeroAccessibilityService,
                        message,
                        faceMode = BotFaceMode.Idle.name,
                    )
                    queueScreenAiSpeech(request.id, message)
                }
            } finally {
                request.close()
                withContext(NonCancellable + Dispatchers.Main.immediate) {
                    screenAiStreamFinished = true
                    screenAiJob = null
                    finishScreenAiIfReady()
                }
            }
        }
    }

    private fun queueScreenAiSpeech(requestId: String, text: String) {
        if (!screenReaderReady || text.isBlank() || requestId != activeScreenAiRequestId) return
        val utteranceId = "$SCREEN_AI_UTTERANCE_PREFIX$requestId-${screenAiPendingUtterances}"
        screenAiPendingUtterances++
        val result = screenReaderTts?.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            screenAiPendingUtterances--
        }
    }

    private fun screenAiUtteranceCompleted() {
        screenAiPendingUtterances = (screenAiPendingUtterances - 1).coerceAtLeast(0)
        finishScreenAiIfReady()
    }

    private fun finishScreenAiIfReady() {
        if (!screenAiStreamFinished || screenAiPendingUtterances > 0) return
        if (activeScreenAiRequestId == null) return
        activeScreenAiRequestId = null
        screenAiRunning.set(false)
        sendBroadcast(
            Intent(WakeWordSettings.ACTION_SCREEN_AI_FINISHED).setPackage(packageName),
        )
    }

    private fun handleOnScreenAction(commandText: String) {
        if (!getSharedPreferences("zero_accessibility", Context.MODE_PRIVATE)
                .getBoolean("assistant_edge_panel", false)
        ) {
            WakeWordSettings.updateAssistantPanel(
                this,
                "Enable Assistant Edge Panel & Screen Actions to use screen actions.",
                6_000L,
            )
            return
        }
        if (getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true) {
            pendingSensitiveText = null
            pendingSensitivePackage = null
            pendingSensitiveFieldId = null
            WakeWordSettings.updateAssistantPanel(this, "Unlock to use screen actions.", 6_000L)
            return
        }
        when (commandText) {
            "confirm-type" -> confirmSensitiveType()
            "cancel-type" -> {
                pendingSensitiveText = null
                pendingSensitivePackage = null
                pendingSensitiveFieldId = null
                WakeWordSettings.updateAssistantPanel(this, "Text entry cancelled.", 4_000L, faceMode = BotFaceMode.Idle.name)
            }
            else -> when (val action = OnScreenActionParser.parse(commandText)) {
                null -> WakeWordSettings.updateAssistantPanel(this, "I couldn't match that screen command.", 5_000L)
                is OnScreenAction.TypeText -> typeIntoFocusedField(action.text)
                else -> executeScreenAction(action)
            }
        }
    }

    private fun executeScreenAction(action: OnScreenAction) {
        val root = rootInActiveWindow
        val message = when (action) {
            is OnScreenAction.Click -> {
                val match = findMatchingNode(root, action.label)
                val clickable = match?.let(::findClickableAncestor)
                if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
                    "Tapped ${action.label}."
                } else {
                    "I couldn't tap a visible “${action.label}” control."
                }
            }
            OnScreenAction.ScrollForward, OnScreenAction.ScrollBackward -> {
                val scrollable = findScrollableNode(root)
                val direction = if (action == OnScreenAction.ScrollForward) {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                }
                if (scrollable?.performAction(direction) == true) "Scrolled." else "No scrollable area is available."
            }
            OnScreenAction.Back -> if (performGlobalAction(GLOBAL_ACTION_BACK)) "Went back." else "Back action was unavailable."
            OnScreenAction.Home -> if (performGlobalAction(GLOBAL_ACTION_HOME)) "Went to Home." else "Home action was unavailable."
            OnScreenAction.TakeScreenshot -> globalActionForApi28(
                GLOBAL_ACTION_TAKE_SCREENSHOT,
                "Screenshot captured.",
                "Screenshot action is not available on this Android version.",
            )
            OnScreenAction.LockScreen -> globalActionForApi28(
                GLOBAL_ACTION_LOCK_SCREEN,
                "Screen locked.",
                "Screen lock action is not available on this Android version.",
            )
            OnScreenAction.ShowNotifications -> globalActionForApi28(
                GLOBAL_ACTION_NOTIFICATIONS,
                "Notifications opened.",
                "Notification controls are not available on this Android version.",
            )
            OnScreenAction.PlayPause -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, "Toggled music.")
            OnScreenAction.NextTrack -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT, "Skipped to the next track.")
            OnScreenAction.PreviousTrack -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Returned to the previous track.")
            OnScreenAction.ReadScreen -> readActiveScreen(summarize = false)
            OnScreenAction.SummarizeScreen -> readActiveScreen(summarize = true)
            is OnScreenAction.TypeText -> return typeIntoFocusedField(action.text)
        }
        WakeWordSettings.updateAssistantPanel(
            this,
            message,
            6_000L,
            faceMode = when {
                message.startsWith("I couldn't") || message.startsWith("No ") || message.contains("unavailable") ->
                    BotFaceMode.Idle.name
                else -> BotFaceMode.Success.name
            },
        )
    }

    private fun readActiveScreen(summarize: Boolean): String {
        val snapshot = captureActiveScreenSnapshot()
        val visibleText = try {
            snapshot?.text().orEmpty().take(MAX_SCREEN_READING_CHARS)
        } finally {
            snapshot?.close()
        }
        if (visibleText.isBlank()) return "There is no readable text on the active screen."
        val spoken = if (summarize) visibleText.substringBeforeLast(". ", visibleText) else visibleText
        if (screenReaderReady) {
            screenReaderTts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "zero-screen-reader")
        }
        return if (screenReaderReady) {
            if (summarize) "Screen summary: $spoken" else "Reading screen: $spoken"
        } else {
            "Offline text-to-speech is unavailable. Visible text: $spoken"
        }
    }

    private fun typeIntoFocusedField(text: String) {
        val root = rootInActiveWindow
        if (root == null) {
            WakeWordSettings.updateAssistantPanel(this, "No focused text field is available.", 6_000L)
            return
        }
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditableNode(root)
        if (field == null || !field.isEditable) {
            WakeWordSettings.updateAssistantPanel(this, "No focused text field is available.", 6_000L)
            return
        }
        val packageName = root.packageName?.toString().orEmpty()
        if (packageName in SENSITIVE_MESSAGE_PACKAGES) {
            pendingSensitiveText = text
            pendingSensitivePackage = packageName
            pendingSensitiveFieldId = field.viewIdResourceName
            WakeWordSettings.updateAssistantPanel(
                this,
                "Review text before inserting it.",
                preview = true,
                faceMode = BotFaceMode.ActingOnScreen.name,
                pendingText = text,
            )
            return
        }
        val succeeded = field.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
        )
        WakeWordSettings.updateAssistantPanel(
            this,
            if (succeeded) "Text entered in the focused field." else "The focused field rejected text entry.",
            6_000L,
            faceMode = if (succeeded) BotFaceMode.Success.name else BotFaceMode.Idle.name,
        )
    }

    private fun confirmSensitiveType() {
        val text = pendingSensitiveText
        val expectedPackage = pendingSensitivePackage
        val expectedFieldId = pendingSensitiveFieldId
        pendingSensitiveText = null
        pendingSensitivePackage = null
        pendingSensitiveFieldId = null
        if (text == null || expectedPackage == null) {
            WakeWordSettings.updateAssistantPanel(this, "There is no text waiting for confirmation.", 5_000L)
            return
        }
        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != expectedPackage) {
            WakeWordSettings.updateAssistantPanel(this, "The active app changed. Text was not inserted.", 6_000L)
            return
        }
        val field = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findEditableNode(root)
        if (expectedFieldId != null && field?.viewIdResourceName != expectedFieldId) {
            WakeWordSettings.updateAssistantPanel(this, "The text field changed. Text was not inserted.", 6_000L)
            return
        }
        val succeeded = field != null && field.isEditable && !field.isPassword && field.performAction(
            AccessibilityNodeInfo.ACTION_SET_TEXT,
            Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) },
        )
        WakeWordSettings.updateAssistantPanel(
            this,
            if (succeeded) "Confirmed text was inserted. It was not sent." else "Text could not be inserted.",
            7_000L,
            faceMode = if (succeeded) BotFaceMode.Success.name else BotFaceMode.Idle.name,
        )
    }

    private fun findMatchingNode(root: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? =
        findNodes(root).firstOrNull { node ->
            node.isVisibleToUser && (
                node.text?.toString()?.trim()?.equals(label, ignoreCase = true) == true ||
                    node.contentDescription?.toString()?.trim()?.equals(label, ignoreCase = true) == true
                )
        }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        while (current != null) {
            if (current.isClickable) return current
            current = current.parent
        }
        return null
    }

    private fun findEditableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        findNodes(root).firstOrNull { it.isVisibleToUser && it.isEditable }

    private fun findScrollableNode(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
        findNodes(root).firstOrNull { it.isVisibleToUser && it.isScrollable }

    private fun findNodes(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        if (root == null) return emptyList()
        val result = mutableListOf<AccessibilityNodeInfo>()
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            val node = pending.removeFirst()
            result += node
            for (index in 0 until node.childCount) {
                node.getChild(index)?.let(pending::addLast)
            }
        }
        return result
    }

    private fun dispatchMediaKey(keyCode: Int, message: String): String {
        val audioManager = getSystemService(AudioManager::class.java)
            ?: return "Media controls are unavailable."
        val now = android.os.SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
        audioManager.dispatchMediaKeyEvent(down)
        audioManager.dispatchMediaKeyEvent(up)
        return message
    }

    private fun globalActionForApi28(action: Int, success: String, unavailable: String): String =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P && performGlobalAction(action)) success
        else unavailable

    private fun updateSensitiveAppState(packageName: String) {
        if (packageName.isBlank()) return
        val isSensitive = SensitiveAppPolicy.isSensitivePackage(packageName)
        if (sensitiveAppActive == isSensitive) {
            SensitiveAppPolicy.updateForegroundPackage(packageName)
            return
        }

        if (isSensitive) {
            floatingOverlayWasVisibleBeforeSensitive = FloatingBotOverlayService.isVisible(this)
            sensitiveAppActive = true
            SensitiveAppPolicy.updateForegroundPackage(packageName)
            FloatingBotOverlayService.hideForSensitiveApp(this)
            edgePanel.setSensitiveAppActive(true)
            screenReaderTts?.stop()
            pendingSensitiveText = null
            pendingSensitivePackage = null
            pendingSensitiveFieldId = null
            screenAiJob?.cancel()
            screenAiPendingUtterances = 0
            screenAiStreamFinished = true
            activeScreenAiRequestId?.let {
                screenAiRunning.set(false)
                activeScreenAiRequestId = null
                sendBroadcast(Intent(WakeWordSettings.ACTION_SCREEN_AI_FINISHED).setPackage(this.packageName))
            }
            WakeWordSettings.dismissAssistantPanel(this)
        } else {
            SensitiveAppPolicy.updateForegroundPackage(packageName)
            sensitiveAppActive = false
            edgePanel.setSensitiveAppActive(false)
            if (floatingOverlayWasVisibleBeforeSensitive) FloatingBotOverlayService.show(this)
            floatingOverlayWasVisibleBeforeSensitive = false
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val received = event ?: return
        if (received.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val packageName = received.packageName?.toString().orEmpty()
            if (packageName.isBlank()) return
            updateSensitiveAppState(packageName)
            if (!sensitiveAppActive) {
                if (handleFocusGuard(packageName)) return
                PendingScreenActionQueue.executeIfTarget(packageName)
            }
        }
    }

    internal fun refreshForegroundFocusGuard() {
        val root = rootInActiveWindow ?: return
        try {
            val packageName = root.packageName?.toString().orEmpty()
            if (packageName.isNotBlank() && !sensitiveAppActive) handleFocusGuard(packageName)
        } finally {
            root.recycle()
        }
    }

    private fun handleFocusGuard(packageName: String): Boolean {
        mainHandler.removeCallbacks(focusTimerRunnable)
        trackedFocusPackage = packageName
        val remaining = appFocusGuard.onForegroundPackage(packageName)
        val reason = appFocusGuard.blockingReason(packageName)
        if (reason != null) {
            enforceFocusGuard(packageName, reason)
            return true
        }
        if (remaining != null) {
            if (remaining <= 0L) {
                appFocusGuard.remainingActiveTimer()
                enforceFocusGuard(packageName, "timer")
                return true
            }
            mainHandler.postDelayed(focusTimerRunnable, remaining)
        }
        return false
    }

    private fun enforceFocusGuard(packageName: String, reason: String) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastFocusBlockPackage == packageName && now - lastFocusBlockElapsed < FOCUS_GUARD_FEEDBACK_THROTTLE_MS) return
        lastFocusBlockPackage = packageName
        lastFocusBlockElapsed = now
        FloatingBotOverlayService.show(this)
        FloatingBotOverlayService.updateExpression(this, BotFaceMode.ActingOnScreen.name)
        val spoken = if (reason == "timer") {
            "Time poora ho gaya hai, focus mode active hai."
        } else {
            "Study Focus Lock is active. Return to your study."
        }
        screenReaderTts?.speak(spoken, TextToSpeech.QUEUE_FLUSH, null, "zero-focus-guard")
        if (!performGlobalAction(GLOBAL_ACTION_HOME)) {
            android.util.Log.w("ZERO-FocusGuard", "Focus Guard could not return to Home from $packageName.")
        }
    }

    override fun onInterrupt() = Unit

    internal fun toggleAssistantOverlay() {
        if (!SensitiveAppPolicy.sensitiveForegroundApp) edgePanel.showOverlay()
    }

    internal fun isScreenContextEnabled(): Boolean =
        getSharedPreferences("zero_accessibility", Context.MODE_PRIVATE)
            .getBoolean("assistant_edge_panel", false)

    override fun onDestroy() {
        mainHandler.removeCallbacks(focusTimerRunnable)
        runCatching { unregisterReceiver(assistantPanelReceiver) }
            .onFailure { android.util.Log.w("ZERO-AccessibilityService", "Assistant broadcast receiver could not be unregistered.", it) }
        if (activeInstance() === this) activeService = null
        SensitiveAppPolicy.clearForegroundPackage()
        screenAiJob?.cancel()
        screenAiScope.cancel()
        activeScreenAiRequestId?.let {
            sendBroadcast(Intent(WakeWordSettings.ACTION_SCREEN_AI_FINISHED).setPackage(packageName))
        }
        activeScreenAiRequestId = null
        screenAiRunning.set(false)
        edgePanel.destroy()
        screenReaderTts?.stop()
        screenReaderTts?.shutdown()
        screenReaderTts = null
        super.onDestroy()
    }

    internal companion object {
        @Volatile
        private var activeService: WeakReference<ZeroAccessibilityService>? = null
        const val SCREEN_AI_UTTERANCE_PREFIX = "zero-screen-ai:"
        private const val FOCUS_GUARD_FEEDBACK_THROTTLE_MS = 1_500L
        const val MAX_SCREEN_READING_CHARS = 600
        const val MAX_CONTEXT_CHARS = 6_000
        const val MAX_CONTEXT_NODES = 400
        val SENSITIVE_MESSAGE_PACKAGES = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.google.android.apps.messaging",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms",
            "com.facebook.orca",
            "com.viber.voip",
            "com.discord",
            "com.instagram.android",
            "com.snapchat.android",
            "com.skype.raider",
        )

        internal fun activeInstance(): ZeroAccessibilityService? = activeService?.get()

        internal fun submitScreenAiRequest(request: ScreenAiRequest): Boolean {
            val service = activeInstance() ?: return false
            if (SensitiveAppPolicy.sensitiveForegroundApp ||
                SensitiveAppPolicy.isSensitivePackage(request.packageName) ||
                !service.isScreenContextEnabled()
            ) {
                request.close()
                return false
            }
            if (!service.screenAiRunning.compareAndSet(false, true)) return false
            val submit = Runnable {
                if (activeInstance() !== service) {
                    request.close()
                    service.screenAiRunning.set(false)
                    return@Runnable
                }
                service.startScreenAiRequest(request)
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                submit.run()
            } else if (!service.mainHandler.post(submit)) {
                request.close()
                service.screenAiRunning.set(false)
                return false
            }
            return true
        }
    }
}
