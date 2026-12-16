package com.zero.assistant.core

sealed interface AssistantIntent {
    data class ToggleFlashlight(val turnOn: Boolean) : AssistantIntent
    data class AdjustBrightness(val levelPercent: Int, val relativeDeltaPercent: Int = 0) : AssistantIntent
    data class AdjustVolume(val deltaPercent: Int) : AssistantIntent
    data class ToggleConnectivity(val type: ConnectivityType, val enable: Boolean) : AssistantIntent
    data object ToggleMediaPlayback : AssistantIntent
    data class SaveMemory(val text: String) : AssistantIntent
    data object EnableBatterySaver : AssistantIntent
    data object OpenUpiScanner : AssistantIntent
    data object OpenCamera : AssistantIntent
    data class SetReminder(val task: String, val timeMillis: Long?) : AssistantIntent
    data class CallContact(val name: String) : AssistantIntent
    data class OpenApp(val name: String) : AssistantIntent
    data class SendWhatsAppMessage(val recipientName: String, val messageBody: String, val sendImmediately: Boolean = true) : AssistantIntent
    data class OpenVault(val locked: Boolean = true) : AssistantIntent
    data object CallNumberOnScreen : AssistantIntent
    data object PayUpiOnScreen : AssistantIntent
    data object SaveScreenNote : AssistantIntent
    data class SummarizeScreen(val targetLanguage: String = "auto") : AssistantIntent
    data class TranslateScreen(val targetLanguage: String = "English") : AssistantIntent
    data class DraftScreenReply(val toneOrInstruction: String) : AssistantIntent
    data class ScreenContextQuery(val userQuestion: String) : AssistantIntent
    data class CloudQuery(val rawPrompt: String) : AssistantIntent
    data class RecallPersonalMemory(val question: String) : AssistantIntent
    data class ReadNotifications(val appFilter: String? = null, val vipOnly: Boolean = false) : AssistantIntent
    data class ReplyToNotification(
        val targetAppOrSender: String?,
        val replyMessage: String,
        val useAiDraft: Boolean = false,
    ) : AssistantIntent
    data class AddVipSender(val senderNameOrKeyword: String) : AssistantIntent
    data class DismissNotification(val notificationKey: String) : AssistantIntent
}
