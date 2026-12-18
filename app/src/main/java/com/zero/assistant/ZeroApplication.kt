package com.zero.assistant

import android.app.Application
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class ZeroApplication : Application() {
    override fun onCreate() {
        CrashReporter.install(this)
        super.onCreate()
        if (CrashReporter.isCrashReportProcess(this)) return
        com.zero.assistant.data.DefaultAppsRepository(this)
        processStartElapsedMs = SystemClock.elapsedRealtime()
    }

    companion object {
        @Volatile private var processStartElapsedMs: Long = 0L
        @Volatile private var firstFrameElapsedMs: Long? = null
        private val maintenanceStarted = AtomicBoolean(false)

        fun recordFirstFrame() {
            if (firstFrameElapsedMs == null) firstFrameElapsedMs = SystemClock.elapsedRealtime()
        }

        fun coldStartToFirstFrameMs(): Long? =
            firstFrameElapsedMs?.let { it - processStartElapsedMs }

        fun startDeferredMaintenance(context: Application) {
            if (!maintenanceStarted.compareAndSet(false, true)) return
            Thread({
                LegacyModelCleanup.remove(appContext = context)
            }, "ZERO-LegacyModelCleanup").apply {
                isDaemon = true
                start()
            }
        }
    }

    private object LegacyModelCleanup {
        fun remove(appContext: Application) {
            val legacyModelDirectories = listOf(
                File(appContext.filesDir, "voice_models/kokoro"),
                File(appContext.cacheDir, "kokoro-int8-multi-lang-v1-0.tar.bz2.part"),
                File(appContext.getExternalFilesDir("voice_models"), "kokoro"),
            )
            legacyModelDirectories.forEach { path ->
                if (path.exists() && !path.deleteRecursively()) {
                    Log.w(TAG, "Could not remove legacy model data at ${path.absolutePath}.")
                }
            }
            listOf(appContext.filesDir, appContext.cacheDir, appContext.getExternalFilesDir(null))
                .filterNotNull()
                .forEach { root ->
                    root.listFiles()
                        .orEmpty()
                        .filter { it.name.startsWith("vosk-", ignoreCase = true) }
                        .forEach { path ->
                            if (!path.deleteRecursively()) Log.w(TAG, "Could not remove legacy Vosk data at ${path.absolutePath}.")
                        }
                }
        }

        private const val TAG = "ZERO-LegacyCleanup"
    }
}
