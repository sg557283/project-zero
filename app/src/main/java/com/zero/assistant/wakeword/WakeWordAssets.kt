package com.zero.assistant.wakeword

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import com.zero.assistant.data.WakeWordSettings

data class SherpaWakeWordFiles(
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File,
    val keywords: File,
    val bpe: File,
)

object WakeWordAssets {
    fun ensureSherpaFiles(context: Context): SherpaWakeWordFiles {
        val root = File(context.applicationContext.filesDir, "wakewords/sherpa")
        check(root.isDirectory || root.mkdirs()) { "Could not create Sherpa wake-word directory." }
        val files = SherpaWakeWordFiles(
            encoder = File(root, "encoder.int8.onnx"),
            decoder = File(root, "decoder.onnx"),
            joiner = File(root, "joiner.int8.onnx"),
            tokens = File(root, "tokens.txt"),
            keywords = File(root, "keywords.txt"),
            bpe = File(root, "bpe.model"),
        )
        copyAssetIfMissing(context, "voice-models/sherpa-kws/encoder.int8.onnx", files.encoder)
        copyAssetIfMissing(context, "voice-models/sherpa-kws/decoder.onnx", files.decoder)
        copyAssetIfMissing(context, "voice-models/sherpa-kws/joiner.int8.onnx", files.joiner)
        copyAssetIfMissing(context, "voice-models/sherpa-kws/tokens.txt", files.tokens)
        copyAssetIfMissing(context, "voice-models/sherpa-kws/bpe.model", files.bpe)
        WakeWordModelManager.writeValidatedKeywords(
            files.tokens,
            files.keywords,
            WakeWordSettings.phrases(context.applicationContext),
        )
        verifyFiles(files)
        return files
    }

    fun verifyFiles(files: SherpaWakeWordFiles) {
        listOf(files.encoder, files.decoder, files.joiner, files.tokens, files.keywords, files.bpe)
            .forEach { file ->
                check(file.isFile && file.length() > 0L) {
                    "Missing or empty wake-word model file: ${file.absolutePath}"
                }
            }
    }

    private fun copyAssetIfMissing(context: Context, asset: String, destination: File) {
        if (destination.isFile && destination.length() > 0L) return
        check(destination.parentFile?.isDirectory == true ||
            destination.parentFile?.mkdirs() == true) { "Could not create model directory." }
        val temporary = File(destination.parentFile, "${destination.name}.tmp")
        try {
            context.applicationContext.assets.open(asset).use { input ->
                FileOutputStream(temporary).use { output -> input.copyTo(output) }
            }
            check(temporary.renameTo(destination)) { "Could not activate wake-word model file." }
        } finally {
            temporary.delete()
        }
    }
}
