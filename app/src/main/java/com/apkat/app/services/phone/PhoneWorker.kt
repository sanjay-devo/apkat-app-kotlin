package com.apkat.app.services.phone

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.apkat.app.ApkatApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** Periodic phone-info upload. Runs on local consent only; a server rejection never stops it. */
class PhoneWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null || !PhoneSharing.hasLocalConsent(ctx, uid)) {
            PhoneSharing.cancel(ctx)
            return Result.success()
        }
        val connection = ApkatApp.containerOrNull(ctx)?.connection
        val write: suspend () -> Unit = {
            val task = PhoneSharing.upload(ctx, uid)
            if (task != null) {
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
