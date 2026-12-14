package com.zero.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.zero.assistant.data.LockscreenBotController
import com.zero.assistant.data.NotificationReplyExecutor

class NotificationUnlockActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LockscreenBotController(this).requestCompanionUnlock(
            this,
            Intent(this, NotificationUnlockActivity::class.java),
        ) {
            NotificationReplyExecutor(this).replyToQueued(
                com.zero.assistant.data.PendingUnlockActionQueue(this).poll()?.action
                    as? com.zero.assistant.data.PendingUnlockAction.NotificationReply
                    ?: return@requestCompanionUnlock,
            )
            finish()
        }
    }
}
