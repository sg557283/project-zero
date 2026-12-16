package com.zero.assistant

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zero.assistant.data.GeminiRouterRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun GeminiImageQueryCard(repository: GeminiRouterRepository) {
    val scope = rememberCoroutineScope()
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var question by remember { mutableStateOf("") }
    var response by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            imageUri = uri
            response = null
            error = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Ask Gemini about an image", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
        Text(
            "The selected image and question are sent over HTTPS only after you tap Analyze image.",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
        )
        Button(
            onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (imageUri == null) "Choose image" else "Change image")
        }
        OutlinedTextField(
            value = question,
            onValueChange = { question = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Summarize, translate, or ask a question") },
        )
        Button(
            onClick = {
                val selected = imageUri ?: return@Button
                loading = true
                response = null
                error = null
                scope.launch {
                    try {
                        response = repository.answerWithImage(question, selected)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        error = failure.message ?: "Gemini could not analyze the image."
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !loading && imageUri != null && question.isNotBlank() &&
                repository.isEnabled(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (loading) "Analyzing…" else "Analyze image")
        }
        response?.let { Text(it) }
        error?.let { Text(it, color = androidx.compose.material3.MaterialTheme.colorScheme.error) }
    }
}
