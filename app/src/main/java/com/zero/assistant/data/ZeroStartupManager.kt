package com.zero.assistant.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.zero.assistant.wakeword.ZeroWakeWordService
import com.zero.assistant.wakeword.BatteryOptimizationHelper
import com.zero.assistant.wakeword.WakeWordSettings

internal object ZeroStartupManager {
    fun startWakeWordServiceIfEnabled(context: Context): Boolean {
        val appContext = context.applicationContext
        if (!WakeWordSettings.enabled(appContext)) return false
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            WakeWordSettings.setActive(appContext, false, "Microphone permission is required to resume background listening.")
            return false
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            WakeWordSettings.setActive(appContext, false, "Notification permission is required to show listening controls.")
            return false
        }
        if (!BatteryOptimizationHelper.isIgnoring(appContext)) {
            WakeWordSettings.setEnabled(appContext, false)
            WakeWordSettings.setActive(
                appContext,
                false,
                "Battery optimization exemption is required to resume screen-off wake listening.",
            )
            return false
        }
        return ForegroundServiceGuard.startMicrophone(
            appContext,
            Intent(appContext, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_START),
        ).fold(
            onSuccess = { true },
            onFailure = {
                WakeWordSettings.setActive(appContext, false, it.message ?: "Android could not start background listening.")
                false
            },
        )
    }
}
