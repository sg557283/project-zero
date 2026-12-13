package com.zero.assistant.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.zero.assistant.MainActivity
import com.zero.assistant.core.AssistantIntent
import com.zero.assistant.core.ConnectivityType
import com.zero.assistant.core.PlannerReminder
import com.zero.assistant.core.ReminderRepository
import java.time.Instant
import java.time.ZoneId
import java.text.Normalizer
import java.util.Locale

sealed interface IntentActionResult {
    data class Completed(val message: String) : IntentActionResult
    data class NeedsUserAction(val message: String) : IntentActionResult
}

class IntentActionExecutor(context: Context) {
    private val appContext = context.applicationContext

    fun execute(intent: AssistantIntent): IntentActionResult = when (intent) {
        is AssistantIntent.ToggleFlashlight -> toggleFlashlight(intent.turnOn)
        is AssistantIntent.AdjustBrightness -> adjustBrightness(intent.levelPercent)
        is AssistantIntent.ToggleConnectivity -> openConnectivityPanel(intent.type)
        AssistantIntent.EnableBatterySaver -> openSettings(Settings.ACTION_BATTERY_SAVER_SETTINGS, "Opening battery saver settings.")
        AssistantIntent.OpenUpiScanner -> openPage("Scanner", "Opening ZERO's QR scanner.")
        AssistantIntent.OpenCamera -> launch(Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Opening the camera.")
        is AssistantIntent.SetReminder -> setReminder(intent)
        is AssistantIntent.CallContact -> callContact(intent.name)
        is AssistantIntent.OpenApp -> openApp(intent.name)
        is AssistantIntent.SendWhatsAppMessage -> sendWhatsApp(intent)
        is AssistantIntent.OpenVault -> openPage("Vault", "Opening ZERO Vault.")
        is AssistantIntent.CloudQuery -> IntentActionResult.NeedsUserAction("This request needs an online answer.")
    }

    private fun toggleFlashlight(enabled: Boolean): IntentActionResult {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            return IntentActionResult.NeedsUserAction("Camera permission is needed to control the flashlight. Open ZERO to grant it.")
        }
        val cameraManager = appContext.getSystemService(CameraManager::class.java)
            ?: return IntentActionResult.Completed("Flashlight hardware is unavailable.")
        val cameraId = runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrElse { return IntentActionResult.Completed("Flashlight could not be accessed: ${it.message.orEmpty()}") }
            ?: return IntentActionResult.Completed("This device has no flashlight.")
        return runCatching {
            cameraManager.setTorchMode(cameraId, enabled)
            IntentActionResult.Completed(if (enabled) "Flashlight on." else "Flashlight off.")
        }.getOrElse {
            IntentActionResult.Completed("Flashlight could not be changed. Close the camera and try again.")
        }
    }

    private fun adjustBrightness(intent: AssistantIntent.AdjustBrightness): IntentActionResult {
        if (!Settings.System.canWrite(appContext)) {
            val settingsIntent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${appContext.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return launch(settingsIntent, "Allow ZERO to modify system settings, then repeat the brightness command.")
        }
        val currentRaw = runCatching {
            Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(DEFAULT_BRIGHTNESS)
        val targetPercent = if (intent.relativeDeltaPercent != 0) {
            (currentRaw * 100 / MAX_BRIGHTNESS + intent.relativeDeltaPercent).coerceIn(0, 100)
        } else intent.levelPercent.coerceIn(0, 100)
        val level = targetPercent * MAX_BRIGHTNESS / 100
        return runCatching {
            check(Settings.System.putInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, level))
            IntentActionResult.Completed("Screen brightness set to $targetPercent percent.")
        }.getOrElse { IntentActionResult.Completed("Brightness could not be changed: ${it.message.orEmpty()}") }
    }

    private fun callContact(name: String): IntentActionResult {
        val requestedName = name.trim()
        if (requestedName.isBlank()) return IntentActionResult.NeedsUserAction("Say the contact's name before asking ZERO to call.")
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return IntentActionResult.NeedsUserAction("Contacts permission is needed to find $requestedName. Open ZERO's app permissions and allow Contacts.")
        }
        val filterUri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(requestedName))
        val matches = runCatching {
            appContext.contentResolver.query(
                filterUri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
                null,
                null,
                null,
            )?.use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        val displayName = cursor.getString(0).orEmpty()
                        val number = cursor.getString(1).orEmpty()
                        if (number.isNotBlank()) add(displayName to number)
                    }
                }
            }.orEmpty()
        }.getOrElse { return IntentActionResult.Completed("Contacts could not be searched: ${it.message.orEmpty()}") }
        val best = matches.maxByOrNull { (displayName, _) -> nameMatchScore(requestedName, displayName) }
            ?.takeIf { (displayName, _) -> nameMatchScore(requestedName, displayName) >= MIN_CONTACT_MATCH_SCORE }
            ?: return IntentActionResult.Completed("I couldn't find $requestedName in your contacts.")
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", best.second, null))
        return launch(dialIntent, "Found ${best.first}. Review the number in your dialer before calling.")
    }

    private fun openApp(requestedName: String): IntentActionResult {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val best = runCatching {
            appContext.packageManager.queryIntentActivities(launcherIntent, 0)
                .mapNotNull { resolveInfo ->
                    val label = resolveInfo.loadLabel(appContext.packageManager)?.toString().orEmpty()
                    val packageName = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                    val launchIntent = appContext.packageManager.getLaunchIntentForPackage(packageName) ?: return@mapNotNull null
                    Triple(label, launchIntent, nameMatchScore(requestedName, label))
                }
                .maxByOrNull { it.third }
        }.getOrNull() ?: return IntentActionResult.Completed("I couldn't find an installed app named $requestedName.")
        if (best.third < MIN_APP_MATCH_SCORE) return IntentActionResult.Completed("I couldn't find an installed app named $requestedName.")
        best.second.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launch(best.second, "Opening ${best.first}.")
    }

    private fun nameMatchScore(requested: String, candidate: String): Int {
        val wanted = normalizeName(requested)
        val actual = normalizeName(candidate)
        if (wanted.isBlank() || actual.isBlank()) return 0
        if (wanted == actual) return 100
        if (actual.startsWith(wanted) || wanted.startsWith(actual)) return 85
        if (actual.contains(wanted) || wanted.contains(actual)) return 75
        val requestedWords = wanted.split(' ')
        val candidateWords = actual.split(' ')
        val matched = requestedWords.count { word -> candidateWords.any { candidateWord ->
            candidateWord.startsWith(word) || editDistanceAtMostTwo(word, candidateWord)
        } }
        return if (matched == requestedWords.size) 60 + matched else 0
    }

    private fun normalizeName(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    private fun editDistanceAtMostTwo(first: String, second: String): Boolean {
        if (kotlin.math.abs(first.length - second.length) > 2) return false
        var previous = IntArray(second.length + 1) { it }
        first.forEachIndexed { index, firstChar ->
            val current = IntArray(second.length + 1)
            current[0] = index + 1
            second.forEachIndexed { secondIndex, secondChar ->
                current[secondIndex + 1] = minOf(
                    current[secondIndex] + 1,
                    previous[secondIndex + 1] + 1,
                    previous[secondIndex] + if (firstChar == secondChar) 0 else 1,
                )
            }
            previous = current
        }
        return previous.last() <= 2
    }

    private fun openConnectivityPanel(type: ConnectivityType): IntentActionResult {
        val panelAction = when (type) {
            ConnectivityType.WIFI -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
            ConnectivityType.MOBILE_DATA -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
            ConnectivityType.HOTSPOT -> Settings.ACTION_TETHER_SETTINGS
            ConnectivityType.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
        }
        val detail = when (type) {
            ConnectivityType.WIFI -> "Wi-Fi"
            ConnectivityType.MOBILE_DATA -> "internet connectivity"
            ConnectivityType.HOTSPOT -> "hotspot"
            ConnectivityType.BLUETOOTH -> "Bluetooth"
        }
        return openSettings(panelAction, "Opening $detail settings. Android requires you to confirm this change.")
    }

    private fun sendWhatsApp(intent: AssistantIntent.SendWhatsAppMessage): IntentActionResult {
        val controller = LockscreenBotController(appContext)
        if (controller.isLocked()) {
            controller.safelyExecute(intent) { }
            return IntentActionResult.NeedsUserAction("Unlock your phone to send the WhatsApp message to ${intent.recipientName}.")
        }
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return IntentActionResult.NeedsUserAction("Contacts permission is needed to find ${intent.recipientName}. Open ZERO's app permissions and allow Contacts.")
        }
        val handler = WhatsAppActionHandler(appContext)
        val target = try {
            handler.resolveTarget(intent.recipientName)
        } catch (_: SecurityException) {
            return IntentActionResult.NeedsUserAction("Contacts permission was revoked. Allow Contacts in ZERO's app permissions and try again.")
        } ?: return IntentActionResult.Completed("I could not find ${intent.recipientName} in your contacts.")
        return handler.launchChat(target, intent.messageBody).fold(
            onSuccess = ::IntentActionResult.Completed,
            onFailure = { IntentActionResult.NeedsUserAction(it.message ?: "WhatsApp could not open.") },
        )
    }

    private fun setReminder(intent: AssistantIntent.SetReminder): IntentActionResult {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return IntentActionResult.NeedsUserAction("Allow notifications for ZERO to receive reminders. Open ZERO's notification permission settings, then repeat this reminder.")
        }
        val triggerAt = intent.timeMillis
            ?: return IntentActionResult.NeedsUserAction("When should I remind you to ${intent.task}?")
        if (triggerAt <= System.currentTimeMillis()) {
            return IntentActionResult.NeedsUserAction("That reminder time has passed. Please choose a future time.")
        }
        val localDateTime = Instant.ofEpochMilli(triggerAt).atZone(ZoneId.systemDefault()).toLocalDateTime().toString()
        return runCatching {
            val repository = ReminderRepository(PlannerPreferences(appContext))
            val reminder = PlannerReminder(title = intent.task, localDateTime = localDateTime)
            repository.save(reminder)
            ReminderScheduler(appContext, repository).schedule(reminder)
            IntentActionResult.Completed("Reminder set: ${intent.task}.")
        }.getOrElse { IntentActionResult.Completed("Reminder could not be saved: ${it.message.orEmpty()}") }
    }

    private fun openPage(page: String, message: String): IntentActionResult =
        launch(
            Intent(appContext, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(ActionExecutor.EXTRA_OPEN_PAGE, page),
            message,
        )

    private fun openSettings(action: String, message: String): IntentActionResult =
        launch(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), message)

    private fun launch(intent: Intent, message: String): IntentActionResult = runCatching {
        val launchIntent = intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (launchIntent.resolveActivity(appContext.packageManager) == null) {
            IntentActionResult.Completed("The requested Android screen is unavailable on this device.")
        } else {
            appContext.startActivity(launchIntent)
            IntentActionResult.Completed(message)
        }
    }.getOrElse { IntentActionResult.Completed("Could not open the requested Android screen: ${it.message.orEmpty()}") }

    private companion object {
        const val MAX_BRIGHTNESS = 255
        const val DEFAULT_BRIGHTNESS = 128
        const val MIN_CONTACT_MATCH_SCORE = 55
        const val MIN_APP_MATCH_SCORE = 60
    }
}