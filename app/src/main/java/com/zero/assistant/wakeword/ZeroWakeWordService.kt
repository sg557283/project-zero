package com.zero.assistant.wakeword

import android.Manifest
import android.app.KeyguardManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.telephony.TelephonyCallback
import android.telephony.PhoneStateListener
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.zero.assistant.MainActivity
import com.zero.assistant.R
import com.zero.assistant.audio.AudioPipelineManager
import com.zero.assistant.audio.PipelineWakeWord
import com.zero.assistant.stt.ZeroSttManager
import com.zero.assistant.tts.ZeroTtsManager
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ZeroWakeWordService : Service() {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private var pipeline: AudioPipelineManager? = null
    private var detector: WakeWordDetector? = null
    private var cpuWakeLock: PowerManager.WakeLock? = null
    private var screenWakeLock: PowerManager.WakeLock? = null
    @Volatile private var callPaused = false
    private var telephonyCallback: TelephonyCallback? = null
    @Suppress("DEPRECATION")
    private var legacyPhoneStateListener: PhoneStateListener? = null
    private var modeListener: AudioManager.OnModeChangedListener? = null
    private val frameCount = AtomicInteger()
    private var heartbeatTask: ScheduledFuture<*>? = null
    private var pipelineResumeTask: ScheduledFuture<*>? = null
    @Volatile private var accessLevel = AccessLevel.NORMAL
    @Volatile private var elevatedExpiresAtMs = 0L
    private val commandCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == WakeWordSettings.ACTION_COMMAND_COMPLETE && WakeWordSettings.enabled(this@ZeroWakeWordService)) {
                schedulePipelineResume()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ContextCompat.registerReceiver(
            this,
            commandCompleteReceiver,
            IntentFilter(WakeWordSettings.ACTION_COMMAND_COMPLETE),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        registerCallMonitor()
        updateCallState()
        val wake = object : PipelineWakeWord {
            override fun start(onDetected: () -> Unit) {
                if (callPaused) return
                try {
                    val next = createDetector()
                    detector = next
                    next.start(
                        onDetected = { trigger, snapshot ->
                            WakeWordSettings.recordDetection(this@ZeroWakeWordService)
                            if (trigger == WakeTriggerType.ELEVATED) {
                                handleElevatedTrigger(snapshot)
                            } else {
                                accessLevel = AccessLevel.NORMAL
                                elevatedExpiresAtMs = 0L
                                onDetected()
                            }
                        },
                        onFailure = { failure ->
                            failService(failureReason(failure))
                        },
                        onListening = {
                            WakeWordSettings.setActive(this@ZeroWakeWordService, true)
                        },
                    )
                } catch (failure: Throwable) {
                    detector?.close()
                    detector = null
                    failService(failureReason(failure))
                }
            }
            override fun stop() {
                detector?.stop()
                detector = null
            }
            override fun release() = stop()
        }
        pipeline = AudioPipelineManager(
            this,
            wake,
            ZeroSttManager(this),
            ZeroTtsManager(this),
            onCommandRecognized = ::deliverRecognizedCommand,
            onPipelineError = { message ->
                failService(message)
            },
            onWakeWordMicReleased = ::wakeScreen,
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } catch (failure: Exception) {
            WakeWordSettings.setEnabled(this, false)
            WakeWordSettings.setActive(this, false, failureReason(failure))
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent == null && WakeWordDiagnostics.hasIncompleteInitialization(this)) {
            val checkpoint = WakeWordDiagnostics.latest(this) ?: "Unknown native initialization step"
            val reason = "Wake-word stopped after an incomplete native initialization at $checkpoint. Tap Start to retry."
            WakeWordDiagnostics.markRecoveryHandled(this)
            WakeWordSettings.setEnabled(this, false)
            WakeWordSettings.setActive(this, false, reason)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == WakeWordSettings.ACTION_PAUSE_ENROLLMENT) {
            pipeline?.pause()
            releaseWakeLocks()
            return START_STICKY
        }
        if (intent?.action == WakeWordSettings.ACTION_RESUME_ENROLLMENT) {
            if (!callPaused && WakeWordSettings.enabled(this)) {
                pipeline?.resume()
                acquireCpuWakeLock()
            }
            return START_STICKY
        }
        if (intent?.action == WakeWordSettings.ACTION_STOP) {
            WakeWordSettings.setEnabled(this, false)
            WakeWordSettings.setActive(this, false)
            stopListening()
            return START_NOT_STICKY
        }
        WakeWordDiagnostics.captureNativeLogs(this)
        if (intent?.action == WakeWordSettings.ACTION_ACTIVATE ||
            intent?.action == WakeWordSettings.ACTION_START
        ) {
            WakeWordSettings.setEnabled(this, true)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            WakeWordSettings.setEnabled(this, false)
            WakeWordSettings.setActive(this, false, "Microphone permission is required for wake-word listening.")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!BatteryOptimizationHelper.isIgnoring(this)) {
            WakeWordSettings.setEnabled(this, false)
            WakeWordSettings.setActive(
                this,
                false,
                "Battery optimization exemption is required for reliable screen-off wake listening.",
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        WakeWordSettings.setActive(this, false)
        if (callPaused) {
            pipeline?.pause()
        } else if (intent?.action == WakeWordSettings.ACTION_ONE_SHOT_COMMAND) {
            pipeline?.startCommand()
        } else {
            pipeline?.start()
        }
        heartbeatTask?.cancel(false)
        heartbeatTask = executor.scheduleAtFixedRate({
            WakeWordSettings.recordHeartbeat(this)
            lastFramesPerSecond.set(frameCount.getAndSet(0))
            updateCallState()
        }, 0, 1, TimeUnit.SECONDS)
        return START_STICKY
    }

    override fun onDestroy() {
        pipeline?.close()
        detector?.close()
        unregisterCallMonitor()
        runCatching { unregisterReceiver(commandCompleteReceiver) }
        heartbeatTask?.cancel(false)
        pipelineResumeTask?.cancel(false)
        releaseWakeLocks()
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!WakeWordSettings.enabled(this) || WakeWordDiagnostics.hasIncompleteInitialization(this)) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return

        val restartIntent = Intent(this, ZeroWakeWordService::class.java)
            .setAction(WakeWordSettings.ACTION_START)
        val pending = PendingIntent.getForegroundService(
            this,
            RESTART_REQUEST_CODE,
            restartIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarm = getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = System.currentTimeMillis() + 1_000L
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarm.canScheduleExactAlarms()) {
                alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        } catch (_: SecurityException) {
            alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createDetector(): WakeWordDetector = when (WakeWordSettings.engine(this)) {
        WakeWordSettings.Engine.SherpaOnnx -> SherpaKeywordSpotterEngine(this) { frameCount.incrementAndGet() }
    }

    private fun deliverRecognizedCommand(command: String) {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(WakeWordSettings.EXTRA_COMMAND, command)
                    .putExtra(WakeWordSettings.EXTRA_WAKE_PIPELINE_COMMAND, true)
                    .putExtra(EXTRA_WAKE_SCREEN, true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
            )
        } catch (failure: Exception) {
            failService(failureReason(failure))
        }
    }

    private fun failService(reason: String) {
        WakeWordSettings.setEnabled(this, false)
        WakeWordSettings.setActive(this, false, reason)
        pipeline?.pause()
        releaseWakeLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun stopListening() {
        pipeline?.pause()
        detector?.close()
        releaseWakeLocks()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun registerCallMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                override fun onCallStateChanged(state: Int) =
                    applyCallState(state != TelephonyManager.CALL_STATE_IDLE)
            }
            telephonyCallback = callback
            runCatching {
                getSystemService(TelephonyManager::class.java)
                    ?.registerTelephonyCallback(mainExecutor, callback)
            }
            val listener = AudioManager.OnModeChangedListener { mode ->
                applyCallState(
                    mode == AudioManager.MODE_IN_CALL ||
                        mode == AudioManager.MODE_IN_COMMUNICATION,
                )
            }
            modeListener = listener
            runCatching {
                getSystemService(AudioManager::class.java)
                    ?.addOnModeChangedListener(mainExecutor, listener)
            }
        } else {
            @Suppress("DEPRECATION")
            val listener = object : PhoneStateListener() {
                override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                    applyCallState(state != TelephonyManager.CALL_STATE_IDLE)
                }
            }
            legacyPhoneStateListener = listener
            @Suppress("DEPRECATION")
            runCatching {
                getSystemService(TelephonyManager::class.java)
                    ?.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            }
        }
    }

    private fun unregisterCallMonitor() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            telephonyCallback?.let { callback ->
                runCatching {
                    getSystemService(TelephonyManager::class.java)
                        ?.unregisterTelephonyCallback(callback)
                }
            }
            modeListener?.let { listener ->
                runCatching {
                    getSystemService(AudioManager::class.java)?.removeOnModeChangedListener(listener)
                }
            }
        } else {
            legacyPhoneStateListener?.let { listener ->
                @Suppress("DEPRECATION")
                runCatching {
                    getSystemService(TelephonyManager::class.java)
                        ?.listen(listener, PhoneStateListener.LISTEN_NONE)
                }
            }
        }
        telephonyCallback = null
        legacyPhoneStateListener = null
        modeListener = null
    }

    private fun updateCallState() {
        val mode = getSystemService(AudioManager::class.java)?.mode
        applyCallState(
            mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE,
        )
    }

    private fun applyCallState(inCall: Boolean) {
        if (inCall) {
            callPaused = true
            pipelineResumeTask?.cancel(false)
            pipelineResumeTask = null
            pipeline?.pause()
            detector?.close()
            releaseWakeLocks()
        } else if (callPaused) {
            callPaused = false
            schedulePipelineResume()
        }
    }

    private fun schedulePipelineResume() {
        pipelineResumeTask?.cancel(false)
        pipelineResumeTask = executor.schedule({
            if (!callPaused && WakeWordSettings.enabled(this)) {
                pipeline?.resume()
                acquireCpuWakeLock()
            }
        }, 1, TimeUnit.SECONDS)
    }

    private fun setWakeListeningWakeLock(active: Boolean) {
        if (active && !callPaused && WakeWordSettings.enabled(this)) acquireCpuWakeLock()
        else releaseCpuWakeLock()
    }

    private fun acquireCpuWakeLock() {
        val power = getSystemService(PowerManager::class.java) ?: return
        if (cpuWakeLock?.isHeld == true) return
        cpuWakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "zero:WakeCpuLock")
            .apply { acquire() }
    }

    private fun releaseCpuWakeLock() {
        runCatching {
            if (cpuWakeLock?.isHeld == true) cpuWakeLock?.release()
        }
        cpuWakeLock = null
    }

    private fun handleElevatedTrigger(snapshot: FloatArray) {
        executor.execute {
            val result = if (!RedModeConfig.voiceMatchEnabled(this)) {
                VoiceMatchResult.Error("Owner Voice Match is disabled.")
            } else {
                OwnerVoiceVerifier(this).verify(snapshot)
            }
            mainExecutor.execute {
                when (result) {
                    is VoiceMatchResult.Matched -> {
                        RedModeConfig.setLastSimilarity(this, result.score)
                        accessLevel = AccessLevel.ELEVATED
                        ElevatedAccess.grantElevated(RedModeConfig.SESSION_TIMEOUT_MS)
                        elevatedExpiresAtMs = System.currentTimeMillis() + RedModeConfig.SESSION_TIMEOUT_MS
                        wakeScreen()
                        pipeline?.startCommand(wakeWordDetected = true)
                        executor.schedule({ resetElevatedAccess() }, RedModeConfig.SESSION_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                    }
                    is VoiceMatchResult.Rejected -> {
                        RedModeConfig.setLastSimilarity(this, result.score)
                        accessLevel = AccessLevel.LOCKED
                        ElevatedAccess.setLocked()
                        elevatedExpiresAtMs = 0L
                        pipeline?.speak("Voice not recognized.")
                        executor.schedule({
                            accessLevel = AccessLevel.NORMAL
                            ElevatedAccess.resetToNormal()
                        }, 1_000L, TimeUnit.MILLISECONDS)
                    }
                    is VoiceMatchResult.Error -> {
                        accessLevel = AccessLevel.LOCKED
                        ElevatedAccess.setLocked()
                        elevatedExpiresAtMs = 0L
                        WakeWordSettings.setActive(this, false, result.exactReason)
                        executor.schedule({
                            accessLevel = AccessLevel.NORMAL
                            ElevatedAccess.resetToNormal()
                        }, 1_000L, TimeUnit.MILLISECONDS)
                    }
                }
            }
        }
    }

    private fun resetElevatedAccess() {
        if (System.currentTimeMillis() >= elevatedExpiresAtMs) {
            accessLevel = AccessLevel.NORMAL
            ElevatedAccess.resetToNormal()
            elevatedExpiresAtMs = 0L
        }
    }

    private fun wakeScreen() {
        releaseCpuWakeLock()
        val power = getSystemService(PowerManager::class.java) ?: return
        if (screenWakeLock?.isHeld == true) return
        screenWakeLock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "zero:WakeScreen",
        ).apply { acquire(5_000L) }
        if (!power.isInteractive || getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) {
            val launch = Intent(this, MainActivity::class.java)
                .putExtra(EXTRA_WAKE_SCREEN, true)
                .putExtra(WakeWordSettings.EXTRA_WAKE_TRIGGERED, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            try {
                startActivity(launch)
            } catch (failure: Exception) {
                postWakeFullScreenNotification(launch)
            }
        }
    }

    private fun releaseWakeLocks() {
        listOf(cpuWakeLock, screenWakeLock).forEach { lock ->
            runCatching {
                if (lock?.isHeld == true) lock.release()
            }
        }
        cpuWakeLock = null
        screenWakeLock = null
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "ZERO wake word", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun failureReason(failure: Throwable): String {
        var root = failure
        while (root.cause != null && root.cause !== root) root = root.cause!!
        return "${root.javaClass.simpleName}: ${root.message ?: "No error message was provided."}"
    }

    private fun notification(): Notification {
        val pending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_zero)
            .setContentTitle("ZERO wake word")
            .setContentText("Listening for your wake word")
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }

    private fun postWakeFullScreenNotification(fullScreenIntent: Intent) {
        val channelId = "zero_wake_word_full_screen"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "ZERO wake trigger", NotificationManager.IMPORTANCE_HIGH)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        val pending = PendingIntent.getActivity(
            this,
            FULL_SCREEN_REQUEST_CODE,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_stat_zero)
            .setContentTitle("ZERO is listening")
            .setContentText("Tap to give a voice command")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setFullScreenIntent(pending, true)
            .setContentIntent(pending)
            .build()
        NotificationManagerCompat.from(this).notify(FULL_SCREEN_NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "zero_wake_word"
        const val NOTIFICATION_ID = 7102
        const val EXTRA_WAKE_SCREEN = "com.zero.assistant.extra.WAKE_SCREEN"
        private const val RESTART_REQUEST_CODE = 7103
        private const val FULL_SCREEN_REQUEST_CODE = 7104
        private const val FULL_SCREEN_NOTIFICATION_ID = 7105
        private val lastFramesPerSecond = AtomicInteger()
        fun framesPerSecond(): Int = lastFramesPerSecond.get()
    }
}
