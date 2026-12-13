package com.zero.assistant.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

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
                        val dial = Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:${target.phoneNumber}"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(dial)
                        "Dialer opened for ${target.recipientName}."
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
}
