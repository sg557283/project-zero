package com.zero.assistant

import androidx.compose.animation.AnimatedVisibility
import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import android.content.IntentFilter
import android.provider.MediaStore
import android.provider.ContactsContract
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.zero.assistant.core.AppTarget
import com.zero.assistant.core.AssistantCommand
import com.zero.assistant.core.AssistantAction
import com.zero.assistant.core.AssistantIntent
import com.zero.assistant.core.AssistantTrigger
import com.zero.assistant.core.AssistantResponseRoute
import com.zero.assistant.core.AssistantResponseRouter
import com.zero.assistant.voice.VoiceResponseFormatter
import com.zero.assistant.core.BatteryAlertSettings
import com.zero.assistant.core.LocalNote
import com.zero.assistant.core.NoteRepository
import com.zero.assistant.core.ShortcutActionType
import com.zero.assistant.core.ShortcutRepository
import com.zero.assistant.core.UserShortcut
import com.zero.assistant.core.CommandHistory
import com.zero.assistant.core.CommandParser
import com.zero.assistant.core.OnScreenActionParser
import com.zero.assistant.core.AssistantIdentity
import com.zero.assistant.core.HistoryEntry
import com.zero.assistant.core.HomeSuggestion
import com.zero.assistant.core.HomeSuggestionCatalog
import com.zero.assistant.core.OfflineRecognitionState
import com.zero.assistant.core.OfflineRecognitionStateMachine
import com.zero.assistant.core.SpeechLanguage
import com.zero.assistant.core.SpeechOutputController
import com.zero.assistant.core.SpeechOutputStatus
import com.zero.assistant.core.OfflineTtsVoice
import com.zero.assistant.core.ConversationalVoiceEngine
import com.zero.assistant.core.LocalIntentParser
import com.zero.assistant.data.PreferencesHistoryStorage
import com.zero.assistant.data.BatteryAlertManager
import com.zero.assistant.data.BatteryStatus
import com.zero.assistant.data.AssistantFeedbackPlayer
import com.zero.assistant.data.OnboardingPreferences
import com.zero.assistant.data.ProductivityPreferences
import com.zero.assistant.data.PlannerPreferences
import com.zero.assistant.data.ReminderScheduler
import com.zero.assistant.data.ModelDownloadManager
import com.zero.assistant.data.HumanoidTtsManager
import com.zero.assistant.wakeword.CustomWakeWordScreen
import com.zero.assistant.wakeword.WakePhrase
import com.zero.assistant.wakeword.WakePhraseConfiguration
import com.zero.assistant.wakeword.WakeWord
import com.zero.assistant.wakeword.WakeWordModelRepository
import com.zero.assistant.wakeword.WakeWordSettings
import com.zero.assistant.wakeword.ZeroWakeWordService
import com.zero.assistant.data.ZeroStartupManager
import com.zero.assistant.data.ForegroundServiceGuard
import com.zero.assistant.data.ImportantNotificationHub
import com.zero.assistant.data.ImportantNotificationItem
import com.zero.assistant.data.IntentActionExecutor
import com.zero.assistant.data.IntentActionResult
import com.zero.assistant.data.SosGuardianExecutor
import com.zero.assistant.data.NotificationReplyExecutor
import com.zero.assistant.ui.ZeroGlassCard
import com.zero.assistant.ui.ZeroSettingTile
import com.zero.assistant.stt.ZeroSttManager as SherpaSttManager
import com.zero.assistant.tts.ZeroTtsManager
import com.zero.assistant.data.ApiKeyManager
import com.zero.assistant.data.VaultManager
import com.zero.assistant.data.HardwareActivationSettings
import com.zero.assistant.data.AssistantActionSettings
import com.zero.assistant.data.ActionExecutor
import com.zero.assistant.core.VaultVisibility
import com.zero.assistant.data.DoubleShakeService
import com.zero.assistant.data.TorchController
import com.zero.assistant.core.ShakeSensitivity
import com.zero.assistant.core.ReminderRepository
import org.json.JSONObject
import com.zero.assistant.ui.GlassCard
import com.zero.assistant.ui.CradledCapsuleShape
import com.zero.assistant.ui.ThemeModeSelector
import com.zero.assistant.ui.ZeroTheme
import com.zero.assistant.ui.ZeroThemeMode
import com.zero.assistant.ui.ZeroThemePreferences
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

private val Forest = Color.White
private val Mint = Color(0xFF202020)
private val Paper = Color.Black
private val Ink = Color.White

class MainActivity : FragmentActivity() {
    private var speechOutputController: SpeechOutputController? = null
    private var feedbackPlayer: AssistantFeedbackPlayer? = null
    private val screenshotIndexerLifecycleLock = Any()
    private var screenshotIndexerStartJob: Job? = null
    private val speechOutputStatus = mutableStateOf<SpeechOutputStatus>(SpeechOutputStatus.Initializing)
    private val offlineTtsVoices = mutableStateOf<List<OfflineTtsVoice>>(emptyList())
    private lateinit var speechModelManager: SherpaSttManager
    private lateinit var voiceModelManager: ModelDownloadManager
    private lateinit var humanoidTtsManager: HumanoidTtsManager
    private lateinit var actionBrainEngine: com.zero.assistant.data.MobileActionBrainEngine
    private lateinit var batteryAlertManager: BatteryAlertManager
    private val batteryStatus = mutableStateOf(BatteryStatus(0, false))
    private val pendingVoiceCommand = mutableStateOf<String?>(null)
    private val wakePipelineCommandPending = mutableStateOf(false)
    private val pendingActionPage = mutableStateOf<String?>(null)
    private var zeroSttManager: SherpaSttManager? = null
    private var recognitionActive = false
    private var recognitionResult: ((String) -> Unit)? = null
    private var recognitionStateChanged: ((Boolean) -> Unit)? = null
    private lateinit var recognitionStateMachine: OfflineRecognitionStateMachine
    private val offlineRecognitionState = mutableStateOf<OfflineRecognitionState>(OfflineRecognitionState.Idle)
    private val wakePermissionRevision = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        CrashReporter.install(application)
        try {
            installSplashScreen()
        } catch (failure: Throwable) {
            android.util.Log.e("ZERO-Startup", "Android splash-screen setup failed; continuing with the app theme.", failure)
        }
        super.onCreate(savedInstanceState)
        try {
            applyLockscreenWindowSettings()
        } catch (failure: Throwable) {
            android.util.Log.e("ZERO-Startup", "Lock-screen window settings could not be applied.", failure)
        }
        try {
            pendingVoiceCommand.value = intent.getStringExtra(WakeWordSettings.EXTRA_COMMAND)
            wakePipelineCommandPending.value =
                intent.getBooleanExtra(WakeWordSettings.EXTRA_WAKE_PIPELINE_COMMAND, false)
        } catch (failure: Throwable) {
            android.util.Log.e("ZERO-Startup", "The initial voice command could not be read.", failure)
        }
        try {
            pendingActionPage.value = intent.getStringExtra(ActionExecutor.EXTRA_OPEN_PAGE)
        } catch (failure: Throwable) {
            android.util.Log.e("ZERO-Startup", "The initial navigation request could not be read.", failure)
        }
        recognitionStateMachine = try {
            OfflineRecognitionStateMachine { state ->
                runOnUiThread { offlineRecognitionState.value = state }
            }
        } catch (failure: Throwable) {
            android.util.Log.e("ZERO-Startup", "Offline recognition state could not be initialized.", failure)
            OfflineRecognitionStateMachine()
        }

        var runtimeReady by mutableStateOf(false)
        var startupFailure by mutableStateOf<String?>(null)
        var startupAttempt by mutableIntStateOf(0)
        var startupCommand by mutableStateOf("")
        var onboardingRequired by mutableStateOf(false)
        var onboardingSelectedVoiceId by mutableStateOf<String?>(null)
        setContent {
            if (!runtimeReady) {
                StartupHomeScreen(
                    command = startupCommand,
                    onCommandChange = { startupCommand = it },
                    onSubmit = {
                        if (startupCommand.isNotBlank()) pendingVoiceCommand.value = startupCommand.trim()
                    },
                    failure = startupFailure,
                    onRetry = { startupAttempt++ },
                    onNavigate = { page -> pendingActionPage.value = page.name },
                    onSuggestion = { suggestion -> pendingVoiceCommand.value = suggestion.command },
                    onUnavailableAction = {
                        startupFailure = "Offline services are still starting. Try again shortly."
                    },
                )
                LaunchedEffect(startupAttempt) {
                    androidx.compose.runtime.withFrameNanos { }
                    ZeroApplication.recordFirstFrame()
                    startupFailure = null
                    try {
                        val components = kotlinx.coroutines.withContext(Dispatchers.IO) {
                            val speechModels = SherpaSttManager(applicationContext)
                            var voiceModels: ModelDownloadManager? = null
                            var humanoidVoices: HumanoidTtsManager? = null
                            var actionBrain: com.zero.assistant.data.MobileActionBrainEngine? = null
                            try {
                                voiceModels = ModelDownloadManager(applicationContext)
                                humanoidVoices = HumanoidTtsManager(applicationContext)
                                actionBrain = com.zero.assistant.data.MobileActionBrainEngine(applicationContext)
                                val batteryAlerts = BatteryAlertManager(applicationContext)
                                batteryAlerts.synchronizeWorker()
                                BotAvatarSpecRepository.preload(applicationContext)
                                listOf(
                                    "zero_theme",
                                    "zero_wake_word",
                                    "zero_tts",
                                    "zero_accessibility",
                                    "zero_vault_visibility",
                                    "zero_bot_avatar",
                                ).forEach { name ->
                                    applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE).all
                                }
                                ZeroStartupManager.startWakeWordServiceIfEnabled(applicationContext)
                                StartupComponents(
                                    speechModels,
                                    requireNotNull(voiceModels),
                                    requireNotNull(humanoidVoices),
                                    requireNotNull(actionBrain),
                                    batteryAlerts,
                                )
                            } catch (failure: Throwable) {
                                runCatching { speechModels.close() }
                                    .onFailure { android.util.Log.w("ZERO-Startup", "Speech model cleanup failed.", it) }
                                runCatching { voiceModels?.close() }
                                    .onFailure { android.util.Log.w("ZERO-Startup", "Voice model cleanup failed.", it) }
                                runCatching { humanoidVoices?.close() }
                                    .onFailure { android.util.Log.w("ZERO-Startup", "Humanoid voice cleanup failed.", it) }
                                runCatching { actionBrain?.close() }
                                    .onFailure { android.util.Log.w("ZERO-Startup", "Action brain cleanup failed.", it) }
                                throw failure
                            }
                        }
                        speechModelManager = components.speechModels
                        voiceModelManager = components.voiceModels
                        humanoidTtsManager = components.humanoidVoices
                        actionBrainEngine = components.actionBrain
                        batteryAlertManager = components.batteryAlerts
                        val initialLanguage = if (Locale.getDefault().language == "hi") {
                            SpeechLanguage.Hindi
                        } else {
                            SpeechLanguage.English
                        }
                        speechOutputController = SpeechOutputController(
                            ZeroTtsManager(applicationContext, humanoidTtsManager, voiceModelManager),
                        ) { status ->
                            runOnUiThread {
                                speechOutputStatus.value = status
                            }
                            lifecycleScope.launch(Dispatchers.IO) {
                                val voices = speechOutputController?.availableOfflineVoices().orEmpty()
                                withContext(Dispatchers.Main) { offlineTtsVoices.value = voices }
                            }
                        }
                        speechOutputController?.setLanguage(initialLanguage)
                        speechOutputController?.initialize()
                        batteryAlertManager.observe(this@MainActivity) { status ->
                            runOnUiThread { batteryStatus.value = status }
                        }
                        batteryStatus.value = batteryAlertManager.status()
                        onboardingRequired = withContext(Dispatchers.IO) {
                            OnboardingPreferences(applicationContext).completed.first() != true
                        }
                        onboardingSelectedVoiceId = getSharedPreferences("zero_tts", Context.MODE_PRIVATE)
                            .getString("voice_id", null)
                        runtimeReady = true
                        ZeroApplication.startDeferredMaintenance(application)
                    } catch (failure: Exception) {
                        startupFailure = failure.message ?: "ZERO's offline services could not initialize."
                    } catch (failure: Throwable) {
                        android.util.Log.e("ZERO-Startup", "An offline native service could not load.", failure)
                        startupFailure = failure.message
                            ?.let { "An offline native service could not load: $it" }
                            ?: "An offline native service could not load. Reinstall ZERO and try again."
                    }
                }
            } else if (onboardingRequired) {
                ZeroTheme(ZeroThemeMode.Dark) {
                    OnboardingScreen(
                        voices = offlineTtsVoices.value,
                        selectedVoiceId = onboardingSelectedVoiceId,
                        onSelectVoice = { voiceId ->
                            val selected = speechOutputController?.selectVoice(voiceId) == true
                            if (selected) {
                                onboardingSelectedVoiceId = voiceId
                                getSharedPreferences("zero_tts", Context.MODE_PRIVATE)
                                    .edit().putString("voice_id", voiceId).apply()
                            }
                            selected
                        },
                        onPreviewVoice = { voiceId ->
                            if (speechOutputController?.selectVoice(voiceId) == true) {
                                onboardingSelectedVoiceId = voiceId
                                getSharedPreferences("zero_tts", Context.MODE_PRIVATE)
                                    .edit().putString("voice_id", voiceId).apply()
                                val voice = offlineTtsVoices.value.firstOrNull { it.id == voiceId }
                                speechOutputController?.speak(
                                    if (voice?.languageTag?.startsWith("hi", ignoreCase = true) == true) {
                                        "नमस्ते। यह ${voice.displayName} की ऑफलाइन आवाज़ का नमूना है।"
                                    } else {
                                        "Hello. This is ${voice?.displayName ?: "ZERO's offline voice"}, running on your device."
                                    },
                                )
                            } else {
                                Toast.makeText(this@MainActivity, "This offline voice could not be selected for preview.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onComplete = {
                            lifecycleScope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        OnboardingPreferences(applicationContext).markCompleted()
                                    }
                                    onboardingRequired = false
                                } catch (failure: Exception) {
                                    android.util.Log.e("ZERO-Onboarding", "Setup completion could not be saved.", failure)
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Setup could not be saved. Please try Finish setup again.",
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        },
                    )
                }
            } else {
                ZeroApp(
                    modelManager = speechModelManager,
                    voiceModelManager = voiceModelManager,
                    humanoidTtsManager = humanoidTtsManager,
                    actionBrainEngine = actionBrainEngine,
                    refreshTtsVoices = {
                        lifecycleScope.launch(Dispatchers.IO) {
                            val voices = speechOutputController?.availableOfflineVoices().orEmpty()
                            withContext(Dispatchers.Main) { offlineTtsVoices.value = voices }
                        }
                    },
                    prepareForVoiceModelRemoval = { onReady ->
                        speechOutputController?.prepareForVoiceModelRemoval {
                            runOnUiThread { onReady() }
                        } ?: onReady()
                    },
                    prepareForHumanoidVoiceRemoval = { voiceId, onReady ->
                        speechOutputController?.prepareForVoiceModelRemoval(voiceId) {
                            runOnUiThread { onReady() }
                        } ?: onReady()
                    },
                    speak = { message -> speechOutputController?.speak(message) },
                    previewTtsVoice = { voiceId ->
                        speechOutputController?.speakPreview(
                            if (offlineTtsVoices.value.firstOrNull { it.id == voiceId }
                                    ?.languageTag?.startsWith("hi", ignoreCase = true) == true
                            ) {
                                "नमस्ते, मैं ज़ीरो हूँ। आवाज़ प्रीव्यू चालू है।"
                            } else {
                                "Hello, I am ZERO. Voice preview active."
                            },
                            voiceId,
                        ) == true
                    },
                    setSpeechLanguage = { language -> speechOutputController?.setLanguage(language) },
                    testSpeech = { language -> speechOutputController?.testSpeech(language) },
                    stopSpeech = { speechOutputController?.stop() },
                    startListening = { onResult, onStateChanged ->
                        startOfflineRecognition(onResult, onStateChanged)
                    },
                    stopListening = { stopOfflineRecognition() },
                    recognitionState = offlineRecognitionState.value,
                    batteryAlertManager = batteryAlertManager,
                    batteryStatus = batteryStatus.value,
                    speechOutputStatus = speechOutputStatus.value,
                    offlineTtsVoices = offlineTtsVoices.value,
                    selectTtsVoice = { voiceId -> speechOutputController?.selectVoice(voiceId) == true },
                    voiceCommand = pendingVoiceCommand.value,
                    onVoiceCommandConsumed = { pendingVoiceCommand.value = null },
                    wakePipelineCommand = wakePipelineCommandPending.value,
                    onWakePipelineCommandConsumed = { wakePipelineCommandPending.value = false },
                    wakePermissionRevision = wakePermissionRevision.intValue,
                    requestedPage = pendingActionPage.value,
                    onPageRequestConsumed = { pendingActionPage.value = null },
                )
            }
        }
    }

    private fun applyLockscreenWindowSettings() {
        val enabled = intent.getBooleanExtra(com.zero.assistant.wakeword.ZeroWakeWordService.EXTRA_WAKE_SCREEN, false) ||
            intent.getBooleanExtra(WakeWordSettings.EXTRA_WAKE_TRIGGERED, false) ||
            getSharedPreferences("zero_lockscreen", Context.MODE_PRIVATE)
                .getBoolean("show_bot", false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(enabled)
            setTurnScreenOn(enabled)
        } else {
            @Suppress("DEPRECATION")
            if (enabled) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }

    private data class StartupComponents(
        val speechModels: SherpaSttManager,
        val voiceModels: ModelDownloadManager,
        val humanoidVoices: HumanoidTtsManager,
        val actionBrain: com.zero.assistant.data.MobileActionBrainEngine,
        val batteryAlerts: BatteryAlertManager,
    )

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(com.zero.assistant.wakeword.ZeroWakeWordService.EXTRA_WAKE_SCREEN, false) ||
            intent.getBooleanExtra(WakeWordSettings.EXTRA_WAKE_TRIGGERED, false)
        ) {
            applyLockscreenWindowSettings()
        }
        pendingVoiceCommand.value = intent.getStringExtra(WakeWordSettings.EXTRA_COMMAND)
        wakePipelineCommandPending.value =
            intent.getBooleanExtra(WakeWordSettings.EXTRA_WAKE_PIPELINE_COMMAND, false)
        pendingActionPage.value = intent.getStringExtra(ActionExecutor.EXTRA_OPEN_PAGE)
        if (intent.getBooleanExtra(WakeWordSettings.EXTRA_RESUME, false) && WakeWordSettings.enabled(this)) {
            startWakeWordService()
        }
    }

    private fun startOfflineRecognition(
        onResult: (String) -> Unit,
        onStateChanged: (Boolean) -> Unit,
    ) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onResult("Microphone permission is needed for voice input. Tap the microphone again after granting it.")
            return
        }
        playAssistantFeedback(processing = false)
        recognitionActive = true
        recognitionResult = onResult
        recognitionStateChanged = onStateChanged
        onStateChanged(true)
        val manager = speechModelManager
        val modelId = manager.verifiedInstalledModelId()
        if (modelId == null) {
            finishRecognition("No offline Sherpa STT model is installed. Download a model from Voice Library.")
            return
        }

        zeroSttManager = manager
        if (manager.currentActiveModelId() != modelId) {
            lifecycleScope.launch(Dispatchers.IO) {
                val activated = manager.activate(modelId)
                runOnUiThread {
                    if (!recognitionActive) return@runOnUiThread
                    if (activated) startSherpaRecognition(manager)
                    else finishRecognition(
                        (manager.modelLoadState.value as? com.zero.assistant.stt.SttLoadState.Failed)?.message
                            ?: "The installed Sherpa model could not be loaded.",
                    )
                }
            }
        } else {
            startSherpaRecognition(manager)
        }
    }

    private fun startSherpaRecognition(manager: SherpaSttManager) {
        recognitionStateMachine.begin("Sherpa offline")
        recognitionStateMachine.listening("Sherpa offline")
        manager.start(
            onResult = { text ->
                runOnUiThread {
                    if (recognitionActive) {
                        playAssistantFeedback(processing = true)
                        finishRecognition(text.ifBlank { "I didn't catch that. Please try again." })
                    }
                }
            },
            onFailure = {
                runOnUiThread {
                    if (recognitionActive) finishRecognition("Offline Sherpa STT failed: $it")
                }
            },
        )
    }

    private fun playAssistantFeedback(processing: Boolean) {
        try {
            val player = feedbackPlayer
                ?: AssistantFeedbackPlayer(applicationContext).also { feedbackPlayer = it }
            if (processing) player.playProcessingTone() else player.playWakeChime()
        } catch (failure: Exception) {
            android.util.Log.w("ZERO-Feedback", "Assistant earcon could not be played.", failure)
        } catch (failure: Throwable) {
            android.util.Log.w("ZERO-Feedback", "Assistant audio feedback could not load.", failure)
        }
    }

    private fun finishRecognition(message: String) {
        if (!recognitionActive) return
        recognitionActive = false
        zeroSttManager?.release()
        zeroSttManager = null
        val result = recognitionResult
        val stateChanged = recognitionStateChanged
        recognitionResult = null
        recognitionStateChanged = null
        stateChanged?.invoke(false)
        if (message.startsWith("Voice input cancelled")) recognitionStateMachine.cancel()
        else if (isSpeechError(message) || message.startsWith("I didn't")) recognitionStateMachine.fail(message)
        else recognitionStateMachine.result(message)
        result?.invoke(message)
    }

    private fun stopOfflineRecognition() {
        if (recognitionActive) {
            finishRecognition("Voice input cancelled. You can type your command instead.")
        }
    }

    override fun onDestroy() {
        finishRecognition("Voice input was stopped. Tap the microphone to try again.")
        feedbackPlayer?.close()
        feedbackPlayer = null
        speechOutputController?.close()
        speechOutputController = null
        if (::voiceModelManager.isInitialized) voiceModelManager.close()
        if (::speechModelManager.isInitialized) speechModelManager.close()
        if (::humanoidTtsManager.isInitialized) humanoidTtsManager.close()
        if (::actionBrainEngine.isInitialized) actionBrainEngine.close()
        super.onDestroy()
    }

    override fun onStop() {
        finishRecognition("Voice input was stopped when ZERO left the screen. Tap the microphone to try again.")
        super.onStop()
        screenshotIndexerStartJob?.cancel()
        screenshotIndexerStartJob = lifecycleScope.launch(Dispatchers.IO) {
            synchronized(screenshotIndexerLifecycleLock) {
                if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return@synchronized
                try {
                    com.zero.assistant.data.ScreenshotOcrIndexer.stopIfCreated()
                } catch (failure: Exception) {
                    android.util.Log.e("ZERO-CaptureIndexer", "Foreground clipboard and screenshot monitoring could not stop.", failure)
                } catch (failure: Throwable) {
                    android.util.Log.e("ZERO-CaptureIndexer", "The screenshot OCR service could not stop.", failure)
                }
            }
        }
        if (::batteryAlertManager.isInitialized) batteryAlertManager.stopObserving(this)
    }

    override fun onStart() {
        super.onStart()
        screenshotIndexerStartJob = lifecycleScope.launch(Dispatchers.IO) {
            synchronized(screenshotIndexerLifecycleLock) {
                if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return@synchronized
                try {
                    com.zero.assistant.data.ScreenshotOcrIndexer.get(applicationContext).start()
                        .onFailure {
                            android.util.Log.e("ZERO-CaptureIndexer", "Foreground clipboard and screenshot monitoring could not start.", it)
                        }
                } catch (failure: Exception) {
                    android.util.Log.e("ZERO-CaptureIndexer", "Foreground clipboard and screenshot monitoring could not start.", failure)
                } catch (failure: Throwable) {
                    android.util.Log.e("ZERO-CaptureIndexer", "The screenshot OCR service could not load.", failure)
                }
            }
        }
        if (::batteryAlertManager.isInitialized) {
            window.decorView.post {
                if (!isFinishing && ::batteryAlertManager.isInitialized) {
                    batteryAlertManager.observe(this) { status ->
                        runOnUiThread { batteryStatus.value = status }
                    }
                    batteryStatus.value = batteryAlertManager.status()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            applyLockscreenWindowSettings()
        } catch (failure: Throwable) {
            android.util.Log.e("ZERO-Startup", "Lock-screen window settings could not be applied after resume.", failure)
        }
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val voices = speechOutputController?.availableOfflineVoices().orEmpty()
                withContext(Dispatchers.Main) { offlineTtsVoices.value = voices }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                android.util.Log.e("ZERO-Startup", "Offline voices could not be loaded after resume.", failure)
            }
        }
    }

    private fun startWakeWordService() {
        lifecycleScope.launch(Dispatchers.IO) {
            ZeroStartupManager.startWakeWordServiceIfEnabled(applicationContext)
        }
    }

    private fun stopWakeWordService() {
        runCatching {
            startService(Intent(this, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_STOP))
        }.onFailure {
            WakeWordSettings.setEnabled(this, false)
            stopService(Intent(this, ZeroWakeWordService::class.java))
        }
    }

}

@Composable
private fun StartupHomeScreen(
    command: String,
    onCommandChange: (String) -> Unit,
    onSubmit: () -> Unit,
    failure: String?,
    onRetry: () -> Unit,
    onNavigate: (Page) -> Unit,
    onSuggestion: (HomeSuggestion) -> Unit,
    onUnavailableAction: () -> Unit,
) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        androidx.compose.runtime.withFrameNanos { }
        ZeroApplication.recordFirstFrame()
    }
    ZeroTheme(ZeroThemeMode.Dark) {
        Box(Modifier.fillMaxSize()) {
            HomeScreen(
                modifier = Modifier.fillMaxSize(),
                lines = emptyList(),
                input = command,
                onInput = onCommandChange,
                notice = null,
                recognitionState = OfflineRecognitionState.Idle,
                isListening = false,
                orbActivity = OrbActivity.Idle,
                reducedMotion = false,
                avatarStyle = BotAvatarStyle.SACRED_MANDALA,
                batteryStatus = BatteryStatus(0, false),
                wakeWordEnabled = false,
                wakeWordServiceActive = false,
                wakeWordError = null,
                importantNotifications = emptyList(),
                onToggleWakeWord = onUnavailableAction,
                onSend = onSubmit,
                onMic = onUnavailableAction,
                onStopListening = onUnavailableAction,
                onSuggestion = onSuggestion,
                onNotificationReply = { _, _ -> },
                onNavigate = onNavigate,
                onAvatarSettings = { onNavigate(Page.Settings) },
                onAvatarStyleSelected = { style ->
                    BotAvatarPreferences.saveStyle(context, style)
                },
            )
            if (failure != null) {
                Card(
                    Modifier.align(Alignment.TopCenter).padding(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(failure, color = MaterialTheme.colorScheme.onErrorContainer)
                        TextButton(onClick = onRetry) { Text("Retry startup") }
                    }
                }
            }
        }
    }
}

private data class ChatLine(val fromZero: Boolean, val text: String)
internal enum class Page { Home, Phone, History, Settings, SpeechModels, VoiceStudio, CustomWakeWords, Scanner, Planner, BatteryAlerts, Notes, MyShortcuts, LocalUtilities, Dashboard, Help, Privacy, Terms, About, Vault, Emergency, Diagnostics, TriggerTest }
private enum class PhoneHubTab(val label: String) { Keypad("Keypad"), Recents("Recents"), Voicemails("Live Voicemails"), Contacts("Contacts"), Blocked("Blocked") }


private fun isSpeechError(message: String): Boolean =
    listOf(
        "Offline speech",
        "Offline Sherpa STT",
        "The selected offline speech",
        "Microphone permission",
        "I couldn't",
        "I didn't",
        "Voice input",
    ).any(message::startsWith)

private fun isContinuousTalkSilence(message: String): Boolean =
    message.startsWith("I didn't catch that") ||
        message.startsWith("Offline Sherpa STT failed:")

private val chatSaver = listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<ChatLine>, String>(
    save = { lines -> lines.flatMap { listOf(it.fromZero.toString(), it.text) } },
    restore = { saved -> mutableStateListOf<ChatLine>().apply {
        saved.chunked(2).filter { it.size == 2 }.forEach { add(ChatLine(it[0].toBoolean(), it[1])) }
    } },
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ZeroApp(
    modelManager: SherpaSttManager,
    voiceModelManager: ModelDownloadManager,
    humanoidTtsManager: HumanoidTtsManager,
    actionBrainEngine: com.zero.assistant.data.MobileActionBrainEngine,
    refreshTtsVoices: () -> Unit,
    prepareForVoiceModelRemoval: (() -> Unit) -> Unit,
    prepareForHumanoidVoiceRemoval: (String, () -> Unit) -> Unit,
    speak: (String) -> Unit,
    previewTtsVoice: (String) -> Boolean,
    setSpeechLanguage: (SpeechLanguage) -> Unit,
    testSpeech: (SpeechLanguage) -> Unit,
    stopSpeech: () -> Unit,
    stopListening: () -> Unit,
    startListening: ((String) -> Unit, (Boolean) -> Unit) -> Unit,
    recognitionState: OfflineRecognitionState,
    batteryAlertManager: BatteryAlertManager,
    batteryStatus: BatteryStatus,
    speechOutputStatus: SpeechOutputStatus,
    offlineTtsVoices: List<OfflineTtsVoice>,
    selectTtsVoice: (String) -> Boolean,
    voiceCommand: String?,
    onVoiceCommandConsumed: () -> Unit,
    wakePipelineCommand: Boolean,
    onWakePipelineCommandConsumed: () -> Unit,
    wakePermissionRevision: Int,
    requestedPage: String?,
    onPageRequestConsumed: () -> Unit,
) {
    val context = LocalContext.current
    val history = remember { CommandHistory(PreferencesHistoryStorage(context.applicationContext)) }
    val conversationMemory = remember { com.zero.assistant.core.ConversationContextMemory() }
    val reminderRepository = remember { ReminderRepository(PlannerPreferences(context.applicationContext)) }
    val reminderScheduler = remember { ReminderScheduler(context.applicationContext, reminderRepository) }
    val productivityPreferences = remember { ProductivityPreferences(context.applicationContext) }
    val wakePreferences = remember { context.getSharedPreferences("zero_wake_word", Context.MODE_PRIVATE) }
    val ttsPreferences = remember { context.getSharedPreferences("zero_tts", Context.MODE_PRIVATE) }
    val accessibilityPreferences = remember { context.getSharedPreferences("zero_accessibility", Context.MODE_PRIVATE) }
    val themePreferences = remember { ZeroThemePreferences(context) }
    var themeMode by remember { mutableStateOf(themePreferences.mode()) }
    var homeAvatarStyle by remember { mutableStateOf(BotAvatarPreferences.style(context)) }
    val apiKeyManager = remember { ApiKeyManager(context) }
    val universalAiClient = remember { com.zero.assistant.network.UniversalAiClient(context) }
    val vaultManager = remember { VaultManager(context) }
    val aiRequestScope = rememberCoroutineScope()
    val noteRepository = remember { NoteRepository(productivityPreferences) }
    val shortcutRepository = remember { ShortcutRepository(productivityPreferences) }
    val importantNotifications by ImportantNotificationHub.items.collectAsState()
    val activeModelId by modelManager.activeModelId.collectAsState()
    LaunchedEffect(reminderScheduler) { reminderScheduler.rescheduleAll() }
    var page by rememberSaveable { mutableStateOf(Page.Home) }
    var backDestination by rememberSaveable { mutableStateOf(Page.Home) }
    var settingsSection by rememberSaveable { mutableStateOf(SettingsSection.Hub) }
    var commandGuideVisible by rememberSaveable { mutableStateOf(false) }
    val privacyPreferences = remember { context.getSharedPreferences(VaultVisibility.PREF_FILE, Context.MODE_PRIVATE) }
    var vaultVisible by remember { mutableStateOf(privacyPreferences.getBoolean(VaultVisibility.PREF_VISIBLE, true)) }
    fun navigateTo(destination: Page) {
        if (destination == Page.Vault && !vaultVisible) return
        if (destination == Page.Settings) settingsSection = SettingsSection.Hub
        if (destination != page) {
            backDestination = page
            page = destination
        }
    }
    fun navigateBack() {
        page = backDestination
        backDestination = Page.Home
    }
    BackHandler(enabled = page != Page.Home) {
        if (page == Page.Settings && settingsSection != SettingsSection.Hub) settingsSection = SettingsSection.Hub
        else navigateBack()
    }
    var speechOutput by rememberSaveable { mutableStateOf(true) }
    var thinkingCuesEnabled by remember { mutableStateOf(ttsPreferences.getBoolean("thinking_cues", false)) }
    var reducedMotion by remember { mutableStateOf(accessibilityPreferences.getBoolean("reduced_motion", false)) }
    var speechLanguageTag by rememberSaveable {
        mutableStateOf(if (Locale.getDefault().language == "hi") "hi-IN" else "en-US")
    }
    var wakeWordEnabled by remember { mutableStateOf(WakeWordSettings.enabled(context)) }
    var wakeWordActive by remember { mutableStateOf(WakeWordSettings.active(context)) }
    var wakeWordPhrases by remember { mutableStateOf(WakeWordSettings.phrases(context)) }
    var wakeWordError by remember { mutableStateOf(WakeWordSettings.error(context)) }
    var wakeWordLastDetection by remember { mutableLongStateOf(WakeWordSettings.lastDetection(context)) }
    var selectedTtsVoiceId by remember { mutableStateOf(ttsPreferences.getString("voice_id", null)) }
    var input by rememberSaveable { mutableStateOf("") }
    var isListening by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingFlashlightCommand by remember { mutableStateOf<String?>(null) }
    var pendingShortcutContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingCallNumber by remember { mutableStateOf<String?>(null) }
    var pendingCallNumberContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingCallContact by remember { mutableStateOf<String?>(null) }
    var pendingCallContactContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingCallContactCandidates by remember { mutableStateOf<List<com.zero.assistant.data.ContactDisambiguationManager.ContactMatch>>(emptyList()) }
    var pendingCallContactSearchComplete by remember { mutableStateOf(false) }
    var contactPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED)
    }
    var pendingContactVoicePrompt by remember { mutableStateOf<String?>(null) }
    val conversationSession = remember { com.zero.assistant.core.ConversationSessionManager() }
    var pendingWhatsAppDraft by remember { mutableStateOf<AssistantCommand.DraftWhatsAppMessage?>(null) }
    var pendingWhatsAppContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pendingIntentWhatsApp by remember { mutableStateOf<AssistantIntent.SendWhatsAppMessage?>(null) }
    var pendingMessageRecipient by remember { mutableStateOf<AssistantIntent.SendWhatsAppMessage?>(null) }
    var pendingIntentWhatsAppCandidates by remember { mutableStateOf<List<com.zero.assistant.data.ContactDisambiguationManager.ContactMatch>>(emptyList()) }
    var pendingWhatsAppSearchComplete by remember { mutableStateOf(false) }
    var pendingIntentWhatsAppContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var plannerDraftTitle by remember { mutableStateOf<String?>(null) }
    var plannerVoiceCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }
    var notificationsGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
    }
    var pendingWakeStart by remember { mutableStateOf(false) }
    var wakePrecheckRunning by remember { mutableStateOf(false) }
    var wakeSetupIssue by remember { mutableStateOf<String?>(null) }
    var batteryPermissionDialog by remember { mutableStateOf(false) }
    var awaitingBatteryReturn by remember { mutableStateOf(false) }
    var permissionRevision by remember { mutableIntStateOf(0) }
    var pendingOnlineQuestion by remember { mutableStateOf<String?>(null) }
    var pendingOnlineContinuation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var onlineRequestRunning by remember { mutableStateOf(false) }
    var onlineRequestJob by remember { mutableStateOf<Job?>(null) }
    var continuousTalkActive by remember { mutableStateOf(false) }
    var continuousTalkRevision by remember { mutableIntStateOf(0) }
    var startContinuousTalk: () -> Unit = {}
    val lines = rememberSaveable(saver = chatSaver) { mutableStateListOf(ChatLine(true, "Hi, I'm ZERO. What can I do for you?")) }
    lateinit var dispatchCommand: (String, (() -> Unit)?) -> Unit
    lateinit var dispatchCommandInternal: (String, (() -> Unit)?, Boolean) -> Unit

    DisposableEffect(context) {
        val avatarPreferences = context.getSharedPreferences("zero_bot_avatar", Context.MODE_PRIVATE)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "style") homeAvatarStyle = BotAvatarPreferences.style(context)
        }
        avatarPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { avatarPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    DisposableEffect(wakePreferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "enabled" -> wakeWordEnabled = WakeWordSettings.enabled(context)
                "active" -> wakeWordActive = WakeWordSettings.active(context)
                "error" -> wakeWordError = WakeWordSettings.error(context)
                "last_detection" -> wakeWordLastDetection = WakeWordSettings.lastDetection(context)
                "phrases_v2" -> wakeWordPhrases = WakeWordSettings.phrases(context)
            }
        }
        wakePreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { wakePreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    LaunchedEffect(wakeWordEnabled) {
        while (wakeWordEnabled) {
            delay(10_000)
            wakeWordActive = WakeWordSettings.active(context)
            wakeWordLastDetection = WakeWordSettings.lastDetection(context)
            wakeWordError = WakeWordSettings.error(context)
        }
    }
    LaunchedEffect(wakeWordError) {
        wakeWordError?.takeIf(String::isNotBlank)?.let { error ->
            wakeSetupIssue = error
            if (!WakeWordSettings.active(context)) wakeWordEnabled = false
        }
    }

    fun startBackgroundListening() {
        WakeWordSettings.setEnabled(context, false)
        ForegroundServiceGuard.startMicrophone(
            context,
            Intent(context, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_START),
        ).onFailure { failure ->
            val reason = failure.message ?: "Android could not start the microphone service."
            WakeWordSettings.setEnabled(context, false)
            WakeWordSettings.setActive(context, false, reason)
            wakeSetupIssue = reason
        }
    }

    fun stopBackgroundListening() {
        WakeWordSettings.setEnabled(context, false)
        runCatching { context.startService(Intent(context, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_STOP)) }
    }

    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            continuousTalkRevision = 0
            startContinuousTalk()
        }
        else notice = "Microphone permission was denied. Typed commands still work offline."
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val command = pendingFlashlightCommand
        pendingFlashlightCommand = null
        if (granted && command != null) executeCommand(context, command, history, lines, speak, speechOutput) { notice = it }
        if (granted && AssistantActionSettings.shouldRunGestureService(context) && command == null) {
            AssistantActionSettings.syncGestureService(context)
                .onFailure { notice = it.message ?: "Gesture service could not be started." }
        }
        else if (!granted) notice = "Camera permission was denied; background gesture monitoring cannot start."
        val continuation = pendingShortcutContinuation
        pendingShortcutContinuation = null
        continuation?.invoke()
    }
    val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val number = pendingCallNumber ?: return@rememberLauncherForActivityResult
        pendingCallNumber = null
        executeCommand(context, "call $number", history, lines, speak, speechOutput, allowDirectCall = granted) { notice = it }
        val continuation = pendingCallNumberContinuation
        pendingCallNumberContinuation = null
        continuation?.invoke()
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsGranted = granted
        permissionRevision++
        if (granted) reminderScheduler.rescheduleAll()
        if (pendingWakeStart) {
            if (!granted) {
                pendingWakeStart = false
                WakeWordSettings.setEnabled(context, false)
                val reason = "Notification permission is required for persistent microphone controls. Wake-word listening remains off."
                WakeWordSettings.setActive(context, false, reason)
                wakeSetupIssue = reason
            }
        } else if (!granted) notice = "Notifications are disabled. Reminders remain saved but Android won't display them."
    }
    fun requestWakeWordStart() {
        if (pendingWakeStart || wakePrecheckRunning) return
        wakePrecheckRunning = true
        wakeSetupIssue = null
        aiRequestScope.launch {
            val issue: String? = try {
                withContext(Dispatchers.IO) {
                    buildList {
                        try {
                            WakeWordModelRepository.verifyBundledFiles(context)
                        } catch (failure: Throwable) {
                            add("Wake-word model is not ready: ${failure.message ?: failure.javaClass.simpleName}")
                        }
                        try {
                            val sttModelId = modelManager.verifiedInstalledModelId()
                            if (sttModelId == null) {
                                add("No verified offline Sherpa STT model is installed.")
                            }
                        } catch (failure: Throwable) {
                            add("Offline Sherpa STT files are invalid: ${failure.message ?: failure.javaClass.simpleName}")
                        }
                        if (humanoidTtsManager.installedVoices().isEmpty() && !voiceModelManager.isInstalled()) {
                            add("No verified offline Sherpa TTS model is installed.")
                        }
                    }.takeIf { it.isNotEmpty() }?.joinToString("\n")
                }
            } catch (failure: Throwable) {
                "Voice model pre-check failed: ${failure.message ?: failure.javaClass.simpleName}"
            } finally {
                wakePrecheckRunning = false
            }
            if (issue != null) {
                WakeWordSettings.setEnabled(context, false)
                WakeWordSettings.setActive(context, false, issue)
                wakeSetupIssue = issue
            } else {
                pendingWakeStart = true
                permissionRevision++
            }
        }
    }
    val plannerMicrophonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val callback = plannerVoiceCallback
        plannerVoiceCallback = null
        if (granted && callback != null) startListening({ callback(it) }, { isListening = it })
        else if (!granted) notice = "Microphone permission was denied. You can type the reminder title instead."
    }
    val contactsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        contactPermissionGranted = granted
        if (!granted) notice = "Contacts permission was denied. ZERO did not search your contacts."
    }
    val wakeWordPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionRevision++
        if (granted) {
            if (!pendingWakeStart) requestWakeWordStart()
        } else {
            pendingWakeStart = false
            val reason = "Microphone permission was denied. Wake-word listening remains off."
            WakeWordSettings.setEnabled(context, false)
            WakeWordSettings.setActive(context, false, reason)
            wakeSetupIssue = reason
        }
    }
    LaunchedEffect(pendingWakeStart, permissionRevision, wakePermissionRevision) {
        if (!pendingWakeStart) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            wakeWordPermission.launch(Manifest.permission.RECORD_AUDIO)
            return@LaunchedEffect
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return@LaunchedEffect
        }
        if (!com.zero.assistant.wakeword.BatteryOptimizationHelper.isIgnoring(context)) {
            batteryPermissionDialog = true
            return@LaunchedEffect
        }
        pendingWakeStart = false
        startBackgroundListening()
    }
    DisposableEffect(awaitingBatteryReturn) {
        if (!awaitingBatteryReturn) return@DisposableEffect onDispose {}
        val activity = context as? android.app.Activity
        val listener = object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(resumed: android.app.Activity) {
                if (resumed !== activity) return
                awaitingBatteryReturn = false
                permissionRevision++
                if (!com.zero.assistant.wakeword.BatteryOptimizationHelper.isIgnoring(context)) {
                    pendingWakeStart = false
                    val reason = "Battery optimization exemption was not granted. Wake-word listening remains off."
                    WakeWordSettings.setEnabled(context, false)
                    WakeWordSettings.setActive(context, false, reason)
                    wakeSetupIssue = reason
                }
            }
            override fun onActivityCreated(activity: android.app.Activity, state: Bundle?) = Unit
            override fun onActivityStarted(activity: android.app.Activity) = Unit
            override fun onActivityPaused(activity: android.app.Activity) = Unit
            override fun onActivityStopped(activity: android.app.Activity) = Unit
            override fun onActivitySaveInstanceState(activity: android.app.Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: android.app.Activity) = Unit
        }
        val application = context.applicationContext as android.app.Application
        application.registerActivityLifecycleCallbacks(listener)
        onDispose { application.unregisterActivityLifecycleCallbacks(listener) }
    }
    fun showResult(command: String, response: String, speakResponse: Boolean = true) {
        val parsed = LocalIntentParser(
            sosTriggerPhrase = SosGuardianExecutor(context).triggerPhrase(),
        ).parse(command)
        val formatted = if (parsed is AssistantIntent.CloudQuery) {
            response
        } else {
            VoiceResponseFormatter.formatLocalResponse(command, response)
        }
        lines.add(ChatLine(false, command))
        lines.add(ChatLine(true, formatted))
        history.add(command, formatted)
        if (speechOutput && speakResponse) speak(formatted)
    }

    fun finishContactCall(match: com.zero.assistant.data.ContactDisambiguationManager.ContactMatch) {
        val requested = pendingCallContact.orEmpty()
        val continuation = pendingCallContactContinuation
        pendingCallContact = null
        pendingCallContactContinuation = null
        pendingContactVoicePrompt = null
        pendingCallContactCandidates = emptyList()
        pendingCallContactSearchComplete = false
        conversationSession.completeIntent()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingCallNumber = match.phoneNumber
            pendingCallNumberContinuation = continuation
            return
        }
        val opened = com.zero.assistant.call.ZeroCallManager.placeCall(context, match.phoneNumber)
        if (opened) {
            showResult("Call $requested", "Calling ${match.displayName} through ZERO.")
        } else {
            notice = "ZERO could not place the call."
        }
        if (opened) continuation?.invoke()
    }

    fun finishWhatsAppMessage(match: com.zero.assistant.data.ContactDisambiguationManager.ContactMatch) {
        val intent = pendingIntentWhatsApp ?: return
        pendingIntentWhatsApp = null
        pendingContactVoicePrompt = null
        pendingIntentWhatsAppCandidates = emptyList()
        pendingWhatsAppSearchComplete = false
        conversationSession.completeIntent()
        val target = com.zero.assistant.data.WhatsAppActionHandler.WhatsAppTarget(match.displayName, match.phoneNumber)
        val result = com.zero.assistant.data.WhatsAppActionHandler(context).launchChat(target, intent.messageBody)
        result.fold(
            onSuccess = { showResult("WhatsApp ${match.displayName}", it) },
            onFailure = { showResult("WhatsApp ${match.displayName}", it.message ?: "WhatsApp could not be opened.") },
        )
        val continuation = pendingIntentWhatsAppContinuation
        pendingIntentWhatsAppContinuation = null
        if (result.isSuccess) continuation?.invoke()
    }

    LaunchedEffect(pendingCallContact, contactPermissionGranted) {
        val requested = pendingCallContact ?: return@LaunchedEffect
        if (!contactPermissionGranted) return@LaunchedEffect
        val matches = try {
            withContext(Dispatchers.IO) {
                com.zero.assistant.data.ContactDisambiguationManager(context).findMatches(requested)
            }
        } catch (failure: Exception) {
            notice = failure.message ?: "Contacts could not be searched."
            emptyList()
        }
        pendingCallContactCandidates = matches
        pendingCallContactSearchComplete = true
        when (matches.size) {
            0 -> showResult("Call $requested", "I couldn't find $requested in your contacts.")
            1 -> showResult("Call $requested", "I found ${matches.first().displayName}. Choose it below to open the dialer for review.")
            else -> {
                val options = matches.take(2).joinToString(" or ") { it.displayName }
                val prompt = "Multiple contacts found for $requested. Should I call $options?"
                showResult("Call $requested", prompt)
                pendingContactVoicePrompt = prompt
            }
        }
    }

    LaunchedEffect(pendingIntentWhatsApp, contactPermissionGranted) {
            val intent = pendingIntentWhatsApp ?: return@LaunchedEffect
            if (!contactPermissionGranted) return@LaunchedEffect
            val matches = try {
                withContext(Dispatchers.IO) {
                    com.zero.assistant.data.ContactDisambiguationManager(context).findMatches(intent.recipientName)
                }
            } catch (failure: Exception) {
                notice = failure.message ?: "Contacts could not be searched."
                emptyList()
            }
            pendingIntentWhatsAppCandidates = matches
            pendingWhatsAppSearchComplete = true
            when (matches.size) {
                0 -> {
                    showResult("Message ${intent.recipientName}", "I couldn't find ${intent.recipientName} in your contacts.")
                    pendingIntentWhatsApp = null
                    pendingIntentWhatsAppContinuation?.invoke()
                    pendingIntentWhatsAppContinuation = null
                }
                1 -> Unit
                else -> {
                    val options = matches.take(2).joinToString(" or ") { it.displayName }
                    val prompt = "Multiple contacts found for ${intent.recipientName}. Should I message $options?"
                    showResult("Message ${intent.recipientName}", prompt)
                    pendingContactVoicePrompt = prompt
            }
        }
    }

    LaunchedEffect(pendingContactVoicePrompt) {
        val prompt = pendingContactVoicePrompt ?: return@LaunchedEffect
        if (speechOutput) {
            val speechStarted = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                snapshotFlow { speechOutputStatus }.first { it == SpeechOutputStatus.Speaking }
            }
            if (speechStarted != null) {
                snapshotFlow { speechOutputStatus }.first { it != SpeechOutputStatus.Speaking }
            }
        }
        conversationSession.openFollowUpWindow()
        startListening({ spoken ->
            if (!conversationSession.acceptsFollowUp()) {
                notice = "That contact choice timed out. Ask ZERO to call the contact again."
                return@startListening
            }
            val recipientDraft = pendingMessageRecipient
            if (recipientDraft != null) {
                pendingMessageRecipient = null
                pendingContactVoicePrompt = null
                pendingIntentWhatsApp = recipientDraft.copy(messageBody = spoken.trim(), sendImmediately = false)
                pendingIntentWhatsAppCandidates = emptyList()
                if (!contactPermissionGranted) contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                return@startListening
            }
            val contactManager = com.zero.assistant.data.ContactDisambiguationManager(context)
            val candidates = if (pendingIntentWhatsApp != null) {
                pendingIntentWhatsAppCandidates
            } else {
                pendingCallContactCandidates
            }
            val selected = contactManager.resolveSpokenChoice(spoken, candidates)
            if (selected == null) {
                notice = "I didn't match that choice. Tap a contact below or repeat the call request."
            } else if (pendingIntentWhatsApp != null) {
                finishWhatsAppMessage(selected)
            } else {
                finishContactCall(selected)
            }
        }, { isListening = it })
        kotlinx.coroutines.delay(com.zero.assistant.core.ConversationSessionManager.DEFAULT_FOLLOW_UP_WINDOW_MILLIS)
        if (conversationSession.acceptsFollowUp()) {
            conversationSession.completeIntent()
            stopListening()
            pendingContactVoicePrompt = null
            notice = "Contact selection timed out. Ask ZERO to call the contact again."
        }
    }

    fun answerOnlineQuestion(query: String) {
        val parsedIntent = LocalIntentParser(sosTriggerPhrase = SosGuardianExecutor(context).triggerPhrase()).parse(query)
        if (parsedIntent !is AssistantIntent.CloudQuery) {
            aiRequestScope.launch(Dispatchers.IO) {
                val localResult = IntentActionExecutor(context).execute(parsedIntent)
                val response = when (localResult) {
                    is IntentActionResult.Completed -> localResult.message
                    is IntentActionResult.NeedsUserAction -> localResult.message
                    is IntentActionResult.ScreenRequestStarted -> localResult.message
                }
                withContext(Dispatchers.Main) {
                    showResult(
                        query,
                        response,
                        speakResponse = (parsedIntent as? AssistantIntent.TriggerOfflineSos)?.silentMode != true,
                    )
                }
            }
            return
        }
        val apiAvailable = apiKeyManager.isEnabled() && apiKeyManager.hasEnabledKeys()
        if (!apiAvailable || !hasValidatedInternet(context)) {
            showResult(query, "Unable to answer.")
            return
        }
        if (speechOutput && thinkingCuesEnabled) {
            speak(ConversationalVoiceEngine.thinkingCue(ConversationalVoiceEngine.languageFor(query)))
        }
        onlineRequestRunning = true
        onlineRequestJob = aiRequestScope.launch {
            try {
                val response = if (universalAiClient.isPotentialDeviceAction(query)) {
                    val tool = universalAiClient.answerWithIntentBridge(query)
                    if (tool.action == "ANSWER") {
                        tool.answer
                    } else {
                        val localIntent = when (tool.action) {
                            "PLAY_MUSIC" -> AssistantIntent.ToggleMediaPlayback
                            "SEND_WHATSAPP" -> AssistantIntent.SendWhatsAppMessage(
                                recipientName = tool.recipient,
                                messageBody = tool.message,
                                sendImmediately = false,
                            )
                            "OPEN_APP" -> AssistantIntent.OpenApp(tool.appName)
                            "SAVE_MEMORY" -> AssistantIntent.SaveMemory(tool.memory)
                            else -> error("The API returned an unsupported local intent.")
                        }
                        val result = IntentActionExecutor(context).execute(localIntent)
                        showResult(query, when (result) {
                            is IntentActionResult.Completed -> result.message
                            is IntentActionResult.NeedsUserAction -> result.message
                            is IntentActionResult.ScreenRequestStarted -> result.message
                        })
                        return@launch
                    }
                } else {
                    universalAiClient.answer(query)
                }
                showResult(query, response)
            } catch (_: CancellationException) {
                showResult(query, "Request canceled.")
            } catch (failure: Exception) {
                showResult(query, "Unable to answer.")
            } finally {
                onlineRequestRunning = false
                onlineRequestJob = null
            }
        }
    }

    dispatchCommand = { command, onComplete ->
        dispatchCommandInternal(command, onComplete, true)
    }
    dispatchCommandInternal = commandDispatch@{ command, onComplete, allowActionBrain ->
        if (command.trim().lowercase(Locale.ROOT) in setOf("run my voice action", "run voice action", "voice action")) {
            val action = AssistantActionSettings.actionFor(context, AssistantTrigger.VOICE)
            if (action == AssistantAction.AUTO_CLICK_TARGET) {
                startListening({ spoken ->
                    if (isSpeechError(spoken)) notice = spoken
                    else dispatchCommandInternal("click $spoken", onComplete, false)
                }, { isListening = it })
                return@commandDispatch
            }
            val response = ActionExecutor.execute(context, action)
            showResult(command, response)
            onComplete?.invoke()
            return@commandDispatch
        }
        when (val offlineIntent = LocalIntentParser(sosTriggerPhrase = SosGuardianExecutor(context).triggerPhrase()).parse(command)) {
            is AssistantIntent.AdjustVolume,
            is AssistantIntent.AdjustBrightness,
            is AssistantIntent.ToggleConnectivity -> {
                val response = when (val result = IntentActionExecutor(context).execute(offlineIntent)) {
                    is IntentActionResult.Completed -> result.message
                    is IntentActionResult.NeedsUserAction -> result.message
                    is IntentActionResult.ScreenRequestStarted -> result.message
                }
                showResult(command, response)
                onComplete?.invoke()
                return@commandDispatch
            }
            is AssistantIntent.RecallPersonalMemory -> {
                aiRequestScope.launch {
                    val response = withContext(Dispatchers.IO) {
                        com.zero.assistant.data.OfflineDocVaultRepository(context).answer(offlineIntent.question)
                    }
                    showResult(command, response)
                    onComplete?.invoke()
                }
                return@commandDispatch
            }
            is AssistantIntent.ToggleFlashlight -> {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    pendingFlashlightCommand = if (offlineIntent.turnOn) "torch on" else "torch off"
                    pendingShortcutContinuation = onComplete
                    cameraPermission.launch(Manifest.permission.CAMERA)
                } else {
                    val result = IntentActionExecutor(context).execute(offlineIntent)
                    val response = when (result) {
                        is IntentActionResult.Completed -> result.message
                        is IntentActionResult.NeedsUserAction -> result.message
                        is IntentActionResult.ScreenRequestStarted -> result.message
                    }
                    showResult(command, response)
                    onComplete?.invoke()
                }
                return@commandDispatch
            }
            is AssistantIntent.SendWhatsAppMessage -> {
                pendingIntentWhatsAppContinuation = onComplete
                if (offlineIntent.messageBody.isBlank()) {
                    pendingMessageRecipient = offlineIntent
                    val prompt = "What should I message ${offlineIntent.recipientName}?"
                    showResult(command, prompt)
                    pendingContactVoicePrompt = prompt
                } else {
                    pendingIntentWhatsApp = offlineIntent
                    pendingIntentWhatsAppCandidates = emptyList()
                    pendingWhatsAppSearchComplete = false
                    if (!contactPermissionGranted) contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                }
                return@commandDispatch
            }
            is AssistantIntent.LogExpenseOrUdhaar,
            is AssistantIntent.QueryExpenseOrUdhaar,
            is AssistantIntent.SearchScreenshotOrClip,
            AssistantIntent.OpenRecentClipboard,
            is AssistantIntent.SaveCurrentPlaceZone,
            is AssistantIntent.TriggerOfflineSos -> {
                aiRequestScope.launch(Dispatchers.IO) {
                    val result = IntentActionExecutor(context).execute(offlineIntent)
                    val response = when (result) {
                        is IntentActionResult.Completed -> result.message
                        is IntentActionResult.NeedsUserAction -> result.message
                        is IntentActionResult.ScreenRequestStarted -> result.message
                    }
                    withContext(Dispatchers.Main) {
                        showResult(
                            command,
                            response,
                            speakResponse = (offlineIntent as? AssistantIntent.TriggerOfflineSos)?.silentMode != true,
                        )
                        onComplete?.invoke()
                    }
                }
                return@commandDispatch
            }
            is AssistantIntent.CallContact -> {
                pendingCallContactContinuation = onComplete
                pendingCallContact = offlineIntent.name
                pendingCallContactCandidates = emptyList()
                pendingCallContactSearchComplete = false
                if (!contactPermissionGranted) contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                return@commandDispatch
            }
            is AssistantIntent.CloudQuery -> Unit
            else -> {
                val result = IntentActionExecutor(context).execute(offlineIntent)
                val response = when (result) {
                    is IntentActionResult.Completed -> result.message
                    is IntentActionResult.NeedsUserAction -> result.message
                    is IntentActionResult.ScreenRequestStarted -> result.message
                }
                showResult(command, response)
                onComplete?.invoke()
                return@commandDispatch
            }
        }
        val deterministicCommand = CommandParser.parse(conversationMemory.resolveFollowUp(command))
        val isCompoundCommand = com.zero.assistant.core.MultitaskCommandExecutor.split(command).size > 1
        val isInstantCommand = deterministicCommand != AssistantCommand.Unsupported ||
            OnScreenActionParser.parse(command) != null
        if (allowActionBrain && actionBrainEngine.isActive && (isCompoundCommand || !isInstantCommand)) {
            aiRequestScope.launch {
                try {
                    val calls = actionBrainEngine.plan(conversationMemory.resolveFollowUp(command))
                    val plannedCommands = com.zero.assistant.core.MobileActionCommandRouter.toCommands(calls)
                    if (plannedCommands == null) {
                        if (calls.isNotEmpty()) {
                            showResult(command, "The offline action brain returned an unsupported action; trying ZERO's built-in parser.")
                        }
                        dispatchCommandInternal(command, onComplete, false)
                    } else {
                        val planned = plannedCommands.joinToString(" then ")
                        dispatchCommandInternal(planned, onComplete, false)
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    showResult(
                        command,
                        "The offline action brain failed (${failure.message ?: "model error"}); trying ZERO's built-in parser.",
                    )
                    dispatchCommandInternal(command, onComplete, false)
                }
            }
            return@commandDispatch
        }
        val steps = com.zero.assistant.core.MultitaskCommandExecutor.split(command)
        if (steps.size > 1) {
            var index = 0
            fun runNext() {
                if (index >= steps.size) {
                    showResult(command, "Completed ${steps.size} command steps.")
                    onComplete?.invoke()
                    return
                }
                val next = steps[index++]
                dispatchCommand(next, ::runNext)
            }
            runNext()
            return@commandDispatch
        }
        val parsed = CommandParser.parse(conversationMemory.resolveFollowUp(command))
        conversationMemory.remember(command, parsed)
        when (parsed) {
            is AssistantCommand.OpenSystemSettings -> {
                val response = openSettingsTarget(context, parsed.target)
                showResult(command, response); onComplete?.invoke()
            }
            is AssistantCommand.OpenApp -> {
                when (parsed.app) {
                    AppTarget.Scanner -> navigateTo(Page.Scanner)
                    AppTarget.Notes -> navigateTo(Page.Notes)
                    AppTarget.Vault -> navigateTo(Page.Vault)
                    else -> Unit
                }
                if (parsed.app in listOf(AppTarget.Scanner, AppTarget.Notes, AppTarget.Vault)) {
                    showResult(command, "Opening ${parsed.app.name}."); onComplete?.invoke()
                } else {
                    val response = openApp(context, parsed.app)
                    showResult(command, response); onComplete?.invoke()
                }
            }
            is AssistantCommand.CallNumber -> {
                pendingCallNumber = parsed.number
                pendingCallNumberContinuation = onComplete
            }
            is AssistantCommand.DraftCallContact -> {
                pendingCallContact = parsed.contact
                pendingCallContactContinuation = onComplete
                pendingCallContactCandidates = emptyList()
                pendingCallContactSearchComplete = false
                pendingCallContactSearchComplete = false
                if (!contactPermissionGranted) contactsPermission.launch(Manifest.permission.READ_CONTACTS)
            }
            is AssistantCommand.SearchYouTube -> {
                val response = openYouTubeSearch(context, parsed.query)
                showResult(command, response)
                onComplete?.invoke()
            }
            is AssistantCommand.DraftWhatsAppMessage -> {
                pendingWhatsAppDraft = parsed
                pendingWhatsAppContinuation = onComplete
            }
            is AssistantCommand.RunShortcut -> {
                val shortcut = shortcutRepository.all().firstOrNull { it.enabled && it.name.equals(parsed.name, ignoreCase = true) }
                if (shortcut == null) {
                    showResult(command, "I couldn't find an enabled shortcut named ${parsed.name}.")
                    onComplete?.invoke()
                } else executeShortcut(shortcut, context, dispatchCommand, { message -> showResult(command, message) }, { page = it }, onComplete ?: {})
            }
            is AssistantCommand.SaveNote -> runCatching { noteRepository.save(LocalNote(text = parsed.text)) }
                .onSuccess { showResult(command, "Saved that note on this device."); onComplete?.invoke() }
                .onFailure { showResult(command, it.message ?: "The note could not be saved."); onComplete?.invoke() }
            is AssistantCommand.DraftReminder -> {
                plannerDraftTitle = parsed.title
                navigateTo(Page.Planner)
                showResult(command, "Added the reminder title to the planner. Set its date and time to save it.")
                onComplete?.invoke()
            }
            AssistantCommand.ShowPlanner -> { navigateTo(Page.Planner); showResult(command, "Showing your planner."); onComplete?.invoke() }
            AssistantCommand.ShowNotes -> { navigateTo(Page.Notes); showResult(command, "Showing your notes."); onComplete?.invoke() }
            AssistantCommand.Identity -> { showResult(command, AssistantIdentity.RESPONSE); onComplete?.invoke() }
            AssistantCommand.ToggleFlashlight -> if (
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingFlashlightCommand = "torch"
                pendingShortcutContinuation = onComplete
                cameraPermission.launch(Manifest.permission.CAMERA)
            } else {
                val response = toggleFlashlight(context)
                showResult(command, response)
                onComplete?.invoke()
            }
            is AssistantCommand.SetFlashlight -> if (
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
            ) {
                pendingFlashlightCommand = command
                pendingShortcutContinuation = onComplete
                cameraPermission.launch(Manifest.permission.CAMERA)
            } else {
                executeCommand(context, command, history, lines, speak, speechOutput) { notice = it }
                onComplete?.invoke()
            }
            is AssistantCommand.AdjustVolume -> {
                showResult(command, adjustMediaVolume(context, parsed.increase))
                onComplete?.invoke()
            }
            is AssistantCommand.SetAudioMuted -> {
                val audio = context.getSystemService(android.media.AudioManager::class.java)
                val result = runCatching {
                    val direction = if (parsed.muted) android.media.AudioManager.ADJUST_MUTE else android.media.AudioManager.ADJUST_UNMUTE
                    audio?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, android.media.AudioManager.FLAG_SHOW_UI)
                    if (audio == null) "Audio controls are unavailable." else if (parsed.muted) "Media sound muted." else "Media sound unmuted."
                }.getOrElse { "Android could not change media sound: ${it.message ?: "audio unavailable"}." }
                showResult(command, result)
                onComplete?.invoke()
            }
            is AssistantCommand.CallControl -> {
                showResult(command, com.zero.assistant.call.ZeroCallManager.execute(context, parsed.action))
                onComplete?.invoke()
            }
            is AssistantCommand.Weather -> {
                aiRequestScope.launch {
                    val response = withContext(Dispatchers.IO) {
                        com.zero.assistant.data.LiveWeatherService(context).forecast(parsed.city)
                    }
                    showResult(command, response)
                    if (speechOutput) speak(response)
                    onComplete?.invoke()
                }
            }
            else -> {
                if (OnScreenActionParser.parse(command) != null) {
                    val accessibilityManager = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
                    val serviceEnabled = accessibilityManager
                        ?.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                        .orEmpty()
                        .any {
                            it.resolveInfo.serviceInfo.packageName == context.packageName &&
                                it.resolveInfo.serviceInfo.name == "com.zero.assistant.data.ZeroAccessibilityService"
                        }
                    when {
                        !accessibilityPreferences.getBoolean("assistant_edge_panel", false) ->
                            showResult(command, "Enable Assistant Edge Panel & Screen Actions in Settings to use screen actions.")
                        !serviceEnabled ->
                            showResult(command, "Enable ZERO in Android Accessibility settings before using screen actions.")
                        else -> {
                            WakeWordSettings.requestOnScreenAction(context, command)
                            showResult(command, "Requested the screen action: $command")
                        }
                    }
                    onComplete?.invoke()
                } else {
                    val apiReady = apiKeyManager.isEnabled() && apiKeyManager.hasEnabledKeys()
                    val route = AssistantResponseRouter.select(
                        command = parsed,
                        onlineEnabled = apiReady,
                        keyConfigured = apiReady,
                        endpointValid = apiReady,
                        internetAvailable = hasValidatedInternet(context),
                    )
                    if (route == AssistantResponseRoute.ConfirmOnline) {
                        pendingOnlineQuestion = command
                        pendingOnlineContinuation = onComplete
                    } else {
                        executeCommand(context, command, history, lines, speak, speechOutput) { notice = it }
                        onComplete?.invoke()
                    }
                }
            }
        }
    }
    val runCommand: (String) -> Unit = { dispatchCommand(it, null) }
    startContinuousTalk = {
        continuousTalkActive = true
        if (!conversationSession.acceptsFollowUp()) conversationSession.openFollowUpWindow()
        startListening({ spoken ->
            when {
                conversationSession.isStopCommand(spoken) -> {
                    continuousTalkActive = false
                    conversationSession.completeIntent()
                    notice = "Continuous Talk stopped."
                }
                isContinuousTalkSilence(spoken) -> {
                    if (conversationSession.acceptsFollowUp()) {
                        continuousTalkRevision++
                    } else {
                        continuousTalkActive = false
                        stopListening()
                        notice = "Continuous Talk ended after 12 seconds without another command."
                    }
                }
                isSpeechError(spoken) -> {
                    continuousTalkActive = false
                    conversationSession.completeIntent()
                    notice = spoken
                }
                else -> {
                    conversationSession.completeIntent()
                    notice = null
                    dispatchCommand(spoken) { continuousTalkRevision++ }
                }
            }
        }, { isListening = it })
    }
    LaunchedEffect(
        continuousTalkActive,
        continuousTalkRevision,
        page,
        speechOutputStatus,
        onlineRequestRunning,
        pendingContactVoicePrompt,
        pendingMessageRecipient,
        pendingCallContact,
        pendingIntentWhatsApp,
        pendingOnlineQuestion,
    ) {
        if (!continuousTalkActive) return@LaunchedEffect
        if (page != Page.Home) {
            continuousTalkActive = false
            stopListening()
            return@LaunchedEffect
        }
        if (pendingContactVoicePrompt != null || pendingMessageRecipient != null ||
            pendingCallContact != null || pendingIntentWhatsApp != null || pendingOnlineQuestion != null
        ) {
            return@LaunchedEffect
        }
        if (continuousTalkRevision == 0) {
            val remaining = conversationSession.remainingMillis()
            if (remaining > 0L) delay(remaining)
            if (continuousTalkActive && !conversationSession.acceptsFollowUp()) {
                continuousTalkActive = false
                stopListening()
                notice = "Continuous Talk ended after 12 seconds without another command."
            }
            return@LaunchedEffect
        }
        if (onlineRequestRunning) {
            snapshotFlow { onlineRequestRunning }.first { !it }
        }
        if (speechOutput && speechOutputStatus == SpeechOutputStatus.Speaking) {
            snapshotFlow { speechOutputStatus }.first { it != SpeechOutputStatus.Speaking }
        }
        startContinuousTalk()
        val remaining = conversationSession.remainingMillis()
        if (remaining > 0L) delay(remaining)
        if (continuousTalkActive && !conversationSession.acceptsFollowUp()) {
            continuousTalkActive = false
            stopListening()
            notice = "Continuous Talk ended after 12 seconds without another command."
        }
    }
    fun onNotificationReply(item: ImportantNotificationItem, useAiDraft: Boolean) {
        if (useAiDraft) {
            val result = NotificationReplyExecutor(context).reply(item.key, "", useAiDraft)
            notice = result.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "AI reply could not be sent." },
            )
            return
        }
        startListening({ spoken ->
            val parsed = LocalIntentParser(sosTriggerPhrase = SosGuardianExecutor(context).triggerPhrase()).parse(spoken)
            val replyIntent = if (parsed is AssistantIntent.ReplyToNotification) {
                parsed.copy(targetAppOrSender = item.key)
            } else {
                AssistantIntent.ReplyToNotification(item.key, spoken)
            }
            when (val result = IntentActionExecutor(context).execute(replyIntent)) {
                is IntentActionResult.Completed -> notice = result.message
                is IntentActionResult.NeedsUserAction -> notice = result.message
                is IntentActionResult.ScreenRequestStarted -> notice = result.message
            }
        }, { isListening = it })
    }
    DisposableEffect(page) {
        val window = (context as? android.app.Activity)?.window
        if (page == Page.Vault) window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(voiceCommand, wakePipelineCommand) {
        voiceCommand?.let {
            page = Page.Home
            val isWakePipelineCommand = wakePipelineCommand
            if (!isWakePipelineCommand) {
                continuousTalkActive = true
                continuousTalkRevision = 0
            }
            conversationSession.completeIntent()
            dispatchCommand(it) {
                if (isWakePipelineCommand) {
                    if (speechOutput) {
                        aiRequestScope.launch {
                            val began = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                                snapshotFlow { speechOutputStatus }
                                    .first { it == SpeechOutputStatus.Speaking || it is SpeechOutputStatus.SpeakFailed }
                            }
                            if (began == SpeechOutputStatus.Speaking) {
                                kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                                    snapshotFlow { speechOutputStatus }.first { it != SpeechOutputStatus.Speaking }
                                }
                            }
                            context.sendBroadcast(
                                Intent(WakeWordSettings.ACTION_COMMAND_COMPLETE).setPackage(context.packageName),
                            )
                        }
                    } else {
                        context.sendBroadcast(
                            Intent(WakeWordSettings.ACTION_COMMAND_COMPLETE).setPackage(context.packageName),
                        )
                    }
                } else {
                    continuousTalkRevision++
                }
            }
            onVoiceCommandConsumed()
            onWakePipelineCommandConsumed()
        }
    }
    LaunchedEffect(requestedPage) {
        requestedPage?.let { pageName ->
            runCatching { Page.valueOf(pageName) }.getOrNull()?.let { page = it }
            onPageRequestConsumed()
        }
    }
    LaunchedEffect(speechOutputStatus, selectedTtsVoiceId, offlineTtsVoices) {
        val selectedVoiceId = selectedTtsVoiceId
        if (speechOutputStatus is SpeechOutputStatus.Ready && selectedVoiceId != null) {
            if (offlineTtsVoices.any { it.id == selectedVoiceId } && !selectTtsVoice(selectedVoiceId)) {
                selectedTtsVoiceId = null
                ttsPreferences.edit().remove("voice_id").apply()
            }
        }
    }

    ZeroTheme(themeMode) {
        val background = MaterialTheme.colorScheme.background
        Scaffold(containerColor = background, topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            when (page) {
                                Page.Home -> "ZERO-Assist"
                                Page.Phone -> "ZERO Call"
                                Page.Settings -> "System Settings"
                                Page.SpeechModels -> "Voice Library"
                                Page.VoiceStudio -> "Offline Voice Studio"
                                Page.Scanner -> "Offline OCR"
                                Page.Planner -> "Planner"
                                Page.BatteryAlerts -> "Battery Alerts"
                                Page.Notes -> "Notes"
                                Page.MyShortcuts -> "My Shortcuts"
                                Page.LocalUtilities -> "Local utilities"
                                Page.Dashboard -> "Privacy & system"
                                Page.Vault -> "ZERO Vault"
                                Page.Emergency -> "Emergency Quick Mode"
                                Page.Diagnostics -> "System Health & Diagnostics"
                                Page.TriggerTest -> "Gesture & Shortcut Test"
                                else -> page.name
                            },
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp,
                        )
                        if (page == Page.Home) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primaryContainer,
                            ) {
                                Text(
                                    "OFFLINE READY",
                                    Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                },
                navigationIcon = {
                    if (page != Page.Home) {
                        IconButton(onClick = {
                            if (page == Page.Settings && settingsSection != SettingsSection.Hub) settingsSection = SettingsSection.Hub
                            else navigateBack()
                        }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    }
                },
                actions = {
                    if (page == Page.Home) {
                        IconButton(onClick = { navigateTo(Page.Settings) }) { Icon(Icons.Default.Settings, "Settings") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = background),
            )
        }) { padding ->
            when (page) {
                Page.Home -> HomeScreen(
                    Modifier.padding(padding), lines, input, { input = it }, notice,
                    recognitionState, isListening || wakeWordActive,
                    orbActivity = when {
                        speechOutputStatus == SpeechOutputStatus.Speaking -> OrbActivity.Speaking
                        isListening || wakeWordActive -> OrbActivity.Listening
                        onlineRequestRunning || recognitionState is OfflineRecognitionState.LoadingModel -> OrbActivity.Processing
                        else -> OrbActivity.Idle
                    },
                    reducedMotion = reducedMotion,
                    avatarStyle = homeAvatarStyle,
                    batteryStatus = batteryStatus,
                    wakeWordEnabled = wakeWordEnabled,
                    wakeWordServiceActive = wakeWordActive,
                    wakeWordError = wakeWordError,
                    importantNotifications = importantNotifications,
                    onToggleWakeWord = {
                        if (!wakeWordEnabled) {
                            requestWakeWordStart()
                        } else {
                            stopBackgroundListening()
                            if (isListening) stopListening()
                        }
                    },
                    onSend = {
                        val command = input.trim()
                        if (command.isNotEmpty()) {
                            input = ""
                            notice = null
                            runCommand(command)
                        }
                    },
                    onMic = {
                        if (continuousTalkActive) {
                            continuousTalkActive = false
                            stopListening()
                            notice = "Continuous Talk stopped."
                        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            continuousTalkRevision = 0
                            startContinuousTalk()
                        } else microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onStopListening = {
                        continuousTalkActive = false
                        if (wakeWordEnabled) stopBackgroundListening()
                        stopListening()
                    },
                    onSuggestion = { suggestion -> runCommand(suggestion.command) },
                    onNotificationReply = ::onNotificationReply,
                    onNavigate = { navigateTo(it) },
                    onAvatarSettings = {
                        navigateTo(Page.Settings)
                        settingsSection = SettingsSection.FloatingBot
                    },
                    onAvatarStyleSelected = { style ->
                        BotAvatarPreferences.saveStyle(context, style)
                        homeAvatarStyle = style
                    },
                )
                Page.Phone -> PhoneHubScreen(Modifier.padding(padding))
                Page.History -> HistoryScreen(Modifier.padding(padding), history.recent(), onClear = { history.clear(); notice = "History cleared from this device." }, notice = notice)
                Page.Settings -> CapsuleSettingsScreen(
                        modifier = Modifier.padding(padding),
                        section = settingsSection,
                        onSection = { settingsSection = it },
                        speechOutput = speechOutput,
                        onSpeechOutput = { speechOutput = it },
                        thinkingCuesEnabled = thinkingCuesEnabled,
                        onThinkingCues = {
                            thinkingCuesEnabled = it
                            ttsPreferences.edit().putBoolean("thinking_cues", it).apply()
                        },
                        speechLanguageTag = speechLanguageTag,
                        onSpeechLanguage = {
                            speechLanguageTag = it
                            selectedTtsVoiceId = null
                            ttsPreferences.edit().remove("voice_id").apply()
                            setSpeechLanguage(if (it == "hi-IN") SpeechLanguage.Hindi else SpeechLanguage.English)
                        },
                        speechOutputStatus = speechOutputStatus,
                        onTestSpeech = { language ->
                            speechLanguageTag = language.tag
                            setSpeechLanguage(language)
                            testSpeech(language)
                        },
                        onStopSpeech = stopSpeech,
                    wakeWordEnabled = wakeWordEnabled,
                    wakeWordActive = wakeWordActive,
                    wakeWordError = wakeWordError,
                    wakeWordPhrases = wakeWordPhrases,
                    wakeWordLastDetection = wakeWordLastDetection,
                    microphonePermissionGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                    onWakeWordPhrasesChanged = {
                        wakeWordPhrases = it
                        WakeWordSettings.setPhrases(context, it)
                    },
                    onWakeWordEnabled = { enabled ->
                        if (enabled) requestWakeWordStart() else {
                            pendingWakeStart = false
                            batteryPermissionDialog = false
                            stopBackgroundListening()
                            if (isListening) stopListening()
                        }
                    },
                    reducedMotion = reducedMotion,
                    onReducedMotion = {
                        reducedMotion = it
                        accessibilityPreferences.edit().putBoolean("reduced_motion", it).apply()
                    },
                    apiKeyManager = apiKeyManager,
                    onNavigate = { navigateTo(it) },
                    onRequestShakeCameraPermission = { cameraPermission.launch(Manifest.permission.CAMERA) },
                    themeMode = themeMode,
                    onThemeMode = { mode ->
                        themeMode = mode
                        themePreferences.setMode(mode)
                    },
                    vaultVisible = vaultVisible,
                    onVaultVisible = { visible ->
                        vaultVisible = visible
                        privacyPreferences.edit().putBoolean(VaultVisibility.PREF_VISIBLE, visible).apply()
                        if (!visible && page == Page.Vault) page = Page.Settings
                    },
                )
                Page.SpeechModels -> VoiceLibraryScreen(
                    modifier = Modifier.padding(padding),
                    sttManager = modelManager,
                    voiceModelManager = voiceModelManager,
                    humanoidTtsManager = humanoidTtsManager,
                    actionBrainEngine = actionBrainEngine,
                    refreshTtsVoices = refreshTtsVoices,
                    prepareForVoiceModelRemoval = prepareForVoiceModelRemoval,
                    prepareForHumanoidVoiceRemoval = prepareForHumanoidVoiceRemoval,
                    onModelRemoved = {
                        refreshTtsVoices()
                        if (selectedTtsVoiceId?.startsWith("kokoro:") == true) {
                            selectedTtsVoiceId = null
                            ttsPreferences.edit().remove("voice_id").apply()
                        }
                    },
                    onHumanoidVoiceRemoved = { voiceId ->
                        refreshTtsVoices()
                        if (selectedTtsVoiceId == voiceId) {
                            selectedTtsVoiceId = null
                            ttsPreferences.edit().remove("voice_id").apply()
                        }
                    },
                    onHumanoidVoiceInstalled = refreshTtsVoices,
                    selectedTtsVoiceId = selectedTtsVoiceId,
                    speechOutputStatus = speechOutputStatus,
                    wakeWordEnabled = wakeWordEnabled,
                    wakeWordActive = wakeWordActive,
                    wakeWordError = wakeWordError,
                    wakeWordLastDetection = wakeWordLastDetection,
                    microphonePermissionGranted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED,
                    onWakeWordEnabled = { enabled ->
                        if (enabled) requestWakeWordStart() else {
                            pendingWakeStart = false
                            batteryPermissionDialog = false
                            stopBackgroundListening()
                            if (isListening) stopListening()
                        }
                    },
                    onSelectTtsVoice = { voiceId ->
                        if (selectTtsVoice(voiceId)) {
                            selectedTtsVoiceId = voiceId
                            ttsPreferences.edit().putString("voice_id", voiceId).apply()
                            true
                        } else false
                    },
                    onPreviewTtsVoice = { voiceId ->
                        val voice = offlineTtsVoices.firstOrNull { it.id == voiceId }
                        if ((voice == null && !voiceId.startsWith("kokoro:")) || !selectTtsVoice(voiceId)) {
                            notice = "This voice could not be selected for preview."
                        } else {
                            selectedTtsVoiceId = voiceId
                            ttsPreferences.edit().putString("voice_id", voiceId).apply()
                            if (!previewTtsVoice(voiceId)) {
                                notice = "This voice could not start preview playback."
                            }
                        }
                    },
                )
                Page.VoiceStudio -> VoiceStudioScreen(
                    modifier = Modifier.padding(padding),
                    speechStatus = speechOutputStatus,
                    startListening = startListening,
                    stopListening = stopListening,
                    speak = speak,
                    stopSpeech = stopSpeech,
                )
                Page.CustomWakeWords -> CustomWakeWordScreen(
                    modifier = Modifier.padding(padding),
                    onTestMic = { onResult ->
                        startListening({ text -> onResult(text) }, {})
                    },
                )
                Page.Scanner -> ScannerScreen(
                    Modifier.padding(padding),
                    noteRepository,
                    vaultManager,
                    onSpeak = speak,
                )
                Page.Planner -> PlannerScreen(
                    modifier = Modifier.padding(padding),
                    initialTitle = plannerDraftTitle,
                    onInitialTitleConsumed = { plannerDraftTitle = null },
                    repository = reminderRepository,
                    scheduler = reminderScheduler,
                    notificationsGranted = notificationsGranted,
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else notificationsGranted = true
                    },
                    onCreateFromVoice = { fillTitle ->
                        plannerVoiceCallback = fillTitle
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            plannerVoiceCallback = null
                            startListening({ fillTitle(it) }, { isListening = it })
                        } else plannerMicrophonePermission.launch(Manifest.permission.RECORD_AUDIO)
                    },
                )
                Page.BatteryAlerts -> BatteryAlertsScreen(
                    modifier = Modifier.padding(padding),
                    status = batteryStatus,
                    settings = batteryAlertManager.settings(),
                    notificationsGranted = notificationsGranted,
                    onSettingsChanged = batteryAlertManager::updateSettings,
                    onRequestNotifications = {
                        if (Build.VERSION.SDK_INT >= 33) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else notificationsGranted = true
                    },
                )
                Page.Notes -> NotesScreen(Modifier.padding(padding), noteRepository)
                Page.LocalUtilities -> LocalUtilitiesScreen(Modifier.padding(padding), noteRepository)
                Page.MyShortcuts -> MyShortcutsScreen(Modifier.padding(padding), shortcutRepository) { shortcut ->
                    executeShortcut(shortcut, context, dispatchCommand, { message ->
                        lines.add(ChatLine(true, message))
                        if (speechOutput) speak(message)
                    }, { destination ->
                        page = destination
                    }) {}
                }
                Page.Dashboard -> PrivacyDashboardScreen(
                    modifier = Modifier.padding(padding),
                    modelManager = modelManager,
                    activeModelId = activeModelId,
                    microphoneGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
                    cameraGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
                    callGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED,
                    notificationsGranted = notificationsGranted,
                    listening = isListening,
                    batteryStatus = batteryStatus,
                    historyCount = history.recent().size,
                    reminderCount = reminderRepository.all().size,
                    noteCount = noteRepository.all().size,
                    shortcutCount = shortcutRepository.all().count { it.enabled },
                    onClearHistory = { history.clear(); notice = "History cleared from this device." },
                    onOpenAppSettings = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                        }.onFailure { notice = "Android app settings could not be opened." }
                    },
                    onNavigate = { navigateTo(it) },
                )
                Page.Vault -> VaultScreen(Modifier.padding(padding), vaultManager)
                Page.Emergency -> EmergencyScreen(Modifier.padding(padding))
                Page.Diagnostics -> SelfDiagnosticsScreen(
                    Modifier.padding(padding),
                    vaultManager,
                    activeModelId,
                    modelManager,
                    voiceModelManager,
                    humanoidTtsManager,
                )
                Page.TriggerTest -> TriggerTestScreen(Modifier.padding(padding))
                Page.Help -> TextPage(
                    Modifier.padding(padding),
                    "Help and troubleshooting",
                    "Try commands like:\n\n• Open YouTube / YouTube kholo\n• Torch chalu karo / Torch band karo\n• Abhi kitne baje hain? / battery status\n• note buy milk\n• remind me to call Sam, then set its date and time in Planner\n• planner / notes\n• call followed by a phone number (ZERO asks you to confirm)\n\nTo enable background wake listening, open Settings, enable Background wake listening, and grant microphone, notification, and battery-optimization permissions. Keep the persistent ZERO notification visible; its Stop action ends microphone use. Sherpa recognizes the included English wake phrases and an installed offline Sherpa STT model transcribes commands. Android and device manufacturers may pause or stop microphone use because of battery management, privacy controls, force-stop, or reboot policy. After reboot, Android requires you to tap a notification and reopen ZERO before microphone capture resumes. Speech transcripts and actions are handled locally; unsupported or sensitive commands may require review in ZERO.",
                    footer = {
                        TextButton(onClick = { commandGuideVisible = true }) { Text("Open interactive command guide") }
                    },
                )
                Page.Privacy -> PrivacyPolicyScreen(Modifier.padding(padding))
                Page.Terms -> TextPage(Modifier.padding(padding), "Terms of Use", "ZERO is provided as-is for personal use. Speech recognition uses Sherpa keyword spotting for the included English wake phrases and an installed offline Sherpa STT model for commands. Speech accuracy depends on language, microphone, and device performance. Spoken output uses downloaded Sherpa voices or Edge-TTS when online. Optional online AI sends text to a provider only after confirmation and requires the user to configure and trust that provider; the provider's own terms and data handling apply. Reminder delivery may be delayed or suppressed by Android power management, notification permission, or force-stop. External app launches, flashlight hardware, and calls depend on the device. ZERO confirms a target number before direct-call permission; if permission or calling is unavailable, it opens the dialer for review.")
                Page.About -> AboutScreen(
                    modifier = Modifier.padding(padding),
                    appVersion = BuildConfig.VERSION_NAME,
                    activeModelId = activeModelId,
                    onOpenPrivacyPolicy = { navigateTo(Page.Privacy) },
                )
            }
        }
        if (commandGuideVisible) {
            CommandGuideBottomSheet(
                onDismiss = { commandGuideVisible = false },
                onTryNow = { command ->
                    commandGuideVisible = false
                    navigateTo(Page.Home)
                    runCommand(command)
                },
            )
        }
        if (batteryPermissionDialog) {
            AlertDialog(
                onDismissRequest = {
                    batteryPermissionDialog = false
                    pendingWakeStart = false
                },
                title = { Text("Allow screen-off wake listening") },
                text = {
                    Text("Android battery optimization can stop microphone monitoring while the screen is off. Allow ZERO-Assist to be exempt before wake listening starts.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        batteryPermissionDialog = false
                        awaitingBatteryReturn = true
                        try {
                            com.zero.assistant.wakeword.BatteryOptimizationHelper.request(context)
                        } catch (failure: Exception) {
                            awaitingBatteryReturn = false
                            pendingWakeStart = false
                            val reason = failure.message
                                ?: "Android could not open battery optimization settings."
                            WakeWordSettings.setEnabled(context, false)
                            WakeWordSettings.setActive(context, false, reason)
                            wakeSetupIssue = reason
                        }
                    }) { Text("Continue") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        batteryPermissionDialog = false
                        pendingWakeStart = false
                        val reason = "Battery optimization exemption was declined. Wake-word listening remains off."
                        WakeWordSettings.setEnabled(context, false)
                        WakeWordSettings.setActive(context, false, reason)
                        wakeSetupIssue = reason
                    }) { Text("Not now") }
                },
            )
        }
        if (wakePrecheckRunning) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Checking voice models") },
                text = { Text("Verifying the bundled Sherpa wake model and installed offline Sherpa STT/TTS models.") },
                confirmButton = {
                    TextButton(onClick = {}, enabled = false) { Text("Checking…") }
                },
            )
        }
        wakeSetupIssue?.let { issue ->
            val needsModels = issue.contains("model", ignoreCase = true)
            AlertDialog(
                onDismissRequest = { wakeSetupIssue = null },
                title = { Text(if (needsModels) "Finish voice model setup" else "Wake-word activation failed") },
                text = { Text(issue) },
                confirmButton = {
                    TextButton(onClick = {
                        wakeSetupIssue = null
                        if (needsModels) navigateTo(Page.SpeechModels)
                    }) { Text(if (needsModels) "Open Voice Library" else "OK") }
                },
                dismissButton = {
                    if (needsModels) {
                        TextButton(onClick = { wakeSetupIssue = null }) { Text("Later") }
                    }
                },
            )
        }
        pendingCallNumber?.let { number ->
            AlertDialog(
                onDismissRequest = {
                    pendingCallNumber = null
                    pendingCallNumberContinuation = null
                },
                title = { Text("Confirm call") },
                text = { Text("ZERO is ready to call $number. Confirm that this is the intended number.") },
                confirmButton = {
                    TextButton(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                            pendingCallNumber = null
                            executeCommand(context, "call $number", history, lines, speak, speechOutput, allowDirectCall = true) { notice = it }
                            val continuation = pendingCallNumberContinuation
                            pendingCallNumberContinuation = null
                            continuation?.invoke()
                        } else callPermission.launch(Manifest.permission.CALL_PHONE)
                    }) { Text("Continue") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingCallNumber = null
                        pendingCallNumberContinuation = null
                    }) { Text("Cancel") }
                },
            )
        }
        pendingCallContact?.let { contact ->
            AlertDialog(
                onDismissRequest = {
                    pendingCallContact = null
                    pendingCallContactContinuation = null
                    pendingCallContactCandidates = emptyList()
                    pendingCallContactSearchComplete = false
                    pendingContactVoicePrompt = null
                    conversationSession.completeIntent()
                },
                title = { Text(if (pendingCallContactCandidates.size > 1) "Choose a contact" else "Review call request") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        when {
                            !contactPermissionGranted -> Text("Allow Contacts access so ZERO can find $contact. Your contacts remain on this device.")
                            pendingCallContactCandidates.isEmpty() && !pendingCallContactSearchComplete -> Text("Searching contacts for $contact…")
                            pendingCallContactCandidates.isEmpty() -> Text("I couldn't find $contact in your contacts.")
                            pendingCallContactCandidates.size > 1 -> Text(
                                "Multiple contacts found for $contact. Say “First” or a contact name, or choose below.",
                            )
                            else -> Text("Choose ${pendingCallContactCandidates.first().displayName} to open the dialer for review.")
                        }
                        pendingCallContactCandidates.forEachIndexed { index, candidate ->
                            TextButton(
                                onClick = { finishContactCall(candidate) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("${index + 1}. ${candidate.displayName}", modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                },
                confirmButton = {
                    if (!contactPermissionGranted) {
                        TextButton(onClick = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow Contacts") }
                    } else {
                        TextButton(onClick = {
                            pendingCallContact = null
                            pendingCallContactContinuation = null
                            pendingContactVoicePrompt = null
                            pendingCallContactCandidates = emptyList()
                            pendingCallContactSearchComplete = false
                            conversationSession.completeIntent()
                        }) { Text("Cancel") }
                    }
                },
            )
        }
        pendingIntentWhatsApp?.let { intent ->
            AlertDialog(
                onDismissRequest = {
                    pendingIntentWhatsApp = null
                    pendingIntentWhatsAppContinuation = null
                    pendingIntentWhatsAppCandidates = emptyList()
                    pendingWhatsAppSearchComplete = false
                    pendingContactVoicePrompt = null
                    conversationSession.completeIntent()
                },
                title = { Text("Choose WhatsApp contact") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        when {
                            !contactPermissionGranted -> Text("Allow Contacts access so ZERO can find ${intent.recipientName}.")
                            pendingIntentWhatsAppCandidates.isEmpty() && !pendingWhatsAppSearchComplete -> Text("Searching contacts for ${intent.recipientName}…")
                            pendingIntentWhatsAppCandidates.size > 1 -> Text(
                                "Multiple contacts found. Say “First” or a contact name, or choose below. Review the message in WhatsApp before sending.",
                            )
                            else -> Text("Open a WhatsApp draft for ${pendingIntentWhatsAppCandidates.first().displayName}? You will review and send it in WhatsApp.")
                        }
                        pendingIntentWhatsAppCandidates.forEachIndexed { index, candidate ->
                            TextButton(
                                onClick = { finishWhatsAppMessage(candidate) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("${index + 1}. ${candidate.displayName}", modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                },
                confirmButton = {
                    if (!contactPermissionGranted) {
                        TextButton(onClick = { contactsPermission.launch(Manifest.permission.READ_CONTACTS) }) { Text("Allow Contacts") }
                    } else {
                        TextButton(onClick = {
                            pendingIntentWhatsApp = null
                            pendingIntentWhatsAppContinuation = null
                            pendingIntentWhatsAppCandidates = emptyList()
                            pendingWhatsAppSearchComplete = false
                            pendingContactVoicePrompt = null
                            conversationSession.completeIntent()
                        }) { Text("Cancel") }
                    }
                },
            )
        }
        pendingWhatsAppDraft?.let { draft ->
            AlertDialog(
                onDismissRequest = {
                    pendingWhatsAppDraft = null
                    pendingWhatsAppContinuation = null
                },
                title = { Text("Review WhatsApp message") },
                text = { Text("Open WhatsApp with this draft for ${draft.contact}? You will choose the conversation and press Send in WhatsApp.\n\n${draft.message}") },
                confirmButton = {
                    TextButton(onClick = {
                        pendingWhatsAppDraft = null
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, draft.message)
                            setPackage("com.whatsapp")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        val opened = runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, "Choose WhatsApp conversation"))
                            showResult("WhatsApp message draft for ${draft.contact}", "Opened the WhatsApp draft. Select ${draft.contact} and tap Send to send the message.")
                            true
                        }.getOrElse {
                            notice = "WhatsApp could not open the message draft. No message was sent."
                            false
                        }
                        val continuation = pendingWhatsAppContinuation
                        pendingWhatsAppContinuation = null
                        if (opened) continuation?.invoke()
                    }) { Text("Open draft") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingWhatsAppDraft = null
                        pendingWhatsAppContinuation = null
                    }) { Text("Cancel") }
                },
            )
        }
        pendingOnlineQuestion?.let { query ->
            val host = runCatching {
                java.net.URI(apiKeyManager.enabledEntries().firstOrNull()?.baseUrl).host
            }.getOrNull().orEmpty()
            AlertDialog(
                onDismissRequest = {
                    pendingOnlineQuestion = null
                    pendingOnlineContinuation?.invoke()
                    pendingOnlineContinuation = null
                    executeCommand(context, query, history, lines, speak, speechOutput) { notice = it }
                },
                title = { Text("Send text to online AI?") },
                text = {
                    Text("ZERO will send only this question over HTTPS${if (host.isNotBlank()) " to $host" else ""}. Microphone audio and local history are not sent. Choose Stay offline to cancel transmission.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        pendingOnlineQuestion = null
                        pendingOnlineContinuation?.invoke()
                        pendingOnlineContinuation = null
                        answerOnlineQuestion(query)
                    }) { Text("Send text") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        pendingOnlineQuestion = null
                        pendingOnlineContinuation?.invoke()
                        pendingOnlineContinuation = null
                        executeCommand(context, query, history, lines, speak, speechOutput) { notice = it }
                    }) { Text("Stay offline") }
                },
            )
        }
        if (onlineRequestRunning) {
            AlertDialog(
                onDismissRequest = { onlineRequestJob?.cancel() },
                title = { Text("Online AI is responding") },
                text = { Text("The request is in progress. You can cancel it. Microphone audio is never sent.") },
                confirmButton = { TextButton(onClick = { onlineRequestJob?.cancel() }) { Text("Cancel request") } },
            )
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun HomeScreen(
    modifier: Modifier,
    lines: List<ChatLine>,
    input: String,
    onInput: (String) -> Unit,
    notice: String?,
    recognitionState: OfflineRecognitionState,
    isListening: Boolean,
    orbActivity: OrbActivity,
    reducedMotion: Boolean,
    avatarStyle: BotAvatarStyle,
    batteryStatus: BatteryStatus,
    wakeWordEnabled: Boolean,
    wakeWordServiceActive: Boolean,
    wakeWordError: String?,
    importantNotifications: List<ImportantNotificationItem>,
    onToggleWakeWord: () -> Unit,
    onSend: () -> Unit,
    onMic: () -> Unit,
    onStopListening: () -> Unit,
    onSuggestion: (HomeSuggestion) -> Unit,
    onNotificationReply: (ImportantNotificationItem, Boolean) -> Unit,
    onNavigate: (Page) -> Unit,
    onAvatarSettings: () -> Unit,
    onAvatarStyleSelected: (BotAvatarStyle) -> Unit,
) {
    var showKeyboard by rememberSaveable { mutableStateOf(false) }
    var importantExpanded by rememberSaveable { mutableStateOf(true) }
    var showOrbStyleSwitcher by rememberSaveable { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val latestAssistantResponse = lines.lastOrNull { it.fromZero }?.text
    val emotionCue = remember(latestAssistantResponse) { inferOrbEmotionCue(latestAssistantResponse) }
    val hasUnreadCallAlert = importantNotifications.any { item ->
        val source = "${item.appName} ${item.packageName}".lowercase()
        val text = item.messageText.lowercase()
        (source.contains("phone") || source.contains("dialer") || source.contains("telecom")) &&
            (text.contains("missed call") || text.contains("voicemail"))
    }
    val suggestions = remember {
        HomeSuggestionCatalog.primary + listOf(
            HomeSuggestion("UPI Scanner", "open scanner"),
            HomeSuggestion("Torch", "toggle torch"),
            HomeSuggestion("Screen Summary", "summarize screen"),
            HomeSuggestion("Driving Mode", "driving mode"),
            HomeSuggestion("Memory Vault", "open vault"),
        ) + HomeSuggestionCatalog.more
    }
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = 16.dp).padding(bottom = 96.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.08f),
                                Color.Transparent,
                            ),
                        ),
                        RoundedCornerShape(24.dp),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(260.dp).combinedClickable(
                        role = Role.Button,
                        onClick = { if (isListening) onStopListening() else onMic() },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showOrbStyleSwitcher = true
                        },
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    BotAvatarFace(
                        style = avatarStyle,
                        state = if (wakeWordError != null || notice != null) {
                            BotOverlayState.SAD
                        } else {
                            when (orbActivity) {
                                OrbActivity.Idle -> BotOverlayState.IDLE
                                OrbActivity.Listening -> BotOverlayState.LISTENING
                                OrbActivity.Processing -> BotOverlayState.THINKING
                                OrbActivity.Speaking -> BotOverlayState.SPEAKING
                            }
                        },
                        modifier = Modifier.size(210.dp),
                        amplitude = if (orbActivity == OrbActivity.Speaking) 0.72f else 0f,
                        reduceMotion = reducedMotion,
                    )
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)
                            .clickable(onClick = onAvatarSettings),
                        shape = RoundedCornerShape(50),
                        color = Color(0xDD080A0F),
                        border = BorderStroke(1.dp, Color(0xFF25DCD3).copy(alpha = 0.5f)),
                    ) {
                        Text(
                            "BOT FACE & STYLE",
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                if (showOrbStyleSwitcher) {
                    Surface(
                        modifier = Modifier.align(Alignment.Center).width(232.dp),
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0xF510141D),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                        shadowElevation = 18.dp,
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "ORB DESIGNS",
                                    modifier = Modifier.weight(1f),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                )
                                TextButton(onClick = { showOrbStyleSwitcher = false }) { Text("Close") }
                            }
                            LazyColumn(
                                modifier = Modifier.heightIn(max = 300.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                items(BotAvatarStyle.entries.toList(), key = BotAvatarStyle::name) { style ->
                                    Row(
                                        Modifier.fillMaxWidth().clickable {
                                            onAvatarStyleSelected(style)
                                            showOrbStyleSwitcher = false
                                        }.padding(horizontal = 4.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        RadioButton(
                                            selected = avatarStyle == style,
                                            onClick = {
                                                onAvatarStyleSelected(style)
                                                showOrbStyleSwitcher = false
                                            },
                                        )
                                        Text(
                                            style.title,
                                            color = Color.White,
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val activityMessage = when (orbActivity) {
                OrbActivity.Idle -> "ZERO READY · OFFLINE COMMANDS AVAILABLE"
                OrbActivity.Listening -> "LISTENING · MICROPHONE IN USE"
                OrbActivity.Processing -> "PROCESSING LOCALLY"
                OrbActivity.Speaking -> "ZERO IS SPEAKING"
            }
            Text(
                activityMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
            )
            if (wakeWordEnabled && !wakeWordServiceActive && wakeWordError != null) {
                Text(wakeWordError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            }
            HomeSuggestionRail(suggestions = suggestions, onSuggestion = onSuggestion)
            if (importantNotifications.isNotEmpty()) {
                ZeroGlassCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Important & VIP Alerts",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                "${importantNotifications.size} unread priority items",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        TextButton(onClick = { importantExpanded = !importantExpanded }) {
                            Text(if (importantExpanded) "Hide" else "Show")
                        }
                    }
                    if (importantExpanded) {
                        importantNotifications.take(4).forEach { item ->
                            ZeroSettingTile(
                                title = item.senderName.ifBlank { item.appName },
                                subtitle = item.messageText,
                                icon = if (item.isVip) "V" else "!",
                                accentPurple = item.isVip,
                                status = if (item.isVip) "VIP" else "IMPORTANT",
                                onClick = {},
                            )
                            Row(
                                Modifier.fillMaxWidth().padding(start = 66.dp, end = 16.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = false,
                                    onClick = { onNotificationReply(item, false) },
                                    shape = RoundedCornerShape(50),
                                    label = { Text("Voice Reply", maxLines = 1, softWrap = false) },
                                )
                                FilterChip(
                                    selected = false,
                                    onClick = { onNotificationReply(item, true) },
                                    shape = RoundedCornerShape(50),
                                    label = { Text("AI Draft", maxLines = 1, softWrap = false) },
                                )
                            }
                        }
                    }
                }
            }
            lines.lastOrNull()?.let { lastLine ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                    shadowElevation = 4.dp,
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (lastLine.fromZero) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Text(
                                if (lastLine.fromZero) "⚡ Local Intent" else "You",
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (lastLine.fromZero) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            lastLine.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
            when (val state = recognitionState) {
                is OfflineRecognitionState.LoadingModel -> Text("Loading local speech model…", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                is OfflineRecognitionState.Listening -> Text("Listening with ${state.modelId}…", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                is OfflineRecognitionState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
                OfflineRecognitionState.Idle, OfflineRecognitionState.Cancelled, is OfflineRecognitionState.Result -> Unit
            }
            if (notice != null) Text(notice, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            AnimatedVisibility(visible = showKeyboard || input.isNotBlank()) {
                OutlinedTextField(
                    value = input,
                    onValueChange = onInput,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Ask ZERO anything…", maxLines = 1, softWrap = false) },
                    shape = RoundedCornerShape(18.dp),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    trailingIcon = {
                        IconButton(onClick = onSend, enabled = input.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Send command", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                )
            }
        }
        HomeCapsuleDock(
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
            isListening = isListening,
            hasCallAlert = hasUnreadCallAlert,
            onCallHub = { onNavigate(Page.Phone) },
            onKeyboard = { showKeyboard = !showKeyboard },
            onPlanner = { onNavigate(Page.Planner) },
            onVault = { onNavigate(Page.Vault) },
            onMic = if (isListening) onStopListening else onMic,
        )
    }
}

@Composable
private fun HomeSuggestionRail(
    suggestions: List<HomeSuggestion>,
    onSuggestion: (HomeSuggestion) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        suggestions.forEach { suggestion ->
            val ai = suggestion.label == "Screen Summary" || suggestion.label == "Driving Mode"
            Surface(
                onClick = { onSuggestion(suggestion) },
                modifier = Modifier.width(168.dp).height(82.dp),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (ai) MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                ),
                shadowElevation = 2.dp,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (ai) "✨ AI" else "⚡ OFFLINE",
                        color = if (ai) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        suggestion.label,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeCapsuleDock(
    modifier: Modifier = Modifier,
    isListening: Boolean,
    hasCallAlert: Boolean,
    onCallHub: () -> Unit,
    onKeyboard: () -> Unit,
    onPlanner: () -> Unit,
    onVault: () -> Unit,
    onMic: () -> Unit,
) {
    val dockShape = CradledCapsuleShape()
    val isLight = MaterialTheme.colorScheme.background == Color.White
    Box(
        modifier
            .fillMaxWidth()
            .height(70.dp)
            .padding(horizontal = 18.dp)
            .background(MaterialTheme.colorScheme.surface, dockShape)
            .border(1.dp, MaterialTheme.colorScheme.onSurface, dockShape),
    ) {
        Row(
            Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            Box(Modifier.size(48.dp)) {
                IconButton(
                    onClick = onCallHub,
                    modifier = Modifier.semantics {
                        contentDescription = "ZERO Call"
                        role = Role.Button
                    },
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
                if (hasCallAlert) {
                    Box(
                        Modifier.align(Alignment.TopEnd)
                            .padding(top = 5.dp, end = 5.dp)
                            .size(8.dp)
                            .background(
                                Brush.linearGradient(listOf(Color(0xFF00E5D4), Color(0xFF8B5CF6))),
                                CircleShape,
                            )
                            .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape),
                    )
                }
            }
            DockIconButton("⌨", "Keyboard or text input", onKeyboard)
            Spacer(Modifier.width(58.dp))
            DockIconButton("◷", "Daily Planner", onPlanner, fontSize = 30.sp)
            IconButton(onClick = onVault, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.Lock, contentDescription = "ZERO Vault", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .offset(y = (-24).dp)
                .size(56.dp)
                .background(
                    if (isLight) {
                        Brush.radialGradient(listOf(Color.White, Color.White))
                    } else {
                        Brush.radialGradient(listOf(Color(0xFF5AF3FF), Color(0xFF08AFC7), Color(0xFF17485B)))
                    },
                    CircleShape,
                )
                .border(1.dp, if (isLight) Color.Black else Color(0xFF96F6FF), CircleShape)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onMic)
                .semantics {
                    contentDescription = if (isListening) "Stop listening" else "Start voice input"
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (isListening) "STOP" else "MIC",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun DockIconButton(symbol: String, description: String, onClick: () -> Unit, fontSize: androidx.compose.ui.unit.TextUnit = 22.sp) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Text(
            symbol,
            modifier = Modifier.semantics { contentDescription = description },
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = fontSize,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun PhoneHubScreen(modifier: Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contactRepository = remember(context) { com.zero.assistant.data.ZeroContactRepository(context) }
    var contactSyncStatus by remember { mutableStateOf("Contacts sync is ready.") }
    var dialerRoleHeld by remember(context) {
        mutableStateOf(com.zero.assistant.call.ZeroCallManager.isDefaultDialer(context))
    }
    val dialerRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        dialerRoleHeld = com.zero.assistant.call.ZeroCallManager.isDefaultDialer(context)
    }
    var pendingDialNumber by remember { mutableStateOf<String?>(null) }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val number = pendingDialNumber
        pendingDialNumber = null
        if (granted && number != null &&
            !com.zero.assistant.call.ZeroCallManager.placeCall(context, number)
        ) {
            Toast.makeText(context, "ZERO could not place the call.", Toast.LENGTH_SHORT).show()
        } else if (!granted) {
            Toast.makeText(context, "Call permission was denied.", Toast.LENGTH_SHORT).show()
        }
    }
    LaunchedEffect(Unit) {
        contactRepository.sync().fold(
            onSuccess = { contactSyncStatus = "$it contacts synced." },
            onFailure = { contactSyncStatus = it.message ?: "Contacts could not be synced." },
        )
    }
    var selectedTab by rememberSaveable { mutableStateOf(PhoneHubTab.Keypad) }
    var dialNumber by rememberSaveable { mutableStateOf("") }
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val contactUri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && contactUri != null) {
            try {
                val selectedNumber = context.contentResolver.query(
                    contactUri,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                    null,
                    null,
                    null,
                )?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else null }
                if (selectedNumber.isNullOrBlank()) {
                    Toast.makeText(context, "That contact has no available phone number.", Toast.LENGTH_SHORT).show()
                } else {
                    dialNumber = selectedNumber
                }
            } catch (exception: SecurityException) {
                Toast.makeText(context, "ZERO could not read the selected contact number.", Toast.LENGTH_SHORT).show()
            } catch (exception: IllegalArgumentException) {
                Toast.makeText(context, "That contact number could not be read.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun openPhoneIntent(intent: Intent, unavailableMessage: String) {
        try {
            context.startActivity(intent)
        } catch (exception: ActivityNotFoundException) {
            Toast.makeText(context, unavailableMessage, Toast.LENGTH_SHORT).show()
        } catch (exception: SecurityException) {
            Toast.makeText(context, unavailableMessage, Toast.LENGTH_SHORT).show()
        }
    }

    fun placePhoneCall(number: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingDialNumber = number
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
            return
        }
        if (!com.zero.assistant.call.ZeroCallManager.placeCall(context, number)) {
            Toast.makeText(context, "ZERO could not place the call.", Toast.LENGTH_SHORT).show()
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                if (!dialerRoleHeld) {
                    com.zero.assistant.call.ZeroCallManager.dialerRoleIntent(context)?.let(dialerRoleLauncher::launch)
                }
            },
            colors = CardDefaults.cardColors(
                containerColor = if (dialerRoleHeld) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.secondaryContainer,
            ),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    if (dialerRoleHeld) "ZERO-Assist is your Default Phone App"
                    else "Set ZERO-Assist as Default Phone App (Optional)",
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    if (dialerRoleHeld) "Calls will open ZERO's In-Call screen."
                    else "Optional. Enables ZERO's custom in-call controls.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PhoneHubTab.entries.forEach { tab ->
                FilterChip(
                    selected = selectedTab == tab,
                    onClick = { selectedTab = tab },
                    label = { Text(tab.label, maxLines = 1, softWrap = false) },
                )
            }
        }

        when (selectedTab) {
            PhoneHubTab.Keypad -> {
                Text("Keypad", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = dialNumber,
                    onValueChange = { dialNumber = it.filter { character -> character.isDigit() || character in "+*#" }.take(24) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Enter a phone number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                    trailingIcon = {
                        IconButton(
                            onClick = {
                                if (dialNumber.isNotBlank()) {
                                    placePhoneCall(dialNumber)
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.Call, contentDescription = "Open dialer", tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                )
                listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("*", "0", "#"))
                    .forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { digit ->
                                Surface(
                                    onClick = { dialNumber += digit },
                                    modifier = Modifier.weight(1f).size(64.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(digit, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.weight(1f)
                            .combinedClickable(
                                enabled = dialNumber.isNotEmpty(),
                                onClick = { dialNumber = dialNumber.dropLast(1) },
                                onLongClick = { dialNumber = "" },
                            )
                            .padding(12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Delete", color = MaterialTheme.colorScheme.primary)
                    }
                    Button(
                        onClick = {
                            if (dialNumber.isNotBlank()) {
                                placePhoneCall(dialNumber)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Call, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Call")
                    }
                }
            }
            PhoneHubTab.Recents -> PhoneHubInfoCard(
                title = "Recent calls",
                message = "Call history is protected by Android. Open your device Phone app to review recent and missed calls.",
                actionLabel = "Open Phone app",
                onAction = {
                    openPhoneIntent(
                        Intent(Intent.ACTION_VIEW).setType("vnd.android.cursor.dir/calls"),
                        "The device call history could not be opened.",
                    )
                },
            )
            PhoneHubTab.Voicemails -> PhoneHubInfoCard(
                title = "Live Voicemails",
                message = "Voicemail availability and playback are managed by your carrier and device Phone app.",
                actionLabel = "Open Phone app",
                onAction = {
                    openPhoneIntent(
                        Intent(context, MainActivity::class.java)
                            .putExtra(ActionExecutor.EXTRA_OPEN_PAGE, "Phone")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        "ZERO Phone could not be opened.",
                    )
                },
            )
            PhoneHubTab.Contacts -> PhoneHubInfoCard(
                title = "Contacts",
                message = contactSyncStatus,
                actionLabel = "Sync Contacts",
                onAction = {
                    scope.launch(Dispatchers.IO) {
                        contactRepository.sync().fold(
                            onSuccess = { withContext(Dispatchers.Main) { contactSyncStatus = "$it contacts synced." } },
                            onFailure = { withContext(Dispatchers.Main) { contactSyncStatus = it.message ?: "Contacts could not be synced." } },
                        )
                    }
                },
            )
            PhoneHubTab.Blocked -> PhoneHubInfoCard(
                title = "Blocked callers",
                message = "Android keeps blocked-number controls in the device Phone app. ZERO does not read or change your block list.",
                actionLabel = "Open Phone app",
                onAction = {
                    openPhoneIntent(
                        Intent(context, MainActivity::class.java)
                            .putExtra(ActionExecutor.EXTRA_OPEN_PAGE, "Phone")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        "ZERO Phone could not be opened.",
                    )
                },
            )
        }
    }
}

@Composable
private fun PhoneHubInfoCard(
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
) {
    ZeroGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
private fun HistoryScreen(modifier: Modifier, entries: List<HistoryEntry>, onClear: () -> Unit, notice: String?) {
    Column(modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Recent commands", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = onClear, enabled = entries.isNotEmpty()) { Text("Clear history") }
        }
        if (notice != null) Text(notice, color = Forest)
        if (entries.isEmpty()) Text("Your recent commands will appear here.", color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries) { entry ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(entry.command, fontWeight = FontWeight.Medium)
                        Text(entry.response, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestamp)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                    }
                }
            }
        }
    }
}

internal fun speechOutputStatusMessage(status: SpeechOutputStatus): String = when (status) {
    SpeechOutputStatus.Initializing -> "Initializing the Sherpa/Edge speech engine…"
    is SpeechOutputStatus.Ready -> "Using an installed offline ${status.language.label} voice."
    is SpeechOutputStatus.ReadyWithVoice -> "Using installed offline ${status.voice.displayName} (${status.voice.languageTag})."
    is SpeechOutputStatus.LanguageUnavailable ->
        "No offline ${status.language.label} Sherpa voice is installed. Open Voice Library to download one."
    SpeechOutputStatus.InitializationFailed -> "Sherpa/Edge text-to-speech could not initialize. Check the selected voice in Voice Library."
    is SpeechOutputStatus.SpeakFailed -> "Sherpa/Edge speech output failed: ${status.message}"
    SpeechOutputStatus.Speaking -> "ZERO is speaking with the installed local voice."
    SpeechOutputStatus.Closed -> "Speech output is stopped."
}

@Composable
private fun TextPage(
    modifier: Modifier,
    title: String,
    body: String,
    footer: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxSize().padding(22.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            Text(body, style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
        }
        footer?.invoke()
    }
}

private fun executeCommand(
    context: Context,
    input: String,
    history: CommandHistory,
    lines: androidx.compose.runtime.snapshots.SnapshotStateList<ChatLine>,
    speak: (String) -> Unit,
    speechOutput: Boolean,
    allowDirectCall: Boolean = false,
    onError: (String) -> Unit,
) {
    lines.add(ChatLine(false, input))
    val command = CommandParser.parse(input)
    val response = when (command) {
        AssistantCommand.Identity -> AssistantIdentity.RESPONSE
        is AssistantCommand.OpenSystemSettings -> openSettingsTarget(context, command.target)
        is AssistantCommand.OpenApp -> when (command.app) {
            AppTarget.Scanner -> "Opening scanner."
            AppTarget.Notes -> "Opening notes."
            AppTarget.Vault -> "Opening vault."
            else -> openApp(context, command.app)
        }
        is AssistantCommand.SetFlashlight -> setFlashlight(context, command.enabled)
        is AssistantCommand.AdjustVolume -> adjustMediaVolume(context, command.increase)
        is AssistantCommand.SetAudioMuted -> {
            val audio = context.getSystemService(android.media.AudioManager::class.java)
            val direction = if (command.muted) android.media.AudioManager.ADJUST_MUTE else android.media.AudioManager.ADJUST_UNMUTE
            runCatching {
                audio?.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, 0)
                if (audio == null) "Unable to do so." else if (command.muted) "Muted." else "Unmuted."
            }.getOrElse { "Unable to do so." }
        }
        is AssistantCommand.CallControl -> com.zero.assistant.call.ZeroCallManager.execute(context, command.action)
        is AssistantCommand.Weather -> "Weather."
        AssistantCommand.ToggleFlashlight -> "Torch toggled."
        is AssistantCommand.CallNumber -> callNumber(context, command.number, allowDirectCall)
        is AssistantCommand.DraftCallContact -> "Contact not found."
        is AssistantCommand.SearchYouTube -> openYouTubeSearch(context, command.query)
        is AssistantCommand.DraftWhatsAppMessage -> "Opening WhatsApp."
        is AssistantCommand.SaveNote -> "Unable to save."
        is AssistantCommand.DraftReminder -> "Reminder set."
        is AssistantCommand.RunShortcut -> "Not supported."
        AssistantCommand.TellTime -> "It's ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())}."
        AssistantCommand.BatteryStatus -> batteryStatus(context)
        AssistantCommand.ShowPlanner -> "Opening planner."
        AssistantCommand.ShowNotes -> "Opening notes."
        AssistantCommand.Help -> "Help opened."
        AssistantCommand.Unsupported -> "Not supported."
    }
    lines.add(ChatLine(true, response))
    history.add(input, response)
    if (speechOutput) speak(response)
    if (response.startsWith("I couldn't") || response.startsWith("That app") || response.startsWith("This device")) onError(response)
}

private fun openYouTubeSearch(context: Context, query: String): String {
    val uri = Uri.parse("https://www.youtube.com/results").buildUpon()
        .appendQueryParameter("search_query", query)
        .build()
    val youtube = Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.youtube")
    val intent = if (youtube.resolveActivity(context.packageManager) != null) youtube else Intent(Intent.ACTION_VIEW, uri)
    return try {
        if (intent.resolveActivity(context.packageManager) == null) return "App not found."
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        "Opening YouTube."
    } catch (_: ActivityNotFoundException) {
        "App not found."
    } catch (_: SecurityException) {
        "Unable."
    }
}

private fun batteryStatus(context: Context): String {
    val batteryManager = context.getSystemService(BatteryManager::class.java)
    val capacity = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
    if (capacity !in 0..100) return "Unavailable."
    val batteryIntent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return "Battery is at $capacity%." + if (charging) " It is charging." else ""
}

private fun adjustMediaVolume(context: Context, increase: Boolean): String {
    val audioManager = context.getSystemService(android.media.AudioManager::class.java)
        ?: return "Unavailable."
    val direction = if (increase) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER
    return try {
        audioManager.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, direction, android.media.AudioManager.FLAG_SHOW_UI)
        if (increase) "Volume up." else "Volume down."
    } catch (failure: SecurityException) {
        "Permission needed."
    }
}

private fun callNumber(context: Context, number: String, allowDirectCall: Boolean): String {
    return if (com.zero.assistant.call.ZeroCallManager.placeCall(context, number)) {
        "Calling."
    } else {
        "Unable."
    }
}

private fun executeShortcut(
    shortcut: UserShortcut,
    context: Context,
    dispatchCommand: (String, (() -> Unit)?) -> Unit,
    onOutput: (String) -> Unit,
    onNavigate: (Page) -> Unit,
    onComplete: () -> Unit,
) {
    if (!shortcut.enabled) return
    fun runAction(index: Int) {
        if (index >= shortcut.actions.size) {
            onComplete()
            return
        }
        val action = shortcut.actions[index]
        val next = { runAction(index + 1) }
        when (action.type) {
            ShortcutActionType.OpenApp -> dispatchCommand("open ${action.value}", next)
            ShortcutActionType.OpenSettings -> { onOutput(openSettingsTarget(context, action.value)); next() }
            ShortcutActionType.ShowTodayTasks -> { onOutput("Showing today's planner."); onNavigate(Page.Planner); next() }
            ShortcutActionType.ShowBatteryStatus -> dispatchCommand("battery status", next)
            ShortcutActionType.TurnFlashlightOn -> dispatchCommand("torch on", next)
            ShortcutActionType.TurnFlashlightOff -> dispatchCommand("torch off", next)
            ShortcutActionType.ShowReminders -> { onOutput("Showing your reminders."); onNavigate(Page.Planner); next() }
            ShortcutActionType.ShowNotes -> { onOutput("Showing your local notes."); onNavigate(Page.Notes); next() }
            ShortcutActionType.SpeakText -> { onOutput(action.value); next() }
        }
    }
    runAction(0)
}

private fun hasValidatedInternet(context: Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val network = connectivity.activeNetwork ?: return false
    val capabilities = connectivity.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}

private fun openSettingsTarget(context: Context, target: String): String {
    val action = when (target) {
        "wifi" -> Settings.ACTION_WIFI_SETTINGS
        "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
        "sound" -> Settings.ACTION_SOUND_SETTINGS
        "display" -> Settings.ACTION_DISPLAY_SETTINGS
        "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
        "text_to_speech" -> "com.android.settings.TTS_SETTINGS"
        "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
        "dnd" -> Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS
        "battery_saver" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
        else -> return "Not supported."
    }
    return try {
        val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) "Not supported."
        else {
            context.startActivity(intent)
            "Opening settings."
        }
    } catch (_: ActivityNotFoundException) {
        "Not supported."
    } catch (_: SecurityException) {
        "Permission needed."
    }
}

private fun openApp(context: Context, app: AppTarget): String {
    val intent = when (app) {
        AppTarget.Settings -> Intent(Settings.ACTION_SETTINGS)
        AppTarget.Camera -> Intent(MediaStore.ACTION_IMAGE_CAPTURE)
        AppTarget.YouTube -> launcherIntent(context, "com.google.android.youtube") ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://youtube.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        AppTarget.Facebook -> launcherIntent(context, "com.facebook.katana")
        AppTarget.Instagram -> launcherIntent(context, "com.instagram.android")
        AppTarget.WhatsApp -> launcherIntent(context, "com.whatsapp")
        AppTarget.Music -> defaultAppIntent(context, "Music", Intent(Intent.ACTION_VIEW).setType("audio/*"))
            ?: launcherIntent(context, "com.spotify.music")
            ?: launcherIntent(context, "com.google.android.music")
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        AppTarget.Maps -> defaultAppIntent(context, "Maps", Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
            ?: launcherIntent(context, "com.google.android.apps.maps") ?: Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0"))
        AppTarget.Browser -> defaultAppIntent(
            context,
            "Browser",
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).addCategory(Intent.CATEGORY_BROWSABLE),
        ) ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com"))
        AppTarget.Phone -> Intent(context, MainActivity::class.java)
            .putExtra(ActionExecutor.EXTRA_OPEN_PAGE, "Phone")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        AppTarget.Messages -> defaultAppIntent(
            context,
            "Messages",
            Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", "", null)),
        ) ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
        AppTarget.Calculator -> launcherIntent(context, "com.google.android.calculator") ?: launcherIntent(context, "com.android.calculator2")
        AppTarget.Gallery -> defaultAppIntent(
            context,
            "Photos / Gallery",
            Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),
        ) ?: Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        AppTarget.Scanner, AppTarget.Notes, AppTarget.Vault -> null
    } ?: return "App not found."
    if (intent.resolveActivity(context.packageManager) == null) return "App not found."

    return try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        "Opening."
    } catch (_: ActivityNotFoundException) {
        "App not found."
    } catch (_: SecurityException) {
        "Permission needed."
    }
}

private fun launcherIntent(context: Context, packageName: String): Intent? =
    context.packageManager.getLaunchIntentForPackage(packageName)

private fun defaultAppIntent(context: Context, category: String, intent: Intent): Intent? =
    com.zero.assistant.data.DefaultAppsRepository(context).packageFor(category)
        ?.let { intent.setPackage(it) }

private fun toggleFlashlight(context: Context): String = TorchController.toggle(context).fold(
    onSuccess = { enabled -> if (enabled) "Torch on." else "Torch off." },
    onFailure = { failure ->
        when (failure) {
            is SecurityException -> "Permission needed."
            is android.hardware.camera2.CameraAccessException -> "Unavailable."
            else -> "Unable."
        }
    },
)

private fun setFlashlight(context: Context, enabled: Boolean): String {
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
        return "Permission needed."
    }

    val cameraManager = context.getSystemService(CameraManager::class.java)
        ?: return "Unavailable."
    return try {
        val cameraId = cameraManager.cameraIdList.firstOrNull { cameraManager.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return "Not supported."
        TorchController.set(context, enabled).fold(
            onSuccess = { current -> if (current) "Torch on." else "Torch off." },
            onFailure = { "Unable." },
        )
    } catch (_: SecurityException) {
        "Permission needed."
    } catch (_: CameraAccessException) {
        "Unavailable."
    } catch (_: IllegalArgumentException) {
        "Not supported."
    }
}