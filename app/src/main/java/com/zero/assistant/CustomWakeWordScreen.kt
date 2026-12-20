package com.zero.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.zero.assistant.core.WakePhraseConfiguration
import com.zero.assistant.data.WakeWordSettings

@Composable
internal fun CustomWakeWordScreen(
    modifier: Modifier,
    onTestMic: ((String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    var selectedEngine by remember { mutableStateOf(WakeWordSettings.engine(context)) }
    var sensitivity by remember {
        mutableFloatStateOf(WakeWordSettings.sensitivity(context).keywordThreshold)
    }
    var phrases by remember { mutableStateOf(WakeWordSettings.phrases(context)) }
    var phraseDraft by remember { mutableStateOf("") }
    var testMessage by remember { mutableStateOf("Ready to test") }

    Column(
        modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Wake-word engine", style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WakeWordSettings.Engine.entries.forEach { engine ->
                FilterChip(
                    selected = selectedEngine == engine,
                    onClick = {
                        selectedEngine = engine
                        WakeWordSettings.setEngine(context, engine)
                    },
                    label = {
                        Text(
                            "Sherpa-ONNX",
                        )
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            when (selectedEngine) {
                WakeWordSettings.Engine.SherpaOnnx ->
                    "Sherpa uses the locked 3.3M zipformer keyword model and bundled non-empty files."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Engine sensitivity", style = MaterialTheme.typography.titleSmall)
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
                Text("${"%.2f".format(sensitivity)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = phraseDraft,
                    onValueChange = { phraseDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Wake phrase") },
                    singleLine = true,
                )
                Button(
                    onClick = {
                        phrases = WakePhraseConfiguration.add(phrases, phraseDraft)
                        WakeWordSettings.setPhrases(context, phrases)
                        phraseDraft = ""
                    },
                    enabled = phraseDraft.trim().length >= 2,
                ) { Text("Add wake phrase") }
                phrases.forEach { phrase ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(phrase.phrase, modifier = Modifier.weight(1f))
                        if (!phrase.isDefault) {
                            OutlinedButton(onClick = {
                                phrases = phrases.filterNot { it.id == phrase.id }
                                WakeWordSettings.setPhrases(context, phrases)
                            }) { Text("Delete") }
                        }
                    }
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    testMessage = "Listening…"
                    onTestMic { transcript -> testMessage = "Heard: $transcript" }
                }) { Text("Test microphone") }
                Text(testMessage, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
