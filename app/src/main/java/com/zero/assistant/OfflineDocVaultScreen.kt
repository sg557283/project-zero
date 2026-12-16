package com.zero.assistant

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero.assistant.data.OfflineDocVaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun OfflineDocVaultScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repository = remember(context) { OfflineDocVaultRepository(context) }
    val scope = rememberCoroutineScope()
    val documents = remember { mutableStateListOf<OfflineDocVaultRepository.ImportedDocument>() }
    var title by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    var question by remember { mutableStateOf("") }
    var answer by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                error = null
                try {
                    runCatching {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }.onFailure { error = "Document access could not be retained: ${it.message ?: "permission error"}" }
                    val imported = repository.importDocument(uri)
                    documents.removeAll { it.name == imported.name }
                    documents.add(0, imported)
                    answer = "Imported ${imported.name} locally (${imported.chunkCount} searchable text chunks)."
                } catch (failure: Exception) {
                    error = failure.message ?: "The document could not be imported."
                } finally {
                    busy = false
                }
            }
        }
    }

    LaunchedEffect(repository) {
        documents.addAll(repository.documents())
    }

    Column(modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Personal Offline Memory", style = MaterialTheme.typography.titleMedium)
        Text(
            "Import PDFs, plain text, or Markdown. PDF pages are OCR-processed on-device; imported text and search stay in ZERO's local database.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(
            onClick = { documentPicker.launch(arrayOf("application/pdf", "text/plain", "text/markdown")) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Import PDF or text document") }
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Note title") },
            singleLine = true,
        )
        OutlinedTextField(
            value = noteText,
            onValueChange = { noteText = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Add a personal offline note") },
            minLines = 2,
        )
        Button(
            onClick = {
                scope.launch {
                    busy = true
                    error = null
                    try {
                        val saved = withContext(Dispatchers.IO) { repository.saveNote(title, noteText) }
                        documents.removeAll { it.name == saved.name }
                        documents.add(0, saved)
                        answer = "Saved ${saved.name} locally."
                        title = ""
                        noteText = ""
                    } catch (failure: Exception) {
                        error = failure.message ?: "The note could not be saved."
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && noteText.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save to Personal Offline Memory") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = question,
                onValueChange = { question = it },
                modifier = Modifier.weight(1f),
                label = { Text("Ask about saved documents") },
                singleLine = true,
            )
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        try {
                            answer = repository.answer(question)
                        } catch (failure: Exception) {
                            error = failure.message ?: "Local document search failed."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && question.isNotBlank(),
            ) { Text("Ask") }
        }
        if (busy) CircularProgressIndicator()
        answer?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (documents.isNotEmpty()) {
            Text("Saved locally", style = MaterialTheme.typography.titleSmall)
            documents.forEach { document ->
                Text(
                    "${document.name} · ${document.chunkCount} chunks",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
