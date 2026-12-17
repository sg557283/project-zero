package com.zero.assistant.data

import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.OnlineStream

internal class NeuralWakeWordEngine(
    private val gatekeeper: NeuralVoiceGatekeeper,
    private val keywordSpotter: KeywordSpotter,
    private val keywordStream: OnlineStream,
    private val sensitivity: WakeWordSettings.Sensitivity,
    sampleRateHz: Int = NeuralVoiceGatekeeper.SAMPLE_RATE_HZ,
) : AutoCloseable {
    private val thresholds = AdaptiveThresholdController()
    private val confidence = WakeWordConfidenceFilter()
    private val filteredFrame = FloatArray(NeuralVoiceGatekeeper.FRAME_SIZE)
    private val speechPreRoll = ZeroAllocAudioBuffer(
        frameSize = NeuralVoiceGatekeeper.FRAME_SIZE,
        capacityFrames = WakeWordConfidenceFilter.CONFIRMATION_WINDOW_FRAMES,
    )
    private val preRollFrame = FloatArray(NeuralVoiceGatekeeper.FRAME_SIZE)
    private var stageTwoActive = false
    private var closed = false

    init {
        require(sampleRateHz == NeuralVoiceGatekeeper.SAMPLE_RATE_HZ) {
            "The bundled neural wake model requires 16 kHz audio."
        }
    }

    fun processFrame(input: FloatArray, inputRms: Float, nowMillis: Long): String? {
        check(!closed) { "Neural wake-word engine has been closed." }
        require(input.size == filteredFrame.size) { "Wake-word audio frame must contain 512 samples." }

        val probability = gatekeeper.estimateSpeechProbability(input, filteredFrame)
        val thresholdBeforeUpdate = thresholds.effectiveSpeechThreshold(sensitivity.vadThreshold)
        thresholds.observe(inputRms, probability, thresholdBeforeUpdate, nowMillis)
        val threshold = thresholds.effectiveSpeechThreshold(sensitivity.vadThreshold)
        val speechConfirmed = confidence.update(probability, threshold)
        val speechActive = gatekeeper.updateSpeechGate(probability, threshold, nowMillis)

        if (!stageTwoActive) {
            if (probability >= threshold) cacheSpeechFrame(filteredFrame)
            if (!speechConfirmed) {
                if (!speechActive) {
                    speechPreRoll.clear()
                    confidence.resetEvidence()
                }
                return null
            }
            stageTwoActive = true
            while (speechPreRoll.readFloatFrameInto(preRollFrame)) {
                val keyword = decode(preRollFrame, nowMillis)
                if (keyword != null) {
                    speechPreRoll.clear()
                    return keyword
                }
            }
            return null
        }

        if (!speechActive) {
            stageTwoActive = false
            speechPreRoll.clear()
            confidence.resetEvidence()
            keywordSpotter.reset(keywordStream)
            return null
        }
        return decode(filteredFrame, nowMillis)
    }

    override fun close() {
        if (closed) return
        closed = true
        speechPreRoll.clear()
        gatekeeper.close()
    }

    private fun cacheSpeechFrame(frame: FloatArray) {
        if (speechPreRoll.writeFloatFrame(frame)) return
        speechPreRoll.discardOldestFrame()
        speechPreRoll.writeFloatFrame(frame)
    }

    private fun decode(frame: FloatArray, nowMillis: Long): String? {
        keywordStream.acceptWaveform(frame, NeuralVoiceGatekeeper.SAMPLE_RATE_HZ)
        while (keywordSpotter.isReady(keywordStream)) {
            keywordSpotter.decode(keywordStream)
            val keyword = keywordSpotter.getResult(keywordStream).keyword
            if (keyword.isNotBlank()) {
                // Sherpa exposes thresholded keyword events, not per-frame keyword scores.
                val accepted = confidence.acceptTrigger(nowMillis)
                keywordSpotter.reset(keywordStream)
                if (accepted) return keyword
            }
        }
        return null
    }
}
