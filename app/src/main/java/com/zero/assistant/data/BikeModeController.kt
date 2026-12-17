package com.zero.assistant.data

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

object BikeModeController {
    private const val PREFERENCES = "zero_bike_mode"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_BUSY_REPLY = "busy_reply"
    private const val KEY_LAST_CALL_NUMBER = "last_call_number"
    private const val KEY_LAST_CALL_TIME = "last_call_time"
    private const val TAG = "ZERO-BikeMode"
    private const val BUSY_REPLY_TEXT = "Abhi bike chala raha hoon, thodi der mein call karunga."

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun busyReplyEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_BUSY_REPLY, false)

    fun setEnabled(context: Context, enabled: Boolean, busyReply: Boolean) {
        check(
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, enabled)
                .putBoolean(KEY_BUSY_REPLY, enabled && busyReply)
                .commit(),
        ) { "Bike / Driving mode settings could not be saved." }
        if (enabled) {
            HardwareActivationSettings.setPocketProtectionEnabled(context, true)
        }
    }

    internal fun handlePhoneState(
        context: Context,
        intent: Intent,
        pendingResult: BroadcastReceiver.PendingResult,
    ) {
        if (!isEnabled(context) || intent.getStringExtra(TelephonyManager.EXTRA_STATE) != TelephonyManager.EXTRA_STATE_RINGING) {
            pendingResult.finish()
            return
        }
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER).orEmpty().trim()
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val previousNumber = preferences.getString(KEY_LAST_CALL_NUMBER, null)
        val previousTime = preferences.getLong(KEY_LAST_CALL_TIME, 0L)
        if (number == previousNumber && now - previousTime < CALL_DEDUPLICATION_MILLIS) {
            pendingResult.finish()
            return
        }
        preferences.edit().putString(KEY_LAST_CALL_NUMBER, number).putLong(KEY_LAST_CALL_TIME, now).apply()

        Thread {
            try {
                val vipConfig = runCatching { runBlocking { VipFilterRepository(context).config.first() } }
                    .onFailure { Log.w(TAG, "VIP settings could not be read for the incoming call.", it) }
                    .getOrDefault(VipFilterConfig())
                val callerName = lookupContactName(context, number)
                val isVip = number.isNotBlank() && (
                    vipConfig.vipSenders.any { matchesNumberOrName(it, number, callerName) }
                )
                val audioManager = context.getSystemService(android.media.AudioManager::class.java)
                val hasHeadsetRoute = audioManager?.isBluetoothScoOn == true || audioManager?.isWiredHeadsetOn == true
                val announcement = when {
                    callerName.isNotBlank() && hasHeadsetRoute -> "Bluetooth headset. Incoming call from $callerName."
                    callerName.isNotBlank() -> "Incoming call from $callerName."
                    hasHeadsetRoute -> "Bluetooth headset. Incoming call."
                    else -> "Incoming call. Please check your phone."
                }
                val announcer = NotificationVoiceAnnouncer(context)
                announcer.speak(announcement)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ announcer.close() }, ANNOUNCER_LIFETIME_MILLIS)
                if (!isVip && busyReplyEnabled(context)) sendBusyReply(context, number)
            } catch (failure: Exception) {
                Log.e(TAG, "Bike mode could not announce the incoming call.", failure)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private fun sendBusyReply(context: Context, number: String) {
        if (number.isBlank() || PhoneNumberUtils.isEmergencyNumber(number)) return
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "Whisper Busy Reply is enabled but SMS permission is denied.")
            return
        }
        try {
            val manager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.getSystemService(SmsManager::class.java)
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            } ?: error("No SMS service is available.")
            manager.sendTextMessage(number, null, BUSY_REPLY_TEXT, null, null)
        } catch (failure: Exception) {
            Log.e(TAG, "Whisper Busy Reply could not be queued.", failure)
        }
    }

    private fun lookupContactName(context: Context, number: String): String {
        if (number.isBlank() ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED
        ) return ""
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor -> cursor.firstString() }.orEmpty()
        } catch (failure: SecurityException) {
            Log.w(TAG, "Caller contact name is unavailable because contacts permission is denied.", failure)
            ""
        }
    }

    private fun Cursor.firstString(): String =
        if (moveToFirst()) getString(0).orEmpty() else ""

    private fun matchesNumberOrName(configured: String, number: String, name: String): Boolean {
        val normalized = configured.filter(Char::isDigit)
        val normalizedNumber = number.filter(Char::isDigit)
        return (normalized.length >= 7 && normalizedNumber.endsWith(normalized)) ||
            (name.isNotBlank() && configured.equals(name, ignoreCase = true))
    }

    const val PHONE_STATE_ACTION = "android.intent.action.PHONE_STATE"
    private const val CALL_DEDUPLICATION_MILLIS = 90_000L
    private const val ANNOUNCER_LIFETIME_MILLIS = 12_000L
}

class BikeModePhoneStateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BikeModeController.PHONE_STATE_ACTION) return
        val pendingResult = goAsync()
        BikeModeController.handlePhoneState(context.applicationContext, intent, pendingResult)
    }
}
