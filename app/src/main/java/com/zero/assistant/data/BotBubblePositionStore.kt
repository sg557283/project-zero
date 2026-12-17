package com.zero.assistant.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.botBubblePositionStore by preferencesDataStore(name = "zero_bot_bubble_position")

data class BotBubblePosition(val xFraction: Float, val yFraction: Float)

class BotBubblePositionStore(context: Context) {
    private val dataStore = context.applicationContext.botBubblePositionStore

    val position: Flow<BotBubblePosition> = dataStore.data.map { preferences ->
        BotBubblePosition(
            xFraction = preferences[KEY_X]?.coerceIn(-0.25f, 1.25f) ?: 0.88f,
            yFraction = preferences[KEY_Y]?.coerceIn(-0.25f, 1.25f) ?: 0.82f,
        )
    }

    suspend fun save(xFraction: Float, yFraction: Float) {
        dataStore.edit { preferences ->
            preferences[KEY_X] = xFraction.coerceIn(-0.25f, 1.25f)
            preferences[KEY_Y] = yFraction.coerceIn(-0.25f, 1.25f)
        }
    }

    private companion object {
        val KEY_X = floatPreferencesKey("bubble_x_fraction")
        val KEY_Y = floatPreferencesKey("bubble_y_fraction")
    }
}
