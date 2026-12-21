package com.zero.assistant.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.zero.assistant.call.ZeroCallManager
import com.zero.assistant.wakeword.WakeWordSettings

class PostUnlockActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_USER_PRESENT) return
        val controller = LockscreenBotController(context)
        if (controller.isLocked()) return

        val queued = PendingUnlockActionQueue(context).poll() ?: return
        val pendingResult = goAsync()
        Thread {
            var message = "The queued action could not be completed."
            try {
                message = when (val action = queued.action) {
                    is PendingUnlockAction.WhatsApp -> {
                        val handler = WhatsAppActionHandler(context)
                        val target = handler.resolveTarget(action.recipientName)
                            ?: error("Could not find ${action.recipientName} in contacts.")
                        handler.launchChat(target, action.messageBody).getOrThrow()
                    }
                    is PendingUnlockAction.Call -> {
                        val handler = WhatsAppActionHandler(context)
                        val target = handler.resolveTarget(action.recipientName)
                            ?: error("Could not find ${action.recipientName} in contacts.")
                        if (ZeroCallManager.placeCall(context, target.phoneNumber)) {
                            "Calling ${target.recipientName} through ZERO."
                        } else {
                            "ZERO could not place the call."
                        }
                    }
                    PendingUnlockAction.UpiScanner -> {
                        val launch = Intent(context, com.zero.assistant.MainActivity::class.java)
                            .putExtra(ActionExecutor.EXTRA_OPEN_PAGE, "Scanner")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                        "Opening ZERO's QR scanner."
                    }
                    PendingUnlockAction.Vault -> {
                        val launch = Intent(context, com.zero.assistant.MainActivity::class.java)
                            .putExtra(ActionExecutor.EXTRA_OPEN_PAGE, "Vault")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                        "Opening ZERO Vault."
                    }
                    PendingUnlockAction.CallNumberOnScreen ->
                        executeScreenIntent(context, com.zero.assistant.core.AssistantIntent.CallNumberOnScreen)
                    PendingUnlockAction.PayUpiOnScreen ->
                        executeScreenIntent(context, com.zero.assistant.core.AssistantIntent.PayUpiOnScreen)
                    is PendingUnlockAction.NotificationReply ->
                        NotificationReplyExecutor(context).replyToQueued(action).getOrElse {
                            it.message ?: "The queued notification reply could not be sent."
                        }
                }
            } catch (failure: Exception) {
                message = failure.message ?: "The queued action could not be completed."
                Log.e(TAG, "Post-unlock action failed.", failure)
            } finally {
                try {
                    WakeWordSettings.updateAssistantPanel(context, message, dismissAfterMillis = 6_000L)
                } catch (failure: Exception) {
                    Log.e(TAG, "Could not report post-unlock action status.", failure)
                } finally {
                    pendingResult.finish()
                }
            }
        }.apply { name = "ZERO-PostUnlockAction" }.start()
    }

    private companion object {
        const val TAG = "ZERO-PostUnlock"
    }

    private fun executeScreenIntent(context: Context, intent: com.zero.assistant.core.AssistantIntent): String =
        when (val result = IntentActionExecutor(context).execute(intent)) {
            is IntentActionResult.Completed -> result.message
            is IntentActionResult.NeedsUserAction -> result.message
            is IntentActionResult.ScreenRequestStarted -> result.message
        }
}
