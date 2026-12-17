package com.zero.assistant.data

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import org.vosk.Recognizer
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

internal class VoiceAudioCapture(
    private val appContext: Context,
    private val recognizer: Recognizer,
    private val sensitivity: WakeWordSettings.Sensitivity,
    enableKeywordSpotter: Boolean,
    private val onRecognition: (String) -> Unit,
    private val onKeyword: (String) -> Unit,
    private val onFailure: (Exception) -> Unit,
    private val onBargeIn: () -> Unit = {},
    private val onPartialRecognition: (String) -> Unit = {},
    private val onAmplitude: (Float) -> Unit = {},
) {
    val audioSessionId: Int
        get() = audioRecord.audioSessionId

    val initializationWarnings: List<String>
        get() = warnings.toList()

    val hasVad: Boolean
        get() = vad != null

    val hasKeywordSpotter: Boolean
        get() = keywordSpotter != null

    private val running = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val warnings = CopyOnWriteArrayList<String>()
    private val normalizer = AutomaticGainController()
    private val audioRecord: AudioRecord
    private var vad: Vad? = createVad(appContext, sensitivity)
    private var keywordSpotter: KeywordSpotter? =
        if (enableKeywordSpotter) createKeywordSpotter(appContext, sensitivity) else null
    private var keywordStream: OnlineStream? = createKeywordStream()
    private var worker: Thread? = null
    @Volatile private var bargeInDetectionEnabled = false
    private var lastPartialText = ""
    private var lastPartialAt = 0L
    private var lastAmplitudeAt = 0L
    private val keywordReloadLock = Any()

    fun setBargeInDetectionEnabled(enabled: Boolean) {
        bargeInDetectionEnabled = enabled
    }

    init {
        val minimumBufferBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minimumBufferBytes <= 0) {
            releaseModels()
            throw IOException("Android could not determine a microphone buffer size.")
        }
        audioRecord = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minimumBufferBytes, FRAME_SAMPLES * BYTES_PER_SAMPLE * AUDIO_BUFFER_MULTIPLIER),
            )
        } catch (failure: IllegalArgumentException) {
            releaseModels()
            throw IOException("Android rejected the voice-recognition audio format.", failure)
        } catch (failure: IllegalStateException) {
            releaseModels()
            throw IOException("Android could not create the voice-recognition microphone.", failure)
        } catch (failure: SecurityException) {
            releaseModels()
            throw IOException("Android denied access to the voice-recognition microphone.", failure)
        }
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            releaseModels()
            throw IOException("Android could not initialize the voice-recognition microphone.")
        }
    }

    fun start() {
        check(!released.get()) { "Microphone capture has already been released." }
        check(running.compareAndSet(false, true)) { "Microphone capture is already running." }
        try {
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IOException("Android did not start microphone recording.")
            }
            worker = Thread(::captureLoop, "ZERO-VoiceAudioCapture").apply {
                isDaemon = true
                start()
            }
        } catch (failure: Exception) {
            running.set(false)
            releaseResources()
            throw failure
        }
    }

    fun stop() {
        if (!running.getAndSet(false)) {
            if (worker == null) releaseResources()
            return
        }
        try {
            if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) audioRecord.stop()
        } catch (failure: IllegalStateException) {
            Log.w(TAG, "Microphone stopped while audio capture was shutting down.", failure)
        }
        val currentWorker = worker
        if (currentWorker == null) releaseResources()
        else if (currentWorker !== Thread.currentThread()) {
            try {
                currentWorker.join(STOP_JOIN_TIMEOUT_MS)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            if (!currentWorker.isAlive) releaseResources()
        }
    }

    private fun captureLoop() {
        val samples = ShortArray(FRAME_SAMPLES)
        val boostedSamples = FloatArray(FRAME_SAMPLES)
        val pcm = ByteArray(FRAME_SAMPLES * BYTES_PER_SAMPLE)
        val normalizedPcmSamples = ShortArray(FRAME_SAMPLES)
        val preRoll = ZeroAllocAudioBuffer(FRAME_SAMPLES, PRE_ROLL_FRAMES)
        val preRollSamples = ShortArray(FRAME_SAMPLES)
        val preRollPcm = ByteArray(FRAME_SAMPLES * BYTES_PER_SAMPLE)
        val silenceDetector = VadSilenceDetector(sensitivity.vadThreshold)
        var speechGateOpen = false
        var bargeInFrames = 0

        try {
            while (running.get()) {
                var captured = 0
                while (captured < samples.size && running.get()) {
                    val read = audioRecord.read(
                        samples,
                        captured,
                        samples.size - captured,
                        AudioRecord.READ_BLOCKING,
                    )
                    if (read <= 0) {
                        if (running.get()) throw IOException("Microphone audio ended unexpectedly (read=$read).")
                        break
                    }
                    captured += read
                }
                if (!running.get()) break
                if (captured != samples.size) continue

                val inputRms = normalizer.process(samples, boostedSamples)
                for (index in samples.indices) {
                    val pcmSample = (boostedSamples[index] * PCM_SCALE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    normalizedPcmSamples[index] = pcmSample.toShort()
                    pcm[index * BYTES_PER_SAMPLE] = pcmSample.toByte()
                    pcm[index * BYTES_PER_SAMPLE + 1] = (pcmSample shr 8).toByte()
                }
                val nowElapsed = SystemClock.elapsedRealtime()
                if (nowElapsed - lastAmplitudeAt >= AMPLITUDE_UPDATE_INTERVAL_MS) {
                    val meanSquare = boostedSamples.sumOf { (it * it).toDouble() } / boostedSamples.size
                    onAmplitude(sqrt(meanSquare).toFloat().coerceIn(0f, 1f))
                    lastAmplitudeAt = nowElapsed
                }

                synchronized(keywordReloadLock) {
                    val currentSpotter = keywordSpotter
                    val currentStream = keywordStream
                    if (currentSpotter != null && currentStream != null) {
                        currentStream.acceptWaveform(boostedSamples, SAMPLE_RATE_HZ)
                        while (currentSpotter.isReady(currentStream)) {
                            val keywordDecodeStartedAt = SystemClock.elapsedRealtime()
                            currentSpotter.decode(currentStream)
                            val keyword = currentSpotter.getResult(currentStream).keyword
                            if (keyword.isNotBlank()) {
                                AssistantDiagnostics.recordWakeWordTrigger(SystemClock.elapsedRealtime() - keywordDecodeStartedAt)
                                onKeyword(keyword)
                                currentSpotter.reset(currentStream)
                            }
                        }
                    }
                }

                val speechProbability = vad?.compute(boostedSamples)
                val now = System.nanoTime() / NANOS_PER_MILLI
                val speechDetected = speechProbability?.let { silenceDetector.update(it, now, inputRms) } ?: true
                if (bargeInDetectionEnabled) {
                    if (speechProbability != null && speechProbability >= BARGE_IN_VAD_THRESHOLD) {
                        bargeInFrames += 1
                        if (bargeInFrames >= BARGE_IN_CONFIRMATION_FRAMES) {
                            bargeInDetectionEnabled = false
                            onBargeIn()
                        }
                    } else {
                        bargeInFrames = 0
                    }
                } else {
                    bargeInFrames = 0
                }
                if (speechDetected) {
                    if (!speechGateOpen) {
                        cachePreRollFrame(preRoll, normalizedPcmSamples)
                        while (preRoll.readShortFrameInto(preRollSamples)) {
                            samplesToPcm16(preRollSamples, preRollPcm)
                            acceptSpeech(preRollPcm)
                        }
                    } else {
                        acceptSpeech(pcm)
                        cachePreRollFrame(preRoll, normalizedPcmSamples)
                    }
                    speechGateOpen = true
                } else {
                    if (speechGateOpen) {
                        acceptSpeech(pcm)
                        preRoll.clear()
                    }
                    speechGateOpen = false
                    cachePreRollFrame(preRoll, normalizedPcmSamples)
                }
            }
        } catch (failure: Exception) {
            if (running.getAndSet(false)) onFailure(failure)
        } catch (failure: LinkageError) {
            if (running.getAndSet(false)) {
                onFailure(IllegalStateException("The offline audio runtime could not process microphone audio.", failure))
            }
        } finally {
            releaseResources()
        }
    }

    private fun acceptSpeech(pcm: ByteArray) {
        if (recognizer.acceptWaveForm(pcm, pcm.size)) {
            val result = recognizer.result
            if (result.isNotBlank()) onRecognition(result)
            lastPartialText = ""
        } else {
            val partialResult = recognizer.partialResult
            val partialText = runCatching { org.json.JSONObject(partialResult).optString("partial").trim() }.getOrDefault("")
            val now = SystemClock.elapsedRealtime()
            if (partialText.isNotBlank() && partialText != lastPartialText && now - lastPartialAt >= PARTIAL_UPDATE_INTERVAL_MS) {
                lastPartialText = partialText
                lastPartialAt = now
                onPartialRecognition(partialResult)
            }
        }
    }

    private fun cachePreRollFrame(buffer: ZeroAllocAudioBuffer, samples: ShortArray) {
        if (buffer.writeShortFrame(samples)) return
        buffer.discardOldestFrame()
        buffer.writeShortFrame(samples)
    }

    private fun samplesToPcm16(samples: ShortArray, output: ByteArray) {
        for (index in samples.indices) {
            val sample = samples[index].toInt()
            output[index * BYTES_PER_SAMPLE] = sample.toByte()
            output[index * BYTES_PER_SAMPLE + 1] = (sample shr 8).toByte()
        }
    }

    private fun createVad(context: Context, sensitivity: WakeWordSettings.Sensitivity): Vad? {
        return try {
            Vad(
                context.assets,
                VadModelConfig(
                    sileroVadModelConfig = SileroVadModelConfig(
                        model = VAD_MODEL_ASSET,
                        threshold = sensitivity.vadThreshold,
                        minSilenceDuration = VAD_MIN_SILENCE_SECONDS,
                        minSpeechDuration = VAD_MIN_SPEECH_SECONDS,
                        windowSize = FRAME_SAMPLES,
                        maxSpeechDuration = VAD_MAX_SPEECH_SECONDS,
                    ),
                    sampleRate = SAMPLE_RATE_HZ,
                    numThreads = 1,
                    provider = CPU_PROVIDER,
                ),
            )
        } catch (failure: Exception) {
            warnings += "Silero VAD unavailable: ${failure.message ?: "model could not be loaded"}"
            Log.e(TAG, "Silero VAD could not be initialized.", failure)
            null
        } catch (failure: LinkageError) {
            warnings += "Silero VAD unavailable: offline runtime could not be loaded"
            Log.e(TAG, "Silero VAD native runtime could not be loaded.", failure)
            null
        }
    }

    fun hotReloadKeywords(): Boolean = synchronized(keywordReloadLock) {
        if (released.get()) return@synchronized false
        runCatching {
            Thread.sleep(HOT_RELOAD_PAUSE_MS)
            keywordStream?.release()
            keywordStream = null
            keywordSpotter?.release()
            keywordSpotter = null
            keywordSpotter = createKeywordSpotter(appContext, sensitivity, fromHotReload = true)
            keywordStream = createKeywordStream()
            keywordSpotter != null && keywordStream != null
        }.getOrElse { false }
    }

    private fun createKeywordSpotter(context: Context, sensitivity: WakeWordSettings.Sensitivity, fromHotReload: Boolean = false): KeywordSpotter? {
        return try {
            WakeWordFileManager(context).ensureWritableFiles()
            KeywordSpotter(
                context.assets,
                KeywordSpotterConfig(
                    featConfig = FeatureConfig(sampleRate = SAMPLE_RATE_HZ, featureDim = KWS_FEATURE_DIM),
                    modelConfig = OnlineModelConfig(
                        transducer = OnlineTransducerModelConfig(
                            encoder = KWS_ENCODER_ASSET,
                            decoder = KWS_DECODER_ASSET,
                            joiner = KWS_JOINER_ASSET,
                        ),
                        tokens = KWS_TOKENS_ASSET,
                        numThreads = 1,
                        provider = CPU_PROVIDER,
                        modelingUnit = BPE_MODELING_UNIT,
                        bpeVocab = KWS_BPE_ASSET,
                    ),
                    maxActivePaths = KWS_MAX_ACTIVE_PATHS,
                    keywordsFile = WakeWordFileManager(context).keywordsFile.absolutePath,
                    keywordsScore = sensitivity.keywordBoost,
                    keywordsThreshold = sensitivity.keywordThreshold,
                    numTrailingBlanks = KWS_TRAILING_BLANKS,
                ),
            )
        } catch (failure: Exception) {
            warnings += "Sherpa keyword spotting unavailable: ${failure.message ?: "English wake model could not be loaded"}"
            Log.e(TAG, "Sherpa keyword spotter could not be initialized.", failure)
            null
        } catch (failure: LinkageError) {
            warnings += "Sherpa keyword spotting unavailable: offline runtime could not be loaded"
            Log.e(TAG, "Sherpa keyword spotter native runtime could not be loaded.", failure)
            null
        }
    }

    private fun createKeywordStream(): OnlineStream? {
        val spotter = keywordSpotter ?: return null
        return try {
            spotter.createStream()
        } catch (failure: Exception) {
            warnings += "Sherpa keyword stream unavailable: ${failure.message ?: "wake phrases could not be initialized"}"
            Log.e(TAG, "Sherpa keyword stream could not be initialized.", failure)
            spotter.release()
            keywordSpotter = null
            null
        } catch (failure: LinkageError) {
            warnings += "Sherpa keyword stream unavailable: offline runtime could not be loaded"
            Log.e(TAG, "Sherpa keyword stream native runtime could not be loaded.", failure)
            spotter.release()
            keywordSpotter = null
            null
        }
    }

    private fun releaseModels() = synchronized(keywordReloadLock) {
        keywordStream?.release()
        keywordStream = null
        keywordSpotter?.release()
        keywordSpotter = null
        vad?.release()
        vad = null
    }

    private fun releaseResources() {
        if (!released.compareAndSet(false, true)) return
        releaseModels()
        runCatching { audioRecord.release() }
            .onFailure { Log.w(TAG, "Microphone could not be fully released.", it) }
    }

    private companion object {
        const val TAG = "ZERO-Voice"
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 512
        const val BYTES_PER_SAMPLE = 2
        const val AUDIO_BUFFER_MULTIPLIER = 4
        const val PRE_ROLL_DURATION_MS = 1_200
        const val PRE_ROLL_FRAMES =
            (SAMPLE_RATE_HZ * PRE_ROLL_DURATION_MS / 1_000 + FRAME_SAMPLES - 1) / FRAME_SAMPLES
        const val STOP_JOIN_TIMEOUT_MS = 1_000L
        const val NANOS_PER_MILLI = 1_000_000L
        const val BARGE_IN_VAD_THRESHOLD = 0.65f
        const val BARGE_IN_CONFIRMATION_FRAMES = 3
        const val PCM_SCALE = 32_768.0
        const val AMPLITUDE_UPDATE_INTERVAL_MS = 100L
        const val HOT_RELOAD_PAUSE_MS = 50L
        const val PARTIAL_UPDATE_INTERVAL_MS = 140L
        const val KWS_FEATURE_DIM = 80
        const val KWS_MAX_ACTIVE_PATHS = 4
        const val KWS_TRAILING_BLANKS = 1
        const val VAD_MIN_SILENCE_SECONDS = 0.45f
        const val VAD_MIN_SPEECH_SECONDS = 0.1f
        const val VAD_MAX_SPEECH_SECONDS = 20f
        const val CPU_PROVIDER = "cpu"
        const val BPE_MODELING_UNIT = "bpe"
        const val KWS_ENCODER_ASSET = "voice-models/sherpa-kws/encoder.int8.onnx"
        const val KWS_DECODER_ASSET = "voice-models/sherpa-kws/decoder.onnx"
        const val KWS_JOINER_ASSET = "voice-models/sherpa-kws/joiner.int8.onnx"
        const val KWS_TOKENS_ASSET = "voice-models/sherpa-kws/tokens.txt"
        const val KWS_BPE_ASSET = "voice-models/sherpa-kws/bpe.model"
        const val VAD_MODEL_ASSET = "voice-models/vad/silero_vad.onnx"
    }
}
