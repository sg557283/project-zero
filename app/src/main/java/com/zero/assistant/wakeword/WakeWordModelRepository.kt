package com.zero.assistant.wakeword

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

data class SherpaWakeWordFiles(
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File,
    val keywords: File,
    val bpe: File,
)

object WakeWordModelRepository {
    private const val TAG = "ZERO-Wake"
    private const val KWS_ASSET_ROOT = "voice-models/sherpa-kws"

    fun kwsRoot(context: Context): File = modelStorageRoot(
        context,
        "kws",
        listOf("wakewords/sherpa", "sherpa-kws", "models/sherpa-kws"),
    )

    fun sttRoot(context: Context): File = modelStorageRoot(
        context,
        "stt",
        listOf("stt_models", "speech-models"),
    )

    fun ttsRoot(context: Context): File = modelStorageRoot(
        context,
        "tts",
        listOf("tts_models"),
    )

    fun modelStorageRoot(context: Context, modelType: String, legacyPaths: List<String>): File {
        require(modelType.matches(Regex("[a-z]+"))) { "Invalid model storage type." }
        val app = context.applicationContext
        val root = File(app.filesDir, "models/$modelType")
        check(root.isDirectory || root.mkdirs()) {
            "Could not create model storage directory: ${root.absolutePath}"
        }
        legacyPaths.forEach { legacyPath ->
            val legacy = File(app.filesDir, legacyPath)
            if (legacy.exists() && legacy.canonicalFile != root.canonicalFile) {
                mergeLegacyDirectory(legacy, root)
            }
        }
        return root
    }

    @Synchronized
    fun ensureSherpaFiles(context: Context): SherpaWakeWordFiles {
        val app = context.applicationContext
        val root = kwsRoot(app)
        val searchRoots = listOf(
            root,
            File(app.filesDir, "wakewords"),
            File(app.filesDir, "sherpa-kws"),
            File(app.filesDir, "models/sherpa-kws"),
        ).filter(File::isDirectory).distinct()
        val files = SherpaWakeWordFiles(
            encoder = File(root, "encoder.int8.onnx"),
            decoder = File(root, "decoder.onnx"),
            joiner = File(root, "joiner.int8.onnx"),
            tokens = File(root, "tokens.txt"),
            keywords = File(root, "keywords.txt"),
            bpe = File(root, "bpe.model"),
        )
        installFile(
            app,
            files.encoder,
            searchRoots,
            { it.name.startsWith("encoder", ignoreCase = true) && it.extension.equals("onnx", true) },
            "$KWS_ASSET_ROOT/encoder.int8.onnx",
        )
        installFile(
            app,
            files.decoder,
            searchRoots,
            { it.name.startsWith("decoder", ignoreCase = true) && it.extension.equals("onnx", true) },
            "$KWS_ASSET_ROOT/decoder.onnx",
        )
        installFile(
            app,
            files.joiner,
            searchRoots,
            { it.name.startsWith("joiner", ignoreCase = true) && it.extension.equals("onnx", true) },
            "$KWS_ASSET_ROOT/joiner.int8.onnx",
        )
        installFile(app, files.tokens, searchRoots, { it.name.equals("tokens.txt", true) }, "$KWS_ASSET_ROOT/tokens.txt")
        installBundledKeywords(app, files.keywords, "$KWS_ASSET_ROOT/keywords.txt")
        installFile(app, files.bpe, searchRoots, { it.name.equals("bpe.model", true) }, "$KWS_ASSET_ROOT/bpe.model")

        verifyFiles(files)
        ensureElevatedKeyword(context.applicationContext, files)
        return files
    }

    fun verifyBundledFiles(context: Context): SherpaWakeWordFiles {
        val files = ensureSherpaFiles(context)
        verifyFiles(files)
        validateKeywordFile(files.tokens, files.keywords)
        verifyNativeLibraries(context)
        return files
    }

    fun verifyBundledAssets(context: Context) {
        val app = context.applicationContext
        val requiredAssets = listOf(
            "$KWS_ASSET_ROOT/encoder.int8.onnx",
            "$KWS_ASSET_ROOT/decoder.onnx",
            "$KWS_ASSET_ROOT/joiner.int8.onnx",
            "$KWS_ASSET_ROOT/tokens.txt",
            "$KWS_ASSET_ROOT/keywords.txt",
            "$KWS_ASSET_ROOT/bpe.model",
        )
        requiredAssets.forEach { assetPath ->
            app.assets.open(assetPath).use { input ->
                check(input.read() >= 0) { "Bundled wake-word asset is empty: $assetPath" }
            }
        }
        val vocabulary = app.assets.open("$KWS_ASSET_ROOT/tokens.txt").bufferedReader().use {
            readVocabulary(it.lineSequence())
        }
        val keywordLines = app.assets.open("$KWS_ASSET_ROOT/keywords.txt").bufferedReader().use { it.readLines() }
        validateKeywordLines(keywordLines, vocabulary)
        verifyNativeLibraries(app)
    }

    fun ensureElevatedKeyword(context: Context, files: SherpaWakeWordFiles) {
        val elevatedPhrase = RedModeConfig.elevatedPhrase(context)
        val vocabulary = readVocabulary(files.tokens)
        val pieces = tokenizePhrase(elevatedPhrase, vocabulary)
        RedModeConfig.setRequiresTranscriptPrefixMatch(context, pieces == null)
        if (pieces == null) return
        val elevatedLine = "${pieces.joinToString(" ")} @RED_ZERO"
        val existing = if (files.keywords.isFile) files.keywords.readLines().filter(String::isNotBlank).toMutableList() else mutableListOf()
        existing.removeAll { line -> line.endsWith(" @RED_ZERO") }
        existing.add(elevatedLine)
        val unique = existing.distinct()
        if (files.keywords.isFile && files.keywords.readLines() == unique) return

        val temporary = File(files.keywords.parentFile, "${files.keywords.name}.tmp")
        check(temporary.parentFile?.isDirectory == true || temporary.parentFile?.mkdirs() == true) {
            "Could not create elevated wake-word keyword directory."
        }
        try {
            FileOutputStream(temporary).use { output ->
                output.write(unique.joinToString(separator = "\n", postfix = "\n").toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            check(temporary.renameTo(files.keywords) || replaceFile(temporary, files.keywords)) {
                "Could not activate elevated wake-word keywords."
            }
        } finally {
            if (temporary.exists()) check(temporary.delete()) { "Could not remove temporary elevated keywords file." }
        }
    }

    fun verifyFiles(files: SherpaWakeWordFiles) {
        listOf(files.encoder, files.decoder, files.joiner, files.tokens, files.keywords, files.bpe)
            .forEach { file ->
                check(file.isFile && file.length() > 0L) {
                    "Missing or empty wake-word model file: ${file.absolutePath}"
                }
            }
        validateKeywordFile(files.tokens, files.keywords)
    }

    fun verifyNativeLibraries(context: Context) {
        val app = context.applicationContext
        check(Build.SUPPORTED_ABIS.isNotEmpty()) { "No supported device ABI is available for Sherpa-ONNX." }
        val nativeDirectory = File(app.applicationInfo.nativeLibraryDir)
        val requiredLibraries = listOf(
            "libsherpa-onnx-jni.so",
            "libonnxruntime.so",
            "libsherpa-onnx-c-api.so",
            "libsherpa-onnx-cxx-api.so",
        )
        val missing = requiredLibraries.map { File(nativeDirectory, it) }
            .filterNot { it.isFile && it.length() > 0L }
        check(missing.isEmpty()) {
            "Sherpa-ONNX native libraries are missing for ${Build.SUPPORTED_ABIS.joinToString()}: " +
                missing.joinToString { it.absolutePath }
        }
    }

    fun tokenizePhrase(phrase: String, vocabulary: Set<String>): List<String>? {
        val normalized = WakeWord.normalizePhrase(phrase).uppercase(Locale.ROOT)
        if (normalized.isBlank()) return null
        val pieces = mutableListOf<String>()
        for (word in normalized.split(' ')) {
            var remaining = "▁$word"
            while (remaining.isNotEmpty()) {
                val piece = vocabulary.asSequence()
                    .filter { it.isNotEmpty() && remaining.startsWith(it) }
                    .maxByOrNull(String::length)
                    ?: return null
                pieces += piece
                remaining = remaining.substring(piece.length)
            }
        }
        return pieces.takeIf { it.isNotEmpty() }
    }

    @Synchronized
    fun writeValidatedKeywords(
        tokensFile: File,
        keywordsFile: File,
        phrases: List<WakePhrase>,
    ): List<String> {
        val vocabulary = readVocabulary(tokensFile)
        val validLines = phrases.asSequence().filter(WakePhrase::enabled).mapNotNull { phrase ->
            val normalized = WakeWord.normalizePhrase(phrase.phrase).uppercase(Locale.ROOT)
            val pieces = tokenizePhrase(phrase.phrase, vocabulary)
            if (pieces == null) {
                Log.w(TAG, "Skipping wake phrase that is not representable by the bundled BPE vocabulary.")
                null
            } else {
                "${pieces.joinToString(" ")} @$normalized"
            }
        }.toList()
        check(validLines.isNotEmpty()) {
            "No enabled wake phrase can be represented by the bundled BPE vocabulary."
        }
        validateKeywordLines(validLines, vocabulary)
        if (keywordsFile.isFile && keywordsFile.readLines() == validLines) return validLines

        val temporary = File(keywordsFile.parentFile, "${keywordsFile.name}.tmp")
        try {
            check(temporary.parentFile?.isDirectory == true || temporary.parentFile?.mkdirs() == true) {
                "Could not create wake-word keyword directory."
            }
            FileOutputStream(temporary).use { output ->
                output.write(validLines.joinToString(separator = "\n", postfix = "\n").toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            check(temporary.renameTo(keywordsFile) || replaceFile(temporary, keywordsFile)) {
                "Could not activate validated wake-word keywords."
            }
        } finally {
            if (temporary.exists()) check(temporary.delete()) { "Temporary wake-word keywords could not be removed." }
        }
        return validLines
    }

    fun validateKeywordLines(lines: List<String>, vocabulary: Set<String>) {
        check(lines.isNotEmpty()) { "Wake-word keywords file is empty." }
        lines.forEach { line ->
            val separator = line.indexOf('@')
            check(separator > 0 && separator < line.lastIndex && separator == line.lastIndexOf('@')) {
                "Wake-word keyword line has an invalid format."
            }
            val pieces = line.substring(0, separator).trim().split(Regex("\\s+"))
            val phrase = line.substring(separator + 1).trim()
            check(phrase.isNotEmpty() && pieces.isNotEmpty() && pieces.all(vocabulary::contains)) {
                "Wake-word keyword line contains an invalid BPE token or empty phrase."
            }
            if (phrase != "RED_ZERO") {
                check(tokenizePhrase(phrase, vocabulary) == pieces) {
                    "Wake-word keyword pieces do not match the BPE tokenization of '$phrase'."
                }
            }
        }
    }

    fun validateKeywordFile(tokensFile: File, keywordsFile: File) {
        check(keywordsFile.isFile && keywordsFile.length() > 0L) {
            "Wake-word keywords.txt is missing or empty."
        }
        validateKeywordLines(keywordsFile.readLines(), readVocabulary(tokensFile))
    }

    private fun readVocabulary(tokensFile: File): Set<String> {
        check(tokensFile.isFile && tokensFile.length() > 0L) {
            "Wake-word tokens.txt is missing or empty."
        }
        val vocabulary = tokensFile.useLines { lines -> readVocabulary(lines) }
        check(vocabulary.isNotEmpty()) { "Wake-word tokens.txt has no valid vocabulary entries." }
        return vocabulary
    }

    private fun readVocabulary(lines: Sequence<String>): Set<String> {
        val vocabulary = lines.mapNotNull { line ->
            val separator = line.lastIndexOf(' ')
            if (separator <= 0 || line.substring(separator + 1).toIntOrNull() == null) {
                null
            } else {
                line.substring(0, separator)
            }
        }.toSet()
        check(vocabulary.isNotEmpty()) { "Wake-word tokens.txt has no valid vocabulary entries." }
        return vocabulary
    }

    private fun installFile(
        context: Context,
        destination: File,
        searchRoots: List<File>,
        matches: (File) -> Boolean,
        assetPath: String,
    ) {
        if (destination.isFile && destination.length() > 0L) return
        val source = searchRoots.asSequence()
            .flatMap { it.walkTopDown() }
            .firstOrNull { it.isFile && it.length() > 0L && matches(it) && it.canonicalFile != destination.canonicalFile }
        if (source != null) {
            check(destination.parentFile?.isDirectory == true || destination.parentFile?.mkdirs() == true) {
                "Could not create wake-word model directory."
            }
            if (destination.exists() && destination.length() == 0L) {
                check(destination.delete()) { "Could not replace an empty wake-word model file." }
            }
            if (!source.renameTo(destination)) {
                copyAtomically(source, destination)
                check(source.delete()) { "Migrated wake-word model file could not be removed from its old path." }
            }
            pruneEmptyParents(source.parentFile, searchRoots)
        } else {
            check(destination.parentFile?.isDirectory == true || destination.parentFile?.mkdirs() == true) {
                "Could not create wake-word model directory."
            }
            val temporary = File(destination.parentFile, "${destination.name}.tmp")
            try {
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(temporary).use { output ->
                        input.copyTo(output)
                        output.fd.sync()
                    }
                }
                check(temporary.renameTo(destination)) {
                    "Could not install bundled wake-word asset: $assetPath"
                }
            } finally {
                if (temporary.exists()) check(temporary.delete()) {
                    "Temporary wake-word model file could not be removed."
                }
            }
        }
    }

    private fun installBundledKeywords(context: Context, destination: File, assetPath: String) {
        val bundled = context.assets.open(assetPath).use { it.readBytes() }
        check(bundled.isNotEmpty()) { "Bundled wake-word keywords are empty." }
        if (destination.isFile && destination.readBytes().contentEquals(bundled)) return
        check(destination.parentFile?.isDirectory == true || destination.parentFile?.mkdirs() == true) {
            "Could not create wake-word model directory."
        }
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bundled)
                output.fd.sync()
            }
            check(temporary.renameTo(destination) || replaceFile(temporary, destination)) {
                "Could not install bundled wake-word keywords."
            }
        } finally {
            if (temporary.exists()) check(temporary.delete()) {
                "Temporary wake-word keywords could not be removed."
            }
        }
    }

    private fun copyAtomically(source: File, destination: File) {
        check(destination.parentFile?.isDirectory == true || destination.parentFile?.mkdirs() == true) {
            "Could not create wake-word model directory."
        }
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        try {
            source.inputStream().use { input ->
                FileOutputStream(temporary).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
            check(temporary.renameTo(destination)) {
                "Could not migrate wake-word model file from ${source.absolutePath}."
            }
        } finally {
            if (temporary.exists()) check(temporary.delete()) {
                "Temporary wake-word model file could not be removed."
            }
        }
    }

    private fun replaceFile(source: File, destination: File): Boolean {
        if (destination.exists() && !destination.delete()) return false
        return source.renameTo(destination)
    }

    private fun mergeLegacyDirectory(source: File, destination: File) {
        if (source.isFile) {
            if (destination.exists()) return
            check(source.renameTo(destination)) {
                "Could not migrate model file ${source.absolutePath}."
            }
            return
        }
        check(destination.isDirectory || destination.mkdirs()) {
            "Could not create model storage directory: ${destination.absolutePath}"
        }
        source.listFiles().orEmpty().forEach { oldEntry ->
            val newEntry = File(destination, oldEntry.name)
            if (!newEntry.exists()) {
                check(oldEntry.renameTo(newEntry)) {
                    "Could not migrate model path ${oldEntry.absolutePath}."
                }
            } else if (oldEntry.isDirectory && newEntry.isDirectory) {
                mergeLegacyDirectory(oldEntry, newEntry)
            } else if (oldEntry.isFile && newEntry.isFile &&
                oldEntry.length() > 0L && newEntry.length() == 0L
            ) {
                check(newEntry.delete() && oldEntry.renameTo(newEntry)) {
                    "Could not replace an empty model file at ${newEntry.absolutePath}."
                }
            }
        }
        if (source.listFiles().isNullOrEmpty()) {
            check(source.delete()) { "Could not remove empty legacy model directory ${source.absolutePath}." }
        }
    }

    private fun pruneEmptyParents(directory: File?, roots: List<File>) {
        val protectedRoots = roots.map { it.canonicalFile }.toSet()
        var current = directory
        while (current != null && current.canonicalFile !in protectedRoots &&
            current.isDirectory && current.listFiles().isNullOrEmpty()
        ) {
            val parent = current.parentFile
            if (!current.delete()) break
            current = parent
        }
    }
}
