package com.zero.assistant.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.zero.assistant.R

class AssistantFeedbackPlayer(context: Context) : AutoCloseable {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val focusListener = AudioManager.OnAudioFocusChangeListener {}
    private val focusRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
    } else null
    private val soundPool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private var wakeSound = 0
    private var processingSound = 0
    private var wakeLoaded = false
    private var processingLoaded = false
    private var wakePending = false
    private var processingPending = false
    private var released = false

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                if (sampleId == wakeSound) {
                    wakeLoaded = true
                    if (wakePending) playWakeChime()
                }
                if (sampleId == processingSound) {
                    processingLoaded = true
                    if (processingPending) playProcessingTone()
                }
            } else {
                Log.w(TAG, "Assistant earcon $sampleId failed to load (status=$status).")
            }
        }
        wakeSound = soundPool.load(context.applicationContext, R.raw.zero_wake_chime, 1)
        processingSound = soundPool.load(context.applicationContext, R.raw.zero_processing_tone, 1)
        if (wakeSound == 0 || processingSound == 0) {
            Log.e(TAG, "Android could not queue the assistant earcons for playback.")
        }
    }

    fun playWakeChime() {
        if (!wakeLoaded) {
            wakePending = true
            return
        }
        wakePending = false
        play(wakeSound, wakeLoaded, WAKE_CHIME_DURATION_MS)
    }

    fun playProcessingTone() {
        if (!processingLoaded) {
            processingPending = true
            return
        }
        processingPending = false
        play(processingSound, processingLoaded, PROCESSING_TONE_DURATION_MS)
    }

    private fun play(soundId: Int, loaded: Boolean, durationMs: Long) {
        if (released || !loaded) return
        requestFocus()
        val streamId = soundPool.play(soundId, 1f, 1f, 1, 0, 1f)
        if (streamId == 0) {
            Log.w(TAG, "Android could not start assistant earcon playback.")
            releaseFocus()
        } else {
            handler.removeCallbacks(releaseFocusRunnable)
            handler.postDelayed(releaseFocusRunnable, durationMs)
        }
    }

    private fun requestFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let(manager::requestAudioFocus)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
        }
    }

    private val releaseFocusRunnable = Runnable(::releaseFocus)

    private fun releaseFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let(manager::abandonAudioFocusRequest)
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(focusListener)
        }
    }

    override fun close() {
        if (released) return
        released = true
        handler.removeCallbacks(releaseFocusRunnable)
        releaseFocus()
        soundPool.release()
    }

    private companion object {
        const val TAG = "ZERO-Feedback"
        const val WAKE_CHIME_DURATION_MS = 150L
        const val PROCESSING_TONE_DURATION_MS = 180L
    }
}
