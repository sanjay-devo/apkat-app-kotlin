package com.apkat.app.services.usage

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.apkat.app.ApkatApp
import com.apkat.app.data.firebase.Db
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ServerValue
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * App-usage sharing, built the same way as live location:
 *
 * - Consent is kept locally (SharedPreferences) and the app runs on it; nothing waits for a
 *   server response.
 * - On Send, the consent and a first usage snapshot are written directly to
 *   `users/{uid}/appUsage`.
 * - A periodic WorkManager job (every 15 minutes, Android's minimum for periodic work) keeps
 *   writing fresh snapshots, also after reboot and while the app is closed. The app also writes
 *   one on every return to the foreground and on every background sync.
 * - It stops only on explicit withdrawal, sign-out / account change, or when Usage access is
 *   turned off in Android Settings.
 *
 * Usage access itself is an Android special permission: only the device user can switch it on in
 * Settings > Usage access. Without it Android returns no usage data.
 */
object AppUsageSharing {
    private const val TAG = "AppUsageSharing"
    private const val PREFS = "apkat_usage_consent"
    private const val KEY_UID = "uid"
    private const val KEY_GIVEN_AT = "givenAt"
    const val PERIODIC_WORK = "apkat_app_usage_periodic"
    const val ONE_TIME_WORK = "apkat_app_usage_now"
    const val PERMISSION_ID = "usage_access"
    private const val INTERVAL_MINUTES = 15L
    private const val MAX_APPS = 100

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Keep background Firebase writes connected until acknowledged or their bounded lease expires. */
    private fun trackWrite(context: Context, task: Task<*>) {
        ApkatApp.containerOrNull(context)?.connection?.trackWrite(task)
    }

    fun hasLocalConsent(context: Context, uid: String): Boolean =
        prefs(context).getString(KEY_UID, null) == uid

    fun localConsentGivenAt(context: Context): Long = prefs(context).getLong(KEY_GIVEN_AT, 0L)

    fun isUsageAccessGranted(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        val pkg = context.packageName
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg)
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), pkg)
        }
        return if (mode == AppOpsManager.MODE_DEFAULT) {
            context.checkCallingOrSelfPermission("android.permission.PACKAGE_USAGE_STATS") == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }

    /** Send: keep consent locally, write it directly, upload a first snapshot, schedule updates. */
    fun start(context: Context, uid: String, onComplete: (Boolean, String) -> Unit = { _, _ -> }) {
        val now = System.currentTimeMillis()
        prefs(context).edit().putString(KEY_UID, uid).putLong(KEY_GIVEN_AT, now).apply()
        val consentTask = Db.user(uid).child("appUsage").updateChildren(
            mapOf(
                "enabled" to true,
                "consentStatus" to "GIVEN",
                "consentAt" to ServerValue.TIMESTAMP,
                "consentVersion" to "app-usage-2026-12",
                "usageAccessGranted" to isUsageAccessGranted(context),
            )
        )
        trackWrite(context, consentTask)
        consentTask.addOnFailureListener { Log.e(TAG, "appUsage consent write not accepted yet: ${it.message}") }
        schedule(context)
        runNow(context)
        if (isUsageAccessGranted(context)) {
            upload(context, uid)
            onComplete(true, "App usage sharing started. Usage is written directly to the database.")
        } else {
            onComplete(false, "Consent saved. Turn on Usage access for Apkat in Android Settings so usage data can be sent.")
        }
    }

    /** Explicit withdrawal (or sign-out): stop updates and remove the uploaded usage data. */
    fun stop(context: Context, uid: String?) {
        prefs(context).edit().clear().apply()
        cancel(context)
        if (uid != null) {
            val task = Db.user(uid).child("appUsage").updateChildren(
                mapOf(
                    "enabled" to false,
                    "consentStatus" to "WITHDRAWN",
                    "today" to null,
                    "daily" to null,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            )
            trackWrite(context, task)
        }
    }

    /** Called when the app comes to the foreground: resume scheduling and write a fresh snapshot. */
    fun onAppForeground(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!hasLocalConsent(context, uid)) return
        schedule(context)
        upload(context, uid)
    }

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<AppUsageWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<AppUsageWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
        WorkManager.getInstance(context).cancelUniqueWork(ONE_TIME_WORK)
    }

    /**
     * Reads today's per-app foreground time and writes it directly (fire-and-forget) to
     * `users/{uid}/appUsage/today` and `users/{uid}/appUsage/daily/{yyyy-MM-dd}`.
     * Returns the write task's completion only as a log; nothing waits on the server.
     */
    fun upload(context: Context, uid: String): com.google.android.gms.tasks.Task<Void>? {
        val granted = isUsageAccessGranted(context)
        val ref = Db.user(uid).child("appUsage")
        if (!granted) {
            val task = ref.updateChildren(mapOf("usageAccessGranted" to false, "updatedAt" to ServerValue.TIMESTAMP))
            trackWrite(context, task)
            return null
        }
        val snapshot = collectToday(context) ?: return null
        val dateKey = snapshot["date"] as String
        val task = ref.updateChildren(
            mapOf(
                "usageAccessGranted" to true,
                "updatedAt" to ServerValue.TIMESTAMP,
                "today" to snapshot,
                "daily/$dateKey" to snapshot,
            )
        )
        trackWrite(context, task)
        task.addOnFailureListener { Log.e(TAG, "App usage upload not accepted yet: ${it.message}") }
        return task
    }

    private fun collectToday(context: Context): Map<String, Any>? {
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        val end = System.currentTimeMillis()
        val stats = try {
            usm.queryAndAggregateUsageStats(start, end)
        } catch (e: Exception) {
            Log.e(TAG, "queryAndAggregateUsageStats failed", e)
            return null
        }
        val pm = context.packageManager
        val used = stats.values
            .filter { it.totalTimeInForeground > 0 }
            .sortedByDescending { it.totalTimeInForeground }
        val apps = LinkedHashMap<String, Any>()
        for (s in used.take(MAX_APPS)) {
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(s.packageName, 0)).toString()
            } catch (_: Exception) {
                s.packageName
            }
            val entry = mutableMapOf<String, Any>(
                "packageName" to s.packageName,
                "appName" to label,
                "foregroundMs" to s.totalTimeInForeground,
                "lastUsedAt" to s.lastTimeUsed,
            )
            if (Build.VERSION.SDK_INT >= 29) entry["visibleMs"] = s.totalTimeVisible
            apps[encodeKey(s.packageName)] = entry
        }
        return mapOf(
            "date" to SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(start)),
            "windowStart" to start,
            "windowEnd" to end,
            "totalForegroundMs" to used.sumOf { it.totalTimeInForeground },
            "appCount" to used.size,
            "apps" to apps,
        )
    }

    /** RTDB keys cannot contain . $ # [ ] / */
    internal fun encodeKey(pkg: String): String = pkg.replace(Regex("[.$#\\[\\]/]"), "_")
}
