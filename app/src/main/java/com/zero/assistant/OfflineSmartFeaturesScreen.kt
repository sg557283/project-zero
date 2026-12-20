package com.zero.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.zero.assistant.core.AssistantIntent
import com.zero.assistant.data.ExpenseLedgerRepository
import com.zero.assistant.data.LedgerEntryEntity
import com.zero.assistant.data.PlaceZoneManager
import com.zero.assistant.data.PlaceZoneEntity
import com.zero.assistant.data.ScreenshotOcrIndexer
import com.zero.assistant.data.SosGuardianExecutor
import com.zero.assistant.data.IndexedCaptureEntity
import com.zero.assistant.data.BillDueReminder
import com.zero.assistant.data.SmsBillReminderParser
import com.zero.assistant.data.PlannerPreferences
import com.zero.assistant.core.ReminderRepository
import com.zero.assistant.data.AppFocusGuardManager
import com.zero.assistant.data.AppUsageTimerSummary
import com.zero.assistant.data.BikeModeController
import com.zero.assistant.data.BookmarkedAudioRecorder
import com.zero.assistant.data.RecordedSessionEntity
import com.zero.assistant.data.RecordingBookmarkEntity
import com.zero.assistant.data.ZeroAccessibilityService
import com.zero.assistant.ui.ZeroGlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OfflineSmartFeaturesScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ledgerRepository = remember(context) { ExpenseLedgerRepository(context) }
    val captureIndexer = remember(context) { ScreenshotOcrIndexer.get(context) }
    val zoneManager = remember(context) { PlaceZoneManager(context) }
    val sosExecutor = remember(context) { SosGuardianExecutor(context) }
    val billReminderParser = remember(context) {
        SmsBillReminderParser(context, ReminderRepository(PlannerPreferences(context)))
    }
    val appFocusGuard = remember(context) { AppFocusGuardManager(context) }
    val recordingManager = remember(context) { BookmarkedAudioRecorder(context) }
    val recentLedger = remember { mutableStateListOf<LedgerEntryEntity>() }
    val recentCaptures = remember { mutableStateListOf<IndexedCaptureEntity>() }
    val zones = remember { mutableStateListOf<PlaceZoneEntity>() }
    val billDueReminders = remember { mutableStateListOf<BillDueReminder>() }
    val appTimers = remember { mutableStateListOf<AppUsageTimerSummary>() }
    val recordingSessions = remember { mutableStateListOf<RecordedSessionEntity>() }
    val recordingBookmarks = remember { mutableStateListOf<RecordingBookmarkEntity>() }
    val initialSosConfig = remember { sosExecutor.configuration() }
    var ledgerSheetOpen by remember { mutableStateOf(false) }
    var sosEnabled by remember { mutableStateOf(initialSosConfig.enabled) }
    var triggerPhrase by remember { mutableStateOf(initialSosConfig.triggerPhrase) }
    var emergencyContacts by remember { mutableStateOf(initialSosConfig.emergencyContacts.joinToString("\n")) }
    var bloodGroup by remember { mutableStateOf(initialSosConfig.bloodGroup) }
    var medicalNote by remember { mutableStateOf(initialSosConfig.medicalNote) }
    var flashTorchOnSos by remember { mutableStateOf(initialSosConfig.flashTorchOnTrigger) }
    var zoneName by remember { mutableStateOf("") }
    var zoneAutoSilence by remember { mutableStateOf(false) }
    var zoneAutoWifi by remember { mutableStateOf(false) }
    var zoneMonitoring by remember { mutableStateOf(PlaceZoneManager.isMonitoring(context)) }
    var captureMessage by remember { mutableStateOf<String?>(null) }
    var zoneMessage by remember { mutableStateOf<String?>(null) }
    var sosMessage by remember { mutableStateOf<String?>(null) }
    var billMessage by remember { mutableStateOf<String?>(null) }
    var appTimerName by remember { mutableStateOf("") }
    var appTimerMinutes by remember { mutableStateOf("15") }
    var focusMinutes by remember { mutableStateOf("60") }
    var focusLockEnabled by remember { mutableStateOf(appFocusGuard.isFocusLockActive()) }
    var focusMessage by remember { mutableStateOf<String?>(null) }
    var recordingMessage by remember { mutableStateOf<String?>(null) }
    var selectedRecording by remember { mutableStateOf<RecordedSessionEntity?>(null) }
    var bikeModeEnabled by remember { mutableStateOf(BikeModeController.isEnabled(context)) }
    var busyReplyEnabled by remember { mutableStateOf(BikeModeController.busyReplyEnabled(context)) }
    var bikeMessage by remember { mutableStateOf<String?>(null) }

    fun scanBillMessages() {
        scope.launch(Dispatchers.IO) {
            val result = runCatching { billReminderParser.scanInboxAndSchedule() }
            withContext(Dispatchers.Main) {
                result.onSuccess { reminders ->
                    billDueReminders.clear()
                    billDueReminders.addAll(reminders)
                    val scheduled = reminders.size
                    billMessage = if (scheduled == 0) {
                        "No upcoming transactional bill or recharge due dates were found."
                    } else {
                        "Found $scheduled due-date message(s). Matching reminders were scheduled locally."
                    }
                }.onFailure { billMessage = it.message ?: "SMS bill scanning failed." }
            }
        }
    }

    fun refreshLocalLists() {
        scope.launch(Dispatchers.IO) {
            val entries = ledgerRepository.recentEntries()
            val captures = captureIndexer.recentBlocking()
            val savedZones = zoneManager.zonesBlocking()
            val timers = appFocusGuard.timers()
            val sessions = recordingManager.recentSessionsBlocking()
            withContext(Dispatchers.Main) {
                recentLedger.clear()
                recentLedger.addAll(entries)
                recentCaptures.clear()
                recentCaptures.addAll(captures)
                zones.clear()
                zones.addAll(savedZones)
                appTimers.clear()
                appTimers.addAll(timers)
                recordingSessions.clear()
                recordingSessions.addAll(sessions)
            }
        }
    }

    fun selectRecording(session: RecordedSessionEntity) {
        selectedRecording = session
        scope.launch(Dispatchers.IO) {
            val bookmarks = recordingManager.bookmarksBlocking(session.id)
            withContext(Dispatchers.Main) {
                recordingBookmarks.clear()
                recordingBookmarks.addAll(bookmarks)
            }
        }
    }

    fun runRecordingAction(intent: AssistantIntent) {
        try {
            recordingMessage = recordingManager.execute(intent)
            scope.launch {
                kotlinx.coroutines.delay(500)
                refreshLocalLists()
            }
        } catch (failure: Exception) {
            recordingMessage = failure.message ?: "Recording action could not be completed."
        }
    }

    fun saveCurrentZone() {
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                zoneManager.saveCurrentZoneBlocking(zoneName, zoneAutoSilence, zoneAutoWifi)
            }
            withContext(Dispatchers.Main) {
                zoneMessage = result.getOrElse { it.message ?: "The place could not be saved." }
                if (result.isSuccess) {
                    zoneName = ""
                    refreshLocalLists()
                }
            }
        }
    }

    LaunchedEffect(Unit) { refreshLocalLists() }

    val imagePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            captureMessage = captureIndexer.start().fold(
                { "Screenshot indexing is active while ZERO is in the foreground." },
                { it.message ?: "Offline screenshot indexing could not start." },
            )
            refreshLocalLists()
        } else {
            captureMessage = "Image permission was denied. Clipboard indexing remains available while ZERO is open."
        }
    }
    val sosPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val smsGranted = results[Manifest.permission.SEND_SMS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        sosMessage = if (smsGranted) {
            "SMS permission is ready. SOS messages are sent only to contacts you saved here."
        } else {
            "SMS permission was denied. SOS will not send messages until you grant it."
        }
    }
    val billSmsPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanBillMessages()
        else billMessage = "SMS access was denied. ZERO's other offline features remain available."
    }
    val recordingPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) runRecordingAction(AssistantIntent.StartBookmarkedRecording())
        else recordingMessage = "Microphone permission was denied. No recording was started."
    }
    val bikePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val phoneGranted = results[Manifest.permission.READ_PHONE_STATE] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val smsGranted = results[Manifest.permission.SEND_SMS] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        bikeMessage = when {
            phoneGranted && smsGranted -> "Caller access is ready. Busy replies remain disabled unless you explicitly turn them on."
            phoneGranted -> "Caller announcements are available; SMS busy replies need SMS permission."
            else -> "Caller ID permission was denied. Bike mode and VIP message announcements still work."
        }
    }
    val zonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            PlaceZoneManager.hasLocationPermission(context)
        if (locationGranted) {
            try {
                PlaceZoneManager.startMonitoring(context)
                zoneMonitoring = true
                zoneMessage = "Zone monitoring is active with an ongoing location notification."
            } catch (failure: Exception) {
                zoneMonitoring = false
                zoneMessage = failure.message ?: "Android could not start place-zone monitoring."
            }
        } else {
            zoneMessage = "Location permission was denied. Saved zones will not be monitored."
        }
    }
    val saveZonePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        val locationGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true ||
            PlaceZoneManager.hasLocationPermission(context)
        val nearbyWifiGranted = Build.VERSION.SDK_INT >= 33 &&
            (results[Manifest.permission.NEARBY_WIFI_DEVICES] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED)
        if (locationGranted || nearbyWifiGranted) {
            saveCurrentZone()
        } else {
            zoneMessage = "Location permission was denied. Grant location or connect to Wi-Fi before saving this place."
        }
    }

    Column(
        modifier = Modifier.padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Offline Smart Actions",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        Text(
            "All features in this section process data on this device. SMS scanning, caller access, and microphone recording are optional and permission-gated.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("App Timers & Study Focus Lock", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Timers count only while the selected app is in the foreground. Focus Lock blocks selected social apps; Phone, Maps, and ZERO stay available. Enable ZERO Accessibility for enforcement.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = appTimerName,
                    onValueChange = { appTimerName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Installed app (for example Instagram)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = appTimerMinutes,
                    onValueChange = { appTimerMinutes = it.filter(Char::isDigit).take(4) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Usage minutes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                FeatureCapsule("Set app timer") {
                    runCatching {
                        appFocusGuard.setTimer(appTimerName, appTimerMinutes.toInt())
                    }.onSuccess {
                        focusMessage = "${it.appLabel} timer set for ${appTimerMinutes} minutes."
                        appTimers.clear()
                        appTimers.addAll(appFocusGuard.timers())
                    }.onFailure { focusMessage = it.message ?: "The app timer could not be set." }
                }
                OutlinedTextField(
                    value = focusMinutes,
                    onValueChange = { focusMinutes = it.filter(Char::isDigit).take(4) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Study Focus minutes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                )
                FeatureCapsule(if (focusLockEnabled) "Turn Study Focus off" else "Start Study Focus") {
                    runCatching {
                        val enable = !focusLockEnabled
                        appFocusGuard.setFocusLock(enable, focusMinutes.toIntOrNull() ?: AppFocusGuardManager.DEFAULT_FOCUS_MINUTES)
                        focusLockEnabled = enable
                        ZeroAccessibilityService.activeInstance()?.refreshForegroundFocusGuard()
                    }.onFailure { focusMessage = it.message ?: "Study Focus Lock could not be changed." }
                }
                focusMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                appTimers.forEach { timer ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${timer.appLabel} · ${if (timer.expired) "expired" else "${timer.remainingMillis / 60_000L} min left"}",
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FeatureCapsule("Reset") {
                            appFocusGuard.removeTimer(timer.packageName)
                            appTimers.remove(timer)
                        }
                    }
                }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Lecture / Meeting Recorder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Records AAC audio only after you start it. Audio stays in app-private storage; voice bookmarks save the exact time and use an installed offline speech model for a recent transcript snippet.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FeatureCapsule("Start recording") {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            runRecordingAction(AssistantIntent.StartBookmarkedRecording())
                        } else recordingPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    FeatureCapsule("Stop") { runRecordingAction(AssistantIntent.StopBookmarkedRecording) }
                }
                FeatureCapsule("Bookmark important point") {
                    runRecordingAction(AssistantIntent.AddRecordingBookmark())
                }
                recordingMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                recordingSessions.filter { it.endedAt > 0L }.take(5).forEach { session ->
                    FeatureCapsule(
                        "${session.title} · ${formatRecordingOffset(session.durationMillis)}",
                    ) { selectRecording(session) }
                }
                selectedRecording?.let { session ->
                    BookmarkedRecordingPlayer(
                        session = session,
                        bookmarks = recordingBookmarks,
                        onError = { recordingMessage = it },
                    )
                }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bike / Driving HUD Mode", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Uses the existing notification listener for VIP messages and phone-state broadcasts for caller announcements. Android may hide caller numbers; auto-reply is optional and sends an SMS only to a non-VIP caller when number and permission are available.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                FilterChip(
                    selected = bikeModeEnabled,
                    onClick = {
                        runCatching {
                            bikeModeEnabled = !bikeModeEnabled
                            BikeModeController.setEnabled(context, bikeModeEnabled, busyReplyEnabled)
                        }.onFailure {
                            bikeModeEnabled = BikeModeController.isEnabled(context)
                            bikeMessage = it.message ?: "Bike mode could not be changed."
                        }
                    },
                    label = { Text(if (bikeModeEnabled) "Bike mode on · Pocket Guard active" else "Bike mode off") },
                )
                FilterChip(
                    selected = busyReplyEnabled,
                    onClick = {
                        busyReplyEnabled = !busyReplyEnabled
                        BikeModeController.setEnabled(context, bikeModeEnabled, busyReplyEnabled)
                    },
                    label = { Text("Whisper Busy Reply to non-VIP callers") },
                )
                FeatureCapsule("Grant optional caller / SMS access") {
                    val permissions = buildList {
                        add(Manifest.permission.READ_PHONE_STATE)
                        add(Manifest.permission.READ_CONTACTS)
                        if (busyReplyEnabled) add(Manifest.permission.SEND_SMS)
                    }
                    bikePermissionLauncher.launch(permissions.toTypedArray())
                }
                bikeMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Expense & Udhaar Ledger", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${recentLedger.size} recent entries saved locally. Say “120 rupaye auto ke kharch likh lo” or “Rahul par kitna baaki hai?”",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                FeatureCapsule("Open Capsule Ledger") { ledgerSheetOpen = true }
                recentLedger.take(3).forEach { entry ->
                    Text(
                        "${entry.category} · ${entry.personOrTitle} · ₹${formatAmount(entry.amount)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Bills & Recharges", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "SMS scanning is optional and happens only when you tap. OTP and promotional messages are ignored; matching due dates become local Planner reminders.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                FeatureCapsule("Scan bill SMS") {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED) {
                        scanBillMessages()
                    } else {
                        billSmsPermissionLauncher.launch(Manifest.permission.READ_SMS)
                    }
                }
                billMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                billDueReminders.take(8).forEach { due ->
                    Text(
                        "${due.billerName}${due.amount?.let { " · ₹$it" }.orEmpty()} · due ${due.dueDate}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Clipboard & Screenshot OCR Vault", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "${recentCaptures.count { it.isScreenshot }} screenshots and ${recentCaptures.count { !it.isScreenshot }} clipboard items indexed locally.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                FeatureCapsule("Allow Screenshot OCR") {
                    if (ScreenshotOcrIndexer.hasImagePermission(context)) {
                        captureMessage = captureIndexer.start().fold(
                            { "Screenshot indexing is active while ZERO is in the foreground." },
                            { it.message ?: "Offline screenshot indexing could not start." },
                        )
                        refreshLocalLists()
                    } else {
                        imagePermissionLauncher.launch(ScreenshotOcrIndexer.imagePermission())
                    }
                }
                FeatureCapsule("Refresh Local Index") {
                    val startResult = captureIndexer.start()
                    refreshLocalLists()
                    captureMessage = startResult.fold(
                        { "Refreshing the local screenshot and clipboard index." },
                        { it.message ?: "The local capture index could not start." },
                    )
                }
                captureMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                recentCaptures.take(4).forEach { capture ->
                    val preview = capture.extractedOcrText.replace(Regex("\\s+"), " ").take(100)
                    FeatureCapsule(
                        (if (capture.isScreenshot) "Screenshot · " else "Clipboard · ") +
                            preview.ifBlank { capture.uriOrText.takeLast(52) },
                    ) {
                        if (capture.isScreenshot) {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(capture.uriOrText))
                                        .setDataAndType(Uri.parse(capture.uriOrText), "image/*")
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION),
                                )
                            }.onFailure { captureMessage = it.message ?: "The screenshot could not be opened." }
                        }
                    }
                }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Offline Location / Wi-Fi Zones", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Optional foreground location service; a persistent notification stays visible. GPS uses a 150 m radius. Wi-Fi actions open Android’s Internet panel because Android blocks silent Wi-Fi toggles.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = zoneName,
                    onValueChange = { zoneName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Place name (Home, Office, College)") },
                    singleLine = true,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = zoneAutoSilence,
                        onClick = { zoneAutoSilence = !zoneAutoSilence },
                        label = { Text("Vibrate on entry") },
                    )
                    FilterChip(
                        selected = zoneAutoWifi,
                        onClick = { zoneAutoWifi = !zoneAutoWifi },
                        label = { Text("Wi-Fi panel on entry") },
                    )
                }
                FeatureCapsule("Save Current Place") {
                    if (PlaceZoneManager.hasLocationPermission(context)) {
                        saveCurrentZone()
                    } else {
                        val permissions = buildList {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
                        }
                        saveZonePermissionLauncher.launch(permissions.toTypedArray())
                    }
                }
                FeatureCapsule(if (zoneMonitoring) "Stop Zone Monitoring" else "Enable Zone Monitoring") {
                    if (zoneMonitoring) {
                        PlaceZoneManager.stopMonitoring(context)
                        zoneMonitoring = false
                        zoneMessage = "Place-zone monitoring is off."
                    } else {
                        val permissions = buildList {
                            add(Manifest.permission.ACCESS_FINE_LOCATION)
                            add(Manifest.permission.ACCESS_COARSE_LOCATION)
                            if (Build.VERSION.SDK_INT >= 33) {
                                add(Manifest.permission.POST_NOTIFICATIONS)
                                add(Manifest.permission.NEARBY_WIFI_DEVICES)
                            }
                        }
                        zonePermissionLauncher.launch(permissions.toTypedArray())
                    }
                }
                zoneMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                zones.forEach { zone ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${zone.name} · ${if (zone.hasLocation) "GPS" else "Wi-Fi"}${if (zone.wifiSsid != null) " + Wi-Fi" else ""}",
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FeatureCapsule("Remove") {
                            scope.launch(Dispatchers.IO) {
                                zoneManager.deleteZoneBlocking(zone.id)
                                refreshLocalLists()
                            }
                        }
                    }
                }
            }
        }

        ZeroGlassCard {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("SOS & Safety Guardian", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Opt-in offline voice trigger. SOS sends carrier SMS only to the 1–3 numbers saved below; last-known location is included when permitted. Silent trigger skips the on-screen alert.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = triggerPhrase,
                    onValueChange = { triggerPhrase = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Secret trigger phrase") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = emergencyContacts,
                    onValueChange = { emergencyContacts = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Emergency phone numbers (1–3, one per line)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    minLines = 2,
                )
                OutlinedTextField(
                    value = bloodGroup,
                    onValueChange = { bloodGroup = it.take(240) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Blood group (optional)") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = medicalNote,
                    onValueChange = { medicalNote = it.take(240) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Medical note (optional)") },
                    minLines = 2,
                )
                FilterChip(
                    selected = flashTorchOnSos,
                    onClick = { flashTorchOnSos = !flashTorchOnSos },
                    label = { Text("Turn on torch when SOS is triggered") },
                )
                FilterChip(
                    selected = sosEnabled,
                    onClick = { sosEnabled = !sosEnabled },
                    label = { Text(if (sosEnabled) "SOS enabled" else "SOS disabled") },
                )
                FeatureCapsule("Save SOS Settings") {
                    try {
                        sosExecutor.saveConfiguration(
                            enabled = sosEnabled,
                            triggerPhrase = triggerPhrase,
                            contactsInput = emergencyContacts,
                            bloodGroup = bloodGroup,
                            medicalNote = medicalNote,
                            flashTorchOnTrigger = flashTorchOnSos,
                        )
                        sosMessage = if (sosEnabled) "SOS is enabled. Say “$triggerPhrase” to send the alert." else "SOS settings saved and the voice trigger is disabled."
                    } catch (failure: IllegalArgumentException) {
                        sosMessage = failure.message ?: "SOS settings are invalid."
                    } catch (failure: IllegalStateException) {
                        sosMessage = failure.message ?: "SOS settings could not be saved."
                    }
                }
                FeatureCapsule("Grant SMS & Location Permissions") {
                    val permissions = buildList {
                        add(Manifest.permission.SEND_SMS)
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                        if (flashTorchOnSos) add(Manifest.permission.CAMERA)
                    }
                    sosPermissionLauncher.launch(permissions.toTypedArray())
                }
                sosMessage?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    if (ledgerSheetOpen) {
        ModalBottomSheet(onDismissRequest = { ledgerSheetOpen = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Capsule Ledger", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (recentLedger.isEmpty()) {
                    Text("No entries yet. Say “120 rupaye auto ke kharch likh lo” to add one offline.")
                } else {
                    recentLedger.take(30).forEach { entry ->
                        val typeLabel = when (entry.type) {
                            "UDHAAR_GIVEN" -> "Udhaar given"
                            "UDHAAR_TAKEN" -> "Udhaar taken"
                            else -> "Expense"
                        }
                        Text(
                            "$typeLabel · ${entry.personOrTitle} · ${entry.category} · ₹${formatAmount(entry.amount)} · " +
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.timestamp)),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                FeatureCapsule("Refresh Ledger") { refreshLocalLists() }
            }
        }
    }
}

@Composable
internal fun FeatureCapsule(label: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Text(label, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1)
    }
}

private fun formatAmount(amount: Double): String =
    if (amount % 1.0 == 0.0) amount.toLong().toString() else String.format("%.2f", amount)
