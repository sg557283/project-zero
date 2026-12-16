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

    fun ensureWritableFiles() {
        store.ensureDirectories()
        ensureDirectory(kwsDirectory)
        copyAssetIfMissing(DEFAULT_KEYWORDS_ASSET, keywordsFile)
        copyAssetIfMissing(DEFAULT_TOKENS_ASSET, tokensFile)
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
    }
}
