package com.zero.assistant.data

import android.content.Context
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal class NeuralVoiceGatekeeper private constructor(
    private val vad: Vad,
    sampleRateHz: Int,
    private val hangoverMillis: Long,
) : AutoCloseable {
    private val bandpassFilter = HumanSpeechBandpassFilter(sampleRateHz)
    private val speechHangover = SpeechHangoverGate(hangoverMillis)
    private var closed = false

    fun estimateSpeechProbability(input: FloatArray, filteredOutput: FloatArray): Float {
        require(filteredOutput.size >= input.size) { "Filtered output must fit the input audio frame." }
        bandpassFilter.process(input, filteredOutput)
        return vad.compute(filteredOutput).coerceIn(0f, 1f)
    }

    fun updateSpeechGate(probability: Float, threshold: Float, nowMillis: Long): Boolean {
        return speechHangover.update(probability, threshold, nowMillis)
    }

    override fun close() {
        if (closed) return
        closed = true
        vad.release()
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val FRAME_SIZE = 512
        const val HIGH_PASS_HZ = 100
        const val LOW_PASS_HZ = 3_800
        const val DEFAULT_HANGOVER_MILLIS = 600L
        const val MODEL_VOICE_THRESHOLD = 0.35f

        fun create(
            context: Context,
            sampleRateHz: Int = SAMPLE_RATE_HZ,
            frameSize: Int = FRAME_SIZE,
            hangoverMillis: Long = DEFAULT_HANGOVER_MILLIS,
            modelFile: File? = null,
        ): NeuralVoiceGatekeeper {
            require(sampleRateHz > LOW_PASS_HZ) { "Sample rate must exceed the low-pass cutoff frequency." }
            require(frameSize > 0) { "VAD frame size must be positive." }
            require(hangoverMillis >= 0L) { "VAD hangover cannot be negative." }
            val validatedModel = modelFile ?: WakeWordFileManager(context).ensureWritableFiles().vad
            check(validatedModel.isFile && validatedModel.length() > 0L) {
                "Downloading Wake-Word model..."
            }
            val vad = try {
                Vad(
                    null,
                    VadModelConfig(
                        sileroVadModelConfig = SileroVadModelConfig(
                            model = validatedModel.absolutePath,
                            threshold = MODEL_VOICE_THRESHOLD,
                            minSilenceDuration = 0.45f,
                            minSpeechDuration = 0.1f,
                            windowSize = frameSize,
                            maxSpeechDuration = 20f,
                        ),
                        sampleRate = sampleRateHz,
                        numThreads = 1,
                        provider = "cpu",
                    ),
                )
            } catch (failure: Throwable) {
                throw IllegalStateException("Sherpa VAD native runtime could not be initialized.", failure)
            }
            return NeuralVoiceGatekeeper(vad, sampleRateHz, hangoverMillis)
        }
    }

}

internal class SpeechHangoverGate(private val hangoverMillis: Long = NeuralVoiceGatekeeper.DEFAULT_HANGOVER_MILLIS) {
    private var speechUntilMillis = Long.MIN_VALUE

    init {
        require(hangoverMillis >= 0L) { "VAD hangover cannot be negative." }
    }

    fun update(probability: Float, threshold: Float, nowMillis: Long): Boolean {
        require(probability.isFinite() && threshold.isFinite() && threshold in 0f..1f) {
            "VAD probability and threshold must be finite values between zero and one."
        }
        require(probability in 0f..1f) { "VAD probability must be between zero and one." }
        if (probability >= threshold) speechUntilMillis = nowMillis + hangoverMillis
        return speechUntilMillis != Long.MIN_VALUE && nowMillis <= speechUntilMillis
    }
}

internal class HumanSpeechBandpassFilter(sampleRateHz: Int) {
    init {
        require(sampleRateHz > NeuralVoiceGatekeeper.LOW_PASS_HZ) {
            "Sample rate must exceed the low-pass cutoff frequency."
        }
    }

    private val highPass = Biquad.create(sampleRateHz, NeuralVoiceGatekeeper.HIGH_PASS_HZ, highPass = true)
    private val lowPass = Biquad.create(sampleRateHz, NeuralVoiceGatekeeper.LOW_PASS_HZ, highPass = false)

    fun process(input: FloatArray, output: FloatArray) {
        require(output.size >= input.size) { "Filtered output must fit the input audio frame." }
        for (index in input.indices) {
            output[index] = lowPass.process(highPass.process(input[index]))
        }
    }

    private class Biquad private constructor(
        private val b0: Float,
        private val b1: Float,
        private val b2: Float,
        private val a1: Float,
        private val a2: Float,
    ) {
        private var x1 = 0f
        private var x2 = 0f
        private var y1 = 0f
        private var y2 = 0f

        fun process(input: Float): Float {
            val output = b0 * input + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1
            x1 = input
            y2 = y1
            y1 = output
            return output
        }

        companion object {
            fun create(sampleRateHz: Int, cutoffHz: Int, highPass: Boolean): Biquad {
                val omega = 2.0 * PI * cutoffHz / sampleRateHz
                val cosine = cos(omega)
                val alpha = sin(omega) / (2.0 * sqrt(0.5))
                val b0: Double
                val b1: Double
                val b2: Double
                if (highPass) {
                    b0 = (1.0 + cosine) / 2.0
                    b1 = -(1.0 + cosine)
                    b2 = b0
                } else {
                    b0 = (1.0 - cosine) / 2.0
                    b1 = 1.0 - cosine
                    b2 = b0
                }
                val a0 = 1.0 + alpha
                return Biquad(
                    b0 = (b0 / a0).toFloat(),
                    b1 = (b1 / a0).toFloat(),
                    b2 = (b2 / a0).toFloat(),
                    a1 = (-2.0 * cosine / a0).toFloat(),
                    a2 = ((1.0 - alpha) / a0).toFloat(),
                )
            }
        }
    }
}
