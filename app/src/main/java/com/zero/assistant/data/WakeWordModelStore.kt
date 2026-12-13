package com.zero.assistant.data

import android.content.Context
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.wakeWordRegistryDataStore by preferencesDataStore(name = "zero_wake_word_registry")

enum class WakeWordEngineType(val fileExtension: String) {
    SHERPA_ONNX("txt"),
    OPEN_WAKE_WORD("onnx"),
    PORCUPINE("ppn"),
}

data class WakeWordRegistryEntry(
    val id: String,
    val displayName: String,
    val engineType: WakeWordEngineType,
    val filePath: String,
    val sensitivity: Float,
    val enabled: Boolean,
)

class WakeWordRegistry(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.wakeWordRegistryDataStore

    val entries: Flow<List<WakeWordRegistryEntry>> = dataStore.data.map { preferences ->
        parse(preferences[REGISTRY_JSON].orEmpty())
    }

    val activeEngine: Flow<WakeWordEngineType> = dataStore.data.map { preferences ->
        runCatching { WakeWordEngineType.valueOf(preferences[ACTIVE_ENGINE].orEmpty()) }
            .getOrDefault(WakeWordEngineType.SHERPA_ONNX)
    }

    suspend fun setActiveEngine(engineType: WakeWordEngineType) {
        dataStore.edit { preferences -> preferences[ACTIVE_ENGINE] = engineType.name }
    }

    suspend fun upsert(entry: WakeWordRegistryEntry) {
        dataStore.edit { preferences ->
            val current = parse(preferences[REGISTRY_JSON].orEmpty())
            val updated = current.filterNot { it.id == entry.id } + entry
            preferences[REGISTRY_JSON] = encode(updated)
        }
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        dataStore.edit { preferences ->
            val updated = parse(preferences[REGISTRY_JSON].orEmpty()).map {
                if (it.id == id) it.copy(enabled = enabled) else it
            }
            preferences[REGISTRY_JSON] = encode(updated)
        }
    }

    suspend fun setSensitivity(id: String, sensitivity: Float) {
        dataStore.edit { preferences ->
            val updated = parse(preferences[REGISTRY_JSON].orEmpty()).map {
                if (it.id == id) it.copy(sensitivity = sensitivity.coerceIn(0.05f, 0.95f)) else it
            }
            preferences[REGISTRY_JSON] = encode(updated)
        }
    }

    suspend fun remove(id: String): Boolean {
        var removed = false
        dataStore.edit { preferences ->
            val current = parse(preferences[REGISTRY_JSON].orEmpty())
            val target = current.firstOrNull { it.id == id }
            if (target != null) {
                runCatching { File(target.filePath).takeIf(File::isFile)?.delete() }
                removed = true
                preferences[REGISTRY_JSON] = encode(current.filterNot { it.id == id })
            }
        }
        return removed
    }

    companion object {
        private val REGISTRY_JSON = stringPreferencesKey("wake_word_registry_json")
        private val ACTIVE_ENGINE = stringPreferencesKey("active_wake_word_engine")

        fun parse(json: String): List<WakeWordRegistryEntry> = runCatching {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                WakeWordRegistryEntry(
                    id = item.optString("id"),
                    displayName = item.optString("displayName"),
                    engineType = runCatching { WakeWordEngineType.valueOf(item.optString("engineType")) }.getOrNull()
                        ?: return@mapNotNull null,
                    filePath = item.optString("filePath"),
                    sensitivity = item.optDouble("sensitivity", 0.35).toFloat(),
                    enabled = item.optBoolean("enabled", true),
                )
            }
        }.getOrDefault(emptyList())

        fun encode(entries: List<WakeWordRegistryEntry>): String = JSONArray().apply {
            entries.forEach { entry ->
                put(JSONObject()
                    .put("id", entry.id)
                    .put("displayName", entry.displayName)
                    .put("engineType", entry.engineType.name)
                    .put("filePath", entry.filePath)
                    .put("sensitivity", entry.sensitivity)
                    .put("enabled", entry.enabled))
            }
        }.toString()

        fun newId(): String = UUID.randomUUID().toString()
    }
}

class WakeWordModelStore(context: Context) {
    private val appContext = context.applicationContext
    val root: File = File(appContext.filesDir, "wakewords")
    val sherpaDirectory: File = File(root, "sherpa")
    val openWakeWordDirectory: File = File(root, "openwakeword")
    val porcupineDirectory: File = File(root, "porcupine")

    fun ensureDirectories() {
        listOf(root, sherpaDirectory, openWakeWordDirectory, porcupineDirectory).forEach { directory ->
            check(directory.isDirectory || directory.mkdirs()) { "Could not create wake-word directory: $directory" }
        }
        val legacyKeywords = File(appContext.filesDir, "kws/keywords.txt")
        val sherpaKeywords = File(sherpaDirectory, "keywords.txt")
        if (!sherpaKeywords.isFile && legacyKeywords.isFile) {
            copyAtomically(legacyKeywords.inputStream(), sherpaKeywords)
        }
        if (!sherpaKeywords.isFile) {
            copyAtomically(appContext.assets.open("voice-models/sherpa-kws/keywords.txt"), sherpaKeywords)
        }
    }

    private fun copyAtomically(input: java.io.InputStream, destination: File) {
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        try {
            input.use { source ->
                FileOutputStream(temporary).use { output -> source.copyTo(output) }
            }
            try {
                Files.move(
                    temporary.toPath(),
                    destination.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temporary.exists()) check(temporary.delete()) { "Could not remove temporary wake-word file." }
        }
    }

    val keywordsFile: File
        get() = File(sherpaDirectory, "keywords.txt")

    fun directoryFor(type: WakeWordEngineType): File = when (type) {
        WakeWordEngineType.SHERPA_ONNX -> sherpaDirectory
        WakeWordEngineType.OPEN_WAKE_WORD -> openWakeWordDirectory
        WakeWordEngineType.PORCUPINE -> porcupineDirectory
    }
}
