package com.zero.assistant.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class AudioPipelineState {
    IDLE_WAKE_WORD,
    LISTENING_COMMAND,
    SPEAKING_TTS,
    RESUME_IDLE,
}

interface PipelineWakeWord {
    fun start(onDetected: () -> Unit)
    fun stop()
    fun release()
}

interface PipelineSpeechToText {
    fun start(onResult: (String) -> Unit, onFailure: (String) -> Unit)
    fun stop()
    fun release()
}

interface PipelineTextToSpeech {
    fun speak(text: String, onComplete: () -> Unit, onFailure: (String) -> Unit)
    fun stop()
    fun release()
}

class AudioPipelineManager(
    context: Context,
    private val wakeWord: PipelineWakeWord,
    private val speechToText: PipelineSpeechToText,
    private val textToSpeech: PipelineTextToSpeech,
    private val onCommandRecognized: (String) -> Unit = { text ->
        textToSpeech.speak(text, {}, {})
    },
    private val onPipelineError: (String) -> Unit = {},
    private val onWakeWordMicReleased: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Main.immediate + Job())
    private val transitionLock = Mutex()
    private var focusRequest: AudioFocusRequest? = null
    private var started = false
    @Volatile var state = AudioPipelineState.IDLE_WAKE_WORD
        private set

    fun start() {
        scope.launch {
            transitionLock.withLock {
                if (started) return@withLock
                started = true
                state = AudioPipelineState.RESUME_IDLE
                abandonFocus()
                wakeWord.start(::onWakeWordDetected)
                state = AudioPipelineState.IDLE_WAKE_WORD
            }
        }
    }

    fun onWakeWordDetected() {
        startCommand(wakeWordDetected = true)
    }

    fun startCommand(wakeWordDetected: Boolean = false) {
        scope.launch {
            transitionLock.withLock {
                if (state != AudioPipelineState.IDLE_WAKE_WORD) return@withLock
                started = true
                state = AudioPipelineState.LISTENING_COMMAND
                wakeWord.stop()
                wakeWord.release()
                delay(COMMAND_RELEASE_DELAY_MS)
                if (wakeWordDetected) onWakeWordMicReleased()
                requestTransientFocus()
                speechToText.start(
                    onResult = { result ->
                        scope.launch {
                            val resumeAfterDelay = transitionLock.withLock {
                                if (state != AudioPipelineState.LISTENING_COMMAND) return@withLock false
                                if (result.isNotBlank()) {
                                    state = AudioPipelineState.SPEAKING_TTS
                                    speechToText.stop()
                                    speechToText.release()
                                    onCommandRecognized(result)
                                    false
                                } else {
                                    state = AudioPipelineState.RESUME_IDLE
                                    speechToText.stop()
                                    speechToText.release()
                                    abandonFocus()
                                    true
                                }
                            }
                            if (!resumeAfterDelay) return@launch
                            delay(RESUME_DELAY_MS)
                            transitionLock.withLock {
                                if (started && state == AudioPipelineState.RESUME_IDLE) {
                                    wakeWord.start(::onWakeWordDetected)
                                    state = AudioPipelineState.IDLE_WAKE_WORD
                                }
                            }
                        }
                    },
                    onFailure = {
                        onPipelineError(it)
                        scope.launch { resumeIdle() }
                    },
                )
            }
        }
    }

    fun speak(text: String) {
        scope.launch {
            transitionLock.withLock {
                if (state == AudioPipelineState.IDLE_WAKE_WORD) {
                    state = AudioPipelineState.SPEAKING_TTS
                    wakeWord.stop()
                    wakeWord.release()
                    requestTransientFocus()
                }
                speechToText.stop()
                speechToText.release()
                textToSpeech.speak(
                    text,
                    onComplete = { scope.launch { resumeIdle() } },
                    onFailure = { scope.launch { resumeIdle() } },
                )
            }
        }
    }

    fun pause() {
        scope.launch {
            transitionLock.withLock {
                started = false
                state = AudioPipelineState.RESUME_IDLE
                wakeWord.stop()
                speechToText.stop()
                textToSpeech.stop()
                abandonFocus()
            }
        }
    }

    fun resume() {
        scope.launch {
            transitionLock.withLock {
                if (state == AudioPipelineState.IDLE_WAKE_WORD) return@withLock
                started = true
                state = AudioPipelineState.RESUME_IDLE
                abandonFocus()
                wakeWord.start(::onWakeWordDetected)
                state = AudioPipelineState.IDLE_WAKE_WORD
            }
        }
    }

    fun close() {
        scope.launch {
            transitionLock.withLock {
                started = false
                wakeWord.release()
                speechToText.release()
                textToSpeech.release()
                abandonFocus()
            }
        }
    }

    private fun resumeIdle() {
        scope.launch {
            delay(RESUME_DELAY_MS)
            transitionLock.withLock {
                if (!started || state != AudioPipelineState.RESUME_IDLE) return@withLock
                state = AudioPipelineState.RESUME_IDLE
                textToSpeech.stop()
                abandonFocus()
                wakeWord.start(::onWakeWordDetected)
                state = AudioPipelineState.IDLE_WAKE_WORD
            }
        }
    }

    private fun requestTransientFocus() {
        val manager = audioManager ?: return
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                { },
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
            )
        }
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let(manager::abandonAudioFocusRequest)
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus { }
        }
    }

    companion object {
        private const val COMMAND_RELEASE_DELAY_MS = 100L
        private const val RESUME_DELAY_MS = 1_000L
    }
}
