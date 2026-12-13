package com.zero.assistant.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class OverlayVisibilityMode {
    ON_DEMAND,
    PERMANENT,
}

private val Context.overlayVisibilityDataStore by preferencesDataStore(name = "zero_overlay_visibility")

class OverlayVisibilityPreferences(context: Context) {
    private val dataStore = context.applicationContext.overlayVisibilityDataStore

    val mode: Flow<OverlayVisibilityMode> = dataStore.data.map { preferences ->
        runCatching {
            OverlayVisibilityMode.valueOf(preferences[MODE].orEmpty())
        }.getOrDefault(OverlayVisibilityMode.ON_DEMAND)
    }

    suspend fun setMode(mode: OverlayVisibilityMode) {
        dataStore.edit { preferences -> preferences[MODE] = mode.name }
    }

    companion object {
        private val MODE = stringPreferencesKey("floating_bot_display_mode")
    }
}
