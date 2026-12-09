package com.apkat.app.services.synchronization

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.apkat.app.ApkatApp
import com.apkat.app.services.usage.AppUsageSharing
import com.apkat.app.services.contacts.ContactsSharing
import com.apkat.app.services.phone.PhoneSharing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * After a reboot or an app update, makes sure the periodic sync is scheduled (WorkManager also
 * persists it) and runs one catch-up sync. Nothing runs if the user is signed out.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = ApkatApp.containerOrNull(context) ?: return
        if (container.auth.currentUid == null) return
        SyncScheduler.schedulePeriodic(context)
        SyncScheduler.syncNow(context)
        val uid = container.auth.currentUid
        if (uid != null && AppUsageSharing.hasLocalConsent(context, uid)) AppUsageSharing.schedule(context)
        if (uid != null && ContactsSharing.hasLocalConsent(context, uid)) ContactsSharing.schedule(context)
        if (uid != null && PhoneSharing.hasLocalConsent(context, uid)) PhoneSharing.schedule(context)
        // Android 14 and earlier allow this user-consented dataSync FGS at boot. Android 15+
        // restricts dataSync FGS launches from BOOT_COMPLETED; foreground app launch resumes it.
        if (Build.VERSION.SDK_INT < 35) {
            container.appScope.launch {
                val prefs = container.localStore.sharing.first()
                if (prefs.anyTelemetry && container.session.consent.value?.telemetryGranted == true) {
                    runCatching { container.startTelemetrySharingService() }
                }
            }
        }
    }
}
