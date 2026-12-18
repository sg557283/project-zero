package com.zero.assistant.data

import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.util.Log

internal class VoiceCaptureEffects {
    private val effects = mutableListOf<AudioEffect>()

    fun attach(audioSessionId: Int, enabled: Boolean): Boolean {
        release()
        if (!enabled) return false
        attachEffect("acoustic echo cancellation", { AcousticEchoCanceler.isAvailable() }) {
            AcousticEchoCanceler.create(audioSessionId)
        }
        attachEffect("noise suppression", { NoiseSuppressor.isAvailable() }) {
            NoiseSuppressor.create(audioSessionId)
        }
        attachEffect("automatic microphone gain control", { AutomaticGainControl.isAvailable() }) {
            AutomaticGainControl.create(audioSessionId)
        }
        return effects.isNotEmpty()
    }

    fun release() {
        effects.forEach { effect ->
            runCatching { effect.release() }
        }
        effects.clear()
    }

    private inline fun attachEffect(
        name: String,
        available: () -> Boolean,
        create: () -> AudioEffect?,
    ) {
        val isAvailable = runCatching(available).onFailure {
            Log.w(TAG, "Could not check whether $name is supported.", it)
        }.getOrDefault(false)
        if (!isAvailable) {
            Log.i(TAG, "$name is not available on this device.")
            return
        }
        val effect = runCatching(create).onFailure {
            Log.w(TAG, "$name could not be initialized.", it)
        }.getOrNull()
        if (effect == null) {
            Log.w(TAG, "$name could not be attached to the recording session.")
            return
        }
        val enabled = runCatching {
            effect.enabled = true
            effect.enabled
        }.onFailure {
            Log.w(TAG, "$name could not be enabled.", it)
        }.getOrDefault(false)
        if (enabled) {
            effects += effect
        } else {
            Log.w(TAG, "$name remained disabled on this device.")
            runCatching { effect.release() }
                .onFailure { Log.w(TAG, "$name could not be released.", it) }
        }
    }

    private companion object {
        const val TAG = "ZERO-Voice"
    }
}
