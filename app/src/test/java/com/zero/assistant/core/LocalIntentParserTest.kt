package com.zero.assistant.core

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalIntentParserTest {
    private val clock = Clock.fixed(Instant.parse("2025-01-01T12:00:00Z"), ZoneOffset.UTC)
    private val parser = LocalIntentParser(clock)

    @Test
    fun parsesScannerCameraAndVaultIntents() {
        assertEquals(AssistantIntent.OpenUpiScanner, parser.parse("Scan this QR code"))
        assertEquals(AssistantIntent.OpenCamera, parser.parse("Take a selfie"))
        assertEquals(AssistantIntent.OpenVault(), parser.parse("Open my vault"))
        assertEquals(AssistantIntent.OpenVault(locked = false), parser.parse("Unlock vault"))
    }

    @Test
    fun parsesFlashlightStateAndBrightnessLevel() {
        assertEquals(AssistantIntent.ToggleFlashlight(false), parser.parse("Turn the torch off"))
        assertEquals(AssistantIntent.ToggleFlashlight(true), parser.parse("Flashlight on"))
        assertEquals(AssistantIntent.AdjustBrightness(45), parser.parse("Set brightness to 45%"))
        assertEquals(AssistantIntent.AdjustBrightness(80), parser.parse("80 percent screen brightness"))
        assertEquals(AssistantIntent.CloudQuery("brightness max"), parser.parse("brightness max"))
        assertEquals(AssistantIntent.CloudQuery("brightness to 150%"), parser.parse("brightness to 150%"))
        assertEquals(AssistantIntent.AdjustBrightness(0, 10), parser.parse("brightness thoda badhao"))
        assertEquals(AssistantIntent.AdjustBrightness(0, -10), parser.parse("roshni kam karo"))
    }

    @Test
    fun parsesContactCallsAndAppLaunches() {
        assertEquals(AssistantIntent.CallContact("Rahul Sharma"), parser.parse("Call Rahul Sharma"))
        assertEquals(AssistantIntent.CallContact("Riya"), parser.parse("Riya ko call lagao"))
        assertEquals(AssistantIntent.OpenApp("WhatsApp"), parser.parse("Open WhatsApp"))
    }

    @Test
    fun routesScreenActionsBeforeGenericUpiAndCloudIntents() {
        assertEquals(AssistantIntent.CallNumberOnScreen, parser.parse("Screen wale number par call karo"))
        assertEquals(AssistantIntent.CallNumberOnScreen, parser.parse("Call number on screen"))
        assertEquals(AssistantIntent.PayUpiOnScreen, parser.parse("Is UPI par pay karo"))
        assertEquals(AssistantIntent.PayUpiOnScreen, parser.parse("Pay UPI on screen"))
        assertEquals(AssistantIntent.SaveScreenNote, parser.parse("Isko note mein save karo"))
        assertEquals(AssistantIntent.SaveScreenNote, parser.parse("Save this screen"))
        assertEquals(AssistantIntent.SummarizeScreen("Hindi"), parser.parse("Isko Hindi mein samjhao"))
        assertEquals(AssistantIntent.SummarizeScreen(), parser.parse("Summarize this screen"))
        assertEquals(AssistantIntent.DraftScreenReply("Iska reply likh do"), parser.parse("Iska reply likh do"))
        assertEquals(AssistantIntent.DraftScreenReply("Draft a reply"), parser.parse("Draft a reply"))
        assertEquals(
            AssistantIntent.ScreenContextQuery("What does this say?"),
            parser.parse("What does this say?"),
        )
        assertEquals(
            AssistantIntent.ScreenContextQuery("Isme price kya likha hai?"),
            parser.parse("Isme price kya likha hai?"),
        )
        assertEquals(AssistantIntent.OpenUpiScanner, parser.parse("Open the UPI scanner"))
        assertEquals(AssistantIntent.OpenUpiScanner, parser.parse("Pay UPI"))
    }

    @Test
    fun parsesConnectivityAndBatterySaverIntents() {
        assertEquals(
            AssistantIntent.ToggleConnectivity(ConnectivityType.WIFI, false),
            parser.parse("Turn Wi-Fi off"),
        )
        assertEquals(
            AssistantIntent.ToggleConnectivity(ConnectivityType.MOBILE_DATA, true),
            parser.parse("Enable mobile data"),
        )
        assertEquals(
            AssistantIntent.ToggleConnectivity(ConnectivityType.HOTSPOT, false),
            parser.parse("Disable hotspot"),
        )
        assertEquals(
            AssistantIntent.ToggleConnectivity(ConnectivityType.BLUETOOTH, true),
            parser.parse("Bluetooth on"),
        )
        assertEquals(
            AssistantIntent.ToggleConnectivity(ConnectivityType.MOBILE_DATA, false),
            parser.parse("Net band karo"),
        )
        assertEquals(
            AssistantIntent.ToggleConnectivity(ConnectivityType.MOBILE_DATA, true),
            parser.parse("Data chalu karo"),
        )
        assertEquals(AssistantIntent.EnableBatterySaver, parser.parse("Enable battery saver"))
        assertEquals(
            AssistantIntent.CloudQuery("Turn battery saver off"),
            parser.parse("Turn battery saver off"),
        )
    }

    @Test
    fun parsesHinglishRelativeDeviceAdjustmentsOffline() {
        assertEquals(AssistantIntent.ToggleFlashlight(true), parser.parse("Andhera ho raha hai light jalao"))
        assertEquals(AssistantIntent.ToggleFlashlight(true), parser.parse("Flash chalu kar"))
        assertEquals(AssistantIntent.AdjustVolume(10), parser.parse("Thoda volume badhao"))
        assertEquals(AssistantIntent.AdjustVolume(-10), parser.parse("Aawaz kam karo"))
        assertEquals(AssistantIntent.AdjustVolume(100), parser.parse("Full volume"))
        assertEquals(AssistantIntent.AdjustBrightness(0, -10), parser.parse("Brightness thodi kam kar do"))
        assertEquals(AssistantIntent.AdjustBrightness(0, 10), parser.parse("Screen bright karo"))
    }

    @Test
    fun asksForMissingWhatsAppMessageText() {
        assertEquals(
            AssistantIntent.SendWhatsAppMessage("Rahul Jio", "", sendImmediately = false),
            parser.parse("Rahul Jio ko WhatsApp par message bhejo"),
        )
        assertEquals(
            AssistantIntent.SendWhatsAppMessage("Rahul", "", sendImmediately = false),
            parser.parse("Send a WhatsApp message to Rahul"),
        )
    }

    @Test
    fun routesPersonalDocumentQuestionsToOfflineMemory() {
        assertEquals(
            AssistantIntent.RecallPersonalMemory("Meri train kis platform par hai?"),
            parser.parse("Meri train kis platform par hai?"),
        )
        assertEquals(
            AssistantIntent.RecallPersonalMemory("Kal pehla lecture kab hai?"),
            parser.parse("Kal pehla lecture kab hai?"),
        )
    }

    @Test
    fun parsesReminderTaskAndRelativeOrClockTime() {
        assertEquals(
            AssistantIntent.SetReminder("Call Sam", Instant.parse("2025-01-01T12:10:00Z").toEpochMilli()),
            parser.parse("Remind me to Call Sam in 10 minutes"),
        )
        assertEquals(
            AssistantIntent.SetReminder("take medicine", Instant.parse("2025-01-01T17:00:00Z").toEpochMilli()),
            parser.parse("reminder: take medicine at 5 pm"),
        )
        assertEquals(
            AssistantIntent.SetReminder("stretch", null),
            parser.parse("remind me to stretch"),
        )
    }

    @Test
    fun fallsBackToCloudForUnmatchedPrompts() {
        assertEquals(AssistantIntent.CloudQuery("What is the weather?"), parser.parse("What is the weather?"))
    }
}
