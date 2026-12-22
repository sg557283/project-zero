package com.zero.assistant.data

import android.content.Context
import com.zero.assistant.wakeword.WakeWordModelRepository
import java.io.File
import java.util.UUID

data class SherpaTtsModelFiles(
    val model: File,
    val tokens: File,
    val voices: File?,
    val espeakData: File,
    val lexicons: List<File>,
    val dictDirectory: File?,
)

object SherpaTtsModelFilesResolver {
    fun resolve(
        context: Context,
        root: File,
        requireVoices: Boolean = false,
        preferredModelName: String? = null,
    ): SherpaTtsModelFiles {
        check(root.isDirectory) { "Offline TTS model directory is missing: ${root.absolutePath}" }
        val files = root.walkTopDown()
            .filter { it.isFile && !it.name.startsWith("._") }
            .toList()
        val models = files.filter { it.extension.equals("onnx", ignoreCase = true) && it.length() > 0L }
        val modelCandidates = preferredModelName?.let { name ->
            models.filter { it.name.equals(name, ignoreCase = true) }
        }.orEmpty().ifEmpty {
            models.filter { !it.name.contains("vocos", ignoreCase = true) }
        }
        val model = modelCandidates.firstOrNull { candidate ->
            File(candidate.parentFile, "tokens.txt").let { it.isFile && it.length() > 0L }
        }
            ?: error("No non-empty ONNX model file was found under ${root.absolutePath}.")
        val tokens = File(model.parentFile, "tokens.txt")
        val voices = files.firstOrNull { it.name.equals("voices.bin", ignoreCase = true) && it.length() > 0L }
        if (requireVoices) check(voices != null) { "Kokoro voices.bin is missing under ${root.absolutePath}." }
        val lexicons = if (requireVoices) {
            listOf("lexicon-us-en.txt", "lexicon-gb-en.txt", "lexicon-zh.txt").map { name ->
                files.firstOrNull { it.name.equals(name, ignoreCase = true) && it.length() > 0L }
                    ?: error("Kokoro $name is missing under ${root.absolutePath}.")
            }
        } else emptyList()
        val dictDirectory = root.walkTopDown()
            .firstOrNull { it.isDirectory && it.name.equals("dict", ignoreCase = true) }
        if (requireVoices) check(dictDirectory != null) { "Kokoro dict directory is missing under ${root.absolutePath}." }
        val espeakData = findEspeakData(root)
            ?: ensureSharedEspeakData(context.applicationContext, root)
        return SherpaTtsModelFiles(model, tokens, voices, espeakData, lexicons, dictDirectory)
    }

    fun hasEspeakData(context: Context, root: File): Boolean =
        findEspeakData(root) != null ||
            findEspeakData(WakeWordModelRepository.ttsRoot(context.applicationContext)) != null

    fun ensureSharedEspeakData(context: Context, preferredRoot: File): File {
        val app = context.applicationContext
        val ttsRoot = WakeWordModelRepository.ttsRoot(app)
        val shared = File(ttsRoot, "espeak-ng-data")
        if (isEspeakData(shared)) return shared

        val searchRoots = listOf(
            preferredRoot,
            ttsRoot,
        ).distinct()
        val source = searchRoots.asSequence()
            .filter(File::isDirectory)
            .flatMap { it.walkTopDown() }
            .firstOrNull { it.name == "espeak-ng-data" && isEspeakData(it) }
            ?: error("No usable espeak-ng-data directory is available for offline TTS.")
        if (source.canonicalFile == shared.canonicalFile) return shared

        val staging = File(shared.parentFile, ".espeak-ng-data-${UUID.randomUUID()}.partial")
        try {
            check(staging.parentFile?.isDirectory == true || staging.parentFile?.mkdirs() == true) {
                "Could not create shared espeak-ng-data storage."
            }
            check(source.copyRecursively(staging, overwrite = true)) {
                "Could not copy shared espeak-ng-data from ${source.absolutePath}."
            }
            check(isEspeakData(staging)) { "The shared espeak-ng-data copy is incomplete." }
            if (shared.exists()) {
                check(shared.deleteRecursively()) { "The incomplete shared espeak-ng-data could not be replaced." }
            }
            check(staging.renameTo(shared)) { "Could not activate shared espeak-ng-data." }
        } finally {
            if (staging.exists()) check(staging.deleteRecursively()) {
                "Temporary shared espeak-ng-data files could not be removed."
            }
        }
        return shared
    }

    private fun findEspeakData(root: File): File? {
        if (!root.isDirectory) return null
        return root.walkTopDown()
            .firstOrNull { it.name == "espeak-ng-data" && isEspeakData(it) }
    }

    private fun isEspeakData(directory: File): Boolean =
        directory.isDirectory && File(directory, "phontab").isFile
}
