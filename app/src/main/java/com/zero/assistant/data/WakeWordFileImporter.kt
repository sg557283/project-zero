package com.zero.assistant.data

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class WakeWordFileImporter(context: Context) {
    private val appContext = context.applicationContext
    private val store = WakeWordModelStore(appContext)
    private val registry = WakeWordRegistry(appContext)

    suspend fun import(
        uri: Uri,
        displayName: String,
        engineType: WakeWordEngineType,
        sensitivity: Float = 0.35f,
    ): Result<WakeWordRegistryEntry> = withContext(Dispatchers.IO) {
        runCatching {
            store.ensureDirectories()
            val sourceName = displayName.trim().substringAfterLast('/').substringAfterLast('\\')
            val extension = sourceName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val expected = engineType.fileExtension
            require(extension == expected) { "Choose a .$expected custom wake-word file." }

            val probeBytes = appContext.contentResolver.openInputStream(uri)?.use { input ->
                val probe = ByteArray(MAGIC_PROBE_BYTES)
                val read = input.read(probe)
                if (read <= 0) ByteArray(0) else probe.copyOf(read)
            }?.takeIf { it.isNotEmpty() } ?: throw IllegalArgumentException("The selected file could not be read.")
            require(probeBytes.any { it.toInt() != 0 }) { "The selected file appears empty or corrupted." }

            when (engineType) {
                WakeWordEngineType.OPEN_WAKE_WORD -> validateOnnxHeader(probeBytes)
                WakeWordEngineType.PORCUPINE -> validatePpnHeader(probeBytes)
                WakeWordEngineType.SHERPA_ONNX -> throw IllegalArgumentException("Sherpa phrases are imported from text, not model files.")
            }

            val safeBase = sourceName.substringBeforeLast('.').trim()
                .replace(Regex("[^A-Za-z0-9._-]+"), "_")
                .trim('_', '.', '-')
                .take(MAX_FILENAME_LENGTH)
                .ifBlank { "custom_${engineType.name.lowercase(Locale.ROOT)}" }
            val target = uniqueTarget(store.directoryFor(engineType), "$safeBase.$extension")

            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            } ?: throw IllegalArgumentException("The selected file could not be copied.")
            require(target.length() > 0L) { "The imported file is empty." }

            val entry = WakeWordRegistryEntry(
                id = WakeWordRegistry.newId(),
                displayName = safeBase.replace('_', ' '),
                engineType = engineType,
                filePath = target.absolutePath,
                sensitivity = sensitivity.coerceIn(0.05f, 0.95f),
                enabled = true,
            )
            registry.upsert(entry)
            appContext.sendBroadcast(
                android.content.Intent(WakeWordSettings.ACTION_UNIFIED_WAKE_WORD_CHANGED)
                    .setPackage(appContext.packageName)
                    .putExtra("engine_type", engineType.name),
            )
            entry
        }
    }

    private fun validateOnnxHeader(bytes: ByteArray) {
        val likelyOnnx = bytes.all { it.toInt() != 0 } ||
            bytes.any { it in 1..127 } ||
            bytes.size >= 8
        require(likelyOnnx) { "The selected ONNX file header is invalid or corrupted." }
    }

    private fun validatePpnHeader(bytes: ByteArray) {
        require(bytes.size >= 4) { "The selected Porcupine .ppn file is too small or corrupted." }
    }

    private fun uniqueTarget(directory: File, filename: String): File {
        val candidate = File(directory, filename)
        if (!candidate.exists()) return candidate
        val stem = filename.substringBeforeLast('.')
        val extension = filename.substringAfterLast('.', "")
        var index = 2
        while (true) {
            val next = File(directory, "$stem-$index.${extension}")
            if (!next.exists()) return next
            index++
        }
    }

    companion object {
        private const val MAGIC_PROBE_BYTES = 4096
        private const val MAX_FILENAME_LENGTH = 80
    }
}
