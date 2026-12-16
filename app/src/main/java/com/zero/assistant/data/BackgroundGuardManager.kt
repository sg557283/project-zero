package com.zero.assistant.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

data class BackgroundGuardStatus(
    val batteryOptimizationExempt: Boolean,
    val smartPocketSleepEnabled: Boolean,
    val manufacturer: String,
    val model: String,
    val manufacturerGuidance: String,
)

class BackgroundGuardManager(context: Context) {
    private val appContext = context.applicationContext

    fun status(): BackgroundGuardStatus {
        val powerManager = appContext.getSystemService(PowerManager::class.java)
        val manufacturer = Build.MANUFACTURER.orEmpty().ifBlank { "Android" }
        return BackgroundGuardStatus(
            batteryOptimizationExempt = powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) == true,
            smartPocketSleepEnabled = smartPocketSleepEnabled(),
            manufacturer = manufacturer,
            model = Build.MODEL.orEmpty(),
            manufacturerGuidance = guidanceFor(manufacturer),
        )
    }

    fun smartPocketSleepEnabled(): Boolean = HardwareActivationSettings.smartPocketSleepEnabled(appContext)

    fun setSmartPocketSleepEnabled(enabled: Boolean) {
        HardwareActivationSettings.setSmartPocketSleepEnabled(appContext, enabled)
    }

    fun batteryOptimizationIntent(): Intent = if (status().batteryOptimizationExempt) {
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    } else {
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${appContext.packageName}"))
    }

    fun appBatterySettingsIntent(): Intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.parse("package:${appContext.packageName}"))

    private fun guidanceFor(manufacturer: String): String = when (manufacturer.lowercase(Locale.ROOT)) {
        "xiaomi", "redmi", "poco" -> "Settings › Apps › Permissions › Autostart: allow ZERO. In Battery saver, choose No restrictions."
        "realme", "oppo", "oneplus" -> "Settings › Apps › Auto launch: allow ZERO. Disable background freeze and set battery use to Unrestricted."
        "vivo", "iqoo" -> "Settings › Battery › Background power consumption: allow ZERO. Enable Autostart in iManager if available."
        "samsung" -> "Settings › Battery › Background usage limits: remove ZERO from Sleeping apps and allow background usage."
        else -> "Allow background activity for ZERO and set battery use to Unrestricted if your device offers that option."
    }
}