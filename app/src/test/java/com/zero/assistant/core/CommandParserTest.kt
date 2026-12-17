package com.zero.assistant.core

import org.junit.Assert.assertEquals
import org.junit.Test

class CommandParserTest {
    @Test fun parsesEnglishAppCommand() {
        assertEquals(AssistantCommand.OpenApp(AppTarget.YouTube), CommandParser.parse("Open YouTube"))
    }

    @Test fun routesWiFiAndWirelessCommandsToAndroidSettings() {
        listOf(
            "wireless",
            "open wireless",
            "open Wi-Fi settings",
            "turn wireless on",
            "turn off wifi",
            "disable Wi-Fi",
        ).forEach { command ->
            assertEquals(command, AssistantCommand.OpenSystemSettings("wifi"), CommandParser.parse(command))
        }
    }

    @Test fun parsesHinglishAppCommand() {
        assertEquals(AssistantCommand.OpenApp(AppTarget.YouTube), CommandParser.parse("YouTube kholo"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.WhatsApp), CommandParser.parse("WhatsApp kholo"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Settings), CommandParser.parse("Settings kholo"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Camera), CommandParser.parse("Camera kholo"))
    }

    @Test fun parsesHindiScriptCommands() {
        assertEquals(AssistantCommand.TellTime, CommandParser.parse("अभी कितने बजे हैं?"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.YouTube), CommandParser.parse("यूट्यूब खोलो"))
        assertEquals(AssistantCommand.SetFlashlight(true), CommandParser.parse("टॉर्च चालू करो"))
        assertEquals(AssistantCommand.SetFlashlight(false), CommandParser.parse("टॉर्च बंद करो"))
    }

    @Test fun parsesTorchCommands() {
        assertEquals(AssistantCommand.SetFlashlight(true), CommandParser.parse("Torch chalu karo"))
        assertEquals(AssistantCommand.SetFlashlight(false), CommandParser.parse("Torch band karo"))
        assertEquals(AssistantCommand.SetFlashlight(true), CommandParser.parse("Turn flashlight on"))
        assertEquals(AssistantCommand.SetFlashlight(false), CommandParser.parse("Turn flashlight off"))
        assertEquals(AssistantCommand.ToggleFlashlight, CommandParser.parse("flashlight"))
        assertEquals(AssistantCommand.ToggleFlashlight, CommandParser.parse("टॉर्च"))
    }

    @Test fun parsesBareSupportedAppNames() {
        assertEquals(AssistantCommand.OpenApp(AppTarget.YouTube), CommandParser.parse("YouTube"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Music), CommandParser.parse("music"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Calculator), CommandParser.parse("calculator"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Scanner), CommandParser.parse("scanner"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Vault), CommandParser.parse("Vault"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Settings), CommandParser.parse("settings"))
    }

    @Test fun toggleStateAndDuplicateRulesAreSafe() {
        assertEquals(true, UniversalCommandActions.toggleFlashlight(false))
        assertEquals(false, UniversalCommandActions.toggleFlashlight(true))
        assertEquals(null, UniversalCommandActions.toggleFlashlight(null))
        assertEquals(false, UniversalCommandActions.shouldExecute("torch", "torch", 1_000L, 0L, 1_500L))
        assertEquals(true, UniversalCommandActions.shouldExecute("torch", "torch", 2_000L, 0L, 1_500L))
    }

    @Test fun parsesTimeInEnglishAndHinglish() {
        assertEquals(AssistantCommand.TellTime, CommandParser.parse("What time is it?"))
        assertEquals(AssistantCommand.TellTime, CommandParser.parse("Abhi kitne baje hain?"))
    }

    @Test fun parsesBatteryStatusInEnglishAndHindi() {
        assertEquals(AssistantCommand.BatteryStatus, CommandParser.parse("battery status"))
        assertEquals(AssistantCommand.BatteryStatus, CommandParser.parse("बैटरी कितनी है"))
    }

    @Test fun parsesConfirmedCallTargetsButRejectsShortNumbers() {
        assertEquals(AssistantCommand.CallNumber("+15551234567"), CommandParser.parse("call +1 (555) 123-4567"))
        assertEquals(AssistantCommand.CallNumber("1234567890"), CommandParser.parse("dial 123 456 7890"))
        assertEquals(AssistantCommand.Unsupported, CommandParser.parse("call 911"))
    }

    @Test fun parsesLocalNotesPlannerAndShortcutCommands() {
        assertEquals(AssistantCommand.SaveNote("buy milk"), CommandParser.parse("note buy milk"))
        assertEquals(AssistantCommand.DraftReminder("call Sam"), CommandParser.parse("remind me to call Sam"))
        assertEquals(AssistantCommand.ShowPlanner, CommandParser.parse("show today's tasks"))
        assertEquals(AssistantCommand.ShowNotes, CommandParser.parse("show notes"))
        assertEquals(AssistantCommand.RunShortcut("morning routine"), CommandParser.parse("run Morning Routine"))
    }

    @Test fun parsesYouTubeSearchAndWhatsAppMessageDrafts() {
        assertEquals(AssistantCommand.SearchYouTube("Shreeyansh"), CommandParser.parse("Open YouTube and search for Shreeyansh"))
        assertEquals(
            AssistantCommand.DraftWhatsAppMessage("Mamma", "I’m coming home early."),
            CommandParser.parse("Open WhatsApp and text Mamma: I’m coming home early."),
        )
        assertEquals(
            AssistantCommand.DraftWhatsAppMessage("Mamma", "Main ghar aa rahi hoon"),
            CommandParser.parse("WhatsApp par Mamma ko message bhejo: Main ghar aa rahi hoon"),
        )
    }

    @Test fun parsesAdditionalBilingualLocalCommands() {
        assertEquals(AssistantCommand.OpenApp(AppTarget.Music), CommandParser.parse("Spotify par gaana bajao"))
        assertEquals(AssistantCommand.DraftCallContact("Mamma"), CommandParser.parse("Call Mamma"))
        assertEquals(AssistantCommand.DraftCallContact("Mamma"), CommandParser.parse("Mamma ko call lagao"))
        assertEquals(AssistantCommand.AdjustVolume(true), CommandParser.parse("Volume badhao"))
        assertEquals(AssistantCommand.AdjustVolume(false), CommandParser.parse("आवाज़ कम करो"))
        assertEquals(AssistantCommand.DraftReminder("kal subah 7 baje"), CommandParser.parse("kal subah 7 baje yaad dilana"))
        assertEquals(AssistantCommand.SaveNote("buy milk"), CommandParser.parse("buy milk note save karo"))
        assertEquals(AssistantCommand.SaveNote("buy milk"), CommandParser.parse("note save karo buy milk"))
    }

    @Test fun resolvesAppAndDeviceAliasesBeforeParsing() {
        assertEquals(AssistantCommand.OpenApp(AppTarget.YouTube), CommandParser.parse("Open why tee"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Instagram), CommandParser.parse("Open inshta"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.WhatsApp), CommandParser.parse("WA kholo"))
        assertEquals(AssistantCommand.SetFlashlight(true), CommandParser.parse("Torche on karo"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Facebook), CommandParser.parse("FB"))
        assertEquals(AssistantCommand.OpenApp(AppTarget.Gallery), CommandParser.parse("photos kholo"))
    }

    @Test fun parsesCallControlPhrases() {
        assertEquals(
            AssistantCommand.CallControl(CallControlAction.Answer),
            CommandParser.parse("Call uthao"),
        )
        assertEquals(
            AssistantCommand.CallControl(CallControlAction.End),
            CommandParser.parse("Disconnect"),
        )
        assertEquals(
            AssistantCommand.CallControl(CallControlAction.SpeakerOn),
            CommandParser.parse("Speaker on karo"),
        )
        assertEquals(AssistantCommand.DraftCallContact("Mamma"), CommandParser.parse("Call Mamma"))
    }

    @Test fun parsesWeatherAndMultitaskVideoSearchCommands() {
        assertEquals(AssistantCommand.Weather(null), CommandParser.parse("Weather batao"))
        assertEquals(AssistantCommand.Weather("Delhi"), CommandParser.parse("Live weather in Delhi"))
        assertEquals(AssistantCommand.SearchYouTube("cooking at home"), CommandParser.parse("Play the video named cooking at home"))
        assertEquals(AssistantCommand.SetAudioMuted(true), CommandParser.parse("volume mute karo"))
        assertEquals(AssistantCommand.SetAudioMuted(true), CommandParser.parse("Awaz band karo"))
    }

    @Test fun parsesHelpAndUnsupportedInput() {
        assertEquals(AssistantCommand.Help, CommandParser.parse("help"))
        assertEquals(AssistantCommand.Unsupported, CommandParser.parse(""))
        assertEquals(AssistantCommand.Unsupported, CommandParser.parse("write me a poem"))
    }

    @Test fun recognizesEnglishHindiAndHinglishIdentityQuestionsOffline() {
        assertEquals(AssistantCommand.Identity, CommandParser.parse("Who are you?"))
        assertEquals(AssistantCommand.Identity, CommandParser.parse("Who is ZERO?"))
        assertEquals(AssistantCommand.Identity, CommandParser.parse("Tum kaun ho?"))
        assertEquals(AssistantCommand.Identity, CommandParser.parse("तुम कौन हो?"))
        assertEquals(
            "I am ZERO, your personal assistant to make your work and life balanced and easy. I am a test product of Shree.",
            AssistantIdentity.RESPONSE,
        )
    }
}