package com.zero.assistant.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

sealed interface PendingUnlockAction {
    data class WhatsApp(val recipientName: String, val messageBody: String) : PendingUnlockAction
    data class Call(val recipientName: String) : PendingUnlockAction
    data object UpiScanner : PendingUnlockAction
    data object Vault : PendingUnlockAction
    data object CallNumberOnScreen : PendingUnlockAction
    data object PayUpiOnScreen : PendingUnlockAction
    data class NotificationReply(
        val notificationKey: String,
        val replyMessage: String,
        val useAiDraft: Boolean,
    ) : PendingUnlockAction
}

class PendingUnlockActionQueue(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun enqueue(action: PendingUnlockAction, nowMillis: Long = System.currentTimeMillis()) {
        val queue = peekAll().filter { it.expiresAtMillis > nowMillis }.toMutableList()
        queue += QueuedUnlockAction(action, nowMillis + QUEUE_TIMEOUT_MS)
        write(queue)
    }

    @Synchronized
    fun peekAll(nowMillis: Long = System.currentTimeMillis()): List<QueuedUnlockAction> {
        val array = runCatching { JSONArray(preferences.getString(KEY_QUEUE, "[]") ?: "[]") }.getOrElse { JSONArray() }
        val valid = mutableListOf<QueuedUnlockAction>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val expires = item.optLong("expires", 0L)
            if (expires <= nowMillis) continue
            val action = when (item.optString("type")) {
                "whatsapp" -> PendingUnlockAction.WhatsApp(item.optString("recipient"), item.optString("message"))
                "call" -> PendingUnlockAction.Call(item.optString("recipient"))
                "upi" -> PendingUnlockAction.UpiScanner
                "vault" -> PendingUnlockAction.Vault
                "call_number_on_screen" -> PendingUnlockAction.CallNumberOnScreen
                "pay_upi_on_screen" -> PendingUnlockAction.PayUpiOnScreen
                "notification_reply" -> PendingUnlockAction.NotificationReply(
                    item.optString("notification_key"),
                    item.optString("reply_message"),
                    item.optBoolean("use_ai_draft"),
                )
                else -> null
            }
            if (action != null) valid += QueuedUnlockAction(action, expires)
        }
        write(valid)
        return valid
    }

    @Synchronized
    fun poll(nowMillis: Long = System.currentTimeMillis()): QueuedUnlockAction? {
        val queue = peekAll(nowMillis)
        val first = queue.firstOrNull() ?: return null
        write(queue.drop(1))
        return first
    }

    @Synchronized
    fun clear() = preferences.edit().remove(KEY_QUEUE).apply()

    private fun write(queue: List<QueuedUnlockAction>) {
        val array = JSONArray()
        queue.forEach { queued ->
            val item = JSONObject().put("expires", queued.expiresAtMillis)
            when (val action = queued.action) {
                is PendingUnlockAction.WhatsApp -> item.put("type", "whatsapp").put("recipient", action.recipientName).put("message", action.messageBody)
                is PendingUnlockAction.Call -> item.put("type", "call").put("recipient", action.recipientName)
                PendingUnlockAction.UpiScanner -> item.put("type", "upi")
                PendingUnlockAction.Vault -> item.put("type", "vault")
                PendingUnlockAction.CallNumberOnScreen -> item.put("type", "call_number_on_screen")
                PendingUnlockAction.PayUpiOnScreen -> item.put("type", "pay_upi_on_screen")
                is PendingUnlockAction.NotificationReply -> item
                    .put("type", "notification_reply")
                    .put("notification_key", action.notificationKey)
                    .put("reply_message", action.replyMessage)
                    .put("use_ai_draft", action.useAiDraft)
            }
            array.put(item)
        }
        preferences.edit().putString(KEY_QUEUE, array.toString()).apply()
    }

    data class QueuedUnlockAction(val action: PendingUnlockAction, val expiresAtMillis: Long)

    private companion object {
        const val PREFS = "zero_pending_unlock_queue"
        const val KEY_QUEUE = "queue_v1"
        const val QUEUE_TIMEOUT_MS = 60_000L
    }
}
