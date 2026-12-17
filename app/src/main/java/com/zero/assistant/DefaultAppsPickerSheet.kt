package com.zero.assistant

import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

internal data class DefaultAppCandidate(
    val packageName: String,
    val label: String,
    val icon: android.graphics.drawable.Drawable,
)

@Composable
internal fun DefaultAppsPickerSheet(
    category: String,
    selectedPackage: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val candidates = remember(category) {
        defaultAppQueryIntents(category).flatMap { intent ->
            queryDefaultAppActivities(context.packageManager, intent)
        }.distinctBy(DefaultAppCandidate::packageName)
            .sortedBy(DefaultAppCandidate::label)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose $category app") },
        text = {
            if (candidates.isEmpty()) {
                Text("No installed apps can handle $category.")
            } else {
                LazyColumn {
                    items(candidates, key = DefaultAppCandidate::packageName) { candidate ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelect(candidate.packageName) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Image(
                                bitmap = candidate.icon.toBitmap(width = 48, height = 48).asImageBitmap(),
                                contentDescription = null,
                                modifier = Modifier.size(36.dp),
                            )
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(candidate.label, style = MaterialTheme.typography.bodyLarge)
                                Text(candidate.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (candidate.packageName == selectedPackage) {
                                Text("Selected", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

private fun queryDefaultAppActivities(
    packageManager: android.content.pm.PackageManager,
    intent: Intent,
): List<DefaultAppCandidate> = runCatching {
    @Suppress("DEPRECATION")
    packageManager.queryIntentActivities(intent, 0).mapNotNull { resolveInfo: ResolveInfo ->
        val activity = resolveInfo.activityInfo ?: return@mapNotNull null
        DefaultAppCandidate(
            packageName = activity.packageName,
            label = resolveInfo.loadLabel(packageManager)?.toString()?.takeIf(String::isNotBlank) ?: activity.packageName,
            icon = resolveInfo.loadIcon(packageManager),
        )
    }
}.getOrElse { emptyList() }

private fun defaultAppQueryIntents(category: String): List<Intent> = when (category) {
    "Music" -> listOf(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
        Intent(Intent.ACTION_VIEW).setType("audio/*"),
    )
    "Photos / Gallery" -> listOf(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY),
        Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),
    )
    "Browser" -> listOf(
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE),
    )
    "Maps" -> listOf(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")))
    "Messages" -> listOf(
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", "", null)),
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
    )
    else -> emptyList()
}
