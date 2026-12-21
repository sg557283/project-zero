package com.zero.assistant.wakeword

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object WakeWordDiagnostics {
    private const val PREFERENCES = "zero_wake_diagnostics"
    private const val KEY_CHECKPOINT = "initialization_checkpoint"
    private const val KEY_INCOMPLETE = "initialization_incomplete"
    private const val MAX_LOG_BYTES = 64 * 1024L

    fun checkpoint(context: Context, step: Int, label: String, inProgress: Boolean) {
        val app = context.applicationContext
        val message = "$step: $label"
        val saved = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CHECKPOINT, message)
            .putBoolean(KEY_INCOMPLETE, inProgress)
            .commit()
        check(saved) { "Wake-word initialization checkpoint could not be saved." }

        val log = File(app.filesDir, "diagnostics/wake-word.log")
        check(log.parentFile?.isDirectory == true || log.parentFile?.mkdirs() == true) {
            "Wake-word diagnostics directory could not be created."
        }
        if (log.length() > MAX_LOG_BYTES) {
            check(log.delete()) { "The previous wake-word diagnostics log could not be rotated." }
        }
        FileOutputStream(log, true).use { output ->
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())
            output.write("$timestamp $message\n".toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
    }

    fun latest(context: Context): String? =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getString(KEY_CHECKPOINT, null)

    fun hasIncompleteInitialization(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(KEY_INCOMPLETE, false)

    fun failure(context: Context, failure: Throwable) {
        val previous = latest(context) ?: "Wake-word initialization"
        val detail = failure.message?.takeIf(String::isNotBlank) ?: failure.javaClass.simpleName
        val saved = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CHECKPOINT, "$previous — failed: $detail")
            .putBoolean(KEY_INCOMPLETE, false)
            .commit()
        check(saved) { "Wake-word failure diagnostics could not be saved." }
        appendLog(context, "$previous — failed: $detail")
    }

    fun log(context: Context): String {
        val file = File(context.applicationContext.filesDir, "diagnostics/wake-word.log")
        return if (file.isFile) file.readText().takeLast(MAX_LOG_BYTES.toInt()) else ""
    }

    private fun appendLog(context: Context, message: String) {
        val log = File(context.applicationContext.filesDir, "diagnostics/wake-word.log")
        check(log.parentFile?.isDirectory == true || log.parentFile?.mkdirs() == true) {
            "Wake-word diagnostics directory could not be created."
        }
        if (log.length() > MAX_LOG_BYTES) {
            check(log.delete()) { "The previous wake-word diagnostics log could not be rotated." }
        }
        FileOutputStream(log, true).use { output ->
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())
            output.write("$timestamp $message\n".toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
    }
}
