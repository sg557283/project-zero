package com.zero.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

private data class CommandGuideExample(
    val category: String,
    val english: String,
    val hinglish: String,
    val command: String,
)

private val commandExamples = listOf(
    CommandGuideExample("Device Controls", "Turn the torch on", "Torch chalu karo", "Turn the torch on"),
    CommandGuideExample("Device Controls", "Brightness thoda badhao", "Roshni kam karo", "Brightness thoda badhao"),
    CommandGuideExample("UPI & Camera", "Open the UPI scanner", "QR scan karo", "Open the UPI scanner"),
    CommandGuideExample("UPI & Camera", "Open the camera", "Camera kholo", "Open the camera"),
    CommandGuideExample("Reminders", "Remind me to stretch", "Mujhe yaad dilao", "Remind me to stretch"),
    CommandGuideExample("Online AI Queries", "What is the latest weather in Delhi?", "Delhi ka aaj ka mausam batao", "What is the latest weather in Delhi?"),
    CommandGuideExample("Online AI Queries", "What are today's top news stories?", "Aaj ki taza khabrein batao", "What are today's top news stories?"),
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun CommandGuideBottomSheet(
    onDismiss: () -> Unit,
    onTryNow: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text("Command guide", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Local actions stay on-device. Online questions ask before sending text.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            commandExamples.groupBy { it.category }.forEach { (category, examples) ->
                item(key = "heading:$category") {
                    Text(category, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                items(examples) { example ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(example.english, style = MaterialTheme.typography.bodyMedium)
                            Text(example.hinglish, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onTryNow(example.command) }) { Text("Try now") }
                    }
                }
            }
        }
    }
}