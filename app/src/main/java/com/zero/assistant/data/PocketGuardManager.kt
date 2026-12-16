package com.zero.assistant.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class PocketGuardManager private constructor(context: Context) : SensorEventListener,
    android.content.SharedPreferences.OnSharedPreferenceChangeListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(SensorManager::class.java)
    private val proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val activationPreferences = appContext.getSharedPreferences("zero_hardware_activation", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val mutableIsInPocket = MutableStateFlow(false)
    private val mutableShouldPauseWakeWord = MutableStateFlow(false)
    private val mutableSmartSleepEnabled = MutableStateFlow(HardwareActivationSettings.smartPocketSleepEnabled(appContext))
    private val mutablePauseReason = MutableStateFlow<String?>(null)
    private val sleepDebouncer = PocketSleepDebouncer(SLEEP_DEBOUNCE_MILLIS)
    private var isFaceDown = false
    private var accelerometerRegistered = false
    private var users = 0

    val isInPocket: StateFlow<Boolean> = mutableIsInPocket.asStateFlow()
    val shouldPauseWakeWord: StateFlow<Boolean> = mutableShouldPauseWakeWord.asStateFlow()
    val smartSleepEnabled: StateFlow<Boolean> = mutableSmartSleepEnabled.asStateFlow()
    val wakeWordPauseReason: StateFlow<String?> = mutablePauseReason.asStateFlow()

    private val debounceRunnable = Runnable { refreshWakeWordSleepState() }

    @Synchronized
    fun start() {
        users += 1
        if (users != 1) return
        activationPreferences.registerOnSharedPreferenceChangeListener(this)
        val manager = sensorManager
        if (manager == null) {
            Log.i(TAG, "Sensor manager is unavailable; pocket and face-down detection cannot run.")
            return
        }
        if (proximitySensor != null) {
            if (!manager.registerListener(this, proximitySensor, SensorManager.SENSOR_DELAY_NORMAL)) {
                Log.w(TAG, "Proximity sensor listener could not be registered.")
            }
        } else {
            Log.i(TAG, "Proximity sensor is unavailable; pocket detection is limited.")
        }
        if (accelerometer == null) {
            Log.i(TAG, "Accelerometer is unavailable; face-down detection cannot run.")
        }
        refreshWakeWordSleepState()
    }

    @Synchronized
    fun stop() {
        if (users == 0) return
        users -= 1
        if (users == 0) {
            sensorManager?.unregisterListener(this)
            accelerometerRegistered = false
            activationPreferences.unregisterOnSharedPreferenceChangeListener(this)
            handler.removeCallbacks(debounceRunnable)
            sleepDebouncer.reset()
            mutableIsInPocket.value = false
            isFaceDown = false
            mutableSmartSleepEnabled.value = HardwareActivationSettings.smartPocketSleepEnabled(appContext)
            mutableShouldPauseWakeWord.value = false
            mutablePauseReason.value = null
        }
    }
    fun isPocketLocked(): Boolean = PocketGuardPolicy.blocksTriggers(
        enabled = HardwareActivationSettings.pocketProtectionEnabled(appContext),
        isInPocket = mutableIsInPocket.value,
        isInteractive = powerManager?.isInteractive == true,
    )

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_PROXIMITY -> {
                if (event.values.isEmpty()) return
                mutableIsInPocket.value = event.values[0] < event.sensor.maximumRange
                refreshWakeWordSleepState()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                if (event.values.size < 3) return
                isFaceDown = event.values[2] < FACE_DOWN_Z_THRESHOLD
                refreshWakeWordSleepState()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onSharedPreferenceChanged(sharedPreferences: android.content.SharedPreferences?, key: String?) {
        if (key == HardwareActivationSettings.KEY_SMART_POCKET_SLEEP) refreshWakeWordSleepState()
    }

    private fun refreshWakeWordSleepState() {
        val enabled = HardwareActivationSettings.smartPocketSleepEnabled(appContext)
        mutableSmartSleepEnabled.value = enabled
        updateAccelerometerRegistration(enabled)
        val coveredOrFaceDown = PocketGuardPolicy.sleepCondition(
            enabled = enabled,
            isInPocket = mutableIsInPocket.value,
            isFaceDown = isFaceDown,
        )
        val now = SystemClock.elapsedRealtime()
        val paused = sleepDebouncer.update(coveredOrFaceDown, now)
        mutableShouldPauseWakeWord.value = paused
        mutablePauseReason.value = when {
            !paused -> null
            mutableIsInPocket.value -> "Phone is covered by the proximity sensor."
            else -> "Phone is face-down."
        }
        handler.removeCallbacks(debounceRunnable)
        if (!paused && coveredOrFaceDown) {
            sleepDebouncer.remainingMillis(now)?.let { handler.postDelayed(debounceRunnable, it) }
        }
    }

    private fun updateAccelerometerRegistration(enabled: Boolean) {
        val manager = sensorManager ?: return
        val sensor = accelerometer ?: return
        if (enabled && !accelerometerRegistered) {
            accelerometerRegistered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            if (!accelerometerRegistered) Log.w(TAG, "Accelerometer listener could not be registered.")
        } else if (!enabled && accelerometerRegistered) {
            manager.unregisterListener(this, sensor)
            accelerometerRegistered = false
            isFaceDown = false
        }
    }

    companion object {
        private const val TAG = "ZERO-PocketGuard"
        private const val SLEEP_DEBOUNCE_MILLIS = 3_000L
        private const val FACE_DOWN_Z_THRESHOLD = -8.5f

        @Volatile private var instance: PocketGuardManager? = null

        fun get(context: Context): PocketGuardManager = instance ?: synchronized(this) {
            instance ?: PocketGuardManager(context).also { instance = it }
        }
    }
}
