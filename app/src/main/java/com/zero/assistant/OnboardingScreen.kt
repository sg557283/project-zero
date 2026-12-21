package com.zero.assistant

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zero.assistant.core.AssistantAction
import com.zero.assistant.core.AssistantTrigger
import com.zero.assistant.core.OfflineTtsVoice
import com.zero.assistant.data.AssistantActionSettings
import com.zero.assistant.data.BackgroundGuardManager
import com.zero.assistant.data.HardwareActivationSettings
import com.zero.assistant.data.WakeWordSettings

@Composable
internal fun OnboardingScreen(
    voices: List<OfflineTtsVoice>,
    selectedVoiceId: String?,
    onSelectVoice: (String) -> Boolean,
    onPreviewVoice: (String) -> Unit,
    onComplete: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var step by remember { mutableStateOf(0) }
    var backTapsEnabled by remember { mutableStateOf(AssistantActionSettings.backTapsEnabled(context)) }
    var shakeEnabled by remember { mutableStateOf(HardwareActivationSettings.doubleShakeEnabled(context)) }
    var volumeEnabled by remember { mutableStateOf(HardwareActivationSettings.volumePairEnabled(context)) }
    var wakeEngine by remember { mutableStateOf(WakeWordSettings.engine(context)) }
    var permissionRevision by remember { mutableStateOf(0) }
    var permissionNotice by remember { mutableStateOf<String?>(null) }
    var showAccessibilityDisclosure by remember { mutableStateOf(false) }
    var backTapCameraNotice by remember { mutableStateOf(false) }
    val backgroundGuard = remember { BackgroundGuardManager(context) }
    val microphoneGranted = remember(permissionRevision) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val contactsGranted = remember(permissionRevision) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
    }
    val notificationsGranted = remember(permissionRevision) {
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val cameraGranted = remember(permissionRevision) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val overlayGranted = remember(permissionRevision) { Settings.canDrawOverlays(context) }
    val accessibilityGranted = remember(permissionRevision) { isAccessibilityEnabled(context) }
    val writeSettingsGranted = remember(permissionRevision) { Settings.System.canWrite(context) }
    val batteryExempt = remember(permissionRevision) { backgroundGuard.status().batteryOptimizationExempt }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionRevision++
        permissionNotice = if (granted) "Permission enabled." else "Permission was not granted. You can enable it later in Android Settings."
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionRevision++
        permissionNotice = if (granted) "Contacts permission enabled." else "Contacts permission was not granted. Contact-based calls and WhatsApp drafts remain unavailable."
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionRevision++
        permissionNotice = if (granted) "Camera permission enabled." else "Camera permission was not granted. Gesture triggers remain inactive."
        if (granted && backTapCameraNotice) {
            AssistantActionSettings.syncGestureService(context)
                .onFailure { permissionNotice = it.message ?: "Gesture service could not start." }
        }
        backTapCameraNotice = false
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) permissionRevision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun openSystemSettings(intent: Intent) {
        runCatching {
            if (intent.resolveActivity(context.packageManager) == null) {
                permissionNotice = "Android does not provide that settings screen on this device."
            } else context.startActivity(intent)
        }.onFailure { permissionNotice = it.message ?: "Android Settings could not be opened." }
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "ZERO setup",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(8.dp))
            androidx.compose.foundation.layout.Box(
                Modifier.size(12.dp)
                    .shadow(12.dp, CircleShape, spotColor = Color(0xFF8B5CF6))
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF2DD4BF), Color(0xFF8B5CF6))),
                        CircleShape,
                    ),
            )
            Text(
                "ZERO",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Black,
                letterSpacing = 1.sp,
            )
        }
        Text("Version 17.07.2007", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        Text("Made By Love ❤️ @Shree", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
        LinearProgressIndicator(
            progress = { (step + 1) / SETUP_STEP_COUNT.toFloat() },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Step ${step + 1} of $SETUP_STEP_COUNT", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (step) {
                0 -> item {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Your assistant, on your device", style = MaterialTheme.typography.headlineSmall)
                            Text("Wake-word detection, speech recognition, and supported local commands run on this device. ZERO does not upload microphone recordings.")
                            Text("Online AI is optional. If enabled, only a text question you confirm is sent to the provider you configured.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                1 -> {
                    item { Text("Offline voice", style = MaterialTheme.typography.titleMedium) }
                    if (voices.isEmpty()) {
                        item {
                            Text("No offline Sherpa TTS voices are installed yet. Download a voice from Voice Library before enabling background wake listening.")
                        }
                    } else {
                        items(voices, key = { "voice:${it.id}" }) { voice ->
                            Card {
                                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = selectedVoiceId == voice.id, onClick = { onSelectVoice(voice.id) })
                                    Column(Modifier.weight(1f)) {
                                        Text(voice.displayName, style = MaterialTheme.typography.titleSmall)
                                        Text("${voice.languageLabel} · offline", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    TextButton(onClick = { onPreviewVoice(voice.id) }) { Text("Preview") }
                                }
                            }
                        }
                    }
                    item {
                        Text("Voice models depend on what is installed on this device. This build does not bundle separate Indian male/female voice packs.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item { Text("Wake-word engine", style = MaterialTheme.typography.titleMedium) }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WakeWordSettings.Engine.entries.forEach { engine ->
                                FilterChip(
                                    selected = wakeEngine == engine,
                                    onClick = {
                                        wakeEngine = engine
                                        WakeWordSettings.setEngine(context, engine)
                                    },
                                    label = {
                                        Text(
                                            when (engine) {
                                                WakeWordSettings.Engine.SherpaOnnx -> "Sherpa-ONNX"
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        Text("Locked to the bundled Sherpa-ONNX 3.3M keyword model.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                2 -> {
                    item {
                        Text(
                            "Choose your quick triggers",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    item {
                        SetupSwitch("Back-tap sequence", "2 taps: scanner · 3 taps: camera · 4 taps: torch", backTapsEnabled) { enabled ->
                            backTapsEnabled = enabled
                            AssistantActionSettings.setBackTapsEnabled(context, enabled)
                            if (enabled && !cameraGranted) {
                                backTapCameraNotice = true
                                permissionNotice = "Camera permission is needed by Android's foreground gesture service. You can grant it in the next step."
                            } else {
                                AssistantActionSettings.syncGestureService(context)
                                    .onFailure { permissionNotice = it.message ?: "Gesture service could not start." }
                            }
                        }
                    }
                    item {
                        TriggerActionSelector(AssistantTrigger.BACK_TAP_2, backTapsEnabled)
                        TriggerActionSelector(AssistantTrigger.BACK_TAP_3, backTapsEnabled)
                        TriggerActionSelector(AssistantTrigger.BACK_TAP_4, backTapsEnabled)
                    }
                    item {
                        SetupSwitch("Shake trigger", "Optional accelerometer gesture; camera permission is required for its foreground service.", shakeEnabled) { enabled ->
                            shakeEnabled = enabled
                            HardwareActivationSettings.setDoubleShakeEnabled(context, enabled)
                            if (enabled && !cameraGranted) {
                                backTapCameraNotice = true
                                permissionNotice = "Camera permission is needed by Android's foreground gesture service. You can grant it in the next step."
                            } else {
                                AssistantActionSettings.syncGestureService(context)
                                    .onFailure { permissionNotice = it.message ?: "Gesture service could not start." }
                            }
                        }
                    }
                    item {
                        SetupSwitch("Volume-key shortcut", "Volume Up + Volume Down is handled by ZERO Volume Shortcut; it does not read screen content.", volumeEnabled) { enabled ->
                            volumeEnabled = enabled
                            HardwareActivationSettings.setVolumePairEnabled(context, enabled)
                            if (enabled) showAccessibilityDisclosure = true
                        }
                    }
                }
                else -> {
                    item { Text("Permissions", style = MaterialTheme.typography.titleMedium) }
                    item {
                        PermissionSetupRow(
                            title = "Microphone",
                            description = "Needed for voice input and wake listening. Audio is processed on-device.",
                            granted = microphoneGranted,
                            actionLabel = "Allow",
                            required = true,
                            onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        )
                    }
                    item {
                        PermissionSetupRow(
                            title = "Notifications",
                            description = "Needed for persistent listening controls and reminders.",
                            granted = notificationsGranted,
                            actionLabel = if (Build.VERSION.SDK_INT < 33) "Not required" else "Allow",
                            required = true,
                            onClick = { if (Build.VERSION.SDK_INT >= 33) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                        )
                    }
                    item { Text("Optional features", style = MaterialTheme.typography.titleMedium) }
                    item {
                        PermissionSetupRow(
                            title = "Contacts for calls and WhatsApp",
                            description = "Used only when you ask ZERO to find a person in your contacts.",
                            granted = contactsGranted,
                            actionLabel = "Allow",
                            onClick = { contactsPermissionLauncher.launch(Manifest.permission.READ_CONTACTS) },
                        )
                    }
                    item {
                        PermissionSetupRow(
                            title = "Camera for gestures and torch",
                            description = "Only needed for camera/torch actions and the foreground gesture sensor service.",
                            granted = cameraGranted,
                            actionLabel = "Allow",
                            onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        )
                    }
                    item {
                        PermissionSetupRow(
                            title = "Floating overlay",
                            description = "Show ZERO's status pill over other apps. The accessibility overlay remains available when this is off.",
                            granted = overlayGranted,
                            actionLabel = "Open settings",
                            onClick = { openSystemSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) },
                        )
                    }
                    item {
                        PermissionSetupRow(
                            title = "Screen actions and reading",
                            description = "Optional user-requested screen actions and reading. Reading pauses in Play Store, payment, bank, UPI, and wallet apps.",
                            granted = accessibilityGranted,
                            actionLabel = "Review disclosure",
                            onClick = { showAccessibilityDisclosure = true },
                        )
                    }
                    item {
                        PermissionSetupRow(
                            title = "Modify system settings",
                            description = "Optional system brightness adjustment.",
                            granted = writeSettingsGranted,
                            actionLabel = "Open settings",
                            onClick = { openSystemSettings(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))) },
                        )
                    }
                    item {
                        PermissionSetupRow(
                            title = "Battery exemption",
                            description = "Optional. May reduce background delays; OEM autostart controls may still apply.",
                            granted = batteryExempt,
                            actionLabel = "Review",
                            onClick = { openSystemSettings(backgroundGuard.batteryOptimizationIntent()) },
                        )
                    }
                }
            }
            if (permissionNotice != null) {
                item { Text(permissionNotice.orEmpty(), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { step = (step - 1).coerceAtLeast(0) }, enabled = step > 0) { Text("Back") }
            if (step < SETUP_STEP_COUNT - 1) {
                Button(onClick = { step++ }) { Text("Continue") }
            } else {
                Button(onClick = onComplete) { Text("Finish setup") }
            }
        }
    }

    if (showAccessibilityDisclosure) {
        AccessibilityDisclosureDialog(
            accessibilityEnabled = isAnyZeroAccessibilityServiceEnabled(context),
            onAccept = {
                showAccessibilityDisclosure = false
                openSystemSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            onDismiss = { showAccessibilityDisclosure = false },
        )
    }
}

@Composable
private fun SetupSwitch(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun TriggerActionSelector(trigger: AssistantTrigger, enabled: Boolean) {
    val context = LocalContext.current
    var selected by remember(trigger) { mutableStateOf(AssistantActionSettings.actionFor(context, trigger)) }
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            trigger.label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        TextButton(onClick = { expanded = true }, enabled = enabled) { Text(selected.label) }
        androidx.compose.material3.DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AssistantAction.entries.forEach { action ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        selected = action
                        AssistantActionSettings.setAction(context, trigger, action)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionSetupRow(
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onClick: () -> Unit,
    required: Boolean = false,
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(
                    when { granted -> "Ready"; required -> "Required"; else -> "Optional" },
                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onClick, enabled = !granted && actionLabel != "Not required") { Text(actionLabel) }
        }
    }
}

private fun isAccessibilityEnabled(context: Context): Boolean {
    val manager = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) ?: return false
    return manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { service ->
            service.resolveInfo.serviceInfo.packageName == context.packageName &&
                    service.resolveInfo.serviceInfo.name == "com.zero.assistant.data.ZeroAccessibilityService"
        }
}

private const val SETUP_STEP_COUNT = 4
