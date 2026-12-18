package com.zero.assistant.data

import android.Manifest
import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

internal object ForegroundServiceGuard {
    private const val TAG = "ZERO-ForegroundGuard"

    fun startMicrophone(context: Context, intent: Intent): Result<Unit> =
        start(context, intent, Manifest.permission.RECORD_AUDIO)

    fun startCamera(context: Context, intent: Intent): Result<Unit> =
        start(context, intent, Manifest.permission.CAMERA)

    fun startLocation(context: Context, intent: Intent): Result<Unit> =
        start(context, intent, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)

    fun promoteMicrophone(service: Service, id: Int, notification: Notification): Result<Unit> =
        promote(service, id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE, Manifest.permission.RECORD_AUDIO)

    fun promoteCamera(service: Service, id: Int, notification: Notification): Result<Unit> =
        promote(service, id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA, Manifest.permission.CAMERA)

    fun promoteLocation(service: Service, id: Int, notification: Notification): Result<Unit> =
        promote(
            service,
            id,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )

    private fun start(context: Context, intent: Intent, vararg anyPermissions: String): Result<Unit> =
        runCatching {
            if (anyPermissions.isNotEmpty()) {
                check(anyPermissions.any { hasPermission(context, it) }) {
                    "Required runtime permission is not granted for this foreground service."
                }
            }
            ContextCompat.startForegroundService(context, intent)
        }.onFailure { Log.e(TAG, "Foreground service could not be started.", it) }

    private fun promote(
        service: Service,
        id: Int,
        notification: Notification,
        serviceType: Int,
        vararg anyPermissions: String,
    ): Result<Unit> {
        return try {
            check(anyPermissions.any { hasPermission(service, it) }) {
                "Required runtime permission is not granted for this foreground service."
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(service, id, notification, serviceType)
            } else {
                service.startForeground(id, notification)
            }
            Result.success(Unit)
        } catch (failure: Throwable) {
            Log.e(TAG, "Service could not enter foreground mode.", failure)
            Result.failure(failure)
        }
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
