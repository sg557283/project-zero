package com.zero.assistant.data

import android.Manifest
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
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.zero.assistant.BotFaceMode
import com.zero.assistant.FloatingBotOverlayService
import com.zero.assistant.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PlaceZoneManager(context: Context) {
    private val appContext = context.applicationContext
    private val dao = OfflineFeatureDatabase.get(appContext).offlineFeatureDao()
    private val locationManager = appContext.getSystemService(LocationManager::class.java)
    private val wifiManager = appContext.getSystemService(WifiManager::class.java)

    fun saveCurrentZoneBlocking(
        name: String,
        autoSilence: Boolean,
        autoWifi: Boolean,
    ): String = runBlocking(Dispatchers.IO) {
        require(name.isNotBlank()) { "Name the place before saving it." }
        val location = currentLocation()
        val (ssid, bssid) = currentWifiSignature()
        require(location != null || ssid != null) {
            "ZERO needs a recent location fix or a connected Wi-Fi network to save this zone."
        }
        val existing = dao.zoneByName(name.trim())
        val zone = PlaceZoneEntity(
            id = existing?.id ?: 0L,
            name = name.trim(),
            latitude = location?.latitude ?: 0.0,
            longitude = location?.longitude ?: 0.0,
            hasLocation = location != null,
            wifiSsid = ssid,
            wifiBssid = bssid,
            autoSilence = autoSilence,
            autoWifi = autoWifi,
            lastTriggeredAt = existing?.lastTriggeredAt ?: 0L,
        )
        dao.upsertZone(zone)
        "Saved ${zone.name} as an offline zone${if (zone.hasLocation && ssid != null) " using GPS and Wi-Fi" else if (zone.hasLocation) " using GPS" else " using Wi-Fi"}."
    }

    fun zonesBlocking(): List<PlaceZoneEntity> = runBlocking(Dispatchers.IO) { dao.zones() }

    fun deleteZoneBlocking(id: Long) = runBlocking(Dispatchers.IO) { dao.deleteZone(id) }

    suspend fun matchingZones(location: Location?, ssid: String?, bssid: String?): List<PlaceZoneEntity> {
        val allZones = dao.zones()
        return allZones.filter { zone ->
            val wifiMatch = (zone.wifiBssid != null && zone.wifiBssid.equals(bssid, ignoreCase = true)) ||
                (zone.wifiSsid != null && zone.wifiSsid.equals(ssid, ignoreCase = true))
            wifiMatch || (
                zone.hasLocation && location != null &&
                    location.accuracy <= ZONE_RADIUS_METERS.toFloat() &&
                    distanceMeters(zone, location) <= ZONE_RADIUS_METERS
                )
        }
    }

    suspend fun markEntryIfReady(zone: PlaceZoneEntity, nowMillis: Long): Boolean {
        if (zone.lastTriggeredAt > 0L && nowMillis - zone.lastTriggeredAt < ENTRY_COOLDOWN_MILLIS) return false
        dao.markZoneTriggered(zone.id, nowMillis)
        return true
    }

    fun currentWifiSignature(): Pair<String?, String?> {
        val info = runCatching { wifiManager?.connectionInfo }.getOrNull() ?: return null to null
        val ssid = info.ssid
            ?.trim()
            ?.removeSurrounding("\"")
            ?.takeIf { it.isNotBlank() && it != UNKNOWN_WIFI }
        val bssid = info.bssid
            ?.trim()
            ?.takeIf { it.isNotBlank() && it != UNKNOWN_BSSID }
        return ssid to bssid
    }

    private fun currentLocation(): Location? {
        if (!hasLocationPermission(appContext)) return null
        val now = System.currentTimeMillis()
        return runCatching {
            locationManager?.getProviders(true).orEmpty()
                .filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
                .mapNotNull { provider -> locationManager?.getLastKnownLocation(provider) }
                .filter { now - it.time <= MAX_LOCATION_AGE_MILLIS }
                .maxByOrNull(Location::getTime)
        }.onFailure { Log.w(TAG, "Last-known location is unavailable.", it) }.getOrNull()
    }

    private fun distanceMeters(zone: PlaceZoneEntity, location: Location): Double {
        val lat1 = Math.toRadians(zone.latitude)
        val lat2 = Math.toRadians(location.latitude)
        val deltaLat = lat2 - lat1
        val deltaLon = Math.toRadians(location.longitude - zone.longitude)
        val a = sin(deltaLat / 2).let { it * it } +
            cos(lat1) * cos(lat2) * sin(deltaLon / 2).let { it * it }
        return EARTH_RADIUS_METERS * 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
    }

    companion object {
        private const val TAG = "ZERO-PlaceZones"
        private const val UNKNOWN_WIFI = "<unknown ssid>"
        private const val UNKNOWN_BSSID = "02:00:00:00:00:00"
        private const val MAX_LOCATION_AGE_MILLIS = 10 * 60 * 1_000L
        private const val PREFERENCES = "zero_place_zones"
        private const val KEY_MONITORING = "monitoring"
        const val ZONE_RADIUS_METERS = 150.0
        const val ENTRY_COOLDOWN_MILLIS = 30 * 60 * 1_000L
        private const val EARTH_RADIUS_METERS = 6_371_000.0

        fun hasLocationPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        fun startMonitoring(context: Context) {
            setMonitoringEnabled(context, true)
            try {
                val intent = Intent(context, PlaceZoneMonitorService::class.java).setAction(PlaceZoneMonitorService.ACTION_START)
                ForegroundServiceGuard.startLocation(context, intent).getOrThrow()
            } catch (failure: Exception) {
                setMonitoringEnabled(context, false)
                throw failure
            }
        }

        fun stopMonitoring(context: Context) {
            setMonitoringEnabled(context, false)
            val intent = Intent(context, PlaceZoneMonitorService::class.java).setAction(PlaceZoneMonitorService.ACTION_STOP)
            context.startService(intent)
        }

        fun isMonitoring(context: Context): Boolean =
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getBoolean(KEY_MONITORING, false)

        fun setMonitoringEnabled(context: Context, enabled: Boolean) {
            check(
                context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_MONITORING, enabled).commit(),
            ) { "Place-zone monitoring preference could not be saved." }
        }
    }
}

class PlaceZoneMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var manager: PlaceZoneManager
    private lateinit var locationManager: LocationManager
    private val activeZones = mutableSetOf<Long>()
    private var wifiReceiverRegistered = false

    private val locationListener = LocationListener { location -> evaluate(location) }
    private val wifiReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            evaluate(null)
        }
    }

    override fun onCreate() {
        super.onCreate()
        manager = PlaceZoneManager(applicationContext)
        locationManager = getSystemService(LocationManager::class.java)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!PlaceZoneManager.isMonitoring(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!PlaceZoneManager.hasLocationPermission(this)) {
            Log.e(TAG, "Place-zone monitoring requires location permission.")
            PlaceZoneManager.setMonitoringEnabled(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (ForegroundServiceGuard.promoteLocation(this, NOTIFICATION_ID, monitoringNotification()).isFailure) {
            PlaceZoneManager.setMonitoringEnabled(this, false)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        requestLocationUpdates()
        registerWifiReceiver()
        evaluate(null)
        return START_STICKY
    }

    override fun onDestroy() {
        runCatching { locationManager.removeUpdates(locationListener) }
            .onFailure { Log.w(TAG, "Location monitoring could not stop cleanly.", it) }
        if (wifiReceiverRegistered) {
            runCatching { unregisterReceiver(wifiReceiver) }
                .onFailure { Log.w(TAG, "Wi-Fi zone receiver could not be unregistered.", it) }
        }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun requestLocationUpdates() {
        if (!PlaceZoneManager.hasLocationPermission(this)) return
        val providers = runCatching { locationManager.getProviders(true) }
            .onFailure { Log.w(TAG, "Enabled location providers could not be queried.", it) }
            .getOrDefault(emptyList())
            .filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
        providers.forEach { provider ->
            runCatching {
                locationManager.requestLocationUpdates(provider, LOCATION_INTERVAL_MILLIS, LOCATION_MIN_DISTANCE_METERS, locationListener, mainLooper)
            }.onFailure { Log.w(TAG, "Could not monitor the $provider location provider.", it) }
        }
    }

    @Suppress("DEPRECATION")
    private fun registerWifiReceiver() {
        if (wifiReceiverRegistered) return
        val filter = IntentFilter(WifiManager.NETWORK_STATE_CHANGED_ACTION)
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            wifiReceiver,
            filter,
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        wifiReceiverRegistered = true
    }

    private fun evaluate(location: Location?) {
        val (ssid, bssid) = manager.currentWifiSignature()
        scope.launch {
            val matches = manager.matchingZones(location, ssid, bssid)
            withContext(Dispatchers.Main) {
                val matchIds = matches.mapTo(mutableSetOf()) { it.id }
                val entered = matches.filter { it.id !in activeZones }
                activeZones.retainAll(matchIds)
                activeZones.addAll(matchIds)
                entered.forEach(::onZoneEntered)
            }
        }
    }

    private fun onZoneEntered(zone: PlaceZoneEntity) {
        scope.launch {
            if (!manager.markEntryIfReady(zone, System.currentTimeMillis())) return@launch
            if (zone.autoSilence) setRingerToVibrate()
            if (zone.autoWifi) postWifiPanelNotification(zone.name)
            FloatingBotOverlayService.updateExpression(applicationContext, BotFaceMode.Success.name)
            Log.i(TAG, "Entered saved place zone ${zone.name}.")
        }
    }

    private fun setRingerToVibrate() {
        val audioManager = getSystemService(AudioManager::class.java) ?: return
        runCatching { audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE }
            .onFailure { Log.w(TAG, "The ringer could not be set to vibrate on place entry.", it) }
    }

    private fun postWifiPanelNotification(zoneName: String) {
        val panelIntent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = PendingIntent.getActivity(
            this,
            zoneName.hashCode(),
            panelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_zero)
            .setContentTitle("ZERO zone: $zoneName")
            .setContentText("Tap to open Android's Internet panel for Wi-Fi.")
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(zoneName.hashCode(), notification)
    }

    private fun monitoringNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_zero)
            .setContentTitle("ZERO place zones active")
            .setContentText("On-device location and Wi-Fi zone monitoring is enabled.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, "ZERO Offline Place Zones", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_START = "com.zero.assistant.action.START_PLACE_ZONES"
        const val ACTION_STOP = "com.zero.assistant.action.STOP_PLACE_ZONES"
        private const val TAG = "ZERO-PlaceZones"
        private const val CHANNEL_ID = "zero_place_zones"
        private const val NOTIFICATION_ID = 7910
        private const val LOCATION_INTERVAL_MILLIS = 30_000L
        private const val LOCATION_MIN_DISTANCE_METERS = 50f
    }
}
