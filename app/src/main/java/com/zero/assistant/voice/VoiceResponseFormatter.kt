package com.zero.assistant.voice

import com.zero.assistant.core.AssistantAction
import com.zero.assistant.core.AssistantIntent
import com.zero.assistant.core.ConnectivityType

object VoiceResponseFormatter {
    private val explanationKeywords = Regex(
        "(?:\\bexplain(?: this)?\\b|\\bin detail\\b|\\bdetail mein\\b|" +
            "\\bsamjhao\\b|\\belaborate\\b|\\bwhy does\\b|\\bhow does\\b)",
        RegexOption.IGNORE_CASE,
    )
    private val markdown = Regex("[*#>`]|(?:^|\\s)[-+](?=\\s)", RegexOption.MULTILINE)
    private val emoji = Regex(
        "[\\uD83C\\uDF00-\\uD83C\\uDFFF]|[\\uD83D\\uDC00-\\uD83D\\uDE4F]|" +
            "[\\uD83D\\uDE80-\\uD83D\\uDEFF]|[\\u2600-\\u27BF]",
    )

    fun isExplanationRequest(prompt: String): Boolean =
        explanationKeywords.containsMatchIn(prompt)

    fun formatForSpeech(text: String): String =
        text
            .replace(markdown, "")
            .replace(emoji, "")
            .replace(Regex("\\s+"), " ")
            .trim()

    fun formatLocalResponse(command: String, response: String): String {
        val lower = command.lowercase()
        val responseLower = response.lowercase()
        if (responseLower.contains("permission needed") ||
            responseLower.contains("permission is needed") ||
            responseLower.contains("permission was denied") ||
            responseLower.contains("permission denied") ||
            responseLower.contains("unlock") ||
            responseLower.contains("grant permission") ||
            responseLower.contains("denied")
        ) return "Permission needed."
        if (responseLower.contains("not supported") ||
            responseLower.contains("unsupported") ||
            responseLower.contains("not available")
        ) return "Not supported."
        if (responseLower.contains("not found") ||
            responseLower.contains("couldn't find") ||
            responseLower.contains("could not find") ||
            responseLower.contains("no installed app")
        ) return "Not found."
        if (responseLower.contains("unable") ||
            responseLower.contains("could not") ||
            responseLower.contains("couldn't") ||
            responseLower.contains("failed") ||
            responseLower.contains("blocked")
        ) return "Unable to do so."

        val time = Regex("""(?:\d{1,2}:\d{2}(?:\s?[AP]M)?|\d{1,2}\s?[AP]M)""", RegexOption.IGNORE_CASE)
            .find(response)?.value
        if (time != null) return "Time $time."
        val battery = Regex("""\d{1,3}%""").find(response)?.value
        if (battery != null) return "Battery $battery."

        return when {
            lower.contains("torch") || lower.contains("flashlight") ->
                if (lower.contains("off") || responseLower.contains("off")) "Torch off." else "Torch on."
            lower.contains("wifi") || lower.contains("wi-fi") ->
                if (lower.contains("off") || responseLower.contains("off")) "Wi-Fi off." else "Wi-Fi on."
            lower.contains("bluetooth") ->
                if (lower.contains("off") || responseLower.contains("off")) "Bluetooth off." else "Bluetooth on."
            lower.contains("call") ->
                if (lower.contains("contact")) "Calling contact." else "Calling."
            lower.contains("whatsapp") -> "Opening WhatsApp."
            lower.contains("youtube") -> "Opening YouTube."
            lower.contains("camera") -> "Opening camera."
            lower.contains("settings") -> "Opening settings."
            lower.contains("volume") -> "Volume set."
            lower.contains("mute") -> "Muted."
            lower.contains("brightness") -> "Brightness set."
            lower.contains("reminder") -> "Reminder set."
            lower.contains("note") -> "Note saved."
            lower.contains("open") || lower.contains("launch") -> "Opening."
            lower.contains("help") -> "Help opened."
            lower.contains("unsupported") -> "Not supported."
            else -> "Done."
        }
    }

    fun formatActionResponse(action: AssistantAction, response: String): String =
        when (action) {
            AssistantAction.TOGGLE_FLASHLIGHT ->
                if (response.contains("off", ignoreCase = true)) "Torch off." else "Torch on."
            AssistantAction.OPEN_CAMERA -> "Opening camera."
            AssistantAction.OPEN_UPI_SCANNER -> "Opening scanner."
            AssistantAction.OFFLINE_CALL_SMS -> "Opening phone."
            AssistantAction.EMERGENCY_SOS -> "Opening emergency."
            AssistantAction.OFFLINE_VOICE_NOTE -> "Opening notes."
            AssistantAction.SYSTEM_MEDIA_CONTROL -> "Done."
            AssistantAction.SCREEN_NAVIGATION -> "Back requested."
            AssistantAction.AUTO_CLICK_TARGET -> "Listening."
            AssistantAction.OPEN_ASSISTANT -> "Listening."
        }.let { success ->
            if (isFailure(response) || response.contains("not supported", ignoreCase = true)) {
                "Unable to do so."
            } else success
        }

    fun formatIntentResult(intent: AssistantIntent, resultMessage: String): String {
        if (isFailure(resultMessage)) return failureFor(intent)
        return when (intent) {
            is AssistantIntent.ToggleFlashlight ->
                if (intent.turnOn) "Torch on." else "Torch off."
            is AssistantIntent.ToggleConnectivity ->
                "${connectivityLabel(intent.type)} ${if (intent.enable) "on." else "off."}"
            is AssistantIntent.CallContact -> "Calling ${intent.name}."
            is AssistantIntent.OpenApp -> "Opening ${intent.name}."
            is AssistantIntent.SendWhatsAppMessage -> "Opening WhatsApp."
            is AssistantIntent.OpenCamera -> "Opening camera."
            is AssistantIntent.OpenUpiScanner -> "Opening scanner."
            is AssistantIntent.OpenVault -> "Opening vault."
            is AssistantIntent.EnableBatterySaver -> "Opening battery saver."
            is AssistantIntent.ToggleMediaPlayback -> "Done."
            is AssistantIntent.AdjustBrightness -> "Brightness set."
            is AssistantIntent.AdjustVolume -> "Volume set."
            is AssistantIntent.SetReminder -> "Reminder set."
            is AssistantIntent.SaveMemory -> "Memory saved."
            is AssistantIntent.SaveScreenNote -> "Note saved."
            is AssistantIntent.CallNumberOnScreen -> "Calling."
            is AssistantIntent.PayUpiOnScreen -> "Opening payment."
            is AssistantIntent.SummarizeScreen,
            is AssistantIntent.TranslateScreen,
            is AssistantIntent.DraftScreenReply,
            is AssistantIntent.ScreenContextQuery -> "Checking screen."
            is AssistantIntent.ToggleFocusLock ->
                if (intent.enable) "Focus lock on." else "Focus lock off."
            is AssistantIntent.ToggleBikeMode ->
                if (intent.enable) "Bike mode on." else "Bike mode off."
            is AssistantIntent.SetAppUsageTimer -> "Timer set."
            is AssistantIntent.StartBookmarkedRecording -> "Recording."
            is AssistantIntent.AddRecordingBookmark -> "Bookmark added."
            AssistantIntent.StopBookmarkedRecording -> "Recording stopped."
            AssistantIntent.ScanSmsBillsForReminders -> "Done."
            is AssistantIntent.ScanToPdf -> "Opening scanner."
            is AssistantIntent.LogExpenseOrUdhaar,
            is AssistantIntent.QueryExpenseOrUdhaar -> "Done."
            is AssistantIntent.SearchScreenshotOrClip -> "Search complete."
            AssistantIntent.OpenRecentClipboard -> "Clipboard opened."
            is AssistantIntent.SaveCurrentPlaceZone -> "Place saved."
            is AssistantIntent.TriggerOfflineSos -> "SOS sent."
            is AssistantIntent.RecallPersonalMemory -> "Memory found."
            is AssistantIntent.ReadNotifications -> "Notifications read."
            is AssistantIntent.ReplyToNotification -> "Reply sent."
            is AssistantIntent.AddVipSender -> "VIP added."
            is AssistantIntent.DismissNotification -> "Dismissed."
            is AssistantIntent.CloudQuery -> "Online needed."
        }
    }

    private fun failureFor(intent: AssistantIntent): String = when (intent) {
        is AssistantIntent.CallContact -> "Contact not found."
        is AssistantIntent.SendWhatsAppMessage -> "Contact not found."
        is AssistantIntent.OpenApp -> "App not found."
        is AssistantIntent.ToggleConnectivity -> "Not supported."
        is AssistantIntent.CloudQuery -> "Unable to answer."
        else -> "Unable to do so."
    }

    private fun isFailure(message: String): Boolean {
        val lower = message.lowercase()
        return lower.contains("unable") ||
            lower.contains("could not") ||
            lower.contains("couldn't") ||
            lower.contains("failed") ||
            lower.contains("blocked") ||
            lower.contains("not available") ||
            lower.contains("permission needed") ||
            lower.contains("permission is needed") ||
            lower.contains("permission was denied") ||
            lower.contains("permission denied") ||
            lower.contains("unlock") ||
            lower.contains("grant") ||
            lower.contains("denied") ||
            lower.contains("not found") ||
            lower.contains("not supported") ||
            lower.contains("no camera") ||
            lower.contains("unavailable")
    }

    private fun connectivityLabel(type: ConnectivityType): String = when (type) {
        ConnectivityType.WIFI -> "Wi-Fi"
        ConnectivityType.MOBILE_DATA -> "Mobile data"
        ConnectivityType.HOTSPOT -> "Hotspot"
        ConnectivityType.BLUETOOTH -> "Bluetooth"
    }
}
