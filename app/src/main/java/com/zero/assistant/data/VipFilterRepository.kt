package com.zero.assistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class VipFilterConfig(
    val vipOnly: Boolean = false,
    val vipSenders: Set<String> = emptySet(),
    val urgentKeywords: Set<String> = emptySet(),
    val enabledApps: Set<String> = DEFAULT_APPS,
    val gmailPrimary: Boolean = true,
    val ytStudioSubscriberComments: Boolean = true,
) {
    companion object {
        val DEFAULT_APPS = setOf(
            "com.whatsapp",
            "com.whatsapp.w4b",
            "com.google.android.gm",
            "com.google.android.youtube",
            "com.google.android.apps.youtube.creator",
            "com.instagram.android",
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.samsung.android.messaging",
        )
    }
}

class VipFilterRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.vipFilterDataStore

    val config: Flow<VipFilterConfig> = dataStore.data.map { preferences ->
        VipFilterConfig(
            vipOnly = preferences[VIP_ONLY] ?: false,
            vipSenders = preferences[VIP_SENDERS] ?: emptySet(),
            urgentKeywords = preferences[URGENT_KEYWORDS] ?: emptySet(),
            enabledApps = preferences[ENABLED_APPS] ?: VipFilterConfig.DEFAULT_APPS,
            gmailPrimary = preferences[GMAIL_PRIMARY] ?: true,
            ytStudioSubscriberComments = preferences[YT_STUDIO_COMMENTS] ?: true,
        )
    }

    suspend fun setVipOnly(enabled: Boolean) {
        dataStore.edit { it[VIP_ONLY] = enabled }
    }

    suspend fun setAppEnabled(packageName: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val apps = (preferences[ENABLED_APPS] ?: VipFilterConfig.DEFAULT_APPS).toMutableSet()
            if (enabled) apps += packageName else apps -= packageName
            preferences[ENABLED_APPS] = apps
        }
    }

    suspend fun addVipSender(sender: String) {
        val clean = sender.trim()
        if (clean.isBlank()) return
        dataStore.edit { preferences ->
            preferences[VIP_SENDERS] = (preferences[VIP_SENDERS] ?: emptySet()) + clean
        }

    }

    suspend fun removeVipSender(sender: String) {
        dataStore.edit { preferences ->
            preferences[VIP_SENDERS] = (preferences[VIP_SENDERS] ?: emptySet()) - sender
        }
    }

    suspend fun addUrgentKeyword(keyword: String) {
        val clean = keyword.trim()
        if (clean.isBlank()) return
        dataStore.edit { preferences ->
            preferences[URGENT_KEYWORDS] = (preferences[URGENT_KEYWORDS] ?: emptySet()) + clean
        }

    }

    suspend fun removeUrgentKeyword(keyword: String) {
        dataStore.edit { preferences ->
            preferences[URGENT_KEYWORDS] = (preferences[URGENT_KEYWORDS] ?: emptySet()) - keyword
        }
    }

    suspend fun setGmailPrimary(enabled: Boolean) {
        dataStore.edit { it[GMAIL_PRIMARY] = enabled }
    }

    suspend fun setYtStudioComments(enabled: Boolean) {
        dataStore.edit { it[YT_STUDIO_COMMENTS] = enabled }
    }

    companion object {
        private val VIP_ONLY = booleanPreferencesKey("vip_only")
        private val VIP_SENDERS = stringSetPreferencesKey("vip_senders")
        private val URGENT_KEYWORDS = stringSetPreferencesKey("urgent_keywords")
        private val ENABLED_APPS = stringSetPreferencesKey("enabled_apps")
        private val GMAIL_PRIMARY = booleanPreferencesKey("gmail_primary")
        private val YT_STUDIO_COMMENTS = booleanPreferencesKey("yt_studio_comments")
    }
}

private val Context.vipFilterDataStore by preferencesDataStore(name = "zero_vip_filter")
