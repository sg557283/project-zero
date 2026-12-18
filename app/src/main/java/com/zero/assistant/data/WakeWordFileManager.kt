package com.zero.assistant.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class WakeWordFileManager(context: Context) {
    private val appContext = context.applicationContext
    private val store = WakeWordModelStore(appContext)
    private val kwsDirectory = store.sherpaDirectory
    val keywordsFile: File = store.keywordsFile
    val tokensFile: File = File(kwsDirectory, "tokens.txt")

    internal fun ensureWritableFiles(): WakeWordModelFiles {
        try {
            store.ensureDirectories()
            ensureDirectory(kwsDirectory)
            copyAssetIfMissing(DEFAULT_KEYWORDS_ASSET, keywordsFile)
            copyAssetIfMissing(DEFAULT_TOKENS_ASSET, tokensFile)
            copyAssetIfMissing(KWS_ENCODER_ASSET, File(kwsDirectory, "encoder.int8.onnx"))
            copyAssetIfMissing(KWS_DECODER_ASSET, File(kwsDirectory, "decoder.onnx"))
            copyAssetIfMissing(KWS_JOINER_ASSET, File(kwsDirectory, "joiner.int8.onnx"))
            copyAssetIfMissing(KWS_BPE_ASSET, File(kwsDirectory, "bpe.model"))
            copyAssetIfMissing(VAD_ASSET, File(store.root, "silero_vad.onnx"))
        } catch (failure: Exception) {
            throw WakeWordModelUnavailableException(failure)
        }
        val files = WakeWordModelFiles(
            encoder = File(kwsDirectory, "encoder.int8.onnx"),
            decoder = File(kwsDirectory, "decoder.onnx"),
            joiner = File(kwsDirectory, "joiner.int8.onnx"),
            tokens = tokensFile,
            keywords = keywordsFile,
            bpe = File(kwsDirectory, "bpe.model"),
            vad = File(store.root, "silero_vad.onnx"),
        )
        if (!files.isValid()) throw WakeWordModelUnavailableException()
        return files
    }

    fun rewriteAtomically(lines: List<String>) {
        store.ensureDirectories()
        ensureDirectory(kwsDirectory)
        val temporary = File(kwsDirectory, "keywords.txt.tmp")
        temporary.bufferedWriter(Charsets.UTF_8).use { writer ->
            lines.forEachIndexed { index, line ->
                writer.write(line)
                if (index != lines.lastIndex) writer.newLine()
            }
        }
        replaceFile(temporary, keywordsFile)
    }

    private fun copyAssetIfMissing(assetPath: String, destination: File) {
        if (destination.isFile && destination.length() > 0L) return
        val parent = destination.parentFile ?: error("Asset destination has no parent directory.")
        ensureDirectory(parent)
        val temporary = File(parent, "${destination.name}.tmp")
        try {
            appContext.assets.open(assetPath).use { input ->
                FileOutputStream(temporary).use { output -> input.copyTo(output) }
            }
            replaceFile(temporary, destination)
        } finally {
            if (temporary.exists()) check(temporary.delete()) { "Could not remove temporary asset file." }
        }
    }

    private fun ensureDirectory(directory: File) {
        check(directory.isDirectory || directory.mkdirs()) { "Could not create wake-word directory: $directory" }
    }

    private fun replaceFile(source: File, destination: File) {
        try {
            Files.move(
                source.toPath(),
                destination.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(source.toPath(), destination.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private companion object {
        const val DEFAULT_KEYWORDS_ASSET = "voice-models/sherpa-kws/keywords.txt"
        const val DEFAULT_TOKENS_ASSET = "voice-models/sherpa-kws/tokens.txt"
        const val KWS_ENCODER_ASSET = "voice-models/sherpa-kws/encoder.int8.onnx"
        const val KWS_DECODER_ASSET = "voice-models/sherpa-kws/decoder.onnx"
        const val KWS_JOINER_ASSET = "voice-models/sherpa-kws/joiner.int8.onnx"
        const val KWS_BPE_ASSET = "voice-models/sherpa-kws/bpe.model"
        const val VAD_ASSET = "voice-models/vad/silero_vad.onnx"
    }
}

internal data class WakeWordModelFiles(
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File,
    val keywords: File,
    val bpe: File,
    val vad: File,
) {
    fun isValid(): Boolean = listOf(encoder, decoder, joiner, tokens, keywords, bpe, vad)
        .all { it.isFile && it.length() > 0L }
}

internal class WakeWordModelUnavailableException(
    cause: Throwable? = null,
) : java.io.IOException("Downloading Wake-Word model...", cause)
