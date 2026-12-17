package com.zero.assistant.data

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.app.Activity
import android.app.KeyguardManager.KeyguardDismissCallback
import android.os.Build
import com.zero.assistant.core.AssistantIntent

class LockscreenBotController(context: Context) {
    private val appContext = context.applicationContext
    private val queue = PendingUnlockActionQueue(appContext)
    private val keyguardManager = appContext.getSystemService(KeyguardManager::class.java)

    fun isLocked(): Boolean = keyguardManager?.isKeyguardLocked == true

    fun safelyExecute(intent: AssistantIntent, allowUnlockedAction: () -> Unit) {
        if (!isLocked()) {
            allowUnlockedAction()
            return
        }

        when (intent) {
            is AssistantIntent.ToggleFlashlight,
            is AssistantIntent.AdjustBrightness,
            is AssistantIntent.AdjustVolume,
            is AssistantIntent.ToggleConnectivity,
            AssistantIntent.ToggleMediaPlayback,
            is AssistantIntent.EnableBatterySaver,
            is AssistantIntent.OpenCamera,
            is AssistantIntent.SetReminder,
            is AssistantIntent.CloudQuery,
            is AssistantIntent.ReadNotifications,
            is AssistantIntent.AddVipSender,
            is AssistantIntent.DismissNotification -> allowUnlockedAction()

            is AssistantIntent.TriggerOfflineSos -> allowUnlockedAction()

            is AssistantIntent.OpenUpiScanner,
            is AssistantIntent.OpenVault,
            is AssistantIntent.CallContact,
            is AssistantIntent.SendWhatsAppMessage,
            is AssistantIntent.OpenApp,
            is AssistantIntent.ReplyToNotification -> queueAfterUnlock(intent)

            AssistantIntent.CallNumberOnScreen,
            AssistantIntent.PayUpiOnScreen -> queueAfterUnlock(intent)

            AssistantIntent.SaveScreenNote,
            is AssistantIntent.SaveMemory,
            is AssistantIntent.SummarizeScreen,
            is AssistantIntent.TranslateScreen,
            is AssistantIntent.DraftScreenReply,
            is AssistantIntent.ScreenContextQuery -> Unit
            is AssistantIntent.RecallPersonalMemory -> Unit
            is AssistantIntent.LogExpenseOrUdhaar,
            is AssistantIntent.QueryExpenseOrUdhaar,
            is AssistantIntent.SearchScreenshotOrClip,
            AssistantIntent.OpenRecentClipboard,
            is AssistantIntent.SaveCurrentPlaceZone,
            is AssistantIntent.ScanToPdf,
            is AssistantIntent.SetAppUsageTimer,
            is AssistantIntent.ToggleFocusLock,
            AssistantIntent.ScanSmsBillsForReminders,
            is AssistantIntent.StartBookmarkedRecording,
            is AssistantIntent.AddRecordingBookmark,
            AssistantIntent.StopBookmarkedRecording,
            is AssistantIntent.ToggleBikeMode -> Unit
        }
    }

    fun requestCompanionUnlock(activity: Activity, action: Intent, onUnlocked: () -> Unit) {
        if (!isLocked()) {
            onUnlocked()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            keyguardManager?.requestDismissKeyguard(activity, object : KeyguardDismissCallback() {
                override fun onDismissSucceeded() = onUnlocked()
                override fun onDismissCancelled() = Unit
                override fun onDismissError() = Unit
            })
        } else {
            appContext.startActivity(action.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }

    private fun queueAfterUnlock(intent: AssistantIntent) {
        val queued = when (intent) {
            is AssistantIntent.SendWhatsAppMessage -> PendingUnlockAction.WhatsApp(intent.recipientName, intent.messageBody)
            is AssistantIntent.CallContact -> PendingUnlockAction.Call(intent.name)
            AssistantIntent.OpenUpiScanner -> PendingUnlockAction.UpiScanner
            is AssistantIntent.OpenVault -> PendingUnlockAction.Vault
            AssistantIntent.CallNumberOnScreen -> PendingUnlockAction.CallNumberOnScreen
            AssistantIntent.PayUpiOnScreen -> PendingUnlockAction.PayUpiOnScreen
            is AssistantIntent.ReplyToNotification -> PendingUnlockAction.NotificationReply(
                notificationKey = ImportantNotificationHub.findFor(intent.targetAppOrSender)?.key.orEmpty(),
                replyMessage = intent.replyMessage,
                useAiDraft = intent.useAiDraft,
            )
            else -> return
        }
        queue.enqueue(queued)
    }

}
