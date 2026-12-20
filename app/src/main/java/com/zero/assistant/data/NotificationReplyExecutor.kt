package com.zero.assistant.data

import android.app.KeyguardManager
import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import com.zero.assistant.NotificationUnlockActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class NotificationReplyExecutor(context: Context) {
    private val appContext = context.applicationContext

    fun reply(
        target: String?,
        message: String,
        useAiDraft: Boolean,
    ): Result<String> = runCatching {
        val item = ImportantNotificationHub.findFor(target)
            ?: error("No important notification matched \"$target\".")
        if (isLocked()) {
            val queued = PendingUnlockAction.NotificationReply(item.key, message, useAiDraft)
            check(queueForUnlock(queued)) { "Unlock request could not be started." }
            return@runCatching "Unlock your phone to send this reply."
        }
        if (useAiDraft) {
            val draft = runBlocking(Dispatchers.IO) {
                com.zero.assistant.network.UniversalAiClient(appContext)
                    .draftNotificationReply(item.senderName, item.messageText)
            }.getOrThrow()
            sendReply(item, draft)
        } else {
            sendReply(item, message)
        }
    }

    fun replyToQueued(action: PendingUnlockAction.NotificationReply): Result<String> = runCatching {
        val item = ImportantNotificationHub.find(action.notificationKey)
            ?: error("The notification is no longer available.")
        val message = if (action.useAiDraft) {
            runBlocking(Dispatchers.IO) {
                com.zero.assistant.network.UniversalAiClient(appContext)
                    .draftNotificationReply(item.senderName, item.messageText)
            }.getOrThrow()
        } else {
            action.replyMessage
        }
        sendReply(item, message)
    }

    fun queueForUnlock(action: PendingUnlockAction.NotificationReply): Boolean {
        if (!isLocked()) return false
        PendingUnlockActionQueue(appContext).enqueue(action)
        appContext.startActivity(
            Intent(appContext, NotificationUnlockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
        return true
    }

    private fun sendReply(item: ImportantNotificationItem, message: String): String {
        val action = item.replyAction
        val remoteInput = action?.remoteInputs?.firstOrNull()
        if (action != null && remoteInput != null) {
            val fillInIntent = Intent()
            val results = Bundle().apply {
                putCharSequence(remoteInput.resultKey, message)
            }
            RemoteInput.addResultsToIntent(action.remoteInputs, fillInIntent, results)
            action.actionIntent.send(appContext, 0, fillInIntent)
        } else if (item.contentIntent != null) {
            item.contentIntent.send(appContext, 0, null)
        } else {
            error("This notification does not support inline reply.")
        }
        NotificationVoiceAnnouncer(appContext).speak("Reply bhej diya.")
        return "Reply bhej diya."
    }

    private fun isLocked(): Boolean =
        appContext.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    companion object {
        fun launchForUnlock(context: Context, notificationKey: String, message: String, useAiDraft: Boolean): Boolean {
            val executor = NotificationReplyExecutor(context)
            return executor.queueForUnlock(
                PendingUnlockAction.NotificationReply(notificationKey, message, useAiDraft),
            )
        }
    }
}
