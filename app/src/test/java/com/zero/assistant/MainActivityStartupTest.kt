package com.zero.assistant

import android.Manifest
import android.content.pm.PackageManager
import androidx.lifecycle.Lifecycle
import androidx.core.content.ContextCompat
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainActivityStartupTest {
    @Test
    fun coldStartReachesResumedWithoutMicrophonePermission() {
        val testExceptionHandler = Thread.getDefaultUncaughtExceptionHandler()
        CrashReporter.install(RuntimeEnvironment.getApplication())
        Thread.setDefaultUncaughtExceptionHandler(testExceptionHandler)
        try {
            val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
            try {
                val activity = controller.get()
                assertEquals(Lifecycle.State.RESUMED, activity.lifecycle.currentState)
                assertEquals(
                    PackageManager.PERMISSION_DENIED,
                    ContextCompat.checkSelfPermission(activity, Manifest.permission.RECORD_AUDIO),
                )
            } finally {
                controller.pause().stop().destroy()
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(testExceptionHandler)
        }
    }
}
