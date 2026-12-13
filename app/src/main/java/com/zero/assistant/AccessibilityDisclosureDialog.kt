package com.zero.assistant

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
internal fun AccessibilityDisclosureDialog(
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enable ZERO Accessibility?") },
        text = {
            Text(
                "Android gives ZERO access to the active window and accessibility key events. When you explicitly ask, ZERO may inspect visible labels and scrollable controls to tap or scroll, and may read visible text aloud for Read Screen or Summarize Screen. Text is processed on-device and is not saved or sent to ZERO's servers.\n\n" +
                    "Typing into a field is only performed after your command; messaging-app text requires a separate confirmation and is never sent by ZERO. Do not use screen-reading commands on information you do not want spoken aloud.",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = onAccept) { Text("Accept & Continue") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Not Now") }
        },
    )
}