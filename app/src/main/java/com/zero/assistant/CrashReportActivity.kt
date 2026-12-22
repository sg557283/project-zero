package com.zero.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.zero.assistant.wakeword.WakeWordDiagnostics

class CrashReportActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preferences = getSharedPreferences("zero_crash_report", Context.MODE_PRIVATE)
        val trace = intent?.getStringExtra(CrashReporter.EXTRA_TRACE)
            ?: preferences.getString(CrashReporter.KEY_TRACE, "").orEmpty()
        val threadName = intent?.getStringExtra(CrashReporter.EXTRA_THREAD)
            ?: preferences.getString(CrashReporter.KEY_THREAD, "unknown").orEmpty()
        val exception = intent?.getStringExtra(CrashReporter.EXTRA_EXCEPTION)
            ?: preferences.getString(CrashReporter.KEY_EXCEPTION, "Unknown exception").orEmpty()
        val message = intent?.getStringExtra(CrashReporter.EXTRA_MESSAGE)
            ?: preferences.getString(CrashReporter.KEY_MESSAGE, "").orEmpty()
        val crashLog = if (trace.isBlank()) {
            "No Java crash log has been recorded in this process."
        } else {
            "FATAL EXCEPTION: $threadName\n$exception${message.takeIf(String::isNotBlank)?.let { ": $it" }.orEmpty()}\n$trace"
        }
        val wakeWordLog = buildString {
            WakeWordDiagnostics.latest(this@CrashReportActivity)?.let {
                append("Last wake-word native initialization checkpoint: $it\n")
            }
            WakeWordDiagnostics.log(this@CrashReportActivity).takeIf(String::isNotBlank)?.let {
                append("\nWake-word diagnostic history:\n")
                append(it)
            }
            WakeWordDiagnostics.lastNativeCrashLog(this@CrashReportActivity).takeIf(String::isNotBlank)?.let {
                append("\nLast native C++ crash output:\n")
                append(it)
            }
        }
        val fullLog = listOf(crashLog, wakeWordLog).filter(String::isNotBlank).joinToString("\n\n")

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.rgb(5, 7, 11))
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        content.addView(
            TextView(this).apply {
                text = "ZERO-Assist stopped unexpectedly"
                textSize = 22f
                setTextColor(Color.WHITE)
                setTypeface(typeface, Typeface.BOLD)
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        content.addView(
            TextView(this).apply {
                text = "Copy the complete crash log before restarting ZERO."
                textSize = 14f
                setTextColor(Color.LTGRAY)
                setPadding(0, dp(8), 0, dp(12))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val copyButton = Button(this).apply {
            text = "Copy Crash Log"
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(0, 137, 123))
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText("ZERO crash log", fullLog),
                )
                text = "Copied"
            }
        }
        content.addView(
            copyButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        val restartButton = Button(this).apply {
            text = "Restart App"
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(Color.rgb(103, 58, 183))
            setOnClickListener {
                startActivity(
                    Intent(this@CrashReportActivity, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK,
                    ),
                )
                finish()
            }
        }
        content.addView(
            restartButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val logView = TextView(this).apply {
            text = fullLog
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, 0)
        }
        val scrollView = ScrollView(this).apply {
            addView(logView)
        }
        content.addView(
            scrollView,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setContentView(content)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
