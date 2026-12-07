package com.apkat.app.services.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.apkat.app.MainActivity
import com.apkat.app.R

/**
 * Notification channels and posting. Notifications carry generic, local text only; private data
 * is never placed in a notification or read from a push payload.
 */
object NotificationHelper {

    enum class Kind(val channelRes: Int, val nameRes: Int, val descRes: Int, val importance: Int) {
        PERMISSION(R.string.channel_id_permissions, R.string.channel_permissions, R.string.channel_permissions_desc, NotificationManager.IMPORTANCE_HIGH),
        DATA_SHARING(R.string.channel_id_data_sharing, R.string.channel_data_sharing, R.string.channel_data_sharing_desc, NotificationManager.IMPORTANCE_DEFAULT),
        ACCOUNT(R.string.channel_id_account, R.string.channel_account, R.string.channel_account_desc, NotificationManager.IMPORTANCE_DEFAULT),
        SYNC(R.string.channel_id_sync, R.string.channel_sync, R.string.channel_sync_desc, NotificationManager.IMPORTANCE_LOW),
        APP_UPDATE(R.string.channel_id_app_update, R.string.channel_app_update, R.string.channel_app_update_desc, NotificationManager.IMPORTANCE_DEFAULT);

        companion object {
            /** Maps the optional FCM data key "kind" to a channel. */
            fun fromPayload(value: String?): Kind? = when (value) {
                "permission" -> PERMISSION
                "data_sharing" -> DATA_SHARING
                "account" -> ACCOUNT
                "sync" -> SYNC
                "app_update" -> APP_UPDATE
                else -> null
            }
        }
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        Kind.entries.forEach { k ->
            val channel = NotificationChannel(context.getString(k.channelRes), context.getString(k.nameRes), k.importance)
            channel.description = context.getString(k.descRes)
            nm.createNotificationChannel(channel)
        }
    }

    fun canPost(context: Context): Boolean {
        val permitted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return permitted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun contentIntent(context: Context, link: android.net.Uri, requestCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    fun post(context: Context, kind: Kind, id: Int, title: String, text: String, link: android.net.Uri) {
        if (!canPost(context)) return
        val notification = NotificationCompat.Builder(context, context.getString(kind.channelRes))
            .setSmallIcon(R.drawable.ic_stat_apkat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntent(context, link, id))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            // Permission revoked between the check and the post; nothing to do.
        }
    }

    fun postCommand(context: Context, commandId: String, permissionName: String?) {
        post(
            context, Kind.PERMISSION, commandId.hashCode(),
            "Your organisation sent a request",
            if (permissionName != null) "Open Apkat to review a request about $permissionName. Nothing changes unless you approve it."
            else "Open Apkat to review it. Nothing changes unless you approve it.",
            DeepLink.uriForCommand(commandId),
        )
    }

    /** Generic notice for a data-only push with a known "kind". */
    fun postGeneric(context: Context, kind: Kind) {
        val (title, text, section) = when (kind) {
            Kind.PERMISSION -> Triple("Permission update", "Open Apkat to review your permissions.", DeepLink.Section.PERMISSIONS)
            Kind.DATA_SHARING -> Triple("Data sharing", "Open Apkat to review what you share.", DeepLink.Section.DATA_SHARING)
            Kind.ACCOUNT -> Triple("Account notice", "Open Apkat to review your account.", DeepLink.Section.SETTINGS)
            Kind.SYNC -> Triple("Sync needs attention", "Open Apkat to check its sync status.", DeepLink.Section.SYNC)
            Kind.APP_UPDATE -> Triple("Update available", "A newer version of Apkat is available.", DeepLink.Section.UPDATE)
        }
        post(context, kind, kind.ordinal + 1000, title, text, DeepLink.uriFor(section))
    }

    fun postSyncFailed(context: Context) {
        post(
            context, Kind.SYNC, SYNC_FAILED_ID, "Apkat couldn't sync",
            "Your status couldn't be updated. Apkat will try again when you're online.",
            DeepLink.uriFor(DeepLink.Section.SYNC),
        )
    }

    fun cancel(context: Context, id: Int) = NotificationManagerCompat.from(context).cancel(id)

    const val SYNC_FAILED_ID = 4001
}
