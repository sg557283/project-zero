package com.zero.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.zero.assistant.ui.ZeroTheme
import com.zero.assistant.ui.ZeroThemeMode

class CrashReportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("zero_crash_report", Context.MODE_PRIVATE)
        val trace = preferences.getString(CrashReporter.KEY_TRACE, "").orEmpty()
        val threadName = preferences.getString(CrashReporter.KEY_THREAD, "unknown").orEmpty()
        val exception = preferences.getString(CrashReporter.KEY_EXCEPTION, "Unknown exception").orEmpty()
        val message = preferences.getString(CrashReporter.KEY_MESSAGE, "").orEmpty()
        val fullLog = if (trace.isBlank()) {
            "No crash log has been recorded in this process."
        } else {
            "FATAL EXCEPTION: $threadName\n$exception${message.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()}\n$trace"
        }
        setContent {
            ZeroTheme(ZeroThemeMode.System) {
                CrashReportContent(
                    fullLog = fullLog,
                    onRestart = {
                        startActivity(
                            Intent(this, MainActivity::class.java).addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
                            ),
                        )
                        finish()
                    },
                )
            }
        }
    }
}

@Composable
private fun CrashReportContent(fullLog: String, onRestart: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("ZERO-Assist stopped unexpectedly", style = MaterialTheme.typography.titleLarge)
        Text(
            "Copy this complete crash log before restarting ZERO.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                modifier = Modifier.weight(1f),
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("ZERO crash log", fullLog))
                },
            ) { Text("Copy Full Crash Log") }
            OutlinedButton(modifier = Modifier.weight(1f), onClick = onRestart) {
                Text("Restart App")
            }
        }
        SelectionContainer {
            Text(
                fullLog,
                modifier = Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
