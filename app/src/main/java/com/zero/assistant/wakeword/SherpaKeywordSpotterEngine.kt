package com.zero.assistant.wakeword

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.concurrent.atomic.AtomicBoolean

interface WakeWordDetector : AutoCloseable {
    fun start(
        onDetected: () -> Unit,
        onFailure: (Throwable) -> Unit = {},
        onListening: () -> Unit = {},
    )
    fun stop()
    override fun close()
}

abstract class AudioRecordWakeWordEngine(
    context: Context,
    private val engineName: String,
    private val onFrameProcessed: () -> Unit = {},
) : WakeWordDetector {
    protected val appContext = context.applicationContext
    private val running = AtomicBoolean(false)
    private val recordLock = Any()
    @Volatile private var record: AudioRecord? = null

    protected abstract fun initialize(): DetectorRuntime
    protected abstract fun DetectorRuntime.process(frame: ShortArray): Boolean

    override fun start(
        onDetected: () -> Unit,
        onFailure: (Throwable) -> Unit,
        onListening: () -> Unit,
    ) {
        if (!running.compareAndSet(false, true)) return
        try {
            Thread({
                capture(onDetected, onFailure, onListening)
            }, "ZERO-$engineName").start()
        } catch (failure: Throwable) {
            running.set(false)
            WakeWordDiagnostics.failure(appContext, failure)
            onFailure(failure)
            throw WakeWordUnavailableException("$engineName capture could not start.", failure)
        }
    }

    override fun stop() {
        running.set(false)
        releaseRecord()
    }

    override fun close() = stop()

    private fun releaseRecord() {
        val audioRecord = synchronized(recordLock) {
            record.also { record = null }
        }
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
    }

    private fun capture(
        onDetected: () -> Unit,
        onFailure: (Throwable) -> Unit,
        onListening: () -> Unit,
    ) {
        var runtime: DetectorRuntime? = null
        var nativeSessionActive = false
        try {
            runtime = initialize()
            if (!running.get()) return
            WakeWordDiagnostics.checkpoint(
                appContext,
                step = 4,
                label = "AudioRecord initialization in progress",
                inProgress = true,
            )
            val minBuffer = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            check(minBuffer > 0) { "Android returned an invalid microphone buffer size ($minBuffer)." }
            check(minBuffer <= Int.MAX_VALUE / 4) { "Android returned an unsafe microphone buffer size." }
            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 4,
            )
            check(audioRecord.state == AudioRecord.STATE_INITIALIZED) {
                audioRecord.release()
                "Microphone could not be initialized."
            }
            synchronized(recordLock) {
                if (!running.get()) {
                    audioRecord.release()
                    return
                }
                record = audioRecord
                WakeWordDiagnostics.checkpoint(
                    appContext,
                    step = 4,
                    label = "AudioRecord ready; startRecording in progress",
                    inProgress = true,
                )
                audioRecord.startRecording()
                check(audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    "AudioRecord did not enter the recording state."
                }
            }
            WakeWordDiagnostics.setNativeSessionActive(appContext, true)
            nativeSessionActive = true
            WakeWordDiagnostics.checkpoint(
                appContext,
                step = 4,
                label = "AudioRecord started",
                inProgress = false,
            )
            onListening()
            val frame = ShortArray(FRAME_SIZE)
            while (running.get()) {
                val audioRecord = synchronized(recordLock) { record } ?: break
                val count = audioRecord.read(frame, 0, frame.size)
                if (count < 0) {
                    if (!running.get()) break
                    error("AudioRecord could not read microphone audio (code $count).")
                }
                if (count == 0) continue
                onFrameProcessed()
                val samples = if (count == frame.size) frame else frame.copyOf(count)
                if (requireNotNull(runtime).process(samples)) {
                    running.set(false)
                    onDetected()
                    break
                }
            }
        } catch (failure: Throwable) {
            Log.e(TAG, "$engineName wake-word capture failed.", failure)
            WakeWordDiagnostics.failure(appContext, failure)
            onFailure(failure)
        } finally {
            try {
                runtime?.close()
            } catch (failure: Throwable) {
                Log.e(TAG, "$engineName native runtime release failed.", failure)
                WakeWordDiagnostics.failure(appContext, failure)
                onFailure(failure)
            } finally {
                try {
                    if (nativeSessionActive) WakeWordDiagnostics.setNativeSessionActive(appContext, false)
                } finally {
                    releaseRecord()
                    running.set(false)
                }
            }
        }
    }

    interface DetectorRuntime : AutoCloseable

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SIZE = 512
        private const val TAG = "ZERO-Wake"
    }
}

class SherpaKeywordSpotterEngine(
    context: Context,
    onFrameProcessed: () -> Unit = {},
) : AudioRecordWakeWordEngine(context, "Sherpa-ONNX", onFrameProcessed) {
    override fun initialize(): DetectorRuntime {
        WakeWordModelRepository.verifyNativeLibraries(appContext)
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 1,
            label = "JNI loading in progress",
            inProgress = true,
        )
        System.loadLibrary("sherpa-onnx-jni")
        WakeWordDiagnostics.checkpoint(appContext, step = 1, label = "JNI loaded", inProgress = true)
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 2,
            label = "BPE keywords validation in progress",
            inProgress = true,
        )
        val files = WakeWordModelRepository.ensureSherpaFiles(appContext)
        WakeWordModelRepository.verifyFiles(files)
        WakeWordModelRepository.validateKeywordFile(files.tokens, files.keywords)
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 2,
            label = "BPE keywords validated",
            inProgress = true,
        )
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 3,
            label = "KeywordSpotter creation in progress",
            inProgress = true,
        )
        val spotter = KeywordSpotter(
            null,
            KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = files.encoder.absolutePath,
                        decoder = files.decoder.absolutePath,
                        joiner = files.joiner.absolutePath,
                    ),
                    tokens = files.tokens.absolutePath,
                    numThreads = 1,
                    provider = "cpu",
                    modelType = "zipformer2",
                    modelingUnit = "bpe",
                    bpeVocab = files.bpe.absolutePath,
                ),
                maxActivePaths = 4,
                keywordsFile = files.keywords.absolutePath,
                keywordsScore = 1.5f,
                keywordsThreshold = 0.25f,
                numTrailingBlanks = 1,
            ),
        )
        return try {
            WakeWordDiagnostics.checkpoint(
                appContext,
                step = 3,
                label = "KeywordSpotter created; stream creation in progress",
                inProgress = true,
            )
            val stream = spotter.createStream()
            WakeWordDiagnostics.checkpoint(
                appContext,
                step = 3,
                label = "KeywordSpotter created",
                inProgress = true,
            )
            SherpaRuntime(spotter, stream)
        } catch (failure: Throwable) {
            spotter.release()
            throw failure
        }
    }

    override fun DetectorRuntime.process(frame: ShortArray): Boolean {
        val runtime = this as SherpaRuntime
        runtime.stream.acceptWaveform(frame.map { it / 32_768f }.toFloatArray(), SAMPLE_RATE)
        while (runtime.spotter.isReady(runtime.stream)) {
            runtime.spotter.decode(runtime.stream)
            if (runtime.spotter.getResult(runtime.stream).keyword.isNotBlank()) return true
        }
        return false
    }

    private class SherpaRuntime(
        val spotter: KeywordSpotter,
        val stream: OnlineStream,
    ) : DetectorRuntime {
        override fun close() {
            stream.release()
            spotter.release()
        }
    }
}

class WakeWordUnavailableException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)
