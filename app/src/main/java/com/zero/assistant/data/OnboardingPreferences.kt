package com.zero.assistant.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.zeroOnboardingDataStore by preferencesDataStore(name = "zero_onboarding")

class OnboardingPreferences(context: Context) {
    private val dataStore = context.applicationContext.zeroOnboardingDataStore

    val completed: Flow<Boolean?> = dataStore.data
        .catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }
        .map { preferences -> preferences[ONBOARDING_COMPLETE] }

    suspend fun markCompleted() {
        dataStore.edit { preferences -> preferences[ONBOARDING_COMPLETE] = true }
    }

    private companion object {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("completed")
    }
}