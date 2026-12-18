package com.zero.assistant.data

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import com.zero.assistant.AndroidTextToSpeechEngine
import com.zero.assistant.FloatingBotOverlayService
import com.zero.assistant.core.SpeechOutputController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ZeroNotificationListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var vipRepository: VipFilterRepository
    private lateinit var announcer: NotificationVoiceAnnouncer

    override fun onCreate() {
        super.onCreate()
        vipRepository = VipFilterRepository(this)
        announcer = NotificationVoiceAnnouncer(this)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        bound.set(true)
    }

    override fun onListenerDisconnected() {
        bound.set(false)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(notification: StatusBarNotification?) {
        val sbn = notification ?: return
        scope.launch {
            val config = runCatching { vipRepository.config.first() }.getOrNull() ?: return@launch
            processNotification(sbn, config)
        }
    }

    private fun processNotification(sbn: StatusBarNotification, config: VipFilterConfig) {
        if (!config.enabledApps.contains(sbn.packageName)) return
        val androidNotification = sbn.notification ?: return
        if (androidNotification.isGroupSummary() || androidNotification.isOngoingOrProgress()) return
        val appName = applicationInfoLabel(sbn.packageName)
        val sender = extractSender(androidNotification)
        val message = extractMessage(androidNotification)
        if (sender.isBlank() && message.isBlank()) return
        if (isPromotional(androidNotification, message)) return
        val directPriority = directPriority(sbn.packageName, sender, message, config)
        val vip = matchesVip(sender, message, config) || directPriority
        val item = ImportantNotificationItem(
            key = sbn.key,
            appName = appName,
            packageName = sbn.packageName,
            senderName = sender,
            messageText = message,
            isVip = vip,
            timestamp = sbn.postTime,
            replyAction = androidNotification.actions?.firstOrNull {
                it.remoteInputs?.isNotEmpty() == true
            },
            contentIntent = androidNotification.contentIntent,
        )
        ImportantNotificationHub.add(item)
        if (BikeModeController.isEnabled(this) && !vip) return
        if (config.vipOnly && !vip) return
        if (!dndIsOff()) return
        announce(item)
    }

    override fun onNotificationRemoved(notification: StatusBarNotification?) {
        notification?.key?.let(ImportantNotificationHub::remove)
    }

    override fun onDestroy() {
        bound.set(false)
        scope.cancel()
        announcer.close()
        super.onDestroy()
    }

    companion object {
        private val bound = java.util.concurrent.atomic.AtomicBoolean(false)
        fun isBound(): Boolean = bound.get()
    }

    private fun announce(item: ImportantNotificationItem) {
        val summary = item.messageText.take(180).replace('\n', ' ').trim()
        val speaker = item.senderName.ifBlank { "ZERO" }
        announcer.speak("${item.appName} par $speaker ka message hai: $summary. Reply karna hai?")
        FloatingBotOverlayService.show(this)
        updateExpression("Listening")
        scope.launch {
            ForegroundServiceGuard.startMicrophone(
                this@ZeroNotificationListenerService,
                Intent(this@ZeroNotificationListenerService, WakeWordService::class.java)
                    .setAction(WakeWordSettings.ACTION_ONE_SHOT_COMMAND),
            ).onFailure { updateExpression("Idle") }
        }
    }

    private fun dndIsOff(): Boolean =
        getSystemService(NotificationManager::class.java)?.currentInterruptionFilter ==
            NotificationManager.INTERRUPTION_FILTER_NONE

    private fun applicationInfoLabel(packageName: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    } catch (_: Exception) {
        packageName.substringAfterLast('.').replaceFirstChar(Char::uppercase)
    }

    private fun matchesVip(sender: String, message: String, config: VipFilterConfig): Boolean {
        val combined = "$sender $message".lowercase()
        return config.vipSenders.any { combined.contains(it.lowercase()) } ||
            config.urgentKeywords.any { combined.contains(it.lowercase()) }
    }

    private fun directPriority(
        packageName: String,
        sender: String,
        message: String,
        config: VipFilterConfig,
    ): Boolean {
        val text = "$sender $message".lowercase()
        return (packageName == "com.google.android.apps.youtube.creator" &&
            config.ytStudioSubscriberComments &&
            text.containsAny("subscriber", "comment")) ||
            (packageName == "com.google.android.gm" &&
                config.gmailPrimary &&
                text.containsAny("primary", "important", "reply"))
    }

    private fun extractSender(notification: Notification): String {
        val extras = notification.extras
        return extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()
            ?: ""
    }

    private fun extractMessage(notification: Notification): String {
        val extras = notification.extras
        val lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.joinToString(" ") { it.toString() }
            ?.trim()
            .orEmpty()
        return lines.ifBlank {
            extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
                ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
                ?: ""
        }
    }

    private fun Notification.isGroupSummary(): Boolean =
        (flags and Notification.FLAG_GROUP_SUMMARY) != 0

    private fun Notification.isOngoingOrProgress(): Boolean =
        (flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (flags and Notification.FLAG_NO_CLEAR) != 0 ||
            category in setOf(
                Notification.CATEGORY_TRANSPORT,
                Notification.CATEGORY_PROGRESS,
                Notification.CATEGORY_RECOMMENDATION,
                Notification.CATEGORY_STATUS,
                Notification.CATEGORY_PROMO,
            )

    private fun isPromotional(notification: Notification, message: String): Boolean =
        notification.category == Notification.CATEGORY_PROMO ||
            message.lowercase().containsAny("limited offer", "discount", "sale", "promotion", "sponsored")

    private fun String.containsAny(vararg terms: String): Boolean =
        terms.any(::contains)

    private fun updateExpression(mode: String) {
        FloatingBotOverlayService.updateExpression(this, mode)
    }
}

internal class NotificationVoiceAnnouncer(context: Context) : AutoCloseable {
    private val appContext = context.applicationContext
    private val modelManager = ModelDownloadManager(appContext)
    private val humanoidManager = HumanoidTtsManager(appContext)
    private val controller = SpeechOutputController(
        com.zero.assistant.data.KokoroSpeechOutputEngine(
            AndroidTextToSpeechEngine(appContext),
            modelManager,
            humanoidManager,
            appContext,
        ),
        onStatusChanged = {},
    )

    init {
        controller.initialize()
    }

    fun speak(text: String) = controller.speak(text)

    override fun close() {
        controller.close()
        modelManager.close()
        humanoidManager.close()
    }
}
