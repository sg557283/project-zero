package com.zero.assistant.data

import android.os.Handler
import android.os.Looper
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

internal class ScreenSnapshot(
    text: String,
    val packageName: String,
    val focusedFieldId: String?,
) : AutoCloseable {
    private var textBuffer: CharArray? = text.toCharArray()

    @Synchronized
    fun text(): String = textBuffer?.let { String(it) }
        ?: throw IllegalStateException("Screen snapshot has already been cleared.")

    @Synchronized
    override fun close() {
        textBuffer?.fill('\u0000')
        textBuffer = null
    }

}

internal enum class ScreenAiTask {
    SUMMARIZE,
    TRANSLATE,
    DRAFT_REPLY,
    QUESTION,
}

internal class ScreenAiRequest(
    prompt: String,
    val task: ScreenAiTask,
    val packageName: String,
    val focusedFieldId: String?,
) : AutoCloseable {
    val id: String = UUID.randomUUID().toString()
    @Volatile private var promptBuffer: CharArray? = prompt.toCharArray()

    @Synchronized
    fun prompt(): String = promptBuffer?.let { String(it) }
        ?: throw IllegalStateException("Screen request has already been cleared.")

    @Synchronized
    override fun close() {
        promptBuffer?.fill('\u0000')
        promptBuffer = null
    }
}

internal class ScreenContextReader {
    fun capture(): ScreenSnapshot {
        val service = ZeroAccessibilityService.activeInstance()
            ?: throw IllegalStateException("Enable ZERO's Accessibility service to read the active screen.")
        return onServiceThread(service) {
            service.captureActiveScreenSnapshot()
                ?: throw IllegalStateException("There is no readable text on the active screen.")
        }

    }

    fun insertDraft(text: String, packageName: String, focusedFieldId: String?): String {
        val service = ZeroAccessibilityService.activeInstance()
            ?: throw IllegalStateException("ZERO's Accessibility service is not available.")
        return onServiceThread(service) {
            service.insertDraftIntoActiveField(text, packageName, focusedFieldId)
        }

    }

    private fun <T> onServiceThread(service: ZeroAccessibilityService, action: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return action()
        val abandoned = AtomicBoolean(false)
        val task = FutureTask(Callable<T> {
            if (ZeroAccessibilityService.activeInstance() !== service) {
                throw IllegalStateException("ZERO's Accessibility service disconnected during screen access.")
            }
            val result = action()
            if (abandoned.get()) (result as? AutoCloseable)?.close()
            result
        })
        val handler = Handler(Looper.getMainLooper())
        if (!handler.post(task)) throw IllegalStateException("Could not access the active screen.")
        try {
            return task.get(SERVICE_THREAD_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            abandoned.set(true)
            task.cancel(false)
            throw IllegalStateException("Timed out while reading the active screen.")
        } catch (failure: ExecutionException) {
            throw failure.cause ?: failure
        } catch (failure: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Screen access was interrupted.", failure)
        }
    }

    private companion object {
        const val SERVICE_THREAD_TIMEOUT_MS = 2_000L
    }
}

internal class AppLockPendingException(val targetPackage: String) :
    IllegalStateException("Please unlock the app first so I can read it.")

internal object PendingScreenActionQueue {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pending: PendingAction? = null
    private val timeout = Runnable {
        pending = null
    }

    fun enqueue(targetPackage: String, action: () -> Unit) {
        pending = PendingAction(targetPackage, action)
        mainHandler.removeCallbacks(timeout)
        mainHandler.postDelayed(timeout, 45_000L)
    }

    fun executeIfTarget(packageName: String) {
        val action = pending?.takeIf { it.targetPackage == packageName } ?: return
        pending = null
        mainHandler.removeCallbacks(timeout)
        action.callback()
    }

    private data class PendingAction(
        val targetPackage: String,
        val callback: () -> Unit,
    )
}
