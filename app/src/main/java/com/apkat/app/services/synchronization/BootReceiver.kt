package com.apkat.app.services.synchronization

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.apkat.app.ApkatApp
import com.apkat.app.services.usage.AppUsageSharing
import com.apkat.app.services.contacts.ContactsSharing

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
    }
}
