package com.zero.assistant.data

import android.app.Notification
import android.app.PendingIntent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ImportantNotificationItem(
    val key: String,
    val appName: String,
    val packageName: String,
    val senderName: String,
    val messageText: String,
    val isVip: Boolean,
    val timestamp: Long,
    val replyAction: Notification.Action?,
    val contentIntent: PendingIntent?,
)

object ImportantNotificationHub {
    private val mutableItems = MutableStateFlow<List<ImportantNotificationItem>>(emptyList())
    val items: StateFlow<List<ImportantNotificationItem>> = mutableItems.asStateFlow()

    fun add(item: ImportantNotificationItem) {
        val current = mutableItems.value.filterNot { it.key == item.key }
        mutableItems.value = (listOf(item) + current).take(MAX_ITEMS)
    }

    fun remove(key: String) {
        mutableItems.value = mutableItems.value.filterNot { it.key == key }
    }

    fun find(key: String): ImportantNotificationItem? = mutableItems.value.firstOrNull { it.key == key }

    fun findFor(target: String?): ImportantNotificationItem? {
        val query = target?.trim()?.lowercase().orEmpty()
        if (query.isBlank()) return mutableItems.value.firstOrNull()
        return mutableItems.value.firstOrNull {
            it.key.lowercase() == query ||
            it.senderName.lowercase().contains(query) ||
                it.appName.lowercase().contains(query) ||
                it.packageName.lowercase().contains(query)
        }
    }

    private const val MAX_ITEMS = 40
}
