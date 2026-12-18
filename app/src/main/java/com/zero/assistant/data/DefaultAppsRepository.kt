package com.zero.assistant.data

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.defaultAppsDataStore by preferencesDataStore(name = "zero_default_apps")

class DefaultAppsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.defaultAppsDataStore
    private val cache = appContext.getSharedPreferences(CACHE_PREFERENCES, Context.MODE_PRIVATE)
    private val cacheScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val selectedPackages: Flow<Map<String, String>> = dataStore.data.map { preferences ->
        preferences.asMap().mapNotNull { (key, value) ->
            (value as? String)?.let { key.name to it }
        }.toMap()
    }

    init {
        cacheScope.launch {
            try {
                selectedPackages.collect { selected ->
                    cache.edit().apply {
                        clear()
                        selected.forEach { (category, packageName) -> putString(category, packageName) }
                    }.apply()
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Throwable) {
                Log.e(TAG, "Saved default-app settings could not be loaded into the local cache.", failure)
            }
        }
    }

    fun packageFor(category: String): String? = cache.getString(category, null)

    suspend fun select(category: String, packageName: String) {
        dataStore.edit { it[stringPreferencesKey(category)] = packageName }
        cache.edit().putString(category, packageName).apply()
    }

    private companion object {
        const val TAG = "ZERO-DefaultApps"
        const val CACHE_PREFERENCES = "zero_default_apps_cache"
    }
}
