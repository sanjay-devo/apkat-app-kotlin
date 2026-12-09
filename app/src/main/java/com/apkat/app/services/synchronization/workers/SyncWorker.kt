package com.apkat.app.services.synchronization.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.apkat.app.ApkatApp
import com.apkat.app.domain.usecases.SyncNowUseCase
import com.apkat.app.services.usage.AppUsageSharing
import com.apkat.app.services.contacts.ContactsSharing
import com.apkat.app.services.phone.PhoneSharing
import com.apkat.app.services.notification.NotificationHelper
import com.apkat.app.utils.AppError
import com.apkat.app.utils.SafeLog

/**
 * Periodic / on-demand sync. Retries with exponential backoff on failure; after repeated
 * failures it stops for this period, records the failure and (if allowed) shows a notice.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = ApkatApp.containerOrNull(applicationContext) ?: return Result.success()
        return try {
            when (container.syncNow()) {
                is SyncNowUseCase.Outcome.Synced -> {
                    container.auth.currentUid?.let { uid ->
                        if (AppUsageSharing.hasLocalConsent(applicationContext, uid)) {
                            runCatching { AppUsageSharing.upload(applicationContext, uid) }
                        }
                        if (ContactsSharing.hasLocalConsent(applicationContext, uid)) {
                            runCatching { ContactsSharing.upload(applicationContext, uid) }
                        }
                        if (PhoneSharing.hasLocalConsent(applicationContext, uid)) {
                            runCatching { PhoneSharing.upload(applicationContext, uid) }
                        }
                    }
                    NotificationHelper.cancel(applicationContext, NotificationHelper.SYNC_FAILED_ID)
                    Result.success()
                }
                SyncNowUseCase.Outcome.SignedOut, SyncNowUseCase.Outcome.NotRegistered -> Result.success()
            }
        } catch (e: Exception) {
            val err = AppError.from(e)
            SafeLog.w("Sync", "sync attempt ${runAttemptCount + 1} failed: ${err.javaClass.simpleName}")
            when {
                err is AppError.AuthExpired -> Result.failure()
                runAttemptCount + 1 >= MAX_ATTEMPTS -> {
                    NotificationHelper.postSyncFailed(applicationContext)
                    Result.failure()
                }
                else -> Result.retry()
            }
        }
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
    }
}
