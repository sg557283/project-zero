package com.zero.assistant.wakeword

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.util.concurrent.atomic.AtomicBoolean
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

interface WakeWordDetector : AutoCloseable {
    fun start(onDetected: () -> Unit, onFailure: (Throwable) -> Unit = {})
    fun stop()
    override fun close()
}

abstract class AudioRecordWakeWordDetector(
    context: Context,
    private val engineName: String,
    private val onFrameProcessed: () -> Unit = {},
) : WakeWordDetector {
    protected val appContext = context.applicationContext
    private val running = AtomicBoolean(false)
    private var record: AudioRecord? = null

    protected abstract fun initialize(): DetectorRuntime
    protected abstract fun DetectorRuntime.process(frame: ShortArray): Boolean

    override fun start(onDetected: () -> Unit, onFailure: (Throwable) -> Unit) {
        if (running.get()) return
        var runtime: DetectorRuntime? = null
        try {
            runtime = runBlocking(Dispatchers.IO) { initialize() }
            val activeRuntime = requireNotNull(runtime)
            WakeWordDiagnostics.checkpoint(
                appContext,
                step = 4,
                label = "AudioRecord started (AudioRecord initialization in progress)",
                inProgress = true,
            )
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            check(minBuffer > 0) { "Android returned an invalid microphone buffer size." }
            check(minBuffer <= Int.MAX_VALUE / 4) { "Android returned an unsafe microphone buffer size." }
            val audioRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuffer * 4,
            )
            record = audioRecord
            check(audioRecord.state == AudioRecord.STATE_INITIALIZED) { "Microphone could not be initialized." }
            running.set(true)
            Thread({
                try {
                    WakeWordDiagnostics.checkpoint(
                        appContext,
                        step = 4,
                        label = "AudioRecord started (startRecording in progress)",
                        inProgress = true,
                    )
                    audioRecord.startRecording()
                    WakeWordDiagnostics.checkpoint(
                        appContext,
                        step = 4,
                        label = "AudioRecord started",
                        inProgress = false,
                    )
                    val frame = ShortArray(FRAME_SIZE)
                    while (running.get()) {
                        val count = audioRecord.read(frame, 0, frame.size)
                        check(count >= 0) { "AudioRecord could not read microphone audio (code $count)." }
                        if (count == 0) continue
                        onFrameProcessed()
                        val samples = if (count == frame.size) frame else frame.copyOf(count)
                        if (activeRuntime.process(samples)) {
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
                    running.set(false)
                    activeRuntime.close()
                    releaseRecord()
                }
            }, "ZERO-$engineName").start()
        } catch (failure: Throwable) {
            running.set(false)
            releaseRecord()
            runtime?.let { activeRuntime ->
                try {
                    activeRuntime.close()
                } catch (closeFailure: Throwable) {
                    failure.addSuppressed(closeFailure)
                }
            }
            WakeWordDiagnostics.failure(appContext, failure)
            onFailure(failure)
            throw WakeWordUnavailableException("$engineName model is unavailable.", failure)
        }
    }

    override fun stop() {
        running.set(false)
        releaseRecord()
    }

    override fun close() = stop()

    private fun releaseRecord() {
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
    }

    interface DetectorRuntime : AutoCloseable

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME_SIZE = 512
        private const val TAG = "ZERO-Wake"
    }
}

class SherpaOnnxWakeWordDetector(
    context: Context,
    onFrameProcessed: () -> Unit = {},
) : AudioRecordWakeWordDetector(context, "Sherpa-ONNX", onFrameProcessed) {
    override fun initialize(): DetectorRuntime {
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 1,
            label = "JNI loaded (native library load in progress)",
            inProgress = true,
        )
        System.loadLibrary("sherpa-onnx-jni")
        WakeWordDiagnostics.checkpoint(appContext, step = 1, label = "JNI loaded", inProgress = true)

        val files = WakeWordAssets.ensureSherpaFiles(appContext)
        WakeWordAssets.verifyFiles(files)
        WakeWordModelManager.validateKeywordFile(files.tokens, files.keywords)
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 2,
            label = "BPE keywords validated",
            inProgress = true,
        )
        WakeWordDiagnostics.checkpoint(
            appContext,
            step = 3,
            label = "KeywordSpotter created (native initialization in progress)",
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
                    numThreads = 2,
                    provider = "cpu",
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

    companion object {
        fun verifyBundledModel(context: Context) {
            val appContext = context.applicationContext
            try {
                val files = WakeWordAssets.ensureSherpaFiles(appContext)
                WakeWordAssets.verifyFiles(files)
                val nativeLibrary = File(
                    appContext.applicationInfo.nativeLibraryDir,
                    "libsherpa-onnx-jni.so",
                )
                check(Build.SUPPORTED_ABIS.isNotEmpty()) {
                    "No supported device ABI is available for Sherpa-ONNX."
                }
                check(nativeLibrary.isFile && nativeLibrary.length() > 0L) {
                    "Sherpa-ONNX native library is missing for ${Build.SUPPORTED_ABIS.joinToString()}: ${nativeLibrary.absolutePath}"
                }
                SherpaOnnxWakeWordDetector(appContext).initialize().close()
                WakeWordDiagnostics.checkpoint(
                    appContext,
                    step = 3,
                    label = "KeywordSpotter created (model preflight complete)",
                    inProgress = false,
                )
            } catch (failure: Throwable) {
                WakeWordDiagnostics.failure(appContext, failure)
                throw IllegalStateException(describeFailure(failure), failure)
            }
        }

        private fun describeFailure(failure: Throwable): String {
            var root = failure
            while (root.cause != null && root.cause !== root) root = root.cause!!
            return "${root.javaClass.simpleName}: ${root.message ?: "No error message was provided."}"
        }
    }
}

class WakeWordUnavailableException(message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)
