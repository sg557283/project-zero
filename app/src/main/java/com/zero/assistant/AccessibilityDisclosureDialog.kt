package com.zero.assistant

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.content.Context
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun AccessibilityDisclosureDialog(
    accessibilityEnabled: Boolean,
    onAccept: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val installedFromPlay = remember(context) { isInstalledFromGooglePlay(context) }
    val showRestrictedSettingsHelp =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !installedFromPlay && !accessibilityEnabled

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enable ZERO Accessibility?") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "ZERO uses separate accessibility services for the optional volume shortcut and explicit screen actions. Screen text is read only when you request it, processed on-device, and not saved. ZERO automatically pauses screen reading in Play Store, payment, bank, UPI, and wallet apps.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (showRestrictedSettingsHelp) {
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Allow restricted settings", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Because ZERO was installed outside Google Play, Android may block Accessibility until you allow restricted settings. Open App Info, tap the menu and choose “Allow restricted settings” (Android 13+), then return here and enable ZERO in Accessibility.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Button(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}"),
                                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    } catch (failure: ActivityNotFoundException) {
                                        Toast.makeText(
                                            context,
                                            "Open Android Settings and find ZERO-Assist under Apps.",
                                            Toast.LENGTH_LONG,
                                        ).show()
                                    }
                                },
                            ) {
                                Text("Open App Info to Allow Restricted Settings")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onAccept) { Text("Accept & Continue") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Not Now") }
        },
    )
}

internal fun isAnyZeroAccessibilityServiceEnabled(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
    return manager.getEnabledAccessibilityServiceList(
        android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
    ).any { it.resolveInfo.serviceInfo.packageName == context.packageName }
}

private fun isInstalledFromGooglePlay(context: Context): Boolean {
    val installerPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        try {
            context.packageManager.getInstallSourceInfo(context.packageName).installingPackageName
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }
    } else {
        @Suppress("DEPRECATION")
        context.packageManager.getInstallerPackageName(context.packageName)
    }
    return installerPackage == "com.android.vending"
}