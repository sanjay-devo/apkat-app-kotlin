package com.apkat.app.services.usage

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.apkat.app.ApkatApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Periodic app-usage upload. Runs on local consent only; a server rejection never stops it. */
class AppUsageWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null || !AppUsageSharing.hasLocalConsent(ctx, uid)) {
            // Signed out, account changed, or consent withdrawn: stop the periodic job.
            AppUsageSharing.cancel(ctx)
            return Result.success()
        }
        val connection = ApkatApp.containerOrNull(ctx)?.connection
        val write: suspend () -> Unit = {
            val task = AppUsageSharing.upload(ctx, uid)
            if (task != null) {
                // Keep the socket open briefly so the queued write reaches the server; never fail on it.
                withTimeoutOrNull(20_000) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        task.addOnCompleteListener { if (cont.isActive) cont.resume(Unit) }
                    }
                }
            } else {
                delay(2_000)
            }
        }
        if (connection != null) connection.withConnection { write() } else write()
        return Result.success()
    }
}
