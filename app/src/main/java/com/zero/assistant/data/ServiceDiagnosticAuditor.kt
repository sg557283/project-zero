package com.zero.assistant.data

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import com.zero.assistant.BotAvatarSpecRepository
import com.zero.assistant.core.HumanoidVoiceCatalog
import com.zero.assistant.core.KokoroSpeakerCatalog
import com.zero.assistant.core.VoiceModelCatalog
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.vosk.Model
import kotlin.coroutines.resume

data class ServiceDiagnostic(
    val title: String,
    val status: String,
    val detail: String,
    val initializationMs: Long,
)

object ServiceDiagnosticAuditor {
    suspend fun audit(
        context: Context,
        speechModels: SpeechModelManager,
        kokoroModels: ModelDownloadManager,
        humanoidVoices: HumanoidTtsManager,
    ): List<ServiceDiagnostic> = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        buildList {
            add(measure("Wake-word service") { wakeWord(app) })
            add(measureSuspending("Offline speech recognition") { speechRecognition(app, speechModels) })
            add(measure("Offline humanoid TTS") { tts(app, kokoroModels, humanoidVoices) })
            add(measure("Floating bot overlay") { overlay(app) })
            add(measure("Accessibility and app-lock vision") { accessibility(app) })
            add(measure("Notification and direct-reply hub") { notifications(app) })
            add(measure("Secondary Gemini API pool") { gemini(app) })
        }
    }

    fun repairWakeAssets(context: Context) {
        WakeWordFileManager(context.applicationContext).ensureWritableFiles()
    }

    private inline fun measure(title: String, check: () -> Pair<String, String>): ServiceDiagnostic {
        val start = SystemClock.elapsedRealtime()
        val (status, detail) = try {
            check()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            "STUCK" to rootCause(failure)
        } catch (failure: LinkageError) {
            "STUCK" to rootCause(failure)
        }
        return ServiceDiagnostic(title, status, detail, SystemClock.elapsedRealtime() - start)
    }

    private suspend fun measureSuspending(
        title: String,
        check: suspend () -> Pair<String, String>,
    ): ServiceDiagnostic {
        val start = SystemClock.elapsedRealtime()
        val (status, detail) = try {
            check()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            "STUCK" to rootCause(failure)
        } catch (failure: LinkageError) {
            "STUCK" to rootCause(failure)
        }
        return ServiceDiagnostic(title, status, detail, SystemClock.elapsedRealtime() - start)
    }

    private fun wakeWord(context: Context): Pair<String, String> {
        val microphoneGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!microphoneGranted && WakeWordSettings.enabled(context)) {
            return "PERMISSION NEEDED" to "RECORD_AUDIO is not granted; the microphone service cannot capture audio."
        }
        val store = WakeWordModelStore(context)
        val fileManager = WakeWordFileManager(context)
        val requiredAssets = listOf(
            "voice-models/sherpa-kws/encoder.int8.onnx",
            "voice-models/sherpa-kws/decoder.onnx",
            "voice-models/sherpa-kws/joiner.int8.onnx",
            "voice-models/sherpa-kws/tokens.txt",
            "voice-models/sherpa-kws/bpe.model",
            "voice-models/sherpa-kws/keywords.txt",
        )
        val missingAssets = requiredAssets.filterNot { assetIsReadable(context, it) }
        if (missingAssets.isNotEmpty()) {
            return "MISSING MODEL" to "Bundled Sherpa KWS assets are missing or empty: ${missingAssets.joinToString()}."
        }
        val missingFiles = listOf(fileManager.keywordsFile, fileManager.tokensFile)
            .filterNot(::isNonEmptyFile)
        if (missingFiles.isNotEmpty()) {
            return "MISSING MODEL" to "Wake-word runtime files are missing or empty: ${missingFiles.joinToString { it.absolutePath }}."
        }
        val enabled = WakeWordSettings.enabled(context)
        val active = WakeWordSettings.active(context)
        val error = WakeWordSettings.error(context)
        val framesPerSecond = WakeWordService.framesPerSecond()
        val smartSleepPaused = HardwareActivationSettings.smartPocketSleepEnabled(context) &&
            PocketGuardManager.get(context).shouldPauseWakeWord.value
        if (!active) {
            try {
                WakeVoiceAudioCapture.verifyBundledModel(context)
            } catch (failure: Exception) {
                return "STUCK" to "Sherpa KWS native model/stream initialization failed: ${rootCause(failure)}"
            } catch (failure: LinkageError) {
                return "STUCK" to "Sherpa KWS native runtime could not initialize: ${rootCause(failure)}"
            }
        }
        if (enabled && !active) {
            return "STUCK" to (error ?: "Wake listening is enabled, but the foreground service heartbeat is stale or the service is not running.")
        }
        if (active && smartSleepPaused && framesPerSecond <= 0) {
            val reason = PocketGuardManager.get(context).wakeWordPauseReason.value
                ?: "The phone has been covered or face-down for at least three seconds."
            return "PAUSED" to "Wake listening is intentionally paused by the Smart Pocket & Face-Down Battery Saver. $reason"
        }
        if (active && framesPerSecond <= 0) {
            return "STUCK" to "Wake service reports active, but no microphone audio frames were observed. Check AudioRecord ownership and microphone privacy access."
        }
        if (active) {
            return "RUNNING" to "Foreground wake service is active; AudioRecord is processing approximately $framesPerSecond frames/second. Models are in ${store.sherpaDirectory.absolutePath} and app assets."
        }
        return "IDLE" to "Wake listening is disabled. Wake assets and writable keywords/tokens files are present at ${store.sherpaDirectory.absolutePath}."
    }

    private suspend fun speechRecognition(
        context: Context,
        manager: SpeechModelManager,
    ): Pair<String, String> {
        val modelId = manager.activeModelId.value
        val directory = manager.diagnosticModelDirectory()
        if (modelId != null && directory == null) {
            val loadFailure = (manager.modelLoadState.value as? ModelLoadState.Failed)?.message
            return "MISSING MODEL" to (loadFailure ?: "Active Vosk model '$modelId' is missing files under ${File(context.filesDir, "speech-models/$modelId").absolutePath}.")
        }
        if (!assetIsReadable(context, "voice-models/vad/silero_vad.onnx")) {
            return "MISSING MODEL" to "Silero VAD asset is missing or empty at app asset voice-models/vad/silero_vad.onnx."
        }
        val androidRecognizerAvailable = Build.VERSION.SDK_INT >= 31 &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        if (modelId == null) {
            return if (androidRecognizerAvailable) {
                "READY" to "No Vosk model is installed; Android reports an on-device SpeechRecognizer is available. Silero VAD asset is present."
            } else {
                "MISSING MODEL" to "No Vosk model is installed and Android has no on-device speech recognizer. Install an offline model in Voice Library."
            }
        }
        if (directory != null) {
            val loadResult = awaitVoskInitialization(manager)
            return loadResult.fold(
                onSuccess = {
                    val systemNote = if (androidRecognizerAvailable) " Android on-device SpeechRecognizer is also available." else ""
                    "RUNNING" to "Vosk native model initialized successfully at ${directory.absolutePath}; Silero VAD asset is present. This build uses Vosk/Android SpeechRecognizer; Sherpa STT is not bundled.$systemNote"
                },
                onFailure = { failure ->
                    "STUCK" to "Vosk native model initialization failed for '$modelId' at ${directory.absolutePath}: ${rootCause(failure)}"
                },
            )
        }
        return "MISSING MODEL" to "Vosk model '$modelId' is not available. Install an offline model in Voice Library."
    }

    private suspend fun awaitVoskInitialization(manager: SpeechModelManager): Result<Model> =
        suspendCancellableCoroutine { continuation ->
            manager.loadActiveModel { result ->
                if (continuation.isActive) continuation.resume(result)
            }
        }

    private fun tts(
        context: Context,
        kokoroModels: ModelDownloadManager,
        humanoidVoices: HumanoidTtsManager,
    ): Pair<String, String> {
        val preferences = context.getSharedPreferences("zero_tts", Context.MODE_PRIVATE)
        val selected = preferences.getString("voice_id", null)
        val piperId = humanoidVoices.activeVoiceId.value
            ?: selected?.takeIf { it.startsWith("piper:") }
        val piperSpec = piperId?.let(HumanoidVoiceCatalog::voice)
        if (piperSpec != null) {
            val directory = humanoidVoices.modelDirectory(piperSpec.voiceId)
                ?: return "MISSING MODEL" to "Selected Piper voice '${piperSpec.voiceId}' has missing or invalid model files under ${File(context.filesDir, "tts_models/${piperSpec.modelId}").absolutePath}."
            val modelFile = directory.listFiles().orEmpty().firstOrNull {
                it.isFile && it.extension.equals("onnx", ignoreCase = true) && it.length() > 0L
            } ?: return "MISSING MODEL" to "Piper ONNX model is missing from ${directory.absolutePath}."
            if (!isNonEmptyFile(File(directory, "tokens.txt")) || !File(directory, "espeak-ng-data").isDirectory) {
                return "MISSING MODEL" to "Piper voice is missing tokens.txt or espeak-ng-data under ${directory.absolutePath}."
            }
            return silentPiperTest(directory, modelFile)
        }

        val kokoroSelected = selected?.startsWith("kokoro:") == true ||
            kokoroModels.activeModelId.value == VoiceModelCatalog.KOKORO_ID
        if (kokoroSelected) {
            val directory = kokoroModels.modelDirectory()
                ?: return "MISSING MODEL" to "Selected Kokoro model files are missing or invalid under ${File(context.filesDir, "tts_models/kokoro").absolutePath}."
            val modelFile = listOf("model.onnx", "model.int8.onnx")
                .map { File(directory, it) }
                .firstOrNull(::isNonEmptyFile)
                ?: return "MISSING MODEL" to "Kokoro ONNX model is missing or empty under ${directory.absolutePath}."
            if (!isNonEmptyFile(File(directory, "tokens.txt")) ||
                !isNonEmptyFile(File(directory, "voices.bin")) ||
                !File(directory, "espeak-ng-data").isDirectory
            ) {
                return "MISSING MODEL" to "Kokoro is missing tokens.txt, voices.bin, or espeak-ng-data under ${directory.absolutePath}."
            }
            val speaker = selected?.removePrefix("kokoro:")?.toIntOrNull()
                ?: KokoroSpeakerCatalog.english.firstOrNull()?.speakerId
                ?: return "STUCK" to "No Kokoro test speaker is available."
            return silentKokoroTest(directory, speaker, modelFile)
        }
        return "READY" to "Offline Android TTS is available as fallback. No Piper or Kokoro neural voice is selected."
    }

    private fun silentPiperTest(directory: File, modelFile: File): Pair<String, String> = try {
        PiperTtsSession(directory).use { session ->
            val audio = session.generate("ZERO")
            check(audio.samples.isNotEmpty()) { "Piper returned no audio samples." }
            "RUNNING" to "Silent Piper synthesis produced ${audio.samples.size} samples at ${audio.sampleRate} Hz using ${modelFile.absolutePath}."
        }
    } catch (failure: Exception) {
        "STUCK" to "Piper silent synthesis failed: ${rootCause(failure)}"
    } catch (failure: LinkageError) {
        "STUCK" to "Piper native initialization failed: ${rootCause(failure)}"
    }

    private fun silentKokoroTest(
        directory: File,
        speaker: Int,
        modelFile: File,
    ): Pair<String, String> = try {
        KokoroTtsSession(directory, "en-us").use { session ->
            val audio = session.generate("ZERO", speaker)
            check(audio.samples.isNotEmpty()) { "Kokoro returned no audio samples." }
            "RUNNING" to "Silent Kokoro synthesis produced ${audio.samples.size} samples at ${audio.sampleRate} Hz using ${modelFile.absolutePath}."
        }
    } catch (failure: Exception) {
        "STUCK" to "Kokoro silent synthesis failed: ${rootCause(failure)}"
    } catch (failure: LinkageError) {
        "STUCK" to "Kokoro native initialization failed: ${rootCause(failure)}"
    }

    private fun overlay(context: Context): Pair<String, String> {
        val accessibilityOverlayAvailable = ZeroAccessibilityService.activeInstance() != null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(context) && !accessibilityOverlayAvailable
        ) {
            return "PERMISSION NEEDED" to "Android overlay permission is not granted. WindowManager overlay attachment is unavailable."
        }
        val avatarCount = try {
            BotAvatarSpecRepository.load(context).avatars.size
        } catch (failure: Exception) {
            return "STUCK" to "Avatar renderer configuration failed: ${rootCause(failure)}"
        }
        val attached = AssistantOverlayService.isAnyOverlayAttached()
        return if (attached) {
            "RUNNING" to "WindowManager reports an attached bot overlay. $avatarCount configured avatar designs are available."
        } else {
            "IDLE" to "Overlay permission is granted; no floating coin is currently attached. $avatarCount avatar designs are available."
        }
    }

    private fun accessibility(context: Context): Pair<String, String> {
        val serviceName = ComponentName(context, ZeroAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty().split(':')
        val enabled = enabledServices.any { it.equals(serviceName, ignoreCase = true) }
        val running = ZeroAccessibilityService.activeInstance() != null
        if (!enabled) {
            return "PERMISSION NEEDED" to "ZERO Accessibility is not enabled in Android Accessibility settings."
        }
        return if (running) {
            val rootAccessible = runCatching { ZeroAccessibilityService.activeInstance()?.hasActiveWindow() == true }
                .getOrDefault(false)
            if (rootAccessible) "RUNNING" to "Accessibility service is connected and rootInActiveWindow is available."
            else "READY" to "Accessibility service is connected; rootInActiveWindow is unavailable until an unlocked app window is active."
        } else {
            "STUCK" to "Accessibility is enabled in settings, but ZERO's service has not connected to the system."
        }
    }

    private fun notifications(context: Context): Pair<String, String> {
        val serviceName = ComponentName(context, ZeroNotificationListenerService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty().split(':').any { it.equals(serviceName, ignoreCase = true) }
        val bound = ZeroNotificationListenerService.isBound()
        val replyReady = ImportantNotificationHub.items.value.any {
            it.replyAction?.remoteInputs?.isNotEmpty() == true
        }
        if (!enabled) return "PERMISSION NEEDED" to "Notification listener access is not enabled in Android settings."
        if (!bound) return "STUCK" to "Notification listener access is enabled, but the listener service is not currently bound."
        return if (replyReady) {
            "RUNNING" to "Notification listener is bound and at least one active notification exposes RemoteInput."
        } else {
            "READY" to "Notification listener is bound. RemoteInput becomes available only when an app posts a reply-capable notification."
        }
    }

    private fun gemini(context: Context): Pair<String, String> {
        val router = GeminiRouterRepository(context)
        val (keyCount, keyError) = router.diagnosticKeyState()
        if (keyError != null) return "STUCK" to keyError
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val network = manager?.activeNetwork
        val capabilities = network?.let(manager::getNetworkCapabilities)
        val validated = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!router.isEnabled()) {
            return "IDLE" to "Gemini API routing is disabled; $keyCount usable encrypted key(s) configured, network validated=$validated."
        }
        if (keyCount == 0) return "IDLE" to "No Gemini API keys are configured; network validated=$validated."
        if (!validated) return "STUCK" to "$keyCount encrypted Gemini key(s) are configured, but Android reports no validated internet connection."
        return "READY" to "$keyCount encrypted Gemini key(s) are available in the rotating pool; Android reports validated internet connectivity."
    }

    private fun assetIsReadable(context: Context, path: String): Boolean = try {
        context.assets.open(path).use { it.read() >= 0 }
    } catch (_: Exception) {
        false
    }

    private fun isNonEmptyFile(file: File): Boolean = file.isFile && file.length() > 0L

    private fun rootCause(failure: Throwable): String {
        var root = failure
        while (root.cause != null && root.cause !== root) root = requireNotNull(root.cause)
        return root.message?.takeIf(String::isNotBlank) ?: root.javaClass.simpleName
    }
}
