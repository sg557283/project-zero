package com.zero.assistant.data

import android.os.Process
import android.util.Log
import org.json.JSONObject
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

internal class OneBreathVoicePipeline(
    private val recognizer: Recognizer,
    private val onCommand: (String) -> Unit,
    private val isWakeOnly: (String) -> Boolean,
) : AutoCloseable {
    private val preRoll = ZeroAllocAudioBuffer(WakeVoiceAudioCapture.FRAME_SAMPLES, PRE_ROLL_FRAME_COUNT)
    private val preRollSamples = ShortArray(WakeVoiceAudioCapture.FRAME_SAMPLES)
    private val pcmFrame = ByteArray(WakeVoiceAudioCapture.FRAME_SAMPLES * WakeVoiceAudioCapture.BYTES_PER_SAMPLE)
    private val commandMode = AtomicBoolean(false)
    private val completed = AtomicBoolean(false)
    private var postWakeFrameCount = 0

    fun acceptFrame(samples: ShortArray) {
        if (!commandMode.get()) {
            cachePreRollFrame(samples)
            return
        }
        postWakeFrameCount += 1
        acceptCommandFrame(samples, isPostWakeFrame = true)
    }

    fun beginCommand() {
        if (!commandMode.compareAndSet(false, true)) return
        while (preRoll.readShortFrameInto(preRollSamples)) {
            acceptCommandFrame(preRollSamples, isPostWakeFrame = false)
        }
    }

    private fun acceptCommandFrame(samples: ShortArray, isPostWakeFrame: Boolean) {
        if (completed.get()) return
        try {
            samplesToPcm16(samples)
            if (recognizer.acceptWaveForm(pcmFrame, pcmFrame.size)) {
                if (isPostWakeFrame && postWakeFrameCount >= MIN_POST_WAKE_FRAMES) {
                    if (completed.compareAndSet(false, true)) {
                        val transcript = JSONObject(recognizer.result).optString("text").trim()
                        if (transcript.isNotBlank() && !isWakeOnly(transcript)) onCommand(transcript)
                        else {
                            completed.set(false)
                            recognizer.reset()
                        }
                    }
                } else {
                    recognizer.reset()
                }
            }
        } catch (failure: Exception) {
            if (completed.compareAndSet(false, true)) {
                Log.w(TAG, "Continuous command transcription stopped.", failure)
            }
        }
    }

    private fun cachePreRollFrame(samples: ShortArray) {
        if (preRoll.writeShortFrame(samples)) return
        preRoll.discardOldestFrame()
        preRoll.writeShortFrame(samples)
    }

    private fun samplesToPcm16(samples: ShortArray) {
        for (index in samples.indices) {
            val sample = samples[index].toInt()
            pcmFrame[index * 2] = sample.toByte()
            pcmFrame[index * 2 + 1] = (sample shr 8).toByte()
        }
    }

    override fun close() {
        completed.set(true)
        runCatching { recognizer.close() }
        preRoll.clear()
    }

    companion object {
        private const val TAG = "ZERO-OneBreath"
        private const val PRE_ROLL_MS = 1_200
        private const val FRAME_DURATION_MS = 32
        private const val MIN_POST_WAKE_MS = 320
        private const val MIN_POST_WAKE_FRAMES = MIN_POST_WAKE_MS / FRAME_DURATION_MS
        private const val PRE_ROLL_FRAME_COUNT = (PRE_ROLL_MS + FRAME_DURATION_MS - 1) / FRAME_DURATION_MS

        fun prioritizeAudioThread() {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
                .onFailure { Log.w(TAG, "Could not raise audio thread priority.", it) }
        }
    }
}
