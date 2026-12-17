package com.zero.assistant.core

import java.time.Clock
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

enum class ConnectivityType {
    WIFI,
    MOBILE_DATA,
    HOTSPOT,
    BLUETOOTH,
}

class LocalIntentParser(
    private val clock: Clock = Clock.systemDefaultZone(),
    private val sosTriggerPhrase: String = DEFAULT_SOS_TRIGGER_PHRASE,
) {
    fun parse(rawText: String): AssistantIntent {
        val text = normalize(rawText)
        val trimmedText = rawText.trim()
        val callMatch = callContactPattern.matchEntire(trimmedText)
        val hinglishCallMatch = hinglishCallPattern.matchEntire(trimmedText)
        val appMatch = appPattern.matchEntire(trimmedText)
        parseOfflineFeatureIntent(rawText, text)?.let { return it }
        parseWhatsAppMessage(rawText)?.let { return it }
        parseScreenIntent(rawText, text)?.let { return it }
        parseNotificationIntent(rawText, text)?.let { return it }
        parseVolume(text)?.let { return it }
        parsePersonalMemory(rawText, text)?.let { return it }

        return when {
            text.containsAny("upi", "scan", "scanner", "qr", "pay") ->
                AssistantIntent.OpenUpiScanner

            text.containsAny("brightness", "screen brightness", "display brightness", "bright", "roshni", "चमक", "ब्राइटनेस") ->
                parseBrightness(rawText) ?: AssistantIntent.CloudQuery(rawText)

            text.containsAny("flash", "flashlight", "flash light", "torch", "light", "andhera", "अंधेरा", "टॉर्च", "फ्लैशलाइट") -> {
                val turnOn = !text.containsAny("off", "band", "close", "disable", "bujhao", "बंद", "बुझाओ")
                AssistantIntent.ToggleFlashlight(turnOn)
            }

            text.containsAny("camera", "photo", "selfie", "कैमरा") ->
                AssistantIntent.OpenCamera

            callMatch != null ->
                AssistantIntent.CallContact(callMatch.groupValues[1].trim())

            hinglishCallMatch != null ->
                AssistantIntent.CallContact(hinglishCallMatch.groupValues[1].trim())

            text.containsAny("wifi", "wi fi", "wireless", "वाईफाई", "वाई फाई") ->
                AssistantIntent.ToggleConnectivity(ConnectivityType.WIFI, connectivityEnabled(text))

            text.containsAny("hotspot", "tethering", "हॉटस्पॉट") ->
                AssistantIntent.ToggleConnectivity(ConnectivityType.HOTSPOT, connectivityEnabled(text))

            text.containsAny("mobile data", "cellular data", "cell data", "internet data", "data chalu", "data band", "net chalu", "net band", "मोबाइल डेटा") ->
                AssistantIntent.ToggleConnectivity(ConnectivityType.MOBILE_DATA, connectivityEnabled(text))

            text.containsAny("bluetooth", "blue tooth", "ब्लूटूथ", "ब्लू टूथ") ->
                AssistantIntent.ToggleConnectivity(ConnectivityType.BLUETOOTH, connectivityEnabled(text))

            text.containsAny("battery saver", "power saver", "बैटरी सेवर", "बैटरी सेविंग") -> {
                if (text.containsAny("off", "disable", "turn off", "बंद")) {
                    AssistantIntent.CloudQuery(rawText)
                } else {
                    AssistantIntent.EnableBatterySaver
                }

            }

            text.containsAny("remind", "reminder", "yaad", "याद दिलाना") -> {
                val task = reminderTask(rawText)
                if (task.isBlank()) {
                    AssistantIntent.CloudQuery(rawText)
                } else {
                    AssistantIntent.SetReminder(task, extractTime(rawText))
                }
            }

            text.containsAny("vault", "वाल्ट") ->
                AssistantIntent.OpenVault(locked = !text.containsAny("unlock", "unlocked", "खोलो"))

            appMatch != null ->
                AssistantIntent.OpenApp(appMatch.groupValues[1].trim())

            else -> AssistantIntent.CloudQuery(rawText)
        }
    }

    private fun parseNotificationIntent(rawText: String, text: String): AssistantIntent? {
        val normalized = text
        if (normalized.containsAny("add vip", "vip list", "vip sender", "vip mein")) {
            val sender = rawText
                .replace(Regex("(?i)^.*?(?:add|vip|list|sender|mein)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { rawText.trim() }
            return AssistantIntent.AddVipSender(sender)
        }
        return parseNotificationFollowup(rawText, normalized)
    }

    private fun parseOfflineFeatureIntent(rawText: String, text: String): AssistantIntent? {
            if (text.containsAny("bike mode", "driving mode", "bike par", "driving hud")) {
                return AssistantIntent.ToggleBikeMode(
                    enable = !text.containsAny("off", "disable", "stop", "band", "बंद"),
                )
            }
            if (text.containsAny("focus mode", "study focus", "focus lock", "study lock")) {
                return AssistantIntent.ToggleFocusLock(
                    enable = !text.containsAny("off", "disable", "stop", "band", "बंद"),
                    durationMinutes = Regex("(\\d{1,4})\\s*(?:minutes?|mins?|minute|min)")
                        .find(text)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 1_440) ?: 60,
                )
            }
            if (text.containsAny("recording roko", "stop recording", "recording stop", "band recording")) {
                return AssistantIntent.StopBookmarkedRecording
            }
            if (text.containsAny("important mark", "mark important", "bookmark", "point mark", "important point")) {
                val specificTag = Regex("(?:bookmark|mark)\\s+(.+)$", RegexOption.IGNORE_CASE)
                    .find(rawText)?.groupValues?.get(1)?.trim()
                    ?.takeUnless { it.equals("kar lo", true) || it.equals("kar do", true) || it.equals("this", true) }
                val tag = if (text.containsAny("important mark", "mark important", "point mark", "important point")) {
                    "Important Point"
                } else specificTag?.takeIf(String::isNotBlank) ?: "Important Point"
                return AssistantIntent.AddRecordingBookmark(tag.take(80))
            }
            if (text.containsAny("lecture recording", "meeting recording", "record meeting", "record lecture", "recording shuru", "recording start")) {
                val title = when {
                    text.containsAny("lecture") -> "Lecture_Note"
                    text.containsAny("meeting") -> "Meeting_Note"
                    else -> Regex("(?:record|recording)\\s+(?:a\\s+)?(.+?)(?:\\s+(?:recording|shuru|start|karo|please))?$", RegexOption.IGNORE_CASE)
                    .find(rawText)?.groupValues?.get(1)?.trim()
                    ?.takeIf(String::isNotBlank)
                    ?.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
                        ?: "Lecture_Note"
                }
                return AssistantIntent.StartBookmarkedRecording(title.take(80))
            }
            if (text.containsAny("pdf") ||
                text.containsAny("iska pdf bana do", "make a pdf", "scan bill to pdf", "save as pdf")
            ) {
                return AssistantIntent.ScanToPdf()
            }
            if (text.containsAny("bill", "recharge", "emi", "due date", "bill due")) {
                if (text.containsAny("due", "bill", "recharge", "emi", "scan", "check", "reminder", "reminders")) {
                    return AssistantIntent.ScanSmsBillsForReminders
                }
            }
            val timerMatch = Regex(
                "^\\s*(.+?)\\s+(?:par|for)\\s+(\\d{1,4})\\s*(?:minutes?|mins?)\\s+(?:ka\\s+)?timer\\b.*$",
                RegexOption.IGNORE_CASE,
            ).find(rawText)?.let { it.groupValues[1].trim() to it.groupValues[2].trim() }
                ?: Regex(
                "^\\s*(?:set|start|put)\\s+(\\d{1,4})\\s*(?:minutes?|mins?)\\s+(?:app\\s+)?(?:usage\\s+)?timer\\s+(?:on|for)\\s+(.+?)\\s*$",
                RegexOption.IGNORE_CASE,
            ).find(rawText)?.let { it.groupValues[2].trim() to it.groupValues[1].trim() }
            if (timerMatch != null) {
                val appName = timerMatch.first
                val duration = timerMatch.second.toIntOrNull()?.takeIf { it in 1..1_440 }
                if (appName.isNotBlank() && duration != null) {
                    return AssistantIntent.SetAppUsageTimer(appName, duration)
                }
            }
            val configuredSosPhrase = normalize(sosTriggerPhrase)
            if ((configuredSosPhrase.isNotBlank() && text.containsAny(configuredSosPhrase)) ||
                text.containsAny("help me zero", "emergency sos", "trigger sos", "sos emergency", "code red")
            ) {
                return AssistantIntent.TriggerOfflineSos(
                    silentMode = text.containsAny("silently", "quietly", "chupchaap", "silent mode"),
                )
            }

            if (text.containsAny("last copied link", "last clipboard link", "last copied text", "recent clipboard", "last clip") &&
                text.containsAny("open", "kholo", "dikhao", "show", "read")
            ) {
                return AssistantIntent.OpenRecentClipboard
            }
            if (text.containsAny("screenshot", "screen shot", "clipboard", "copied clip", "clip") &&
                text.containsAny("show", "open", "find", "search", "dikhao", "dhoondo", "khojo", "wala", "wali", "jisme")
            ) {
                val phraseBeforeCaptureType = Regex(
                    "^\\s*(.+?)\\s+(?:wala|wali)\\s+(?:screenshot|screen\\s+shot|clip)(?:\\s+(?:dikhao|show|open|please))?\\s*$",
                    RegexOption.IGNORE_CASE,
                ).find(rawText)?.groupValues?.get(1)?.trim()
                val query = phraseBeforeCaptureType ?: Regex(
                    "(?:jisme|containing|with|wala|wali|about)\\s+(.+)$",
                    RegexOption.IGNORE_CASE,
                ).find(rawText)?.groupValues?.get(1)
                    ?.replace(Regex("(?i)\\b(?:likha\\s+(?:tha|hai|hua)|written|text|dikhao|show|please)\\b"), " ")
                    ?.trim()
                    ?.takeIf(String::isNotBlank)
                    ?: text.replace(
                        Regex("\\b(?:woh|yeh|this|that|screenshot|screen shot|clipboard|clip|show|open|find|search|dikhao|dhoondo|khojo|please|wala|wali)\\b"),
                        " ",
                    ).trim()
                return AssistantIntent.SearchScreenshotOrClip(query.ifBlank { "screenshot" }.trim())
            }

            val zoneName = Regex(
                "^\\s*(?:save\\s+(?:this|current)\\s+(?:place|location)\\s+as|save\\s+this\\s+place|(?:yeh|this)\\s+(?:is\\s+)?(?:mera|meri|my)|mera|meri|my)\\s+([\\p{L}][\\p{L} .'-]{0,30}?)(?:\\s+(?:hai|is|as|please))?\\s*$",
                RegexOption.IGNORE_CASE,
            ).find(rawText)?.groupValues?.get(1)?.trim()
            if (zoneName != null) {
                val cleanZoneName = zoneName.replace(Regex("(?i)\\s+(?:with|and)\\s+.*$"), "").trim()
                val resolvedName = when (cleanZoneName.lowercase(Locale.ROOT)) {
                    "ghar", "home" -> "Home"
                    else -> cleanZoneName.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }
                }
                return AssistantIntent.SaveCurrentPlaceZone(
                    zoneName = resolvedName,
                    autoSilence = text.containsAny("silent", "silence", "vibrate", "quiet"),
                    autoWifi = text.containsAny("wifi", "wi fi", "wireless"),
                )
            }

            val amountMatch = amountPattern.find(rawText)
            val mentionsLedger = text.containsAny("expense", "expenses", "kharch", "kharcha", "udhaar", "borrow", "borrowed", "lent", "baaki", "ledger")
            val asksLedger = text.containsAny("how much", "kitna", "kitne", "total", "today", "aaj", "spent", "balance", "baaki", "due", "report")
            if (mentionsLedger && (asksLedger || amountMatch == null)) {
                val person = Regex(
                    "^\\s*([\\p{L}][\\p{L} .'-]{0,40}?)\\s+(?:par|ko)\\s+(?:kitna|kitne|kya|baaki|due|remaining)",
                    RegexOption.IGNORE_CASE,
                ).find(rawText)?.groupValues?.get(1)?.trim()
                    ?.takeUnless { it.equals("aaj", ignoreCase = true) || it.equals("today", ignoreCase = true) }
                val period = when {
                    text.containsAny("this month", "monthly", "mahine", "is mahine") -> "MONTH"
                    text.containsAny("this week", "weekly", "hafte", "is hafte") -> "WEEK"
                    person != null -> "ALL"
                    else -> "TODAY"
                }
                return AssistantIntent.QueryExpenseOrUdhaar(person, period)
            }
            if (!mentionsLedger || amountMatch == null) return null

            val amount = amountMatch.groupValues[1].toDoubleOrNull()?.takeIf { it > 0.0 } ?: return null
            val type = when {
                text.containsAny("udhaar") && text.containsAny("diya", "diye", "de diye", "given", "give", "lent") ->
                    LedgerType.UDHAAR_GIVEN
                text.containsAny("udhaar") && text.containsAny("liya", "liye", "borrow", "borrowed", "taken") ->
                    LedgerType.UDHAAR_TAKEN
                else -> LedgerType.EXPENSE
            }
            val person = Regex(
                "^\\s*([\\p{L}][\\p{L} .'-]{0,40}?)\\s+ko\\s+",
                RegexOption.IGNORE_CASE,
            ).find(rawText)?.groupValues?.get(1)?.trim()
            val title = person ?: rawText
                .replace(amountPattern, " ")
                .replace(Regex("(?i)\\b(?:₹|rs\\.?|rupees?|rupaye|rupiya|kharch|kharcha|expense|expenses|udhaar|diya|diye|de|liya|liye|borrowed|borrow|lent|give|given|likh|lo|note|down|record|karo|kar|please|ke|ka|ki|mein|me)\\b"), " ")
                .trim(' ', ',', '.', ':', '-')
            val category = when {
                text.containsAny("food", "khana", "lunch", "dinner", "breakfast", "chai", "grocery", "groceries") -> "Food"
                text.containsAny("auto", "cab", "taxi", "petrol", "bus", "train", "travel", "fare") -> "Travel"
                text.containsAny("shopping", "clothes", "clothing", "mall", "purchase") -> "Shopping"
                text.containsAny("bill", "electricity", "rent", "recharge", "water") -> "Bills"
                else -> "General"
            }
            return AssistantIntent.LogExpenseOrUdhaar(
                amount = amount,
                titleOrPerson = title.ifBlank { category },
                type = type,
                category = category,
            )
    }

    private fun parseNotificationFollowup(rawText: String, normalized: String): AssistantIntent? {
        if (normalized.containsAny("reply karo", "reply bhejo", "reply send", "reply politely", "reply as me")) {
            val useAiDraft = normalized.containsAny("politely", "as me", "smart reply", "ai draft")
            val message = rawText
                .replace(Regex("(?i)^.*?(?:reply karo|reply bhejo|reply send|reply politely|reply as me)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            val target = Regex("(?i)^(.{1,80}?)(?:\\s+ko\\s+)?(?:reply|bhejo|karo)")
                .find(rawText)?.groupValues?.get(1)?.trim()
            return AssistantIntent.ReplyToNotification(
                targetAppOrSender = target?.takeIf { it.isNotBlank() },
                replyMessage = message.ifBlank { rawText.trim() },
                useAiDraft = useAiDraft,
            )
        }
        if (normalized.containsAny("read notifications", "important alerts", "notification hub", "notifications padho")) {
            val vipOnly = normalized.containsAny("vip", "important")
            val appFilter = Regex("(?i)(?:from|for)\\s+(.{1,40}?)(?:\\s+(?:notifications|alerts))?$")
                .find(rawText)?.groupValues?.get(1)?.trim()
            return AssistantIntent.ReadNotifications(appFilter, vipOnly)
        }
        return null
    }

    private fun parseScreenIntent(rawText: String, normalizedText: String): AssistantIntent? {
        val screenReference = normalizedText.containsAny(
            "screen", "on screen", "this screen", "this", "isme", "is mein", "is par", "ispe",
            "iska", "iski", "isko", "yeh", "ye",
        )
        return when {
            normalizedText.containsAny("translate screen", "screen translate", "translate this") ->
                AssistantIntent.TranslateScreen(
                    if (normalizedText.containsAny("hindi", "हिंदी")) "Hindi" else "English",
                )
            callNumberOnScreenPattern.containsMatchIn(normalizedText) ->
                AssistantIntent.CallNumberOnScreen

            payUpiOnScreenPattern.containsMatchIn(normalizedText) ->
                AssistantIntent.PayUpiOnScreen

            saveScreenNotePattern.containsMatchIn(normalizedText) ->
                AssistantIntent.SaveScreenNote

            screenReference && summarizeScreenPattern.containsMatchIn(normalizedText) ->
                AssistantIntent.SummarizeScreen(screenLanguage(normalizedText))

            draftScreenReplyPattern.containsMatchIn(normalizedText) ->
                AssistantIntent.DraftScreenReply(rawText.trim())

            screenReference && screenQuestionPattern.containsMatchIn(normalizedText) ->
                AssistantIntent.ScreenContextQuery(rawText.trim())

            else -> null
        }
    }

    private fun screenLanguage(text: String): String = when {
        text.containsAny("hindi", "हिंदी") -> "Hindi"
        text.containsAny("english", "अंग्रेज़ी", "अंग्रेजी") -> "English"
        else -> "auto"
    }

    private fun parseWhatsAppMessage(rawText: String): AssistantIntent.SendWhatsAppMessage? {
        val text = rawText.trim()
        val patterns = listOf(
            Regex("^\\s*WhatsApp\\s+(.{1,80}?)\\s+(?:saying|tell|send|message)\\s+(.{1,1000})\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*(.{1,80}?)\\s+ko\\s+WhatsApp\\s+par\\s+(?:message|msg)\\s+bhejo\\s+(?:ki\\s+)?(.{1,1000})\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*Type\\s+(?:a\\s+)?(?:message\\s+)?(.{1,1000}?)\\s+(?:and\\s+)?send\\s+(?:it\\s+)?(?:to\\s+)?(.{1,80}?)\\s+on\\s+WhatsApp\\s*$", RegexOption.IGNORE_CASE),
        )
        patterns.forEachIndexed { index, pattern ->
            val match = pattern.matchEntire(text) ?: return@forEachIndexed
            val recipient = if (index == 2) match.groupValues[2].trim() else match.groupValues[1].trim()
            val message = if (index == 2) match.groupValues[1].trim() else match.groupValues[2].trim()
            if (recipient.isNotBlank() && message.isNotBlank()) {
                return AssistantIntent.SendWhatsAppMessage(recipient, message, sendImmediately = true)
            }
        }
        val missingMessagePatterns = listOf(
            Regex("^\\s*(.{1,80}?)\\s+ko\\s+WhatsApp\\s+par\\s+(?:message|msg)\\s+bhejo\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*(?:open\\s+)?WhatsApp\\s+(?:and\\s+)?(?:text|message)\\s+([^:]{1,80})\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*send\\s+(?:a\\s+)?(?:WhatsApp\\s+)?(?:message|msg)\\s+(?:to\\s+)?(.{1,80}?)\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*(?:WhatsApp|message)\\s+(?:to\\s+)?(.{1,80}?)\\s*$", RegexOption.IGNORE_CASE),
        )
        missingMessagePatterns.forEach { pattern ->
            val match = pattern.matchEntire(text) ?: return@forEach
            val recipient = match.groupValues[1].trim().replace(Regex("(?i)^to\\s+"), "")
            if (recipient.isNotBlank()) {
                return AssistantIntent.SendWhatsAppMessage(recipient, messageBody = "", sendImmediately = false)
            }
        }
        return null
    }

    private fun parseBrightness(rawText: String): AssistantIntent.AdjustBrightness? {
        val normalized = normalize(rawText)
        val increase = normalized.containsAny("increase", "raise", "up", "bright karo", "bright kar do", "badhao", "badhाओ", "बढ़ाओ", "ज्यादा")
        val decrease = normalized.containsAny("decrease", "lower", "down", "thodi kam", "thoda kam", "kam karo", "kam kar do", "कम करो", "घटाओ")
        if (increase || decrease) {
            val amount = Regex("\\b(\\d{1,2})\\s*(?:%|percent)?\\b").find(normalized)
                ?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 100) ?: DEFAULT_BRIGHTNESS_STEP
            return AssistantIntent.AdjustBrightness(0, if (increase) amount else -amount)
        }
        val brightnessTerms = "(?:brightness|screen brightness|display brightness|roshni|चमक|ब्राइटनेस)"
        val afterTerm = Regex(
            "$brightnessTerms\\s*(?:to|at|by|of)?\\s*(\\d{1,3})\\s*(?:%|percent|percentage)?",
            RegexOption.IGNORE_CASE,
        ).find(normalized)
        val beforeTerm = Regex(
            "(\\d{1,3})\\s*(?:%|percent|percentage)\\s*$brightnessTerms",
            RegexOption.IGNORE_CASE,
        ).find(normalized)
        val level = (afterTerm?.groupValues?.get(1) ?: beforeTerm?.groupValues?.get(1))
            ?.toIntOrNull()
            ?.takeIf { it in 0..100 }
            ?: return null
        return AssistantIntent.AdjustBrightness(level)
    }

    private fun connectivityEnabled(text: String): Boolean =
        !text.containsAny("off", "band", "close", "disable", "bujhao", "बंद", "बुझाओ")

    private fun parseVolume(text: String): AssistantIntent.AdjustVolume? {
        val mentionsVolume = text.containsAny("volume", "aawaz", "awaz", "आवाज़", "आवाज")
        if (!mentionsVolume) return null
        val increase = text.containsAny("increase", "raise", "up", "badhao", "badhाओ", "बढ़ाओ", "full", "ज्यादा", "ऊपर")
        val decrease = text.containsAny("decrease", "lower", "down", "kam", "कम", "घटाओ")
        if (!increase && !decrease) return null
        val amount = when {
            text.containsAny("full", "maximum", "max") -> 100
            text.containsAny("thoda", "thodi", "slightly", "थोड़ा", "थोड़ी") -> 10
            else -> Regex("\\b(\\d{1,3})\\s*(?:%|percent)?\\b").find(text)?.groupValues?.get(1)
                ?.toIntOrNull()?.coerceIn(1, 100) ?: 10
        }
        return AssistantIntent.AdjustVolume(if (increase) amount else -amount)
    }

    private fun parsePersonalMemory(rawText: String, text: String): AssistantIntent.RecallPersonalMemory? {
        val personalReference = text.containsAny("my", "meri", "mera", "mere", "kal", "timetable", "train", "lecture", "ticket", "notes", "personal memory")
        val question = text.containsAny("where", "when", "which", "what", "kab", "kahan", "kaunsa", "kis", "kya", "batao", "hai")
        return if (personalReference && question) AssistantIntent.RecallPersonalMemory(rawText.trim()) else null
    }

    private fun reminderTask(rawText: String): String {
        var task = rawText.trim()
        task = relativeTimePattern.replace(task, " ")
        task = clockTimePattern.replace(task, " ")
        task = task.replace(
            Regex("^\\s*(?:remind me(?: to)?|set a reminder(?: to)?|reminder(?: to)?)\\s*", RegexOption.IGNORE_CASE),
            "",
        )
        task = task.replace(
            Regex("\\s*(?:yaad dilana|remind me|याद दिलाना)\\s*$", RegexOption.IGNORE_CASE),
            "",
        )
        return task.trim().trim(',', '.', ':', ' ')
    }

    private fun extractTime(rawText: String): Long? {
        val text = normalize(rawText)
        relativeTimePattern.find(text)?.let { match ->
            val amount = match.groupValues[1].toLongOrNull() ?: return null
            val unit = match.groupValues[2].lowercase(Locale.ROOT)
            val duration = when {
                unit.startsWith("second") -> Duration.ofSeconds(amount)
                unit.startsWith("min") -> Duration.ofMinutes(amount)
                unit.startsWith("hour") || unit.startsWith("hr") -> Duration.ofHours(amount)
                else -> Duration.ofDays(amount)
            }
            if (duration.isZero || duration > MAX_REMINDER_DELAY) return null
            return clock.instant().plus(duration).toEpochMilli()
        }

        clockTimePattern.find(text)?.let { match ->
            val hour = match.groupValues[1].toIntOrNull() ?: return null
            val minute = match.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: return null
            val meridiem = match.groupValues[3].lowercase(Locale.ROOT)
            val hour24 = when {
                minute !in 0..59 -> return null
                meridiem.isNotEmpty() && hour !in 1..12 -> return null
                meridiem == "am" && hour == 12 -> 0
                meridiem == "pm" && hour < 12 -> hour + 12
                meridiem.isNotEmpty() -> hour
                hour in 0..23 -> hour
                else -> return null
            }
            val now = LocalDateTime.ofInstant(clock.instant(), clock.zone)
            var trigger = now.toLocalDate().atTime(LocalTime.of(hour24, minute))
            if (!trigger.isAfter(now)) trigger = trigger.plusDays(1)
            return trigger.atZone(clock.zone).toInstant().toEpochMilli()
        }
        return null
    }

    private fun normalize(text: String): String =
        text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}%]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

    private fun String.containsAny(vararg phrases: String): Boolean =
        phrases.any { phrase ->
            Regex("(?<![\\p{L}\\p{N}])${Regex.escape(phrase)}(?![\\p{L}\\p{N}])")
                .containsMatchIn(this)
        }

    private companion object {
        const val DEFAULT_SOS_TRIGGER_PHRASE = "Code Red"
        const val DEFAULT_BRIGHTNESS_STEP = 10
        val amountPattern = Regex("(?:₹\\s*|\\brs\\.?\\s*)?(\\d{1,8}(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
        val callNumberOnScreenPattern = Regex(
            "(?:call|phone|dial)\\s+(?:(?:the|this)\\s+)?(?:number\\s+)?(?:on\\s+(?:the\\s+)?screen)|" +
                "screen\\s+(?:wale\\s+)?number\\s+(?:par\\s+)?(?:call|phone|dial)(?:\\s+(?:karo|karo\\s+na|lagao))?",
            RegexOption.IGNORE_CASE,
        )
        val payUpiOnScreenPattern = Regex(
            "(?:pay\\s+(?:the\\s+)?upi(?:\\s+(?:id|address))?\\s+on\\s+(?:the\\s+)?screen|is\\s+upi\\s+par\\s+pay\\s+karo)",
            RegexOption.IGNORE_CASE,
        )
        val saveScreenNotePattern = Regex(
            "(?:save\\s+(?:this\\s+screen|the\\s+screen|this)(?:\\s+(?:to|in)\\s+(?:my\\s+)?notes?)?|save\\s+(?:this\\s+)?(?:in|to)\\s+(?:my\\s+)?notes?|isko\\s+note\\s+mein\\s+save\\s+karo)",
            RegexOption.IGNORE_CASE,
        )
        val summarizeScreenPattern = Regex(
            "(?:summari[sz]e|explain|describe|samjhao|samjha[o]?|saar\\s+batao|summary|translate)",
            RegexOption.IGNORE_CASE,
        )
        val draftScreenReplyPattern = Regex(
            "(?:draft\\s+(?:a\\s+)?reply|write\\s+(?:a\\s+)?reply|reply\\s+likh\\s+do|iska\\s+reply\\s+likh\\s+do)",
            RegexOption.IGNORE_CASE,
        )
        val screenQuestionPattern = Regex(
            "(?:\\bwhat\\b|\\bwhere\\b|\\bwhich\\b|\\bhow\\b|\\bwho\\b|\\bdoes\\b|\\bcan\\b|\\bprice\\b|\\bmeaning\\b|\\bsay\\b|\\bread\\b|\\bshow\\b|\\bisme\\b|\\bis\\s+mein\\b|\\biska\\b|\\bisko\\b|\\byeh\\b|\\bye\\b)",
            RegexOption.IGNORE_CASE,
        )
        val callContactPattern = Regex("(?:call|phone|dial|कॉल)\\s+([\\p{L}\\p{M}][\\p{L}\\p{M}\\s.'-]{0,78})", RegexOption.IGNORE_CASE)
        val hinglishCallPattern = Regex("([\\p{L}\\p{M}][\\p{L}\\p{M}\\s.'-]{0,78}?)\\s+ko\\s+call\\s+(?:lagao|karo)", RegexOption.IGNORE_CASE)
        val appPattern = Regex("(?:open|launch|start|kholo|खोलो)\\s+(?!.*\\b(?:and|then)\\b)([\\p{L}\\p{M}\\p{N}][\\p{L}\\p{M}\\p{N} .'-]{0,48})", RegexOption.IGNORE_CASE)
        val relativeTimePattern = Regex(
            "\\b(?:in|after)\\s+(\\d{1,6})\\s+(seconds?|minutes?|mins?|hours?|hrs?|days?)\\b",
            RegexOption.IGNORE_CASE,
        )
        val clockTimePattern = Regex(
            "\\b(?:at|by)\\s+(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\b",
            RegexOption.IGNORE_CASE,
        )
        val MAX_REMINDER_DELAY: Duration = Duration.ofDays(365)
    }
}
