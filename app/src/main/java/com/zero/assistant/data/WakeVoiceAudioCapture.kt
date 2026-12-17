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
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

internal class WakeVoiceAudioCapture(
    context: Context,
    private val sensitivity: WakeWordSettings.Sensitivity,
    private val onKeyword: (String) -> Unit,
    private val onFailure: (Exception) -> Unit,
    private val oneBreathPipeline: OneBreathVoicePipeline? = null,
) {
    private val pocketGuard = PocketGuardManager.get(context)
    private val capturedFrames = AtomicLong(0L)
    @Volatile private var captureStartedElapsedMs = 0L

    val framesPerSecond: Int
        get() {
            val startedAt = captureStartedElapsedMs
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            if (startedAt == 0L || elapsed <= 0L) return 0
            return (capturedFrames.get() * 1_000L / elapsed).toInt()
        }

    val audioSessionId: Int
        get() = audioRecord.audioSessionId

    val initializationWarnings: List<String>
        get() = warnings.toList()

    val hasKeywordSpotter: Boolean
        get() = neuralWakeWordEngine != null
    val hasNeuralVoiceGatekeeper: Boolean
        get() = voiceGatekeeper != null
    val hasOneBreathPipeline: Boolean
        get() = oneBreathPipeline != null

    private val running = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val warnings = mutableListOf<String>()
    private val normalizer = AutomaticGainController()
    private var keywordSpotter = createKeywordSpotter(context, sensitivity)
    private var keywordStream: OnlineStream? = createKeywordStream()
    private var voiceGatekeeper: NeuralVoiceGatekeeper? = createVoiceGatekeeper(context)
    private var neuralWakeWordEngine: NeuralWakeWordEngine? = createNeuralWakeWordEngine(sensitivity)
    private val audioRecord: AudioRecord
    private var worker: Thread? = null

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
        check(running.compareAndSet(false, true)) { "Microphone capture is already running." }
        try {
            captureStartedElapsedMs = SystemClock.elapsedRealtime()
            audioRecord.startRecording()
            if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw IOException("Android did not start microphone recording.")
            }
            worker = Thread(::captureLoop, "ZERO-WakeAudioCapture").apply {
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
        val normalizedPcmSamples = ShortArray(FRAME_SAMPLES)
        var wakeTriggered = false
        OneBreathVoicePipeline.prioritizeAudioThread()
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
                if (!running.get() || captured != samples.size) continue
                val inputRms = normalizer.process(samples, boostedSamples)
                for (index in samples.indices) {
                    val normalized = (boostedSamples[index] * PCM_SCALE).toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    normalizedPcmSamples[index] = normalized.toShort()
                }
                capturedFrames.incrementAndGet()
                if (pocketGuard.isPocketLocked()) continue
                WakeAudioFrameRouter.publish(normalizedPcmSamples)
                oneBreathPipeline?.acceptFrame(normalizedPcmSamples)
                if (wakeTriggered) continue
                val keyword = neuralWakeWordEngine?.processFrame(
                    input = boostedSamples,
                    inputRms = inputRms,
                    nowMillis = SystemClock.elapsedRealtime(),
                )
                if (!keyword.isNullOrBlank()) {
                    wakeTriggered = true
                    oneBreathPipeline?.beginCommand()
                    onKeyword(keyword)
                }
            }
        } catch (failure: Exception) {
            if (running.getAndSet(false)) onFailure(failure)
        } catch (failure: LinkageError) {
            if (running.getAndSet(false)) {
                onFailure(IllegalStateException("The offline wake runtime could not process microphone audio.", failure))
            }
        } finally {
            releaseResources()
        }
    }

    private fun createKeywordSpotter(context: Context, sensitivity: WakeWordSettings.Sensitivity): KeywordSpotter? =
        try {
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
                    keywordsFile = KWS_KEYWORDS_ASSET,
                    keywordsScore = sensitivity.keywordBoost,
                    keywordsThreshold = sensitivity.keywordThreshold,
                    numTrailingBlanks = KWS_TRAILING_BLANKS,
                ),
            )
        } catch (failure: Exception) {
            warnings += "Sherpa keyword spotting unavailable: ${failure.message ?: "wake model could not be loaded"}"
            Log.e(TAG, "Sherpa keyword spotter could not be initialized.", failure)
            null
        } catch (failure: LinkageError) {
            warnings += "Sherpa keyword spotting unavailable: offline runtime could not be loaded"
            Log.e(TAG, "Sherpa keyword spotter native runtime could not be loaded.", failure)
            null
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

    private fun createVoiceGatekeeper(context: Context): NeuralVoiceGatekeeper? =
        try {
            NeuralVoiceGatekeeper.create(context)
        } catch (failure: Exception) {
            warnings += "Silero voice gatekeeper unavailable: ${failure.message ?: "VAD model could not be loaded"}"
            Log.e(TAG, "Silero voice gatekeeper could not be initialized.", failure)
            null
        } catch (failure: LinkageError) {
            warnings += "Silero voice gatekeeper unavailable: offline runtime could not be loaded"
            Log.e(TAG, "Silero voice gatekeeper native runtime could not be loaded.", failure)
            null
        }

    private fun createNeuralWakeWordEngine(sensitivity: WakeWordSettings.Sensitivity): NeuralWakeWordEngine? {
        val gatekeeper = voiceGatekeeper ?: return null
        val spotter = keywordSpotter ?: return null
        val stream = keywordStream ?: return null
        return NeuralWakeWordEngine(gatekeeper, spotter, stream, sensitivity)
    }

    private fun releaseModels() {
        neuralWakeWordEngine?.close()
        neuralWakeWordEngine = null
        voiceGatekeeper?.close()
        voiceGatekeeper = null
        keywordStream?.release()
        keywordStream = null
        keywordSpotter?.release()
        keywordSpotter = null
    }

    private fun releaseResources() {
        if (!released.compareAndSet(false, true)) return
        oneBreathPipeline?.close()
        releaseModels()
        audioRecord.release()
    }

    internal companion object {
        const val TAG = "ZERO-Wake"
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SAMPLES = 512
        const val BYTES_PER_SAMPLE = 2
        const val AUDIO_BUFFER_MULTIPLIER = 4
        const val PCM_SCALE = 32_768.0
        const val STOP_JOIN_TIMEOUT_MS = 1_000L
        const val KWS_FEATURE_DIM = 80
        const val KWS_MAX_ACTIVE_PATHS = 4
        const val KWS_TRAILING_BLANKS = 1
        const val CPU_PROVIDER = "cpu"
        const val BPE_MODELING_UNIT = "bpe"
        const val KWS_ENCODER_ASSET = "voice-models/sherpa-kws/encoder.int8.onnx"
        const val KWS_DECODER_ASSET = "voice-models/sherpa-kws/decoder.onnx"
        const val KWS_JOINER_ASSET = "voice-models/sherpa-kws/joiner.int8.onnx"
        const val KWS_TOKENS_ASSET = "voice-models/sherpa-kws/tokens.txt"
        const val KWS_BPE_ASSET = "voice-models/sherpa-kws/bpe.model"
        const val KWS_KEYWORDS_ASSET = "voice-models/sherpa-kws/keywords.txt"

        fun verifyBundledModel(context: Context) {
            val gatekeeper = NeuralVoiceGatekeeper.create(context)
            try {
                val spotter = KeywordSpotter(
                    context.applicationContext.assets,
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
                        keywordsFile = KWS_KEYWORDS_ASSET,
                        keywordsScore = WakeWordSettings.Sensitivity.Normal.keywordBoost,
                        keywordsThreshold = WakeWordSettings.Sensitivity.Normal.keywordThreshold,
                        numTrailingBlanks = KWS_TRAILING_BLANKS,
                    ),
                )
                try {
                    spotter.createStream().release()
                } finally {
                    spotter.release()
                }
            } finally {
                gatekeeper.close()
            }
        }
    }
}
