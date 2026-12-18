package com.zero.assistant.data

import android.Manifest
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ScreenshotOcrIndexer(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val dao = OfflineFeatureDatabase.get(appContext).offlineFeatureDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val clipboardManager = appContext.getSystemService(ClipboardManager::class.java)
    @Volatile private var recognizer: TextRecognizer? = null
    @Volatile private var running = false
    @Volatile private var observerRegistered = false

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        indexCurrentClipboard()
    }

    private val screenshotObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            indexRecentScreenshots()
        }
    }

    @Synchronized
    fun start(): Result<Unit> = try {
        if (!running) {
            recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            running = true
            clipboardManager?.addPrimaryClipChangedListener(clipListener)
            indexCurrentClipboard()
        }
        if (hasImagePermission(appContext) && !observerRegistered) {
            resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, screenshotObserver)
            observerRegistered = true
            indexRecentScreenshots()
        }
        Result.success(Unit)
    } catch (failure: Throwable) {
        running = false
        runCatching { clipboardManager?.removePrimaryClipChangedListener(clipListener) }
        runCatching { recognizer?.close() }
        recognizer = null
        if (observerRegistered) {
            runCatching { resolver.unregisterContentObserver(screenshotObserver) }
            observerRegistered = false
        }
        Log.e(TAG, "Offline clipboard and screenshot indexing could not start.", failure)
        Result.failure(IllegalStateException("On-device OCR could not start. Clipboard indexing is unavailable.", failure))
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        if (observerRegistered) {
            runCatching { resolver.unregisterContentObserver(screenshotObserver) }
                .onFailure { Log.w(TAG, "Screenshot observer could not be unregistered.", it) }
            observerRegistered = false
        }
        runCatching { recognizer?.close() }
            .onFailure { Log.w(TAG, "On-device OCR recognizer could not close cleanly.", it) }
        recognizer = null
    }

    fun searchBlocking(query: String): List<IndexedCaptureEntity> =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.searchCaptures(query.trim()) }

    fun recentBlocking(): List<IndexedCaptureEntity> =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.recentCaptures() }

    fun recentClipboardBlocking(): IndexedCaptureEntity? =
        kotlinx.coroutines.runBlocking(Dispatchers.IO) { dao.mostRecentClipboard() }

    private fun indexCurrentClipboard() {
        if (!running) return
        val clip = runCatching { clipboardManager?.primaryClip?.getItemAt(0) }
            .onFailure { Log.w(TAG, "Clipboard contents could not be read while ZERO is foreground.", it) }
            .getOrNull() ?: return
        val text = runCatching { clip.coerceToText(appContext)?.toString() }
            .onFailure { Log.w(TAG, "Clipboard text could not be read.", it) }
            .getOrNull()
            ?.trim()
            ?.take(MAX_CLIP_CHARS)
            ?.takeIf(String::isNotBlank)
            ?: return
        scope.launch {
            val existing = dao.captureByUriOrText(text)
            dao.upsertCapture(
                IndexedCaptureEntity(
                    id = existing?.id ?: 0L,
                    uriOrText = text,
                    extractedOcrText = text,
                    isScreenshot = false,
                    timestamp = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun indexRecentScreenshots() {
        if (!running || !hasImagePermission(appContext)) return
        scope.launch {
            val projection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.RELATIVE_PATH)
            } else {
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.DATA)
            }
            val pathColumnName =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Images.Media.RELATIVE_PATH
                else MediaStore.Images.Media.DATA
            val screenshots = mutableListOf<Pair<Uri, Long>>()
            try {
                resolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    "$pathColumnName LIKE ?",
                    arrayOf("%Screenshots%"),
                    "${MediaStore.Images.Media.DATE_ADDED} DESC",
                )?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                    val pathColumn = cursor.getColumnIndexOrThrow(pathColumnName)
                    var inspected = 0
                    while (cursor.moveToNext() && inspected < MAX_SCREENSHOTS_TO_INSPECT) {
                        inspected += 1
                        val path = cursor.getString(pathColumn).orEmpty()
                        if (!path.contains("screenshot", ignoreCase = true)) continue
                        val id = cursor.getLong(idColumn)
                        val dateMillis = cursor.getLong(dateColumn) * 1_000L
                        screenshots += ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id,
                        ) to dateMillis
                    }
                }
            } catch (failure: SecurityException) {
                Log.w(TAG, "Screenshot indexing needs media-image permission.", failure)
                return@launch
            } catch (failure: Exception) {
                Log.e(TAG, "Recent screenshots could not be queried.", failure)
                return@launch
            }
            screenshots.forEach { (uri, timestamp) ->
                if (dao.captureByUriOrText(uri.toString()) == null) {
                    indexScreenshot(uri, timestamp)
                }
            }
        }
    }

    private fun indexScreenshot(uri: Uri, timestamp: Long) {
        val currentRecognizer = recognizer ?: return
        val image = try {
            InputImage.fromFilePath(appContext, uri)
        } catch (failure: Throwable) {
            Log.w(TAG, "Screenshot could not be opened for offline OCR: $uri", failure)
            return
        }
        try {
            currentRecognizer.process(image)
                .addOnSuccessListener { result ->
                    scope.launch {
                        val key = uri.toString()
                        val existing = dao.captureByUriOrText(key)
                        dao.upsertCapture(
                            IndexedCaptureEntity(
                                id = existing?.id ?: 0L,
                                uriOrText = key,
                                extractedOcrText = result.text.take(MAX_OCR_CHARS),
                                isScreenshot = true,
                                timestamp = timestamp,
                            ),
                        )
                    }
                }
                .addOnFailureListener { failure ->
                    Log.e(TAG, "Offline OCR failed for screenshot $uri.", failure)
                }
        } catch (failure: Throwable) {
            Log.e(TAG, "Offline OCR could not process screenshot $uri.", failure)
        }
    }

    companion object {
        @Volatile private var instance: ScreenshotOcrIndexer? = null
        private const val TAG = "ZERO-CaptureIndexer"
        private const val MAX_CLIP_CHARS = 20_000
        private const val MAX_OCR_CHARS = 40_000
        private const val MAX_SCREENSHOTS_TO_INSPECT = 120

        fun get(context: Context): ScreenshotOcrIndexer =
            instance ?: synchronized(this) {
                instance ?: ScreenshotOcrIndexer(context.applicationContext).also { instance = it }
            }

        fun stopIfCreated() {
            instance?.stop()
        }

        fun imagePermission(): String =
            if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
            else Manifest.permission.READ_EXTERNAL_STORAGE

        fun hasImagePermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, imagePermission()) == PackageManager.PERMISSION_GRANTED
    }
}
