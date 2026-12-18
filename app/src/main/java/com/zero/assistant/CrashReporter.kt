package com.zero.assistant

import android.app.Application
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal object CrashReporter {
    private const val PREFERENCES = "zero_crash_report"
    const val KEY_TRACE = "last_crash_trace"
    const val KEY_THREAD = "last_crash_thread"
    const val KEY_EXCEPTION = "last_crash_exception"
    const val KEY_MESSAGE = "last_crash_message"
    const val EXTRA_TRACE = "com.zero.assistant.extra.CRASH_TRACE"
    const val EXTRA_THREAD = "com.zero.assistant.extra.CRASH_THREAD"
    const val EXTRA_EXCEPTION = "com.zero.assistant.extra.CRASH_EXCEPTION"
    const val EXTRA_MESSAGE = "com.zero.assistant.extra.CRASH_MESSAGE"
    private const val CRASH_PROCESS_SUFFIX = ":crash"
    private const val TAG = "ZERO-CrashReporter"
    private val installed = AtomicBoolean(false)
    private val handlingCrash = AtomicBoolean(false)

    fun install(application: Application) {
        if (Build.FINGERPRINT.startsWith("robolectric", ignoreCase = true) ||
            runCatching { Class.forName("org.robolectric.RobolectricTestRunner", false, javaClass.classLoader) }.isSuccess
        ) return
        if (!installed.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            if (!handlingCrash.compareAndSet(false, true)) {
                terminateWith(previous, thread, failure)
                return@setDefaultUncaughtExceptionHandler
            }
            try {
                val trace = Log.getStackTraceString(failure)
                runCatching {
                    val log = java.io.File(application.filesDir, "diagnostics/crashes.log")
                    log.parentFile?.mkdirs()
                    log.appendText(
                        "\n${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date())} " +
                            "thread=${thread.name}\n$trace\n",
                    )
                }.onFailure { Log.e(TAG, "Could not persist crash diagnostics.", it) }
                val preferences = application.getSharedPreferences(PREFERENCES, Application.MODE_PRIVATE)
                val saved = preferences.edit()
                    .putString(KEY_TRACE, trace)
                    .putString(KEY_THREAD, thread.name)
                    .putString(KEY_EXCEPTION, failure.javaClass.name)
                    .putString(KEY_MESSAGE, failure.message.orEmpty())
                    .commit()
                if (!saved) Log.e(TAG, "Crash details could not be saved.")

                if (!isCrashReportProcess(application)) {
                    application.startActivity(
                        Intent(application, CrashReportActivity::class.java).addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
                        ).putExtra(EXTRA_TRACE, trace)
                            .putExtra(EXTRA_THREAD, thread.name)
                            .putExtra(EXTRA_EXCEPTION, failure.javaClass.name)
                            .putExtra(EXTRA_MESSAGE, failure.message.orEmpty()),
                    )
                }
            } catch (reportFailure: Throwable) {
                Log.e(TAG, "The on-screen crash report could not be launched.", reportFailure)
            } finally {
                terminateWith(previous, thread, failure)
            }
        }
    }

    fun isCrashReportProcess(context: Context): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            runCatching {
                context.getSystemService(ActivityManager::class.java)
                    ?.runningAppProcesses
                    ?.firstOrNull { it.pid == Process.myPid() }
                    ?.processName
            }.getOrNull() ?: runCatching {
                java.io.File("/proc/self/cmdline").readText().substringBefore('\u0000')
            }.getOrNull()
        }
        return processName?.endsWith(CRASH_PROCESS_SUFFIX) == true
    }

    private fun terminateWith(
        previous: Thread.UncaughtExceptionHandler?,
        thread: Thread,
        failure: Throwable,
    ) {
        try {
            previous?.uncaughtException(thread, failure)
        } catch (handlerFailure: Throwable) {
            Log.e(TAG, "The previous uncaught exception handler failed.", handlerFailure)
        } finally {
            try {
                Process.killProcess(Process.myPid())
            } catch (killFailure: Throwable) {
                Log.e(TAG, "The crashed process could not be terminated directly.", killFailure)
            }
            kotlin.system.exitProcess(10)
        }
    }
}
