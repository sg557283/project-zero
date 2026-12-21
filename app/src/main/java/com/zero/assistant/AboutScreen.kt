package com.zero.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.zero.assistant.data.AssistantDiagnostics
import com.zero.assistant.data.BackgroundGuardManager
import com.zero.assistant.wakeword.WakeWordSettings

@Composable
internal fun AboutScreen(
    modifier: Modifier,
    appVersion: String,
    activeModelId: String?,
    onOpenPrivacyPolicy: () -> Unit,
) {
    val context = LocalContext.current
    val backgroundGuard = BackgroundGuardManager(context)
    AssistantDiagnostics.initialize(context)
    val metrics by AssistantDiagnostics.metrics.collectAsState()
    val report = diagnosticReport(context, appVersion, activeModelId, metrics, backgroundGuard)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("About ZERO-Assist", style = MaterialTheme.typography.titleLarge)
        Text("Version $appVersion · on-device assistant", style = MaterialTheme.typography.bodyMedium)
        Text("Open-source components", style = MaterialTheme.typography.titleMedium)
        Text("Sherpa-ONNX: Apache License 2.0. Used for offline speech and keyword processing.")
        Text("Kokoro: optional downloadable voice model; see the Voice Library for its model license and source.")
        Text("Piper voices are not bundled in this build.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedButton(onClick = onOpenPrivacyPolicy, modifier = Modifier.fillMaxWidth()) {
            Text("Read Privacy Policy")
        }
        Button(
            onClick = {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "ZERO-Assist diagnostic report")
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                context.startActivity(Intent.createChooser(share, "Export diagnostic report"))
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Export Diagnostic Report") }
        Text(
            "The report excludes commands, transcripts, notes, API keys, and personal files.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun PrivacyPolicyScreen(modifier: Modifier) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Privacy Policy", style = MaterialTheme.typography.titleLarge)
        Text("Last updated: December 2026", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("On-device processing", style = MaterialTheme.typography.titleMedium)
        Text("Wake-word detection, speech recognition, and supported device commands run locally. ZERO does not upload microphone recordings. Audio is used while you actively use voice input or enable background wake listening and is not retained as a recording.")
        Text("Optional online questions", style = MaterialTheme.typography.titleMedium)
        Text("If you enable an online provider and confirm a question, ZERO sends the text of that question to the provider you configured. Microphone audio, local history, notes, and reminders are not included. The provider handles submitted text under its own privacy terms.")
        Text("Accessibility", style = MaterialTheme.typography.titleMedium)
        Text("If enabled, ZERO uses Android Accessibility only for explicit screen commands. Visible labels or text can be read locally when you request tapping, reading, or summarizing. ZERO does not save or transmit screen content. Text-entry actions require confirmation in messaging apps and are not sent.")
        Text("Local data and diagnostics", style = MaterialTheme.typography.titleMedium)
        Text("History, notes, reminders, preferences, and downloaded models remain in app storage. The optional diagnostic report includes app/device status and performance timings, not command content, transcripts, or credentials. Uninstalling ZERO removes its private app data.")
        Text("Permissions", style = MaterialTheme.typography.titleMedium)
        Text("Microphone, notifications, camera, contacts, overlay, accessibility, and system-settings permissions are requested only for related features. You can revoke them at any time in Android Settings.")
    }
}

private fun diagnosticReport(
    context: Context,
    appVersion: String,
    activeModelId: String?,
    metrics: com.zero.assistant.data.AssistantDiagnosticMetrics,
    backgroundGuard: BackgroundGuardManager,
): String = buildString {
    appendLine("ZERO-Assist diagnostic report")
    appendLine("App version: $appVersion")
    appendLine("Android API: ${Build.VERSION.SDK_INT}")
    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
    appendLine("Active speech model: ${activeModelId ?: "none"}")
    appendLine("Wake listening enabled: ${WakeWordSettings.enabled(context)}")
    appendLine("Wake service active: ${WakeWordSettings.active(context)}")
    appendLine("Smart pocket / face-down saver enabled: ${backgroundGuard.smartPocketSleepEnabled()}")
    appendLine("Wake-word power state: ${metrics.wakeWordSleepState}${metrics.wakeWordSleepReason?.let { " ($it)" } ?: ""}")
    appendLine("Microphone permission: ${granted(context, Manifest.permission.RECORD_AUDIO)}")
    appendLine("Notifications permission: ${Build.VERSION.SDK_INT < 33 || granted(context, Manifest.permission.POST_NOTIFICATIONS)}")
    appendLine("Battery optimization exempt: ${backgroundGuard.status().batteryOptimizationExempt}")
    appendLine("Wake decode latency: ${metrics.wakeWordTriggerLatencyMs?.let { "$it ms" } ?: "unavailable"}")
    appendLine("STT latency: ${metrics.sttTranscriptionMs?.let { "$it ms" } ?: "unavailable"}")
    appendLine("Intent route: ${metrics.intentRoute} (${metrics.intentRoutingMs?.let { "$it ms" } ?: "unavailable"})")
    appendLine("TTS first audio: ${metrics.ttsFirstAudioByteMs?.let { "$it ms" } ?: "unavailable"}")
    appendLine("Command history, screen text, transcripts, credentials, and personal files are excluded.")
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED