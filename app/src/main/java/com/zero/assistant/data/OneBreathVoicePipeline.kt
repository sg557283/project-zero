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
    private val preRoll = PcmFrameRingBuffer(PRE_ROLL_FRAME_COUNT)
    private val commandMode = AtomicBoolean(false)
    private val completed = AtomicBoolean(false)
    private var postWakeFrameCount = 0

    fun acceptFrame(pcm: ByteArray) {
        if (!commandMode.get()) {
            preRoll.add(pcm)
            return
        }
        postWakeFrameCount += 1
        acceptCommandFrame(pcm, isPostWakeFrame = true)
    }

    fun beginCommand() {
        if (!commandMode.compareAndSet(false, true)) return
        preRoll.drain().forEach { acceptCommandFrame(it, isPostWakeFrame = false) }
    }

    private fun acceptCommandFrame(pcm: ByteArray, isPostWakeFrame: Boolean) {
        if (completed.get()) return
        try {
            if (recognizer.acceptWaveForm(pcm, pcm.size)) {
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
