package com.zero.assistant.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zero.assistant.R

data class SosGuardianConfig(
    val enabled: Boolean,
    val triggerPhrase: String,
    val emergencyContacts: List<String>,
    val bloodGroup: String,
    val medicalNote: String,
    val flashTorchOnTrigger: Boolean,
)

class SosGuardianExecutor(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun configuration(): SosGuardianConfig = SosGuardianConfig(
        enabled = preferences.getBoolean(KEY_ENABLED, false),
        triggerPhrase = preferences.getString(KEY_TRIGGER_PHRASE, DEFAULT_TRIGGER_PHRASE)
            ?.trim()
            ?.ifBlank { DEFAULT_TRIGGER_PHRASE }
            ?: DEFAULT_TRIGGER_PHRASE,
        emergencyContacts = preferences.getString(KEY_CONTACTS, "")
            .orEmpty()
            .split(Regex("[,;\\n]+"))
            .map(String::trim)
            .filter(String::isNotBlank),
        bloodGroup = preferences.getString(KEY_BLOOD_GROUP, "").orEmpty(),
        medicalNote = preferences.getString(KEY_MEDICAL_NOTE, "").orEmpty(),
        flashTorchOnTrigger = preferences.getBoolean(KEY_FLASH_TORCH, false),
    )

    fun triggerPhrase(): String = configuration().triggerPhrase

    fun saveConfiguration(
        enabled: Boolean,
        triggerPhrase: String,
        contactsInput: String,
        bloodGroup: String,
        medicalNote: String,
        flashTorchOnTrigger: Boolean,
    ) {
        val phrase = triggerPhrase.trim()
        require(phrase.length >= MIN_TRIGGER_PHRASE_LENGTH) {
            "The SOS phrase must contain at least $MIN_TRIGGER_PHRASE_LENGTH characters."
        }
        val contacts = contactsInput
            .split(Regex("[,;\\n]+"))
            .map(::normalizePhoneNumber)
            .filter(String::isNotBlank)
            .distinct()
        require(contacts.size <= MAX_CONTACTS) { "Save no more than $MAX_CONTACTS emergency contacts." }
        require(!enabled || contacts.isNotEmpty()) { "Add at least one emergency contact before enabling SOS." }
        require(contacts.all(::isValidPhoneNumber)) { "Enter each emergency contact as a phone number with 7–15 digits." }
        require(bloodGroup.length <= MAX_MEDICAL_CHARS && medicalNote.length <= MAX_MEDICAL_CHARS) {
            "Keep medical details under $MAX_MEDICAL_CHARS characters."
        }
        check(
            preferences.edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putString(KEY_TRIGGER_PHRASE, phrase)
                .putString(KEY_CONTACTS, contacts.joinToString("\n"))
                .putString(KEY_BLOOD_GROUP, bloodGroup.trim())
                .putString(KEY_MEDICAL_NOTE, medicalNote.trim())
                .putBoolean(KEY_FLASH_TORCH, flashTorchOnTrigger)
                .commit(),
        ) { "SOS Guardian settings could not be saved." }
    }

    fun sendSos(silentMode: Boolean): String {
        val config = configuration()
        check(config.enabled) { "SOS Guardian is off. Configure contacts and enable it in Settings first." }
        check(config.emergencyContacts.isNotEmpty()) { "SOS Guardian has no saved emergency contacts." }
        check(
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED,
        ) { "SMS permission is needed. Grant it in SOS & Safety Guardian settings before using the voice trigger." }

        val location = lastKnownLocation()
        val message = buildMessage(config, location)
        val smsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appContext.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        } ?: error("No SMS service is available on this device.")

        var deliveredTo = 0
        val failures = mutableListOf<String>()
        config.emergencyContacts.forEach { phoneNumber ->
            try {
                val parts = smsManager.divideMessage(message)
                if (parts.size == 1) {
                    smsManager.sendTextMessage(phoneNumber, null, message, null, null)
                } else {
                    smsManager.sendMultipartTextMessage(phoneNumber, null, parts, null, null)
                }
                deliveredTo += 1
            } catch (failure: Exception) {
                Log.e(TAG, "SOS message could not be queued for a configured contact.", failure)
                failures += phoneNumber
            }
        }
        if (deliveredTo == 0) error("SOS SMS could not be queued for any emergency contact.")

        if (config.flashTorchOnTrigger) {
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                TorchController.set(appContext, true)
                    .onFailure { Log.w(TAG, "SOS torch beacon could not be started.", it) }
            } else {
                Log.w(TAG, "SOS torch option is enabled but camera permission is not granted.")
            }
        }
        if (!silentMode) showEmergencyInfo(config, location)

        val sentMessage = if (location == null) {
            "SOS SMS queued for $deliveredTo emergency contact(s). Location was unavailable."
        } else {
            "SOS SMS queued for $deliveredTo emergency contact(s) with your last-known location."
        }
        return if (failures.isEmpty()) {
            if (silentMode) "Silent SOS SMS queued for $deliveredTo emergency contact(s)." else sentMessage
        } else {
            "$sentMessage ${failures.size} contact(s) could not be reached."
        }
    }

    private fun lastKnownLocation(): Location? {
        if (!hasLocationPermission()) return null
        val locationManager = appContext.getSystemService(LocationManager::class.java) ?: return null
        return runCatching {
            locationManager.getProviders(true)
                .filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
                .mapNotNull(locationManager::getLastKnownLocation)
                .maxByOrNull(Location::getTime)
        }.onFailure { Log.w(TAG, "SOS could not read last-known location.", it) }.getOrNull()
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun buildMessage(config: SosGuardianConfig, location: Location?): String = buildString {
        append("ZERO SOS: I need help.")
        if (location != null) {
            append(" Last known location: https://maps.google.com/?q=")
            append(location.latitude)
            append(',')
            append(location.longitude)
        } else {
            append(" Location unavailable.")
        }
        if (config.bloodGroup.isNotBlank()) append(" Blood group: ${config.bloodGroup}.")
        if (config.medicalNote.isNotBlank()) append(" Medical note: ${config.medicalNote.take(MAX_MEDICAL_CHARS)}.")
        append(" Please call me.")
    }

    private fun showEmergencyInfo(config: SosGuardianConfig, location: Location?) {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = android.app.NotificationChannel(
                SOS_CHANNEL_ID,
                "ZERO SOS Guardian",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                description = "Emergency information from the offline SOS Guardian."
            }
            appContext.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Emergency information notification was not shown because notification permission is missing.")
            return
        }
        val details = listOfNotNull(
            config.bloodGroup.takeIf(String::isNotBlank)?.let { "Blood group: $it" },
            config.medicalNote.takeIf(String::isNotBlank),
            location?.let { "Last location: ${it.latitude}, ${it.longitude}" },
        ).joinToString(" • ").ifBlank { "ZERO SOS was triggered." }
        val notification = NotificationCompat.Builder(appContext, SOS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_zero)
            .setContentTitle("ZERO SOS • Emergency information")
            .setContentText(details)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(false)
            .build()
        runCatching {
            NotificationManagerCompat.from(appContext).notify(SOS_NOTIFICATION_ID, notification)
        }.onFailure { Log.e(TAG, "Emergency information notification could not be shown.", it) }
    }

    private fun normalizePhoneNumber(value: String): String =
        value.trim().filterIndexed { index, char -> char.isDigit() || char == '+' && index == 0 }

    private fun isValidPhoneNumber(value: String): Boolean {
        val digits = value.count(Char::isDigit)
        return digits in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS &&
            (value.firstOrNull() != '+' || value.drop(1).all(Char::isDigit))
    }

    companion object {
        const val DEFAULT_TRIGGER_PHRASE = "Code Red"
        private const val TAG = "ZERO-SOS"
        private const val PREFERENCES = "zero_sos_guardian"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_TRIGGER_PHRASE = "trigger_phrase"
        private const val KEY_CONTACTS = "contacts"
        private const val KEY_BLOOD_GROUP = "blood_group"
        private const val KEY_MEDICAL_NOTE = "medical_note"
        private const val KEY_FLASH_TORCH = "flash_torch"
        private const val MAX_CONTACTS = 3
        private const val MIN_TRIGGER_PHRASE_LENGTH = 3
        private const val MAX_MEDICAL_CHARS = 240
        private const val MIN_PHONE_DIGITS = 7
        private const val MAX_PHONE_DIGITS = 15
        private const val SOS_CHANNEL_ID = "zero_offline_sos"
        private const val SOS_NOTIFICATION_ID = 7920
    }
}
