package com.zero.assistant

import android.content.Context
import android.content.Intent
import android.Manifest
import android.os.Build
import android.provider.Settings
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zero.assistant.core.ShakeSensitivity
import com.zero.assistant.core.SpeechLanguage
import com.zero.assistant.core.SpeechOutputStatus
import com.zero.assistant.ui.ZeroGlassCard
import com.zero.assistant.ui.ZeroHairlineDivider
import com.zero.assistant.ui.ZeroSettingTile
import com.zero.assistant.data.ApiKeyManager
import com.zero.assistant.data.HardwareActivationSettings
import com.zero.assistant.data.BackgroundGuardManager
import com.zero.assistant.data.AssistantActionSettings
import com.zero.assistant.wakeword.WakeWordDiagnostics
import com.zero.assistant.wakeword.WakePhrase
import com.zero.assistant.wakeword.WakePhraseConfiguration
import com.zero.assistant.wakeword.WakeWordSettings
import com.zero.assistant.wakeword.WakeWordModelRepository
import com.zero.assistant.wakeword.ZeroWakeWordService
import com.zero.assistant.wakeword.OwnerVoiceEnrollment
import com.zero.assistant.wakeword.RedModeConfig
import com.zero.assistant.data.VipFilterConfig
import com.zero.assistant.data.VipFilterRepository
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal enum class SettingsSection {
    Hub,
    VoiceAudio,
    WakePhrases,
    ToolsVault,
    HardwareEdge,
    FloatingBot,
    NotificationHub,
    Appearance,
    LockscreenIntegration,
    DefaultApps,
    Autostart,
    OnlineSystem,
    OfflineFeatures,
}

@Composable
internal fun UniversalApiSettings(apiKeyManager: ApiKeyManager) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember(context) { com.zero.assistant.network.UniversalAiClient(context) }
    var enabled by remember { mutableStateOf(apiKeyManager.isEnabled()) }
    var entries by remember { mutableStateOf(apiKeyManager.entries()) }
    var keyDraft by remember { mutableStateOf("") }
    var providerChoice by remember { mutableStateOf<ApiKeyManager.Provider?>(null) }
    var customUrl by remember { mutableStateOf("") }
    var customModel by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    Text("Universal API key pool", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
    Text(
        "Paste keys for Gemini, Groq, OpenRouter, OpenAI, DeepSeek, or a custom OpenAI-compatible URL. ZERO rotates keys after 401, 402, or 429 responses.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
    SettingsToggle(
        "Enable Universal API routing",
        "Confirmed text questions are sent to the first enabled key; failed keys are skipped automatically.",
        enabled,
        onCheckedChange = {
            enabled = it
            apiKeyManager.setEnabled(it)
        },
    )
    OutlinedTextField(
        value = keyDraft,
        onValueChange = { keyDraft = it },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Paste API key") },
        visualTransformation = PasswordVisualTransformation(),
        shape = RoundedCornerShape(18.dp),
        singleLine = true,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = providerChoice == ApiKeyManager.Provider.DEEPSEEK,
            onClick = {
                providerChoice = if (providerChoice == ApiKeyManager.Provider.DEEPSEEK) null
                else ApiKeyManager.Provider.DEEPSEEK
            },
            label = { Text("DeepSeek") },
        )
        FilterChip(
            selected = providerChoice == ApiKeyManager.Provider.CUSTOM,
            onClick = {
                providerChoice = if (providerChoice == ApiKeyManager.Provider.CUSTOM) null
                else ApiKeyManager.Provider.CUSTOM
            },
            label = { Text("Custom URL") },
        )
    }
    if (providerChoice == ApiKeyManager.Provider.CUSTOM) {
        OutlinedTextField(
            value = customUrl,
            onValueChange = { customUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("HTTPS base URL") },
            singleLine = true,
        )
        OutlinedTextField(
            value = customModel,
            onValueChange = { customModel = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Model identifier") },
            singleLine = true,
        )
    }
    Button(
        onClick = {
            apiKeyManager.addKey(
                keyDraft,
                overrideProvider = providerChoice,
                customBaseUrl = customUrl,
                customModel = customModel,
            ).onSuccess {
                keyDraft = ""
                entries = apiKeyManager.entries()
                message = "API key saved on this device."
            }.onFailure {
                message = it.message ?: "API key could not be saved."
            }
        },
        enabled = keyDraft.isNotBlank(),
    ) { Text("Paste & Add") }
    entries.forEach { entry ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${entry.provider.label} · ${entry.id}", style = MaterialTheme.typography.bodySmall)
                Text(entry.model, style = MaterialTheme.typography.labelSmall)
            }
            Switch(
                checked = entry.enabled,
                onCheckedChange = {
                    apiKeyManager.setKeyEnabled(entry.id, it)
                    entries = apiKeyManager.entries()
                },
            )
            TextButton(onClick = {
                scope.launch {
                    message = "Testing ${entry.provider.label}…"
                    client.testApiKey(entry.id)
                        .onSuccess { message = "${entry.provider.label} key is valid." }
                        .onFailure { message = it.message ?: "Key test failed." }
                }
            }) { Text("Test") }
            TextButton(onClick = {
                apiKeyManager.removeKey(entry.id)
                entries = apiKeyManager.entries()
            }) { Text("Remove") }
        }
    }
    message?.let {
        Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun CapsuleSettingsScreen(
    modifier: Modifier,
    section: SettingsSection,
    onSection: (SettingsSection) -> Unit,
    speechOutput: Boolean,
    onSpeechOutput: (Boolean) -> Unit,
    thinkingCuesEnabled: Boolean,
    onThinkingCues: (Boolean) -> Unit,
    speechLanguageTag: String,
    onSpeechLanguage: (String) -> Unit,
    speechOutputStatus: SpeechOutputStatus,
    onTestSpeech: (SpeechLanguage) -> Unit,
    onStopSpeech: () -> Unit,
    wakeWordEnabled: Boolean,
    wakeWordActive: Boolean,
    wakeWordError: String?,
    wakeWordPhrases: List<WakePhrase>,
    wakeWordLastDetection: Long,
    microphonePermissionGranted: Boolean,
    onWakeWordPhrasesChanged: (List<WakePhrase>) -> Unit,
    onWakeWordEnabled: (Boolean) -> Unit,
    reducedMotion: Boolean,
    onReducedMotion: (Boolean) -> Unit,
    themeMode: com.zero.assistant.ui.ZeroThemeMode,
    onThemeMode: (com.zero.assistant.ui.ZeroThemeMode) -> Unit,
    apiKeyManager: ApiKeyManager,
    onNavigate: (Page) -> Unit,
    onRequestShakeCameraPermission: () -> Unit,
    vaultVisible: Boolean,
    onVaultVisible: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val backgroundGuard = remember(context) { BackgroundGuardManager(context) }
    val settingsScope = rememberCoroutineScope()
    val defaultAppsRepository = remember(context) { com.zero.assistant.data.DefaultAppsRepository(context) }
    val selectedDefaultApps by defaultAppsRepository.selectedPackages.collectAsState(initial = emptyMap())
    var defaultAppsPicker by remember { mutableStateOf<String?>(null) }
    val vipRepository = remember { VipFilterRepository(context) }
    val vipConfig by vipRepository.config.collectAsState(initial = VipFilterConfig())
    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickContact()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val name = context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        name?.takeIf(String::isNotBlank)?.let { selected ->
            settingsScope.launch { vipRepository.addVipSender(selected) }
        }
    }
    var vipDraft by remember { mutableStateOf("") }
    var keywordDraft by remember { mutableStateOf("") }
    var volumeShortcut by remember { mutableStateOf(HardwareActivationSettings.volumePairEnabled(context)) }
    var doubleShake by remember { mutableStateOf(HardwareActivationSettings.doubleShakeEnabled(context)) }
    var pocketProtection by remember { mutableStateOf(HardwareActivationSettings.pocketProtectionEnabled(context)) }
    var smartPocketSleep by remember(context) { mutableStateOf(backgroundGuard.smartPocketSleepEnabled()) }
    val accessibilityPreferences = remember {
        context.getSharedPreferences("zero_accessibility", Context.MODE_PRIVATE)
    }
    var assistantEdgePanelEnabled by remember {
        mutableStateOf(accessibilityPreferences.getBoolean("assistant_edge_panel", false))
    }
    var wakeSensitivity by remember { mutableStateOf(WakeWordSettings.sensitivity(context)) }
    var wakeEngine by remember { mutableStateOf(WakeWordSettings.engine(context)) }
    var redPrefix by remember { mutableStateOf(RedModeConfig.elevatedPrefix(context)) }
    var redVoiceMatch by remember { mutableStateOf(RedModeConfig.voiceMatchEnabled(context)) }
    var redPreset by remember { mutableStateOf(RedModeConfig.preset(context)) }
    var redEnrollmentStatus by remember { mutableStateOf("3 guided 2.5-second samples") }
    var redLastSimilarity by remember { mutableStateOf(RedModeConfig.lastSimilarity(context)) }
    var shakeSensitivity by remember { mutableStateOf(HardwareActivationSettings.shakeSensitivity(context)) }
    var editingPhraseId by remember { mutableStateOf<String?>(null) }
    var phraseDraft by remember { mutableStateOf("") }
    var phraseEditorVisible by remember { mutableStateOf(false) }
    var phraseEditorError by remember { mutableStateOf<String?>(null) }
    var vaultMenuExpanded by remember { mutableStateOf(false) }
    var accessibilityDisclosureVisible by remember { mutableStateOf(false) }
    var accessibilitySettingsAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var systemActionError by remember { mutableStateOf<String?>(null) }
    var floatingBotMode by remember { mutableStateOf(com.zero.assistant.data.OverlayVisibilityMode.ON_DEMAND) }
    val floatingBotPreferences = remember { com.zero.assistant.data.OverlayVisibilityPreferences(context) }
    val floatingBotModeFlow = floatingBotPreferences.mode.collectAsState(initial = com.zero.assistant.data.OverlayVisibilityMode.ON_DEMAND)
    floatingBotMode = floatingBotModeFlow.value
    var overlayPermissionGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var floatingBotVolumeEnabled by remember { mutableStateOf(FloatingBotSettings.volumeToggleEnabled(context)) }
    val lockscreenPreferences = remember(context) { context.getSharedPreferences("zero_lockscreen", Context.MODE_PRIVATE) }
    var showBotOnLockscreen by remember { mutableStateOf(lockscreenPreferences.getBoolean("show_bot", false)) }
    var directLockscreenActions by remember { mutableStateOf(true) }
    var unlockQueueEnabled by remember { mutableStateOf(true) }
    var notificationsPermissionGranted by remember {
        mutableStateOf(Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val notificationsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsPermissionGranted = granted
    }
    var bubbleAddMenuExpanded by remember { mutableStateOf(false) }
    val bubbleActions = remember(context) {
        mutableStateListOf<BotBubbleAction>().apply { addAll(BotBubbleConfigManager.actions(context)) }
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayPermissionGranted = Settings.canDrawOverlays(context)
                notificationsPermissionGranted =
                    Build.VERSION.SDK_INT < 33 ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val speechOutputReady =
        speechOutputStatus is SpeechOutputStatus.Ready || speechOutputStatus is SpeechOutputStatus.ReadyWithVoice
    val speechEngineReady = speechOutputReady || speechOutputStatus is SpeechOutputStatus.LanguageUnavailable
    fun requireAccessibilityDisclosure(action: (() -> Unit)? = null) {
        accessibilitySettingsAction = action ?: {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        accessibilityDisclosureVisible = true
    }

    Column(
        modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (section == SettingsSection.Hub) {
            Text("System Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            SettingsPanel {
                SettingsCategoryHeader("VOICE & WAKE ENGINE")
                SettingsFeatureCard("Wake-Word Engine", "Sherpa-ONNX • Hey ZERO", "OPEN", icon = "◉", onClick = { onSection(SettingsSection.WakePhrases) })
                SettingsFeatureCard("Humanoid Voice", "Male / Female voice picker", "OPEN", icon = "♪", onClick = { onSection(SettingsSection.VoiceAudio) })
                SettingsFeatureCard("Audio Sensitivity", "Balanced microphone response", "OPEN", icon = "≋", onClick = { onSection(SettingsSection.WakePhrases) })
            }
            SettingsPanel {
                SettingsCategoryHeader("FLOATING BOT")
                SettingsFeatureCard("Bot Bubble Display", "On-Demand • Permanent 60.dp Coin", "OPEN", icon = "◌", onClick = { onSection(SettingsSection.FloatingBot) })
            }
            SettingsPanel {
                SettingsCategoryHeader("SMART ACTIONS & AI")
                SettingsFeatureCard(
                    "Offline Smart Actions",
                    "Expense ledger • screenshot OCR • place zones • SOS guardian",
                    "OPEN",
                    icon = "◆",
                    accentPurple = true,
                    onClick = { onSection(SettingsSection.OfflineFeatures) },
                )
                SettingsFeatureCard("Default Apps", "Music • Photos • Browser • Maps • Messages", "OPEN", icon = "♫", accentPurple = true, onClick = { onSection(SettingsSection.DefaultApps) })
                SettingsFeatureCard("Personal Offline Memory", "Private local vault", "OPEN", icon = "◆", accentPurple = true, onClick = { onNavigate(Page.Vault) })
                SettingsFeatureCard("Universal API Pool", if (apiKeyManager.isEnabled()) "Enabled" else "Optional", "OPEN", icon = "✦", accentPurple = true, onClick = { onSection(SettingsSection.OnlineSystem) })
                SettingsFeatureCard("Battery Alerts", "Proactive low & high notices", "OPEN", icon = "◒", accentPurple = true, onClick = { onNavigate(Page.BatteryAlerts) })
            }
            SettingsPanel {
                SettingsCategoryHeader("SYSTEM & DIAGNOSTICS")
                SettingsFeatureCard("Battery & Autostart Guard", "OEM optimization guidance", "OPEN", icon = "⛨", onClick = { onSection(SettingsSection.HardwareEdge) })
                SettingsFeatureCard("Accessibility Screen Vision", "On-screen context actions", "OPEN", icon = "◉", onClick = { onSection(SettingsSection.HardwareEdge) })
                SettingsFeatureCard("Appearance", "Dark • Light • System", "OPEN", icon = "◐", onClick = { onSection(SettingsSection.Appearance) })
                SettingsFeatureCard("Lockscreen Integration", "Bot • direct actions • unlock queue", "OPEN", icon = "▣", onClick = { onSection(SettingsSection.LockscreenIntegration) })
                SettingsFeatureCard("App Autostart After Restart", "BOOT_COMPLETED • OEM autostart", "OPEN", icon = "↻", onClick = { onSection(SettingsSection.Autostart) })
                SettingsFeatureCard("Emergency Quick Mode", "Review configured emergency actions", "OPEN", icon = "!", onClick = { onNavigate(Page.Emergency) })
                SettingsFeatureCard(
                    "Notification Hub & VIP Filter",
                    "Priority apps • VIP contacts • voice replies",
                    "OPEN",
                    icon = "!",
                    accentPurple = true,
                    onClick = { onSection(SettingsSection.NotificationHub) },
                )
            }
            SettingsPanel {
                Text("About ZERO-Assist", fontWeight = FontWeight.Bold)
                Text("Version 17.07.2007 • Made By Love ❤️ @Shree", color = MaterialTheme.colorScheme.onSurfaceVariant)
                SettingsFeatureCard(
                    "View Last Crash Log",
                    "Inspect the most recent saved fatal exception",
                    "OPEN",
                    icon = "!",
                    onClick = {
                        settingsScope.launch(Dispatchers.IO) {
                            if (!WakeWordSettings.active(context) &&
                                WakeWordDiagnostics.hasIncompleteInitialization(context)
                            ) {
                                WakeWordDiagnostics.captureNativeLogs(context)
                            }
                            withContext(Dispatchers.Main) {
                                context.startActivity(Intent(context, CrashReportActivity::class.java))
                            }
                        }
                    },
                )
            }
        } else {
            Text(
                when (section) {
                    SettingsSection.VoiceAudio -> "Voice & Audio"
                    SettingsSection.WakePhrases -> "Wake Word & Phrases"
                    SettingsSection.ToolsVault -> "Tools & Security Vault"
                    SettingsSection.HardwareEdge -> "Hardware & Edge Panel"
                    SettingsSection.FloatingBot -> "Customize Floating Bot Bubbles"
                    SettingsSection.NotificationHub -> "Notification Hub & VIP Filter"
                    SettingsSection.Appearance -> "Appearance"
                    SettingsSection.LockscreenIntegration -> "Lockscreen Integration"
                    SettingsSection.DefaultApps -> "Default Apps"
                    SettingsSection.Autostart -> "App Autostart After Restart"
                    SettingsSection.OnlineSystem -> "Online AI & System"
                    SettingsSection.OfflineFeatures -> "Offline Smart Actions"
                    SettingsSection.Hub -> "System Settings"
                },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            when (section) {
                SettingsSection.Hub -> Unit
                SettingsSection.VoiceAudio -> {
                    SettingsPanel {
                        Text("Speech Engine", fontWeight = FontWeight.Bold)
                        Text(
                            "Sherpa offline TTS · Edge-TTS online · ${speechOutputStatusMessage(speechOutputStatus)}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    SettingsToggle("Speak Responses", speechOutputStatusMessage(speechOutputStatus), speechOutput, onSpeechOutput, speechOutputReady)
                    SettingsToggle(
                        "Natural Thinking Cues",
                        "Play a short English or Hindi cue before an online answer.",
                        thinkingCuesEnabled,
                        onThinkingCues,
                        speechOutputReady,
                    )
                    SettingsPanel {
                        Text("Text-to-speech language", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = speechLanguageTag == "en-US",
                                onClick = { onSpeechLanguage("en-US") },
                                label = { Text("English") },
                            )
                            FilterChip(
                                selected = speechLanguageTag == "hi-IN",
                                onClick = { onSpeechLanguage("hi-IN") },
                                label = { Text("Hindi") },
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onTestSpeech(SpeechLanguage.English) },
                                enabled = speechEngineReady,
                                modifier = Modifier.weight(1f),
                            ) { Text("Test English") }
                            OutlinedButton(
                                onClick = { onTestSpeech(SpeechLanguage.Hindi) },
                                enabled = speechEngineReady,
                                modifier = Modifier.weight(1f),
                            ) { Text("Test Hindi", maxLines = 1, softWrap = false) }
                        }
                        TextButton(onClick = onStopSpeech, enabled = speechEngineReady) { Text("Stop") }
                    }
                    SettingsFeatureCard(
                        "Sherpa Offline Recognition",
                        "Voice commands use the selected offline Sherpa model. Typed commands always work.",
                        "MODELS",
                        onClick = { onNavigate(Page.SpeechModels) },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SettingsFeatureCard(
                            "Voice Library",
                            "Browse optional model downloads",
                            "OPEN",
                            onClick = { onNavigate(Page.SpeechModels) },
                            modifier = Modifier.weight(1f),
                        )
                        SettingsFeatureCard(
                            "Offline Voice Studio",
                            "Manage and test local voices",
                            "OPEN",
                            onClick = { onNavigate(Page.VoiceStudio) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                SettingsSection.WakePhrases -> {
                    SettingsPanel {
                        Text("Wake-word engine", fontWeight = FontWeight.Bold)
                        Text("Locked to the bundled Sherpa-ONNX 3.3M keyword model.", style = MaterialTheme.typography.bodySmall)
                        ActionPillRow(
                            listOf(
                                Triple("Sherpa-ONNX", wakeEngine == WakeWordSettings.Engine.SherpaOnnx, {
                                    wakeEngine = WakeWordSettings.Engine.SherpaOnnx
                                    WakeWordSettings.setEngine(context, wakeEngine)
                                }),
                            ),
                        )
                        Text("Active selection: ${wakeEngine.name}. Start listening to test it.", style = MaterialTheme.typography.bodySmall)
                    }
                    SettingsPanel {
                        Text("Elevated Wake Mode", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = redPrefix,
                            onValueChange = { value ->
                                val cleaned = value.filter { it.isLetter() }.take(24)
                                redPrefix = cleaned.ifBlank { "Red" }
                                RedModeConfig.setElevatedPrefix(context, redPrefix)
                                settingsScope.launch(Dispatchers.IO) {
                                    WakeWordModelRepository.ensureElevatedKeyword(
                                        context,
                                        WakeWordModelRepository.ensureSherpaFiles(context),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Elevated prefix") },
                            singleLine = true,
                        )
                        Text("Preview: ${RedModeConfig.elevatedPhrase(context)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SettingsToggle(
                            "Owner Voice Match",
                            "Require your enrolled voice for elevated permissions",
                            redVoiceMatch,
                            { enabled ->
                                redVoiceMatch = enabled
                                RedModeConfig.setVoiceMatchEnabled(context, enabled)
                            },
                        )
                        ActionPillRow(
                            listOf(
                                Triple("Strict", redPreset == RedModeConfig.VoiceMatchPreset.STRICT, {
                                    redPreset = RedModeConfig.VoiceMatchPreset.STRICT
                                    RedModeConfig.setPreset(context, redPreset)
                                }),
                                Triple("Balanced", redPreset == RedModeConfig.VoiceMatchPreset.BALANCED, {
                                    redPreset = RedModeConfig.VoiceMatchPreset.BALANCED
                                    RedModeConfig.setPreset(context, redPreset)
                                }),
                                Triple("Relaxed", redPreset == RedModeConfig.VoiceMatchPreset.RELAXED, {
                                    redPreset = RedModeConfig.VoiceMatchPreset.RELAXED
                                    RedModeConfig.setPreset(context, redPreset)
                                }),
                            ),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    context.startService(Intent(context, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_PAUSE_ENROLLMENT))
                                    redEnrollmentStatus = "Capturing sample 1/3..."
                                    settingsScope.launch(Dispatchers.IO) {
                                        val result = OwnerVoiceEnrollment.captureThree(context)
                                        context.startService(Intent(context, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_RESUME_ENROLLMENT))
                                        withContext(Dispatchers.Main) {
                                            result.fold(
                                                onSuccess = {
                                                    redEnrollmentStatus = "Owner voice enrolled"
                                                    redLastSimilarity = RedModeConfig.lastSimilarity(context)
                                                },
                                                onFailure = { failure -> redEnrollmentStatus = failure.message ?: "Enrollment failed" },
                                            )
                                        }
                                    }
                                },
                                enabled = redEnrollmentStatus != "Capturing sample 1/3...",
                            ) { Text("Enroll Owner Voice (3 samples)") }
                            TextButton(onClick = {
                                RedModeConfig.clearOwnerVoiceprint(context)
                                redVoiceMatch = false
                                redEnrollmentStatus = "Owner voiceprint cleared"
                                redLastSimilarity = -1f
                            }) { Text("Clear") }
                        }
                        Text(redEnrollmentStatus, style = MaterialTheme.typography.bodySmall)
                        if (redLastSimilarity >= 0f) {
                            Text("Last similarity: ${"%.3f".format(redLastSimilarity)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    SettingsPanel {
                        Text("Microphone, call & location privacy", fontWeight = FontWeight.Bold)
                        Text(
                            "Speech recognition runs on-device. ZERO pauses wake listening while another app records or a phone call is active.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "Answer/end call controls require Android's Answer phone calls permission. Weather uses location only when location permission is granted; otherwise say a city.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    LiveWakeTelemetryPanel(
                        wakeWordEnabled = wakeWordEnabled,
                        wakeWordActive = wakeWordActive,
                        wakeWordError = wakeWordError,
                        wakeWordLastDetection = wakeWordLastDetection,
                        microphonePermissionGranted = microphonePermissionGranted,
                        onWakeWordEnabled = onWakeWordEnabled,
                    )
                    SettingsToggle(
                        "Background Wake Listening",
                        "Uses bundled Sherpa offline keyword spotting for the built-in English phrases.",
                        wakeWordEnabled,
                        onWakeWordEnabled,
                    )
                    SettingsPanel {
                        Text("Wake Sensitivity", fontWeight = FontWeight.Bold)
                        Text(
                            "Sensitivity adjusts English wake-phrase detection; High favors whispers, while adaptive VAD responds to room noise.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        ActionPillRow(
                            listOf(
                                Triple("Low", wakeSensitivity == WakeWordSettings.Sensitivity.Low, {
                                    wakeSensitivity = WakeWordSettings.Sensitivity.Low
                                    WakeWordSettings.setSensitivity(context, wakeSensitivity)
                                }),
                                Triple("Normal", wakeSensitivity == WakeWordSettings.Sensitivity.Normal, {
                                    wakeSensitivity = WakeWordSettings.Sensitivity.Normal
                                    WakeWordSettings.setSensitivity(context, wakeSensitivity)
                                }),
                                Triple("High", wakeSensitivity == WakeWordSettings.Sensitivity.High, {
                                    wakeSensitivity = WakeWordSettings.Sensitivity.High
                                    WakeWordSettings.setSensitivity(context, wakeSensitivity)
                                }),
                            ),
                        )
                    }
                    wakeWordPhrases.forEach { phrase ->
                        SettingsToggle(
                            phrase.phrase,
                            when {
                                !phrase.enabled -> "Disabled"
                                phrase.isDefault -> "Built-in phrase"
                                else -> "Saved phrase; bundled Sherpa recognizes only its built-in phrases"
                            },
                            phrase.enabled,
                            { enabled ->
                                onWakeWordPhrasesChanged(WakePhraseConfiguration.setEnabled(wakeWordPhrases, phrase.id, enabled))
                            },
                        )
                        if (!phrase.isDefault) {
                            ActionPillRow(
                                listOf(
                                    Triple("Edit", false, {
                                        editingPhraseId = phrase.id
                                        phraseDraft = phrase.phrase
                                        phraseEditorError = null
                                        phraseEditorVisible = true
                                    }),
                                    Triple("Remove", false, {
                                        onWakeWordPhrasesChanged(WakePhraseConfiguration.remove(wakeWordPhrases, phrase.id))
                                    }),
                                ),
                            )
                        }
                    }
                    val customCount = wakeWordPhrases.count { !it.isDefault }
                    val activeCustomCount = wakeWordPhrases.count { !it.isDefault && it.enabled }
                    SettingsFeatureCard(
                        "Custom Wake Words",
                        "Edit BPE keyword entries and test detection live",
                        "OPEN",
                        onClick = { onNavigate(Page.CustomWakeWords) },
                    )
                    SettingsFeatureCard(
                        "Custom Wake Phrases",
                        "$activeCustomCount of ${WakePhraseConfiguration.MAX_CUSTOM_PHRASES} active · Tap to add",
                        "ADD",
                        enabled = customCount < WakePhraseConfiguration.MAX_CUSTOM_PHRASES,
                        onClick = {
                            editingPhraseId = null
                            phraseDraft = ""
                            phraseEditorError = null
                            phraseEditorVisible = true
                        },
                    )
                    CapsuleAction(
                        "Enable Built-In Phrases",
                        onClick = { onWakeWordPhrasesChanged(WakePhraseConfiguration.enableBuiltInPhrases(wakeWordPhrases)) },
                    )
                    Text(
                        "Built-ins: Hey ZERO, OK ZERO and Hey Shree. Recognition depends on the selected model's vocabulary.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    systemActionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    ActionPillRow(
                        listOf(
                            Triple("Battery Optimization Helper", false, {
                                runCatching { context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                    .onFailure { systemActionError = it.message ?: "Android battery settings could not be opened." }
                                Unit
                            }),
                        ),
                    )
                }
                SettingsSection.ToolsVault -> {
                    SettingsPanel {
                        OfflineDocVaultScreen()
                    }
                    Box {
                        SettingsFeatureCard(
                            "ZERO Vault",
                            if (vaultVisible) "Private files and encrypted backups" else "Hidden from navigation",
                            "⋮",
                            onClick = { onNavigate(Page.Vault) },
                            trailingAction = { vaultMenuExpanded = true },
                        )
                        DropdownMenu(expanded = vaultMenuExpanded, onDismissRequest = { vaultMenuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(if (vaultVisible) "Hide Vault" else "Show Vault", maxLines = 1, softWrap = false) },
                                onClick = { vaultMenuExpanded = false; onVaultVisible(!vaultVisible) },
                            )
                        }
                    }
                    SettingsFeatureCard("Daily Planner & Notes", "Reminders, tasks and private notes", "PLANNER", onClick = { onNavigate(Page.Planner) })
                    SettingsFeatureCard("Notes", "Browse and manage saved notes", "OPEN", onClick = { onNavigate(Page.Notes) })
                    SettingsFeatureCard("Offline OCR", "Scan text into local notes without a network API", "OPEN", onClick = { onNavigate(Page.Scanner) })
                    SettingsFeatureCard("My Shortcuts", "Create and launch saved commands", "OPEN", onClick = { onNavigate(Page.MyShortcuts) })
                    SettingsFeatureCard("Local Utilities & Battery Alerts", "On-device search and power notifications", "OPEN", onClick = { onNavigate(Page.LocalUtilities) })
                    SettingsFeatureCard("Battery Alerts", "Configure low and high battery notices", "OPEN", onClick = { onNavigate(Page.BatteryAlerts) })
                }
                SettingsSection.HardwareEdge -> {
                    SettingsToggle(
                        "Pocket Protection (Anti-Accidental Torch)",
                        "When the proximity sensor detects the phone is covered and the screen is off, wake and movement triggers are ignored.",
                        pocketProtection,
                        onCheckedChange = { enabled ->
                            HardwareActivationSettings.setPocketProtectionEnabled(context, enabled)
                            pocketProtection = enabled
                        },
                    )
                    SettingsToggle(
                        "Smart Pocket & Face-Down Battery Saver (Saves ~35% battery)",
                        "After 3 seconds covered or face-down, ZERO pauses idle wake-word listening and resumes when the phone is uncovered or picked up. Actual savings vary by device.",
                        smartPocketSleep,
                        onCheckedChange = { enabled ->
                            backgroundGuard.setSmartPocketSleepEnabled(enabled)
                            smartPocketSleep = enabled
                        },
                    )
                    SettingsPanel {
                        Text("Floating Bot Display Mode", fontWeight = FontWeight.Bold)
                        Text("Choose whether ZERO appears only for triggers or stays visible across apps.", style = MaterialTheme.typography.bodySmall)
                        ActionPillRow(
                            listOf(
                                Triple("On-Demand", floatingBotMode == com.zero.assistant.data.OverlayVisibilityMode.ON_DEMAND, {
                                    floatingBotMode = com.zero.assistant.data.OverlayVisibilityMode.ON_DEMAND
                                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                        floatingBotPreferences.setMode(com.zero.assistant.data.OverlayVisibilityMode.ON_DEMAND)
                                    }
                                }),
                                Triple("Permanent", floatingBotMode == com.zero.assistant.data.OverlayVisibilityMode.PERMANENT, {
                                    floatingBotMode = com.zero.assistant.data.OverlayVisibilityMode.PERMANENT
                                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                                        floatingBotPreferences.setMode(com.zero.assistant.data.OverlayVisibilityMode.PERMANENT)
                                    }
                                }),
                            ),
                        )
                    }
                    SettingsToggle(
                        "Volume Up + Down Shortcut",
                        "Enabled here, then select ZERO as Android's Accessibility shortcut. Volume keys are never consumed.",
                        volumeShortcut,
                        onCheckedChange = { enabled ->
                            volumeShortcut = enabled
                            HardwareActivationSettings.setVolumePairEnabled(context, enabled)
                            if (enabled) requireAccessibilityDisclosure()
                        },
                    )
                    TextButton(onClick = { onNavigate(Page.TriggerTest) }) { Text("Gesture & Shortcut Test") }
                    SettingsToggle(
                        "Assistant Edge Panel & Screen Actions",
                        "Show the interactive overlay after a wake phrase and enable explicitly requested screen actions.",
                        assistantEdgePanelEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                requireAccessibilityDisclosure {
                                    assistantEdgePanelEnabled = true
                                    accessibilityPreferences.edit().putBoolean("assistant_edge_panel", true).apply()
                                    if (!isZeroAccessibilityServiceEnabled(context)) {
                                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                            } else {
                                assistantEdgePanelEnabled = false
                                accessibilityPreferences.edit().putBoolean("assistant_edge_panel", false).apply()
                                WakeWordSettings.dismissAssistantPanel(context)
                            }
                        },
                    )
                    SettingsPanel {
                        ActionPillRow(
                            listOf(
                                Triple("Preview Overlay", false, {
                                    if (isZeroAccessibilityServiceEnabled(context)) {
                                        WakeWordSettings.updateAssistantPanel(
                                            context,
                                            "Preview overlay",
                                            dismissAfterMillis = 5_000L,
                                            preview = true,
                                            faceMode = BotFaceMode.Idle.name,
                                        )
                                        systemActionError = null
                                    } else {
                                        systemActionError = "Enable ZERO Accessibility service to preview the overlay."
                                        requireAccessibilityDisclosure()
                                    }
                                }),
                            ),
                        )
                    }
                    SettingsToggle(
                        "Double-Shake Trigger",
                        "Requires Android camera permission for its foreground sensor service and an accelerometer.",
                        doubleShake,
                        onCheckedChange = { enabled ->
                            HardwareActivationSettings.setDoubleShakeEnabled(context, enabled)
                            doubleShake = enabled
                            if (enabled && androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                onRequestShakeCameraPermission()
                            } else {
                                AssistantActionSettings.syncGestureService(context)
                                    .onFailure { systemActionError = it.message ?: "The gesture service could not be updated." }
                            }
                        },
                    )
                    systemActionError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    SettingsPanel {
                        Text("Sensitivity", fontWeight = FontWeight.Bold)
                        ActionPillRow(
                            ShakeSensitivity.entries.map { sensitivity ->
                                Triple(
                                    sensitivity.name.lowercase().replaceFirstChar { it.titlecase(Locale.ROOT) },
                                    shakeSensitivity == sensitivity,
                                    {
                                        shakeSensitivity = sensitivity
                                        HardwareActivationSettings.setShakeSensitivity(context, sensitivity)
                                    },
                                )
                            },
                        )
                    }

                }
                SettingsSection.Appearance -> {
                    SettingsPanel {
                        Text("Appearance", fontWeight = FontWeight.Bold)
                        com.zero.assistant.ui.ThemeModeSelector(themeMode, onThemeMode)
                        Text(
                            "Dark, Light, or follow your Android system theme.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        SettingsToggle(
                            "Reduce motion",
                            "Keep the orb and suggestion rail static.",
                            reducedMotion,
                            onCheckedChange = onReducedMotion,
                        )
                    }
                }
                SettingsSection.LockscreenIntegration -> {
                    SettingsPanel {
                        Text("Lockscreen Integration", fontWeight = FontWeight.Bold)
                        SettingsToggle(
                            "Show Bot on Lockscreen",
                            "Display the 60.dp ZERO coin over the lockscreen. Android requires display-over-other-apps access.",
                            showBotOnLockscreen,
                            onCheckedChange = {
                                showBotOnLockscreen = it
                                lockscreenPreferences.edit().putBoolean("show_bot", it).apply()
                            },
                        )
                        Text(
                            if (overlayPermissionGranted) "Overlay permission: enabled." else "Overlay permission: not enabled.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (!overlayPermissionGranted) {
                            Button(onClick = {
                                context.startActivity(
                                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:${context.packageName}"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }) { Text("Allow display over other apps") }
                        }
                        Text(
                            if (notificationsPermissionGranted) "Notification permission: enabled." else "Notification permission: not enabled.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (!notificationsPermissionGranted && Build.VERSION.SDK_INT >= 33) {
                            Button(onClick = { notificationsPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                                Text("Allow notifications")
                            }
                        }
                        SettingsToggle(
                            "Direct Lockscreen Actions",
                            "Torch, camera, alarms, and voice Q&A can start from the lockscreen.",
                            directLockscreenActions,
                            onCheckedChange = { directLockscreenActions = it },
                        )
                        SettingsToggle(
                            "Unlock-to-Complete Queue",
                            "WhatsApp and calls wait until authentication succeeds.",
                            unlockQueueEnabled,
                            onCheckedChange = { unlockQueueEnabled = it },
                        )
                    }
                }
                SettingsSection.DefaultApps -> {
                    SettingsPanel {
                        Text("Default Apps", fontWeight = FontWeight.Bold)
                        listOf("Music", "Photos / Gallery", "Browser", "Maps", "Messages").forEach { category ->
                            SettingsFeatureCard(
                                category,
                                selectedDefaultApps[category]?.let { "Selected: $it" } ?: "Choose an installed app for this category",
                                "PICK",
                                icon = "◉",
                                accentPurple = true,
                            ) {
                                defaultAppsPicker = category
                            }
                        }
                    }
                }
                SettingsSection.Autostart -> {
                    SettingsPanel {
                        Text("App Autostart After Restart", fontWeight = FontWeight.Bold)
                        Text(
                            "When wake listening is enabled, ZERO handles BOOT_COMPLETED, QUICKBOOT_POWERON, and app replacement. Android 14+ may require you to tap a notification before microphone listening can resume.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                when {
                                    !WakeWordSettings.enabled(context) -> "AUTOSTART DISABLED"
                                    Build.VERSION.SDK_INT >= 34 -> "AUTOSTART ARMED · TAP AFTER REBOOT"
                                    else -> "AUTOSTART ENABLED"
                                },
                                Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Button(onClick = {
                            openAutostartSettings(context) { systemActionError = it }
                        }) { Text("Open OEM Autostart / Battery Settings") }
                        systemActionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
                SettingsSection.NotificationHub -> {
                    SettingsPanel {
                        Text("Notification access", fontWeight = FontWeight.Bold)
                        Text(
                            if (isNotificationListenerEnabled(context)) "ZERO can read priority notifications." else "Grant Notification Listener access.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Button(onClick = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }) { Text("Open notification listener settings") }
                    }
                    SettingsToggle(
                        "VIP-Only Voice Alerts",
                        "Only VIP sender and urgent keyword matches interrupt with voice.",
                        vipConfig.vipOnly,
                        onCheckedChange = { enabled -> settingsScope.launch { vipRepository.setVipOnly(enabled) } },
                    )
                    SettingsToggle(
                        "Gmail Primary Priority",
                        "Interrupt for Gmail primary messages.",
                        vipConfig.gmailPrimary,
                        onCheckedChange = { enabled -> settingsScope.launch { vipRepository.setGmailPrimary(enabled) } },
                    )
                    SettingsToggle(
                        "YT Studio Subscriber Comments",
                        "Interrupt for subscriber comments in YT Studio.",
                        vipConfig.ytStudioSubscriberComments,
                        onCheckedChange = { enabled -> settingsScope.launch { vipRepository.setYtStudioComments(enabled) } },
                    )
                    SettingsPanel {
                        Text("Priority apps", fontWeight = FontWeight.Bold)
                        VipFilterConfig.DEFAULT_APPS.forEach { packageName ->
                            SettingsToggle(
                                appLabel(packageName),
                                packageName,
                                vipConfig.enabledApps.contains(packageName),
                                onCheckedChange = { enabled ->
                                    settingsScope.launch { vipRepository.setAppEnabled(packageName, enabled) }
                                },
                            )
                        }
                    }
                    SettingsPanel {
                        Text("VIP contacts & keywords", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = vipDraft,
                            onValueChange = { vipDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("VIP sender") },
                            singleLine = true,
                        )
                        Button(onClick = { contactPicker.launch(null) }) {
                            Text("Pick from Contacts")
                        }
                        Button(onClick = {
                            settingsScope.launch { vipRepository.addVipSender(vipDraft) }
                            vipDraft = ""
                        }, enabled = vipDraft.isNotBlank()) { Text("Add VIP") }
                        vipConfig.vipSenders.forEach { sender ->
                            SettingsFeatureCard(sender, "VIP sender", "REMOVE", icon = "V", accentPurple = true) {
                                settingsScope.launch { vipRepository.removeVipSender(sender) }
                            }
                        }
                        OutlinedTextField(
                            value = keywordDraft,
                            onValueChange = { keywordDraft = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Urgent keyword") },
                            singleLine = true,
                        )
                        Button(onClick = {
                            settingsScope.launch { vipRepository.addUrgentKeyword(keywordDraft) }
                            keywordDraft = ""
                        }, enabled = keywordDraft.isNotBlank()) { Text("Add keyword") }
                        vipConfig.urgentKeywords.forEach { keyword ->
                            SettingsFeatureCard(keyword, "Urgent keyword", "REMOVE", icon = "!", accentPurple = true) {
                                settingsScope.launch { vipRepository.removeUrgentKeyword(keyword) }
                            }
                        }
                    }
                }
                SettingsSection.OnlineSystem -> {
                    SettingsPanel {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            UniversalApiSettings(apiKeyManager)
                        }
                    }
                    UniversalImageQueryCard(com.zero.assistant.network.UniversalAiClient(context))
                    SettingsFeatureCard("System Health & Diagnostics", "Inspect local models and device services", "OPEN", onClick = { onNavigate(Page.Diagnostics) })
                    SettingsFeatureCard("Privacy Dashboard", "Review permissions and on-device data", "OPEN", onClick = { onNavigate(Page.Dashboard) })
                }
                SettingsSection.OfflineFeatures -> OfflineSmartFeaturesScreen()
                SettingsSection.FloatingBot -> {
                    SettingsPanel {
                        BotAvatarPickerScreen()
                    }
                    SettingsPanel {
                        Text("System-wide Floating Bot", fontWeight = FontWeight.Bold)
                        Text(
                            if (overlayPermissionGranted) {
                                "Display-over-other-apps access is granted."
                            } else {
                                "ZERO needs Android's display-over-other-apps access to draw above other apps."
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = {
                                if (overlayPermissionGranted) {
                                    FloatingBotOverlayService.show(context)
                                } else {
                                    FloatingBotOverlayService.requestOverlayPermission(context)
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface),
                        ) {
                            Text(if (overlayPermissionGranted) "Preview Floating Bot" else "Grant Overlay Permission")
                        }
                    }
                    SettingsToggle(
                        "Volume Up + Down toggles the bot",
                        "When enabled, the volume chord shows or hides ZERO. Disable it to restore the configured volume-shortcut action.",
                        floatingBotVolumeEnabled,
                        onCheckedChange = {
                            FloatingBotSettings.setVolumeToggleEnabled(context, it)
                            floatingBotVolumeEnabled = it
                        },
                    )
                    TextButton(onClick = { onSection(SettingsSection.HardwareEdge) }) {
                        Text("Configure the Volume Up + Down shortcut")
                    }
                }
            }
        }
    }

    if (accessibilityDisclosureVisible) {
        AccessibilityDisclosureDialog(
            accessibilityEnabled = isAnyZeroAccessibilityServiceEnabled(context),
            onAccept = {
                accessibilityDisclosureVisible = false
                runCatching { accessibilitySettingsAction?.invoke() }
                    .onFailure { systemActionError = it.message ?: "Android accessibility settings could not be opened." }
                accessibilitySettingsAction = null
            },
            onDismiss = {
                accessibilityDisclosureVisible = false
                accessibilitySettingsAction = null
            },
        )
    }

    if (phraseEditorVisible) {
        AlertDialog(
            onDismissRequest = { phraseEditorVisible = false },
            title = { Text(if (editingPhraseId == null) "Add custom wake phrase" else "Edit wake phrase") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(phraseDraft, { phraseDraft = it }, label = { Text("Phrase") }, singleLine = true)
                    phraseEditorError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    Text("Sherpa KWS covers the included English phrases. Saved custom phrases are not recognized by the bundled model.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching {
                        val updated = editingPhraseId?.let { WakePhraseConfiguration.update(wakeWordPhrases, it, phraseDraft) }
                            ?: WakePhraseConfiguration.add(wakeWordPhrases, phraseDraft)
                        onWakeWordPhrasesChanged(updated)
                        phraseEditorVisible = false
                    }.onFailure { phraseEditorError = it.message ?: "Wake phrase could not be saved." }
                }) { Text("Save", maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { phraseEditorVisible = false }) { Text("Cancel", maxLines = 1, softWrap = false) } },
        )
    }

    defaultAppsPicker?.let { category ->
        DefaultAppsPickerSheet(
            category = category,
            selectedPackage = selectedDefaultApps[category],
            onSelect = { packageName ->
                settingsScope.launch {
                    runCatching { defaultAppsRepository.select(category, packageName) }
                        .onSuccess { systemActionError = "$category app saved." }
                        .onFailure { systemActionError = it.message ?: "Default app could not be saved." }
                }
                defaultAppsPicker = null
            },
            onDismiss = { defaultAppsPicker = null },
        )
    }
}

private fun openAutostartSettings(context: Context, onError: (String) -> Unit) {
    val packageUri = android.net.Uri.parse("package:${context.packageName}")
    val manufacturer = Build.MANUFACTURER.lowercase(Locale.ROOT)
    val candidates = when {
        manufacturer in setOf("xiaomi", "redmi", "poco") -> listOf(
            Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter"),
            Intent("miui.intent.action.APP_PERM_EDITOR").setPackage("com.miui.securitycenter")
                .putExtra("extra_pkgname", context.packageName),
        )
        manufacturer == "oppo" || manufacturer == "realme" -> listOf(
            Intent("com.coloros.safecenter").setPackage("com.coloros.safecenter"),
            Intent("com.oppo.safe").setPackage("com.coloros.safecenter"),
        )
        manufacturer == "vivo" || manufacturer == "iqoo" -> listOf(
            Intent("com.vivo.permissionmanager.activity.BgStartUpManagerActivity").setPackage("com.vivo.permissionmanager"),
            Intent("com.iqoo.secure").setPackage("com.iqoo.secure"),
        )
        else -> emptyList()
    } + Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)

    val intent = candidates.firstOrNull { it.resolveActivity(context.packageManager) != null }
    if (intent == null) {
        onError("This device does not expose a compatible autostart or battery-optimization screen.")
        return
    }
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { onError(it.message ?: "Autostart settings could not be opened.") }
}

private fun isZeroAccessibilityServiceEnabled(context: Context): Boolean {
    val manager = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java) ?: return false
    return manager.getEnabledAccessibilityServiceList(
        android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
    ).any {
        it.resolveInfo.serviceInfo.packageName == context.packageName &&
        it.resolveInfo.serviceInfo.name == "com.zero.assistant.data.ZeroAccessibilityService"
    }

}

private fun isNotificationListenerEnabled(context: Context): Boolean {
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        "enabled_notification_listeners",
    ).orEmpty()
    return enabled.split(':').any {
        it.substringBefore('/') == context.packageName &&
            it.substringAfter('/') == "com.zero.assistant.data.ZeroNotificationListenerService"
    }
}

private fun appLabel(packageName: String): String = when (packageName) {
    "com.whatsapp" -> "WhatsApp"
    "com.whatsapp.w4b" -> "WhatsApp Business"
    "com.google.android.gm" -> "Gmail"
    "com.google.android.youtube" -> "YouTube"
    "com.google.android.apps.youtube.creator" -> "YT Studio"
    "com.instagram.android" -> "Instagram"
    "com.google.android.apps.messaging" -> "Messages"
    "com.android.mms" -> "SMS"
    "com.samsung.android.messaging" -> "Samsung Messages"
    else -> packageName.substringAfterLast('.')
}

@Composable
internal fun LiveWakeTelemetryPanel(
    wakeWordEnabled: Boolean,
    wakeWordActive: Boolean,
    wakeWordError: String?,
    wakeWordLastDetection: Long,
    microphonePermissionGranted: Boolean,
    onWakeWordEnabled: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val diagnosticPreferences = remember(context) {
        context.getSharedPreferences("zero_wake_diagnostics", Context.MODE_PRIVATE)
    }
    var wakeDiagnostic by remember(context) { mutableStateOf(WakeWordDiagnostics.latest(context)) }
    DisposableEffect(diagnosticPreferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            wakeDiagnostic = WakeWordDiagnostics.latest(context)
        }
        diagnosticPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { diagnosticPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    SettingsPanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Live Wake Telemetry", fontWeight = FontWeight.Bold)
                Text(
                    "Mic: ${if (microphonePermissionGranted) "Granted" else "Not Granted"} • Service: ${if (wakeWordActive) "Running" else "Stopped"}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "Last: ${if (wakeWordLastDetection > 0) DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(wakeWordLastDetection)) else "Never"}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            CapsuleAction(
                if (wakeWordEnabled) "Stop" else if (microphonePermissionGranted) "Start" else "Grant",
                selected = wakeWordEnabled,
                onClick = { onWakeWordEnabled(!wakeWordEnabled) },
            )
        }
        wakeWordError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        wakeDiagnostic?.let {
            Text(
                "Native wake checkpoint: $it",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SettingsPanel(content: @Composable ColumnScope.() -> Unit) {
    ZeroGlassCard {
        Column(verticalArrangement = Arrangement.spacedBy(0.dp), content = content)
    }
}

@Composable
private fun SettingsFeatureCard(
    title: String,
    summary: String,
    badge: String,
    enabled: Boolean = true,
    highlight: Boolean = false,
    borderColor: Color = Color.Unspecified,
    badgeColor: Color = MaterialTheme.colorScheme.primary,
    icon: String = "•",
    accentPurple: Boolean = false,
    modifier: Modifier = Modifier,
    trailingAction: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Column {
        ZeroSettingTile(
            title = title,
            subtitle = summary,
            icon = icon,
            accentPurple = accentPurple || highlight,
            status = badge,
            showChevron = trailingAction == null,
            onTrailingClick = trailingAction,
            enabled = enabled,
            onClick = onClick,
        )
        ZeroHairlineDivider()
    }
}

@Composable
private fun SettingsCategoryHeader(title: String) {
    Text(
        title,
        modifier = Modifier.padding(bottom = 4.dp),
        color = MaterialTheme.colorScheme.primary,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun SettingsToggle(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    ZeroSettingTile(
        title = title,
        subtitle = summary,
        icon = "◉",
        checked = checked,
        enabled = enabled,
        onClick = { onCheckedChange(!checked) },
    )
}

@Composable
private fun ActionPillRow(
    actions: List<Triple<String, Boolean, () -> Unit>>,
    enabled: Boolean = true,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { (label, selected, action) ->
            CapsuleAction(label, selected, enabled, action)
        }
    }
}

@Composable
private fun CapsuleAction(
    label: String,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(50),
        label = { Text(label, maxLines = 1, softWrap = false) },
    )
}
