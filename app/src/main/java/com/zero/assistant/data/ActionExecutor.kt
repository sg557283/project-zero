package com.zero.assistant.data

import android.content.Context
import android.content.Intent
import com.zero.assistant.wakeword.ZeroWakeWordService
import com.zero.assistant.wakeword.WakeWordSettings
import android.media.AudioManager
import android.view.KeyEvent
import com.zero.assistant.MainActivity
import com.zero.assistant.BotBubbleAction
import com.zero.assistant.TransparentBotCameraActivity
import com.zero.assistant.TransparentVoiceTriggerActivity
import com.zero.assistant.core.AssistantAction
import com.zero.assistant.voice.VoiceResponseFormatter

object ActionExecutor {
    const val EXTRA_OPEN_PAGE = "com.zero.assistant.extra.OPEN_PAGE"
    const val ACTION_TRIGGER_TEST_FEEDBACK = "com.zero.assistant.action.TRIGGER_TEST_FEEDBACK"
    const val EXTRA_TRIGGER_TEST_MESSAGE = "com.zero.assistant.extra.TRIGGER_TEST_MESSAGE"

    fun execute(
        context: Context,
        action: AssistantAction,
        speak: (String) -> Unit = {},
    ): String {
        val result = when (action) {
            AssistantAction.OPEN_ASSISTANT -> {
                startCommandListening(context)
            }
            AssistantAction.OPEN_UPI_SCANNER -> {
                openPage(context, "Scanner")
                "Opening scanner."
            }
            AssistantAction.OPEN_CAMERA -> {
                val intent = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent.resolveActivity(context.packageManager) == null) "Not supported."
                else {
                    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Opening camera."
                }
            }
            AssistantAction.TOGGLE_FLASHLIGHT -> toggleFlashlight(context)
            AssistantAction.AUTO_CLICK_TARGET -> {
                val response = startCommandListening(context)
                if (response.startsWith("ZERO is listening")) {
                    "Listening."
                } else response
            }
            AssistantAction.SCREEN_NAVIGATION -> {
                WakeWordSettings.requestOnScreenAction(context, "go back")
                "Back requested."
            }
            AssistantAction.SYSTEM_MEDIA_CONTROL -> dispatchMediaToggle(context)
            AssistantAction.OFFLINE_CALL_SMS -> {
                openPage(context, "Phone")
                "Opening phone."
            }
            AssistantAction.EMERGENCY_SOS -> {
                openPage(context, "Emergency")
                "Opening emergency."
            }
            AssistantAction.OFFLINE_VOICE_NOTE -> {
                openPage(context, "Notes")
                "Opening notes."
            }
        }
        val formatted = VoiceResponseFormatter.formatActionResponse(action, result)
        speak(formatted)
        return formatted
    }

    fun executeBotBubble(context: Context, bubble: BotBubbleAction): String {
        when (bubble) {
            BotBubbleAction.Voice -> {
                context.startActivity(
                    Intent(context, TransparentVoiceTriggerActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return "Listening."
            }
            BotBubbleAction.Flashlight -> {
                context.startActivity(
                    Intent(context, TransparentBotCameraActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                return "Checking."
            }
            else -> Unit
        }
        val action = bubble.assistantAction ?: return "Unavailable."
        return execute(context, action)
    }

    private fun dispatchMediaToggle(context: Context): String {
        val manager = context.getSystemService(AudioManager::class.java) ?: return "Unavailable."
        val now = android.os.SystemClock.uptimeMillis()
        manager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        manager.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        return "Done."
    }

    private fun toggleFlashlight(context: Context): String {
        val guard = PocketGuardManager.get(context)
        if (guard.isPocketLocked() && TorchController.state(context) != true) {
            android.util.Log.w("ZERO-PocketGuard", "Blocked accidental pocket flashlight trigger")
            return "Unable."
        }
        return TorchController.toggle(context)
            .fold({ if (it) "Flashlight on." else "Flashlight off." }, { it.message ?: "Flashlight could not be changed." })
    }

    private fun startCommandListening(context: Context): String =
        ForegroundServiceGuard.startMicrophone(
            context,
            Intent(context, ZeroWakeWordService::class.java).setAction(WakeWordSettings.ACTION_ACTIVATE),
        ).fold(
            onSuccess = { "Listening." },
            onFailure = { "Unable." },
        )

    private fun openPage(context: Context, page: String) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(EXTRA_OPEN_PAGE, page),
        )
    }

}
