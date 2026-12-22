package com.zero.assistant.wakeword

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

object WakeWordDiagnostics {
    private const val PREFERENCES = "zero_wake_diagnostics"
    private const val KEY_CHECKPOINT = "initialization_checkpoint"
    private const val KEY_INCOMPLETE = "initialization_incomplete"
    private const val KEY_NATIVE_SESSION_ACTIVE = "native_session_active"
    private const val KEY_NATIVE_LOG = "native_log_output"
    private const val MAX_LOG_BYTES = 64 * 1024L
    private const val MAX_NATIVE_LOG_CHARS = 8 * 1024
    private const val LAST_NATIVE_CRASH_FILE = "last_native_crash.txt"

    fun checkpoint(context: Context, step: Int, label: String, inProgress: Boolean) {
        val app = context.applicationContext
        val message = "$step: $label"
        val editor = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CHECKPOINT, message)
            .putBoolean(KEY_INCOMPLETE, inProgress)
        val saved = editor.commit()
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
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).let { preferences ->
            val checkpoint = preferences.getString(KEY_CHECKPOINT, null)
            val nativeLog = preferences.getString(KEY_NATIVE_LOG, null)
                ?: lastNativeCrashLog(context)
            listOfNotNull(checkpoint, nativeLog.takeIf(String::isNotBlank)?.let { "Native logcat:\n$it" })
                .joinToString("\n")
                .takeIf(String::isNotBlank)
        }

    fun hasIncompleteInitialization(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).let {
            it.getBoolean(KEY_INCOMPLETE, false) || it.getBoolean(KEY_NATIVE_SESSION_ACTIVE, false)
        }

    fun setNativeSessionActive(context: Context, active: Boolean) {
        val saved = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_NATIVE_SESSION_ACTIVE, active)
            .commit()
        check(saved) { "Wake-word native session state could not be saved." }
    }

    fun markRecoveryHandled(context: Context) {
        val saved = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_INCOMPLETE, false)
            .putBoolean(KEY_NATIVE_SESSION_ACTIVE, false)
            .commit()
        check(saved) { "Wake-word recovery state could not be saved." }
    }

    fun failure(context: Context, failure: Throwable) {
        val previous = latest(context) ?: "Wake-word initialization"
        var root = failure
        while (root.cause != null && root.cause !== root) root = root.cause!!
        val detail = root.message?.takeIf(String::isNotBlank) ?: root.javaClass.simpleName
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

    fun captureNativeLogs(context: Context): String {
        val app = context.applicationContext
        val result = runCatching {
            val process = ProcessBuilder(
                "logcat",
                "-d",
                "-t",
                "50",
                "-v",
                "brief",
                "SherpaOnnx:V",
                "sherpa-onnx:V",
                "sherpa-onnx-jni:V",
                "libc:E",
                "DEBUG:E",
                "*:F",
            ).redirectErrorStream(true).start()
            val output = ByteArrayOutputStream()
            val reader = Thread {
                process.inputStream.use { input -> input.copyTo(output) }
            }.apply {
                isDaemon = true
                start()
            }
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                error("logcat did not finish in time.")
            }
            reader.join(1_000L)
            check(!reader.isAlive) { "logcat output could not be collected." }
            val text = output.toString(Charsets.UTF_8.name()).trim()
            check(process.exitValue() == 0) {
                text.ifBlank { "logcat exited with code ${process.exitValue()}." }
            }
            text.takeLast(MAX_NATIVE_LOG_CHARS).ifBlank {
                "No matching native error entries were available in logcat."
            }
        }.getOrElse { failure ->
            "Native logcat output unavailable: ${failure.message ?: failure.javaClass.simpleName}"
        }
        if (!result.startsWith("Native logcat output unavailable:") &&
            !result.startsWith("No matching native error entries")
        ) {
            writeLastNativeCrashLog(app, result)
        }
        val displayResult = if (result.startsWith("Native logcat output unavailable:") ||
            result.startsWith("No matching native error entries")
        ) {
            lastNativeCrashLog(app).ifBlank { result }
        } else result
        val saved = app.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_NATIVE_LOG, displayResult)
            .commit()
        check(saved) { "Native wake-word diagnostics could not be saved." }
        appendLog(app, "Native logcat capture: $displayResult")
        return displayResult
    }

    fun lastNativeCrashLog(context: Context): String {
        val file = File(context.applicationContext.filesDir, "diagnostics/$LAST_NATIVE_CRASH_FILE")
        return if (file.isFile) file.readText().takeLast(MAX_NATIVE_LOG_CHARS) else ""
    }

    private fun writeLastNativeCrashLog(context: Context, message: String) {
        val file = File(context.applicationContext.filesDir, "diagnostics/$LAST_NATIVE_CRASH_FILE")
        check(file.parentFile?.isDirectory == true || file.parentFile?.mkdirs() == true) {
            "Wake-word diagnostics directory could not be created."
        }
        FileOutputStream(file).use { output ->
            output.write(message.toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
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
