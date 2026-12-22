package com.zero.assistant.wakeword

import android.content.Context
import java.io.File

object RedModeConfig {
    enum class VoiceMatchPreset(val threshold: Float) {
        STRICT(0.72f),
        BALANCED(0.65f),
        RELAXED(0.58f),
    }

    const val SESSION_TIMEOUT_MS = 45_000L
    private const val PREFERENCES = "zero_red_mode"
    private const val KEY_PREFIX = "elevated_prefix"
    private const val KEY_VOICE_MATCH = "voice_match_enabled"
    private const val KEY_PRESET = "voice_match_preset"
    private const val KEY_THRESHOLD = "voice_match_threshold"
    private const val KEY_TRANSCRIPT_MATCH = "requires_transcript_prefix_match"
    private const val KEY_LAST_SIMILARITY = "last_similarity"

    fun elevatedPrefix(context: Context): String =
        preferences(context).getString(KEY_PREFIX, "Red")
            ?.trim()
            ?.replace(Regex("[^A-Za-z]+"), "")
            ?.takeIf(String::isNotBlank)
            ?: "Red"

    fun elevatedPhrase(context: Context): String = "${elevatedPrefix(context)} ZERO"

    fun setElevatedPrefix(context: Context, prefix: String) {
        val normalized = prefix.trim().replace(Regex("[^A-Za-z]+"), "").takeIf(String::isNotBlank) ?: "Red"
        preferences(context).edit().putString(KEY_PREFIX, normalized).apply()
    }

    fun voiceMatchEnabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_VOICE_MATCH, ownerEmbeddingFile(context).isFile)

    fun setVoiceMatchEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_VOICE_MATCH, enabled).apply()
    }

    fun preset(context: Context): VoiceMatchPreset = runCatching {
        VoiceMatchPreset.valueOf(preferences(context).getString(KEY_PRESET, VoiceMatchPreset.BALANCED.name) ?: VoiceMatchPreset.BALANCED.name)
    }.getOrDefault(VoiceMatchPreset.BALANCED)

    fun threshold(context: Context): Float {
        val stored = preferences(context).getFloat(KEY_THRESHOLD, preset(context).threshold)
        return when (stored) {
            VoiceMatchPreset.STRICT.threshold -> VoiceMatchPreset.STRICT.threshold
            VoiceMatchPreset.RELAXED.threshold -> VoiceMatchPreset.RELAXED.threshold
            else -> VoiceMatchPreset.BALANCED.threshold
        }
    }

    fun setPreset(context: Context, preset: VoiceMatchPreset) {
        preferences(context).edit()
            .putString(KEY_PRESET, preset.name)
            .putFloat(KEY_THRESHOLD, preset.threshold)
            .apply()
    }

    fun requiresTranscriptPrefixMatch(context: Context): Boolean =
        preferences(context).getBoolean(KEY_TRANSCRIPT_MATCH, false)

    fun setRequiresTranscriptPrefixMatch(context: Context, required: Boolean) {
        preferences(context).edit().putBoolean(KEY_TRANSCRIPT_MATCH, required).apply()
    }

    fun ownerEmbeddingFile(context: Context): File =
        File(context.filesDir, "models/speaker/owner_voiceprint.bin")

    fun speakerModelDir(context: Context): File =
        File(context.filesDir, "models/speaker")

    fun lastSimilarity(context: Context): Float = preferences(context).getFloat(KEY_LAST_SIMILARITY, -1f)

    fun setLastSimilarity(context: Context, similarity: Float) {
        preferences(context).edit().putFloat(KEY_LAST_SIMILARITY, similarity).apply()
    }

    fun clearOwnerVoiceprint(context: Context) {
        ownerEmbeddingFile(context).delete()
        preferences(context).edit().putBoolean(KEY_VOICE_MATCH, false).putFloat(KEY_LAST_SIMILARITY, -1f).apply()
    }

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}
