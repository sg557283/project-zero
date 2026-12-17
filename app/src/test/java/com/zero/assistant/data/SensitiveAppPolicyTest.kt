package com.zero.assistant.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensitiveAppPolicyTest {
    @Test
    fun protectsPlayInstallerAndIndianPaymentPackages() {
        listOf(
            "com.android.vending",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp",
        ).forEach { assertTrue(SensitiveAppPolicy.isSensitivePackage(it)) }
    }

    @Test
    fun protectsBankUpiAndWalletPackageNamesCaseInsensitively() {
        listOf("com.example.bankapp", "com.example.UPI.payments", "com.example.wallet").forEach {
            assertTrue(SensitiveAppPolicy.isSensitivePackage(it))
        }
    }

    @Test
    fun leavesOrdinaryAppsUnrestricted() {
        assertFalse(SensitiveAppPolicy.isSensitivePackage("com.android.chrome"))
        assertFalse(SensitiveAppPolicy.isSensitivePackage(null))
    }
}
