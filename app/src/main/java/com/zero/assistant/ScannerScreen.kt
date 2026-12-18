package com.zero.assistant

import android.Manifest
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.zero.assistant.core.LocalNote
import com.zero.assistant.core.NoteRepository
import com.zero.assistant.core.ScannerText
import com.zero.assistant.data.OfflinePdfResult
import com.zero.assistant.data.OfflinePdfScanner
import com.zero.assistant.data.VaultManager
import kotlinx.coroutines.launch
import java.io.File

@Composable
internal fun ScannerScreen(
    modifier: Modifier,
    noteRepository: NoteRepository,
    vaultManager: VaultManager,
    onSpeak: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var previewVisible by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var extractedText by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Offline Latin-script OCR. Hindi requires a compatible Devanagari model.") }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var pdfResult by remember { mutableStateOf<OfflinePdfResult?>(null) }

    suspend fun createLatestScreenshotPdf() {
        status = "Finding the latest screenshot..."
        runCatching {
            val uri = OfflinePdfScanner.latestScreenshotUri(context)
                ?: error("No screenshot was found in the Screenshots folder.")
            OfflinePdfScanner(context).createPdfFromUri(uri, "ZERO_Scan", vaultManager)
        }.onSuccess { result ->
            pdfResult = result
            status = pdfSavedMessage(result)
            onSpeak("PDF ban kar save ho gaya hai")
        }.onFailure { failure ->
            status = failure.message ?: "The screenshot could not be converted to PDF."
        }
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        previewVisible = granted
        if (!granted) status = "Camera permission was denied. You can still select an image."
    }
    val latestScreenshotPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            scope.launch { createLatestScreenshotPdf() }
        } else {
            status = "Photos permission was denied. Choose an image to create a PDF instead."
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            runCatching { loadBitmap(context, it) }
                .onSuccess { loaded ->
                    bitmap = loaded
                    extractedText = ""
                    pdfResult = null
                    status = "Image loaded. Review, crop, rotate, run OCR, or create a PDF."
                }
                .onFailure { status = it.message ?: "The selected image could not be opened." }
        }
    }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Offline OCR & PDF", style = MaterialTheme.typography.titleLarge)
        Text(
            "Capture or select an image, extract text locally, or save an enhanced PDF to Documents/ZERO-Assist.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    previewVisible = true
                } else {
                    cameraPermission.launch(Manifest.permission.CAMERA)
                }
            }) { Text(if (previewVisible) "Camera ready" else "Open camera") }
            TextButton(onClick = {
                previewVisible = false
                imagePicker.launch(arrayOf("image/*"))
            }) { Text("Choose image") }
            TextButton(onClick = {
                val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Manifest.permission.READ_MEDIA_IMAGES
                } else {
                    Manifest.permission.READ_EXTERNAL_STORAGE
                }
                if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
                    scope.launch { createLatestScreenshotPdf() }
                } else {
                    latestScreenshotPermission.launch(permission)
                }
            }) { Text("Latest screenshot PDF") }
        }

        if (previewVisible) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                factory = { viewContext ->
                    PreviewView(viewContext).also { previewView ->
                        val providerFuture = ProcessCameraProvider.getInstance(viewContext)
                        providerFuture.addListener({
                            val provider = providerFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .build()
                            imageCapture = capture
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                        }, ContextCompat.getMainExecutor(viewContext))
                    }
                },
            )
            Button(onClick = {
                val capture = imageCapture ?: return@Button
                val file = File(context.cacheDir, "zero_scan_${System.currentTimeMillis()}.jpg")
                capture.takePicture(
                    ImageCapture.OutputFileOptions.Builder(file).build(),
                    ContextCompat.getMainExecutor(context),
                    object : ImageCapture.OnImageSavedCallback {
                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                            runCatching { loadBitmap(context, Uri.fromFile(file)) }
                                .onSuccess { loaded ->
                                    previewVisible = false
                                    bitmap = loaded
                                    pdfResult = null
                                    status = "Photo captured. Review before OCR or PDF creation."
                                }
                                .onFailure { status = it.message ?: "Captured image could not be loaded." }
                        }

                        override fun onError(exception: ImageCaptureException) {
                            status = "Capture failed: ${exception.message ?: "camera error"}"
                        }
                    },
                )
            }) { Text("Capture page") }
        }

        bitmap?.let { source ->
            Image(source.asImageBitmap(), contentDescription = "Scanned page preview", modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { bitmap = rotate(source, 90f) }) { Text("Rotate") }
                TextButton(onClick = { bitmap = cropCenter(source) }) { Text("Crop") }
                TextButton(onClick = { bitmap = null; extractedText = ""; previewVisible = false; pdfResult = null }) {
                    Text("Retake")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    status = "Recognizing locally..."
                    val recognizer = try {
                        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    } catch (failure: Throwable) {
                        status = "On-device OCR could not initialize: ${failure.message ?: "native runtime unavailable"}"
                        return@Button
                    }
                    try {
                        recognizer.process(InputImage.fromBitmap(source, 0))
                            .addOnSuccessListener { result ->
                                extractedText = ScannerText.normalize(result.text)
                                status = if (extractedText.isBlank()) {
                                    "No text was found. Try another angle or a tighter crop."
                                } else "Offline OCR complete. Review and edit the result."
                                closeRecognizer(recognizer)
                            }
                            .addOnFailureListener { failure ->
                                status = "OCR failed: ${failure.message ?: "processing error"}"
                                closeRecognizer(recognizer)
                            }
                    } catch (failure: Throwable) {
                        closeRecognizer(recognizer)
                        status = "On-device OCR failed: ${failure.message ?: "native runtime unavailable"}"
                    }
                }) { Text("Run offline OCR") }
                Button(onClick = {
                    status = "Creating PDF..."
                    scope.launch {
                        runCatching {
                            OfflinePdfScanner(context).createPdfFromBitmap("ZERO_Scan", source, vaultManager)
                        }.onSuccess { result ->
                            pdfResult = result
                            status = pdfSavedMessage(result)
                            onSpeak("PDF ban kar save ho gaya hai")
                        }.onFailure { failure ->
                            status = failure.message ?: "The image could not be converted to PDF."
                        }
                    }
                }) { Text("Create PDF") }
            }
        }

        pdfResult?.let { result ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { openPdf(context, result) }) { Text("Open PDF") }
                TextButton(onClick = { sharePdf(context, result) }) { Text("Share PDF") }
            }
        }

        if (bitmap != null) {
            OutlinedTextField(
                value = extractedText,
                onValueChange = { extractedText = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 8,
                label = { Text("Extracted text") },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ZERO scan", extractedText))
                    status = "Copied to the clipboard."
                }, enabled = extractedText.isNotBlank()) { Text("Copy") }
                TextButton(onClick = {
                    context.startActivity(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, extractedText)
                    })
                }, enabled = extractedText.isNotBlank()) { Text("Share text") }
                Button(onClick = {
                    runCatching {
                        noteRepository.save(LocalNote(text = "[Scanned text]\n$extractedText"))
                        status = "Scan saved to local notes."
                    }.onFailure { status = it.message ?: "Scan could not be saved." }
                }, enabled = extractedText.isNotBlank()) { Text("Save to notes") }
            }
        }
    }
}

private fun pdfSavedMessage(result: OfflinePdfResult): String =
    if (result.savedToEncryptedVault) {
        "Saved ${result.displayName} to Documents/ZERO-Assist and ZERO Vault."
    } else {
        "${result.displayName} saved to Documents/ZERO-Assist. ${result.vaultMessage.orEmpty()}"
    }

private fun openPdf(context: Context, result: OfflinePdfResult) {
    context.startActivity(Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(result.uri, OfflinePdfScanner.PDF_MIME_TYPE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    })
}

private fun sharePdf(context: Context, result: OfflinePdfResult) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = OfflinePdfScanner.PDF_MIME_TYPE
        putExtra(Intent.EXTRA_STREAM, result.uri)
        clipData = ClipData.newUri(context.contentResolver, result.displayName, result.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Share PDF"))
}

private fun loadBitmap(context: Context, uri: Uri): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IllegalArgumentException("Image could not be decoded.")
    val rotation = context.contentResolver.openInputStream(uri)?.use { stream ->
        runCatching { ExifInterface(stream).rotationDegrees }.getOrDefault(0)
    } ?: 0
    return if (rotation == 0) bitmap else rotate(bitmap, rotation.toFloat())
}

private fun rotate(source: Bitmap, degrees: Float): Bitmap {
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}

private fun cropCenter(source: Bitmap): Bitmap {
    val left = (source.width * 0.08f).toInt()
    val top = (source.height * 0.08f).toInt()
    val width = source.width - left * 2
    val height = source.height - top * 2
    return Bitmap.createBitmap(source, left, top, width.coerceAtLeast(1), height.coerceAtLeast(1))
}

private fun closeRecognizer(recognizer: com.google.mlkit.vision.text.TextRecognizer) {
    runCatching { recognizer.close() }
        .onFailure { android.util.Log.w("ZERO-Scanner", "On-device OCR recognizer could not close cleanly.", it) }
}
