package com.zero.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zero.assistant.data.HumanoidTtsManager
import com.zero.assistant.data.ModelDownloadManager
import com.zero.assistant.data.ServiceDiagnostic
import com.zero.assistant.data.ServiceDiagnosticAuditor
import com.zero.assistant.data.SpeechModelManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SystemHealthScreen(
    speechModels: SpeechModelManager,
    kokoroModels: ModelDownloadManager,
    humanoidVoices: HumanoidTtsManager,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var report by remember { mutableStateOf<List<ServiceDiagnostic>>(emptyList()) }
    var refreshing by remember { mutableStateOf(false) }
    var repairStatus by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }

    LaunchedEffect(revision) {
        refreshing = true
        report = ServiceDiagnosticAuditor.audit(context, speechModels, kokoroModels, humanoidVoices)
        refreshing = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Service X-Ray Report", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(
            "Cold Start: ${ZeroApplication.coldStartToFirstFrameMs()?.let { "$it ms" } ?: "first frame not recorded"}",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "Checks run locally. Speech health includes silent synthesis and never plays diagnostic audio.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (refreshing && report.isEmpty()) Text("Inspecting local services and model files…")
        report.forEach { diagnostic ->
            ServiceDiagnosticCard(diagnostic)
        }
        repairStatus?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = !refreshing,
                onClick = { revision++ },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Refresh X-Ray Report")
            }
            Button(
                enabled = !refreshing,
                onClick = {
                    repairStatus = null
                    refreshing = true
                    // Repair work is explicit because model recovery may consume storage or network data.
                    scope.launch {
                        try {
                            val actions = withContext(Dispatchers.IO) {
                                val messages = mutableListOf<String>()
                                ServiceDiagnosticAuditor.repairWakeAssets(context)
                                messages += "Wake keyword/token assets checked."
                                val activeId = speechModels.currentActiveModelId()
                                val activeDirectory = speechModels.diagnosticModelDirectory()
                                val sttIssue = report.firstOrNull { it.title == "Offline speech recognition" }
                                    ?.status?.let { it in setOf("MISSING MODEL", "STUCK") } == true
                                if (activeDirectory == null || sttIssue) {
                                    if (activeId == null || speechModels.catalog.model(activeId)?.bundledAsset != null) {
                                        messages += if (speechModels.repairBundledModel()) {
                                            "Bundled offline STT model repair queued."
                                        } else {
                                            "Bundled offline STT repair is already running or unavailable."
                                        }
                                    } else {
                                        messages += if (if (activeDirectory == null) {
                                            speechModels.download(activeId)
                                        } else {
                                            speechModels.redownload(activeId)
                                        }) {
                                            "Offline STT model re-download queued."
                                        } else {
                                            "Offline STT download could not be queued."
                                        }
                                    }
                                }
                                val selectedVoice = context.getSharedPreferences("zero_tts", Context.MODE_PRIVATE)
                                    .getString("voice_id", null)
                                val piperId = humanoidVoices.activeVoiceId.value
                                    ?: selectedVoice?.takeIf { it.startsWith("piper:") }
                                val ttsIssue = report.firstOrNull { it.title == "Offline humanoid TTS" }
                                    ?.status?.let { it in setOf("MISSING MODEL", "STUCK") } == true
                                if (piperId != null &&
                                    (humanoidVoices.modelDirectory(piperId) == null || ttsIssue)
                                ) {
                                    messages += if (if (humanoidVoices.modelDirectory(piperId) == null) {
                                            humanoidVoices.download(piperId)
                                        } else {
                                            humanoidVoices.redownload(piperId)
                                        }
                                    ) {
                                        "Piper voice re-download queued."
                                    } else {
                                        "Piper voice re-download could not be queued."
                                    }
                                } else if (selectedVoice?.startsWith("kokoro:") == true &&
                                    (kokoroModels.modelDirectory() == null || ttsIssue)
                                ) {
                                    messages += if (if (kokoroModels.modelDirectory() == null) {
                                            kokoroModels.download()
                                        } else {
                                            kokoroModels.redownload()
                                        }
                                    ) {
                                        "Kokoro voice re-download queued."
                                    } else {
                                        "Kokoro voice re-download could not be queued."
                                    }
                                }
                                messages.joinToString(" ")
                            }
                            repairStatus = actions
                        } catch (failure: Exception) {
                            repairStatus = "Repair failed: ${failure.message ?: failure.javaClass.simpleName}"
                        } finally {
                            revision++
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Repair / Re-Download Missing Models")
            }
            OutlinedButton(
                enabled = report.isNotEmpty(),
                onClick = {
                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val fullReport = buildString {
                        appendLine("ZERO Service X-Ray")
                        appendLine("Cold Start: ${ZeroApplication.coldStartToFirstFrameMs()?.let { "$it ms" } ?: "not recorded"}")
                        report.forEach {
                            appendLine()
                            appendLine("${it.title}: ${it.status} (${it.initializationMs} ms)")
                            appendLine(it.detail)
                        }
                    }
                    manager.setPrimaryClip(ClipData.newPlainText("ZERO full diagnostic report", fullReport))
                    repairStatus = "Full diagnostic report copied to clipboard."
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Copy Full Diagnostic Report")
            }
        }
        if (refreshing) Text("Refreshing diagnostics…", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ServiceDiagnosticCard(diagnostic: ServiceDiagnostic) {
    val statusColor = when (diagnostic.status) {
        "RUNNING", "READY" -> MaterialTheme.colorScheme.primary
        "PERMISSION NEEDED", "MISSING MODEL", "STUCK" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(diagnostic.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(diagnostic.status, color = statusColor, fontWeight = FontWeight.Bold)
            }
            Text("Check time: ${diagnostic.initializationMs} ms", style = MaterialTheme.typography.labelSmall)
            Text(diagnostic.detail, style = MaterialTheme.typography.bodySmall)
        }
    }
}
