package com.zero.assistant.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.annotation.Keep
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.util.Locale

data class AppUsageTimerSummary(
    val packageName: String,
    val appLabel: String,
    val remainingMillis: Long,
    val expired: Boolean,
)

@Keep
private data class StoredAppTimer(
    val packageName: String = "",
    val appLabel: String = "",
    val remainingMillis: Long = 0L,
    val expired: Boolean = false,
)

class AppFocusGuardManager(context: Context) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val gson = Gson()
    private var activePackage: String? = null
    private var activeSinceElapsed: Long = 0L

    @Synchronized
    fun setTimer(appName: String, durationMinutes: Int): AppUsageTimerSummary {
        require(durationMinutes in 1..MAX_DURATION_MINUTES) {
            "Choose an app timer between 1 and $MAX_DURATION_MINUTES minutes."
        }
        val app = resolveLaunchableApp(appName)
            ?: throw IllegalArgumentException("No installed app matched \"$appName\".")
        val timers = readTimers()
        val timer = StoredAppTimer(
            packageName = app.first,
            appLabel = app.second,
            remainingMillis = durationMinutes * MILLIS_PER_MINUTE,
        )
        timers[app.first] = timer
        saveTimers(timers)
        if (activePackage == app.first) activeSinceElapsed = SystemClock.elapsedRealtime()
        return timer.toSummary()
    }

    @Synchronized
    fun timers(): List<AppUsageTimerSummary> = readTimers().values
        .sortedBy { it.appLabel.lowercase(Locale.ROOT) }
        .map { it.toSummary() }

    @Synchronized
    fun removeTimer(packageName: String): Boolean {
        val timers = readTimers()
        val removed = timers.remove(packageName) != null
        if (removed) saveTimers(timers)
        if (activePackage == packageName) {
            activePackage = null
            activeSinceElapsed = 0L
        }
        return removed
    }

    @Synchronized
    fun setFocusLock(enabled: Boolean, durationMinutes: Int = DEFAULT_FOCUS_MINUTES) {
        if (enabled) {
            require(durationMinutes in 1..MAX_DURATION_MINUTES) {
                "Choose a focus session between 1 and $MAX_DURATION_MINUTES minutes."
            }
            check(
                preferences.edit()
                    .putLong(KEY_FOCUS_LOCK_UNTIL, System.currentTimeMillis() + durationMinutes * MILLIS_PER_MINUTE)
                    .commit(),
            ) { "Study Focus Lock could not be saved." }
        } else {
            check(preferences.edit().remove(KEY_FOCUS_LOCK_UNTIL).commit()) {
                "Study Focus Lock could not be turned off."
            }
        }
    }

    fun isFocusLockActive(nowMillis: Long = System.currentTimeMillis()): Boolean =
        preferences.getLong(KEY_FOCUS_LOCK_UNTIL, 0L) > nowMillis

    @Synchronized
    fun focusLockRemainingMillis(nowMillis: Long = System.currentTimeMillis()): Long =
        (preferences.getLong(KEY_FOCUS_LOCK_UNTIL, 0L) - nowMillis).coerceAtLeast(0L)

    @Synchronized
    fun onForegroundPackage(packageName: String, nowElapsed: Long = SystemClock.elapsedRealtime()): Long? {
        if (activePackage != packageName) {
            pauseActiveTimer(nowElapsed)
            activePackage = packageName
            activeSinceElapsed = nowElapsed
        }
        val timer = readTimers()[packageName] ?: return null
        if (timer.expired) return 0L
        return (timer.remainingMillis - (nowElapsed - activeSinceElapsed)).coerceAtLeast(0L)
    }

    @Synchronized
    fun remainingActiveTimer(nowElapsed: Long = SystemClock.elapsedRealtime()): Long? {
        val packageName = activePackage ?: return null
        val timer = readTimers()[packageName] ?: return null
        if (timer.expired) return 0L
        val remaining = (timer.remainingMillis - (nowElapsed - activeSinceElapsed)).coerceAtLeast(0L)
        if (remaining == 0L) {
            val timers = readTimers()
            timers[packageName] = timer.copy(remainingMillis = 0L, expired = true)
            saveTimers(timers)
            activePackage = null
            activeSinceElapsed = 0L
        }
        return remaining
    }

    @Synchronized
    fun blockingReason(packageName: String): String? {
        if (isCoreAllowedPackage(packageName)) return null
        if (isFocusLockActive() && packageName in DISTRACTING_PACKAGES) return "focus"
        if (readTimers()[packageName]?.expired == true) return "timer"
        return null
    }

    private fun pauseActiveTimer(nowElapsed: Long) {
        val packageName = activePackage ?: return
        val timer = readTimers()[packageName] ?: return
        if (!timer.expired) {
            val remaining = (timer.remainingMillis - (nowElapsed - activeSinceElapsed)).coerceAtLeast(0L)
            val updated = timer.copy(remainingMillis = remaining, expired = remaining == 0L)
            val timers = readTimers()
            timers[packageName] = updated
            saveTimers(timers)
        }
    }

    private fun isCoreAllowedPackage(packageName: String): Boolean =
        packageName == appContext.packageName || packageName in CORE_ALLOWED_PACKAGES

    private fun resolveLaunchableApp(query: String): Pair<String, String>? {
        val cleanQuery = normalize(query)
        if (cleanQuery.isBlank()) return null
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = appContext.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            .map { info ->
                info.activityInfo.packageName to info.loadLabel(appContext.packageManager).toString()
            }
            .distinctBy { it.first }
        return apps.firstOrNull { normalize(it.second) == cleanQuery }
            ?: apps.firstOrNull { normalize(it.first) == cleanQuery }
            ?: apps.filter { normalize(it.second).contains(cleanQuery) }.singleOrNull()
    }

    private fun readTimers(): MutableMap<String, StoredAppTimer> {
        val json = preferences.getString(KEY_APP_TIMERS, null) ?: return mutableMapOf()
        return gson.fromJson<List<StoredAppTimer>>(json, TIMER_LIST_TYPE)
            .orEmpty()
            .associateByTo(mutableMapOf(), StoredAppTimer::packageName)
    }

    private fun saveTimers(timers: Map<String, StoredAppTimer>) {
        check(preferences.edit().putString(KEY_APP_TIMERS, gson.toJson(timers.values)).commit()) {
            "App usage timer could not be saved."
        }
    }

    private fun normalize(value: String): String =
        value.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit)

    private fun StoredAppTimer.toSummary() = AppUsageTimerSummary(packageName, appLabel, remainingMillis, expired)

    companion object {
        const val DEFAULT_FOCUS_MINUTES = 60
        const val MAX_DURATION_MINUTES = 1_440
        private const val PREFERENCES = "zero_app_focus_guard"
        private const val KEY_APP_TIMERS = "app_timers"
        private const val KEY_FOCUS_LOCK_UNTIL = "focus_lock_until"
        private const val MILLIS_PER_MINUTE = 60_000L
        private val TIMER_LIST_TYPE = object : TypeToken<List<StoredAppTimer>>() {}.type
        private val CORE_ALLOWED_PACKAGES = setOf(
            "com.android.phone",
            "com.google.android.dialer",
            "com.google.android.apps.maps",
            "com.waze",
        )
        private val DISTRACTING_PACKAGES = setOf(
            "com.instagram.android",
            "com.google.android.youtube",
            "com.facebook.katana",
            "com.zhiliaoapp.musically",
            "com.snapchat.android",
            "com.reddit.frontpage",
        )
    }
}
