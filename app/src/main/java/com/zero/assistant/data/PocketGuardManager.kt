package com.zero.assistant.data

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class PocketGuardManager private constructor(context: Context) : SensorEventListener {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(SensorManager::class.java)
    private val proximitySensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val powerManager = appContext.getSystemService(PowerManager::class.java)
    private val mutableIsInPocket = MutableStateFlow(false)
    private var users = 0

    val isInPocket: StateFlow<Boolean> = mutableIsInPocket.asStateFlow()

    @Synchronized
    fun start() {
        users += 1
        if (users != 1) return
        val manager = sensorManager
        val sensor = proximitySensor
        if (manager == null || sensor == null) {
            Log.i(TAG, "Proximity sensor is unavailable; pocket protection cannot detect covered state.")
            return
        }
        if (!manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)) {
            Log.w(TAG, "Proximity sensor listener could not be registered.")
        }
    }

    @Synchronized
    fun stop() {
        if (users == 0) return
        users -= 1
        if (users == 0) {
            sensorManager?.unregisterListener(this)
            mutableIsInPocket.value = false
        }
    }

    fun isPocketLocked(): Boolean = PocketGuardPolicy.blocksTriggers(
        enabled = HardwareActivationSettings.pocketProtectionEnabled(appContext),
        isInPocket = mutableIsInPocket.value,
        isInteractive = powerManager?.isInteractive == true,
    )

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_PROXIMITY || event.values.isEmpty()) return
        mutableIsInPocket.value = event.values[0] < event.sensor.maximumRange
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val TAG = "ZERO-PocketGuard"

        @Volatile private var instance: PocketGuardManager? = null

        fun get(context: Context): PocketGuardManager = instance ?: synchronized(this) {
            instance ?: PocketGuardManager(context).also { instance = it }
        }
    }
}

internal object PocketGuardPolicy {
    fun blocksTriggers(enabled: Boolean, isInPocket: Boolean, isInteractive: Boolean): Boolean =
        enabled && isInPocket && !isInteractive
}
