package com.zero.assistant.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.room.withTransaction
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class OfflineDocVaultRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = OfflineDocVaultDatabase.get(appContext)
    private val dao = database.offlineDocVaultDao()

    data class ImportedDocument(val id: Long, val name: String, val chunkCount: Int, val importedAt: Long)

    suspend fun importDocument(uri: Uri): ImportedDocument = withContext(Dispatchers.IO) {
        val name = displayName(uri)
        val mimeType = appContext.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        val text = when {
            mimeType == "application/pdf" || name.endsWith(".pdf", ignoreCase = true) -> extractPdfText(uri)
            mimeType.startsWith("text/") || name.endsWith(".txt", ignoreCase = true) ||
                name.endsWith(".md", ignoreCase = true) -> appContext.contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalArgumentException("The selected document could not be opened.")
            else -> throw IllegalArgumentException("Choose a PDF, TXT, or Markdown document.")
        }
        saveDocument(name, text)
    }

    suspend fun saveNote(title: String, text: String): ImportedDocument = withContext(Dispatchers.IO) {
        saveDocument(title.trim().ifBlank { "Personal note" }, text)
    }

    suspend fun documents(): List<ImportedDocument> = withContext(Dispatchers.IO) {
        dao.documentSummaries().map { ImportedDocument(it.id, it.name, it.chunkCount, it.importedAt) }
    }

    suspend fun answer(question: String): String = withContext(Dispatchers.IO) {
        val queryTokens = tokenize(question)
        if (queryTokens.isEmpty()) return@withContext "Ask a question about a document saved in Personal Offline Memory."
        val scored = mutableListOf<Pair<Int, String>>()
        dao.allChunkText().forEach { chunk ->
            val words = tokenize(chunk)
            val overlap = queryTokens.count(words::contains)
            val score = overlap * 3 + if (chunk.contains(question, ignoreCase = true)) 8 else 0
            if (score > 0) scored += score to chunk
        }
        val relevant = scored.sortedByDescending { it.first }.take(3).map { it.second }
        if (relevant.isEmpty()) return@withContext "I couldn't find that detail in Personal Offline Memory. Import the relevant ticket, timetable, or note first."
        relevant.joinToString("\n") { it.trim() }.take(MAX_ANSWER_CHARS)
    }

    fun answerBlocking(question: String): String = runBlocking(Dispatchers.IO) { answer(question) }

    private suspend fun saveDocument(name: String, rawText: String): ImportedDocument {
        val text = rawText.trim()
        require(text.isNotBlank()) { "No readable text was found in the selected document." }
        val chunks = chunkText(text)
        val now = System.currentTimeMillis()
        val documentId = database.withTransaction {
            dao.deleteDocumentByName(name)
            val id = dao.insertDocument(OfflineDocumentEntity(name = name, importedAt = now))
            dao.insertChunks(
                chunks.mapIndexed { index, chunk ->
                    OfflineDocumentChunkEntity(documentId = id, chunkIndex = index, text = chunk)
                },
            )
            id
        }
        return ImportedDocument(documentId, name, chunks.size, now)
    }

    private suspend fun extractPdfText(uri: Uri): String {
        val descriptor = appContext.contentResolver.openFileDescriptor(uri, "r")
            ?: throw IllegalArgumentException("The selected PDF could not be opened.")
        val recognizer = try {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } catch (failure: Throwable) {
            runCatching { descriptor.close() }
            throw IllegalStateException("On-device PDF OCR could not initialize.", failure)
        }
        return try {
            PdfRenderer(descriptor).use { renderer ->
                buildString {
                    for (pageIndex in 0 until renderer.pageCount) {
                        renderer.openPage(pageIndex).use { page ->
                            val scale = (1200f / page.width).coerceAtMost(2f)
                            val bitmap = Bitmap.createBitmap(
                                (page.width * scale).toInt().coerceAtLeast(1),
                                (page.height * scale).toInt().coerceAtLeast(1),
                                Bitmap.Config.ARGB_8888,
                            )
                            try {
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                append(awaitText(recognizer, bitmap))
                                append('\n')
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                }
            }
        } finally {
            runCatching { recognizer.close() }
                .onFailure { Log.w(TAG, "On-device PDF OCR recognizer could not close cleanly.", it) }
            runCatching { descriptor.close() }
                .onFailure { Log.w(TAG, "PDF file descriptor could not close cleanly.", it) }
        }
    }

    private suspend fun awaitText(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        bitmap: Bitmap,
    ): String = suspendCancellableCoroutine { continuation ->
        try {
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { result ->
                    if (continuation.isActive) continuation.resume(result.text)
                }
                .addOnFailureListener { failure ->
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
        } catch (failure: Throwable) {
            if (continuation.isActive) {
                continuation.resumeWithException(
                    IllegalStateException("On-device PDF OCR failed to process the document.", failure),
                )
            }
        }
    }

    private fun displayName(uri: Uri): String {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    .takeIf { it >= 0 }
                    ?.let(cursor::getString)
                    ?.takeIf(String::isNotBlank)
                    ?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank) ?: "Imported document"
    }

    private fun chunkText(text: String): List<String> {
        val normalized = text.replace(Regex("[\\t\\r ]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
        if (normalized.length <= CHUNK_SIZE) return listOf(normalized)
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < normalized.length) {
            val end = (start + CHUNK_SIZE).coerceAtMost(normalized.length)
            val boundary = if (end < normalized.length) normalized.lastIndexOf(' ', end).takeIf { it > start + CHUNK_SIZE / 2 } ?: end else end
            chunks += normalized.substring(start, boundary).trim()
            if (boundary == normalized.length) break
            start = (boundary - CHUNK_OVERLAP).coerceAtLeast(start + 1)
        }
        return chunks.filter(String::isNotBlank)
    }

    private fun tokenize(text: String): Set<String> =
        Regex("[\\p{L}\\p{N}]{2,}")
            .findAll(text.lowercase(Locale.ROOT))
            .map { it.value }
            .filterNot(STOP_WORDS::contains)
            .toSet()

    private companion object {
        const val TAG = "ZERO-DocVault"
        const val CHUNK_SIZE = 900
        const val CHUNK_OVERLAP = 100
        const val MAX_ANSWER_CHARS = 1_800
        val STOP_WORDS = setOf("the", "and", "for", "that", "this", "from", "with", "meri", "mera", "mere", "kya", "hai", "ka", "ki", "ke")
    }
}
