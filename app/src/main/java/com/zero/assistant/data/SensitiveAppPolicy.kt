package com.zero.assistant.data

import java.util.Locale

internal object SensitiveAppPolicy {
    private val protectedPackages = setOf(
        "com.android.vending",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp",
    )

    @Volatile
    var sensitiveForegroundApp = false
        private set

    fun isSensitivePackage(packageName: String?): Boolean {
        val normalized = packageName?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return normalized in protectedPackages ||
            normalized.contains("bank") ||
            normalized.contains("upi") ||
            normalized.contains("wallet")
    }

    fun updateForegroundPackage(packageName: String): Boolean {
        if (packageName.isNotBlank()) {
            sensitiveForegroundApp = isSensitivePackage(packageName)
        }
        return sensitiveForegroundApp
    }

    fun clearForegroundPackage() {
        sensitiveForegroundApp = false
    }
}
