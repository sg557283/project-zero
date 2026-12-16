package com.zero.assistant.data

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AssistantDiagnosticMetrics(
    val wakeWordTriggerLatencyMs: Long? = null,
    val sttTranscriptionMs: Long? = null,
    val intentRoutingMs: Long? = null,
    val intentRoute: String = "Not measured",
    val ttsFirstAudioByteMs: Long? = null,
    val wakeWordSleepState: String = "Not available",
    val wakeWordSleepReason: String? = null,
    val lastUpdatedElapsedMs: Long = 0L,
)

object AssistantDiagnostics {
    private val lock = Any()
    private val mutableMetrics = MutableStateFlow(AssistantDiagnosticMetrics())
    val metrics: StateFlow<AssistantDiagnosticMetrics> = mutableMetrics.asStateFlow()
    @Volatile private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        if (preferences != null) return
        synchronized(lock) {
            if (preferences != null) return
            preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            val saved = requireNotNull(preferences)
            mutableMetrics.value = AssistantDiagnosticMetrics(
                wakeWordTriggerLatencyMs = saved.longOrNull(KEY_WAKE_LATENCY),
                sttTranscriptionMs = saved.longOrNull(KEY_STT_LATENCY),
                intentRoutingMs = saved.longOrNull(KEY_ROUTE_LATENCY),
                intentRoute = saved.getString(KEY_ROUTE_KIND, null) ?: "Not measured",
                ttsFirstAudioByteMs = saved.longOrNull(KEY_TTS_LATENCY),
                lastUpdatedElapsedMs = saved.getLong(KEY_UPDATED_AT, 0L),
            )
        }
    }

    fun recordWakeWordTrigger(latencyMs: Long) = update {
        it.copy(wakeWordTriggerLatencyMs = latencyMs.coerceAtLeast(0L))
    }

    fun recordSttTranscription(latencyMs: Long) = update {
        it.copy(sttTranscriptionMs = latencyMs.coerceAtLeast(0L))
    }

    fun recordIntentRouting(latencyMs: Long, route: String) = update {
        it.copy(intentRoutingMs = latencyMs.coerceAtLeast(0L), intentRoute = route)
    }

    fun recordTtsFirstAudioByte(latencyMs: Long) = update {
        it.copy(ttsFirstAudioByteMs = latencyMs.coerceAtLeast(0L))
    }

    fun recordWakeWordSleepState(
        serviceRunning: Boolean,
        saverEnabled: Boolean,
        paused: Boolean,
        reason: String? = null,
    ) {
        synchronized(lock) {
            mutableMetrics.value = mutableMetrics.value.copy(
                wakeWordSleepState = when {
                    !saverEnabled -> "Disabled"
                    !serviceRunning -> "Wake service stopped"
                    paused -> "Paused"
                    else -> "Active"
                },
                wakeWordSleepReason = reason.takeIf { saverEnabled && serviceRunning && paused },
                lastUpdatedElapsedMs = SystemClock.elapsedRealtime(),
            )
        }
    }

    private fun update(transform: (AssistantDiagnosticMetrics) -> AssistantDiagnosticMetrics) {
        synchronized(lock) {
            val next = transform(mutableMetrics.value).copy(lastUpdatedElapsedMs = SystemClock.elapsedRealtime())
            mutableMetrics.value = next
            runCatching {
                preferences?.edit()
                    ?.putLong(KEY_WAKE_LATENCY, next.wakeWordTriggerLatencyMs ?: -1L)
                    ?.putLong(KEY_STT_LATENCY, next.sttTranscriptionMs ?: -1L)
                    ?.putLong(KEY_ROUTE_LATENCY, next.intentRoutingMs ?: -1L)
                    ?.putString(KEY_ROUTE_KIND, next.intentRoute)
                    ?.putLong(KEY_TTS_LATENCY, next.ttsFirstAudioByteMs ?: -1L)
                    ?.putLong(KEY_UPDATED_AT, next.lastUpdatedElapsedMs)
                    ?.apply()
            }
        }
    }

    private fun SharedPreferences.longOrNull(key: String): Long? =
        if (!contains(key) || getLong(key, -1L) < 0L) null else getLong(key, -1L)

    private const val PREFERENCES = "zero_assistant_diagnostics"
    private const val KEY_WAKE_LATENCY = "wake_latency_ms"
    private const val KEY_STT_LATENCY = "stt_latency_ms"
    private const val KEY_ROUTE_LATENCY = "route_latency_ms"
    private const val KEY_ROUTE_KIND = "route_kind"
    private const val KEY_TTS_LATENCY = "tts_latency_ms"
    private const val KEY_UPDATED_AT = "updated_at"
}