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
        attachEffect("acoustic echo cancellation", AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(audioSessionId)
        }
        attachEffect("noise suppression", NoiseSuppressor.isAvailable()) {
            NoiseSuppressor.create(audioSessionId)
        }
        attachEffect("automatic microphone gain control", AutomaticGainControl.isAvailable()) {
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
        available: Boolean,
        create: () -> AudioEffect?,
    ) {
        if (!available) {
            Log.i(TAG, "$name is not available on this device.")
            return
        }
        val effect = try {
            create()
        } catch (failure: IllegalArgumentException) {
            Log.w(TAG, "$name rejected the recording session.", failure)
            return
        } catch (failure: IllegalStateException) {
            Log.w(TAG, "$name could not be initialized.", failure)
            return
        } catch (failure: SecurityException) {
            Log.w(TAG, "Android denied $name.", failure)
            return
        } catch (failure: UnsupportedOperationException) {
            Log.i(TAG, "$name is unsupported on this device.", failure)
            return
        }
        if (effect == null) {
            Log.w(TAG, "$name could not be attached to the recording session.")
            return
        }
        try {
            effect.enabled = true
            if (effect.enabled) effects += effect else {
                Log.w(TAG, "$name remained disabled on this device.")
                effect.release()
            }
        } catch (failure: IllegalStateException) {
            Log.w(TAG, "$name could not be enabled.", failure)
            effect.release()
        } catch (failure: UnsupportedOperationException) {
            Log.i(TAG, "$name could not be enabled on this device.", failure)
            effect.release()
        }
    }

    private companion object {
        const val TAG = "ZERO-Voice"
    }
}
