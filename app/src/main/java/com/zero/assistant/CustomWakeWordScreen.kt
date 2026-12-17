package com.zero.assistant

import android.content.Intent
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero.assistant.core.WakePhraseConfiguration
import com.zero.assistant.data.WakeWordEngineType
import com.zero.assistant.data.WakeWordFileImporter
import com.zero.assistant.data.WakeWordModelStore
import com.zero.assistant.data.WakeWordRegistry
import com.zero.assistant.data.WakeWordRepository
import com.zero.assistant.data.WakeWordSettings
import com.zero.assistant.data.UnifiedWakeWordController
import kotlinx.coroutines.launch

@Composable
internal fun CustomWakeWordScreen(
    modifier: Modifier,
    onTestMic: ((String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val repository = remember { WakeWordRepository(context) }
    val modelStore = remember { WakeWordModelStore(context).apply { ensureDirectories() } }
    val importer = remember { WakeWordFileImporter(context) }
    val registry = remember { WakeWordRegistry(context) }
    val registryEntries by registry.entries.collectAsState(initial = emptyList())
    val persistedActiveEngine by registry.activeEngine.collectAsState(initial = WakeWordEngineType.SHERPA_ONNX)
    val scope = rememberCoroutineScope()
    var phraseDraft by remember { mutableStateOf("") }
    var threshold by remember { mutableFloatStateOf(0.35f) }
    var sensitivity by remember { mutableFloatStateOf(WakeWordSettings.sensitivity(context).keywordThreshold) }
    var entries by remember { mutableStateOf(repository.entries()) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var testMessage by remember { mutableStateOf("Ready to test") }
    var selectedEngine by remember { mutableStateOf(WakeWordEngineType.SHERPA_ONNX) }
    val activeEngine = persistedActiveEngine
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else uri.lastPathSegment
            } ?: uri.lastPathSegment ?: "custom_wake_word"
            scope.launch(DispatchersMain) {
                val result = importer.import(uri, displayName, selectedEngine, threshold)
                result.onSuccess { entry ->
                    validationError = null
                    testMessage = "Imported ${entry.displayName}"
                }.onFailure { validationError = it.message ?: "Custom model could not be imported." }
            }
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun refresh() {
        entries = repository.entries()
    }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.foundation.layout.Box(
                    Modifier.padding(end = 10.dp),
                ) { Text("MIC", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                Column(Modifier.weight(1f)) {
                    Text("Live Mic Test", style = MaterialTheme.typography.titleSmall)
                    Text(testMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                TextButton(onClick = {
                    testMessage = "Listening…"
                    onTestMic { transcript ->
                        testMessage = registryEntries.firstOrNull { entry ->
                            entry.enabled && transcript.contains(entry.displayName, ignoreCase = true)
                        }?.let { "Triggered: ${it.displayName}" } ?: "Heard: $transcript"
                    }
                }) { Text("Test") }
            }
        }
        Text("Custom wake words", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WakeWordEngineType.entries.forEach { engine ->
                FilterChip(
                    selected = selectedEngine == engine,
                    onClick = {
                        selectedEngine = engine
                        scope.launch(DispatchersMain) {
                            registry.setActiveEngine(engine)
                            UnifiedWakeWordController(context).reload(engine)
                            context.sendBroadcast(
                                android.content.Intent(WakeWordSettings.ACTION_UNIFIED_WAKE_WORD_CHANGED)
                                    .setPackage(context.packageName)
                                    .putExtra("engine_type", engine.name),
                            )
                        }
                    },
                    label = { Text(when (engine) {
                        WakeWordEngineType.SHERPA_ONNX -> "Sherpa-ONNX"
                        WakeWordEngineType.OPEN_WAKE_WORD -> "OpenWakeWord"
                        WakeWordEngineType.PORCUPINE -> "Porcupine"
                    }) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "Active default: ${when (activeEngine) {
                WakeWordEngineType.SHERPA_ONNX -> "Sherpa-ONNX"
                WakeWordEngineType.OPEN_WAKE_WORD -> "OpenWakeWord"
                WakeWordEngineType.PORCUPINE -> "Porcupine"
            }}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        if (selectedEngine != WakeWordEngineType.SHERPA_ONNX) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (selectedEngine == WakeWordEngineType.OPEN_WAKE_WORD) "OpenWakeWord custom models" else "Porcupine custom models", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (selectedEngine == WakeWordEngineType.OPEN_WAKE_WORD) "Imported ONNX files are registry-managed. Native OpenWakeWord runtime loading is not bundled in this build."
                        else "Imported PPN files are registry-managed. Native Picovoice/Porcupine runtime loading is not bundled in this build.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = {
                        documentPicker.launch(arrayOf("*/*"))
                    }) { Text("Import Custom Model File") }
                    val engineEntries = registryEntries.filter { it.engineType == selectedEngine }
                    if (engineEntries.isEmpty()) {
                        Text("No imported models.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        engineEntries.forEach { entry ->
                            Card(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.displayName, style = MaterialTheme.typography.titleSmall)
                                            Text("${entry.sensitivity}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        androidx.compose.material3.Switch(
                                            checked = entry.enabled,
                                            onCheckedChange = { enabled -> scope.launch(DispatchersMain) { registry.setEnabled(entry.id, enabled) } },
                                        )
                                    }
                                    Slider(
                                        value = entry.sensitivity,
                                        onValueChange = { value -> scope.launch(DispatchersMain) { registry.setSensitivity(entry.id, value) } },
                                        valueRange = 0.05f..0.95f,
                                    )
                                    OutlinedButton(onClick = { scope.launch(DispatchersMain) { registry.remove(entry.id) } }) { Text("Delete") }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selectedEngine == WakeWordEngineType.SHERPA_ONNX) Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = phraseDraft,
                    onValueChange = { phraseDraft = it; validationError = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Wake phrase") },
                    singleLine = true,
                )
                Text("Trigger threshold: ${"%.2f".format(threshold)}", style = MaterialTheme.typography.bodySmall)
                Slider(value = threshold, onValueChange = { threshold = it }, valueRange = 0.05f..0.95f)
                Button(onClick = {
                    scope.launch(DispatchersMain) {
                        repository.addCustomWakeWord(phraseDraft, score = 2.0f, threshold = threshold)
                            .onSuccess { entry ->
                                val current = WakeWordSettings.phrases(context)
                                val updated = WakePhraseConfiguration.add(current, entry.rawPhrase)
                                WakeWordSettings.setPhrases(context, updated)
                                phraseDraft = ""
                                validationError = null
                                refresh()
                            }
                            .onFailure { validationError = it.message ?: "Wake word could not be added." }
                    }
                }, enabled = phraseDraft.trim().length >= 2) { Text("Add wake word") }
                validationError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Engine sensitivity", style = MaterialTheme.typography.titleSmall)
                Text("${"%.2f".format(sensitivity)}", style = MaterialTheme.typography.bodySmall)
                Slider(
                    value = sensitivity,
                    onValueChange = { sensitivity = it },
                    onValueChangeFinished = {
                        WakeWordSettings.setSensitivity(
                            context,
                            when {
                                sensitivity < 0.275f -> WakeWordSettings.Sensitivity.High
                                sensitivity < 0.40f -> WakeWordSettings.Sensitivity.Normal
                                else -> WakeWordSettings.Sensitivity.Low
                            },
                        )
                    },
                    valueRange = 0.20f..0.45f,
                )
                Button(onClick = {
                    testMessage = "Listening…"
                    onTestMic { transcript ->
                        testMessage = entries.firstOrNull { entry ->
                            transcript.contains(entry.rawPhrase, ignoreCase = true)
                        }?.let { "Triggered: ${it.rawPhrase}" } ?: "Heard: $transcript"
                    }
                }) { Text("Test now") }
                Text(testMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }

        LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(entries, key = { it.tag }) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(entry.rawPhrase, style = MaterialTheme.typography.titleSmall)
                            Text("${"%.2f".format(entry.score)} boost · ${"%.2f".format(entry.threshold)} threshold", style = MaterialTheme.typography.bodySmall)
                            Text("${entry.tokens} @${entry.tag}", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        if (entry.custom) {
                            OutlinedButton(onClick = {
                                scope.launch(DispatchersMain) {
                                    repository.removeWakeWord(entry.tag)
                                        .onSuccess { removed ->
                                            if (removed) {
                                                val updated = WakeWordSettings.phrases(context).filterNot { phrase ->
                                                    phrase.phrase.replace(Regex("\\s+"), " ").equals(entry.rawPhrase, ignoreCase = true)
                                                }
                                                WakeWordSettings.setPhrases(context, updated)
                                                refresh()
                                            }
                                        }
                                }
                            }) { Text("Delete") }
                        } else {
                            Text("Default", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

private val DispatchersMain = kotlinx.coroutines.Dispatchers.Main
