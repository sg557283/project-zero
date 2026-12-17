package com.zero.assistant.data

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class OfflinePdfResult(
    val uri: Uri,
    val displayName: String,
    val savedToEncryptedVault: Boolean,
    val vaultMessage: String?,
)

class OfflinePdfScanner(context: Context) {
    private val appContext = context.applicationContext

    suspend fun createPdfFromUri(
        sourceUri: Uri,
        documentName: String,
        vaultManager: VaultManager,
    ): OfflinePdfResult = withContext(Dispatchers.IO) {
        val bitmap = decodeScaledBitmap(sourceUri)
        try {
            createPdfFromBitmap(documentName, bitmap, vaultManager)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun createPdfFromBitmap(
        documentName: String,
        sourceBitmap: Bitmap,
        vaultManager: VaultManager,
    ): OfflinePdfResult = withContext(Dispatchers.IO) {
        val enhancedBitmap = withContext(Dispatchers.Default) { enhanceForDocument(sourceBitmap) }
        val cleanName = sanitizeDocumentName(documentName)
        val uriAndName = createDestination(cleanName)
        val (uri, outputFile, displayName) = uriAndName
        val pdf = PdfDocument()
        try {
            val page = pdf.startPage(
                PdfDocument.PageInfo.Builder(PDF_PAGE_WIDTH, PDF_PAGE_HEIGHT, 1).create(),
            )
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            val content = RectF(PAGE_MARGIN, PAGE_MARGIN, PDF_PAGE_WIDTH - PAGE_MARGIN, PDF_PAGE_HEIGHT - PAGE_MARGIN)
            val scale = minOf(content.width() / enhancedBitmap.width, content.height() / enhancedBitmap.height)
            val width = enhancedBitmap.width * scale
            val height = enhancedBitmap.height * scale
            val destination = RectF(
                content.centerX() - width / 2f,
                content.centerY() - height / 2f,
                content.centerX() + width / 2f,
                content.centerY() + height / 2f,
            )
            canvas.drawBitmap(enhancedBitmap, null, destination, Paint(Paint.FILTER_BITMAP_FLAG))
            pdf.finishPage(page)
            val output = outputFile?.outputStream() ?: appContext.contentResolver.openOutputStream(uri, "w")
                ?: throw IOException("ZERO could not open the PDF destination.")
            output.use(pdf::writeTo)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appContext.contentResolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null,
                    null,
                )
            }
        } catch (failure: Exception) {
            appContext.contentResolver.delete(uri, null, null)
            outputFile?.delete()
            throw failure
        } finally {
            pdf.close()
            enhancedBitmap.recycle()
        }

        if (vaultManager.isUnlocked()) {
            val vaultResult = vaultManager.import(uri, displayName, mimeType = PDF_MIME_TYPE)
            if (vaultResult.isSuccess) {
                OfflinePdfResult(uri, displayName, true, null)
            } else {
                OfflinePdfResult(
                    uri,
                    displayName,
                    false,
                    vaultResult.exceptionOrNull()?.message ?: "PDF was saved to Documents but could not be copied to ZERO Vault.",
                )
            }
        } else {
            OfflinePdfResult(uri, displayName, false, "PDF was saved to Documents. Unlock ZERO Vault to add an encrypted copy.")
        }
    }

    private fun createDestination(name: String): Triple<Uri, File?, String> {
        val displayName = "$name-${System.currentTimeMillis()}.pdf"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, PDF_MIME_TYPE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/ZERO-Assist")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = appContext.contentResolver.insert(MediaStore.Files.getContentUri("external"), values)
                ?: throw IOException("ZERO could not create a PDF in Documents/ZERO-Assist.")
            return Triple(uri, null, displayName)
        }
        val directory = File(
            appContext.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: appContext.filesDir,
            "ZERO-Assist",
        )
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("ZERO could not create its Documents folder.")
        }
        val file = File(directory, displayName)
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
        return Triple(uri, file, displayName)
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("The selected image is no longer available.")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("The selected file is not a readable image.")
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > MAX_IMAGE_DIMENSION || bounds.outHeight / sampleSize > MAX_IMAGE_DIMENSION) {
            sampleSize *= 2
        }
        val source = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("The selected image is no longer available.")
        return source.use {
            BitmapFactory.decodeStream(
                it,
                null,
                BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            ) ?: throw IOException("ZERO could not decode the selected image.")
        }
    }

    private fun enhanceForDocument(source: Bitmap): Bitmap {
        val scaled = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val colorMatrix = android.graphics.ColorMatrix().apply {
            setSaturation(0f)
            postConcat(
                android.graphics.ColorMatrix(
                    floatArrayOf(
                        1.28f, 0f, 0f, 0f, 8f,
                        0f, 1.28f, 0f, 0f, 8f,
                        0f, 0f, 1.28f, 0f, 8f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(colorMatrix)
        }
        Canvas(scaled).drawBitmap(source, 0f, 0f, paint)
        return scaled
    }

    private fun sanitizeDocumentName(value: String): String =
        value.trim()
            .replace(Regex("[^A-Za-z0-9 _-]"), "")
            .replace(Regex("\\s+"), "_")
            .trim('_', '-', ' ')
            .take(64)
            .ifBlank { "ZERO_Scan" }

    companion object {
        const val PDF_MIME_TYPE = "application/pdf"
        fun latestScreenshotUri(context: Context): Uri? {
            val resolver = context.contentResolver
            val sdkAtLeastQ = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val pathColumn = if (sdkAtLeastQ) MediaStore.Images.Media.RELATIVE_PATH else MediaStore.Images.Media.DATA
            val projection = arrayOf(MediaStore.Images.Media._ID, pathColumn)
            return resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                "$pathColumn LIKE ?",
                arrayOf("%Screenshots%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val pathIndex = cursor.getColumnIndexOrThrow(pathColumn)
                while (cursor.moveToNext()) {
                    if (cursor.getString(pathIndex).orEmpty().contains("screenshot", ignoreCase = true)) {
                        return@use android.content.ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            cursor.getLong(idColumn),
                        )
                    }
                }
                null
            }
        }

        private const val PDF_PAGE_WIDTH = 595
        private const val PDF_PAGE_HEIGHT = 842
        private const val PAGE_MARGIN = 24f
        private const val MAX_IMAGE_DIMENSION = 3_200
    }
}
