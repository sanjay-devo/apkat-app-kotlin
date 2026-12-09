package com.apkat.app.domain.usecases

import com.apkat.app.services.usage.AppUsageSharing
import com.apkat.app.services.contacts.ContactsSharing
import com.apkat.app.services.phone.PhoneSharing
import com.apkat.app.data.repository.AuthRepository
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.UserRepository
import com.apkat.app.services.synchronization.SyncScheduler
import com.apkat.app.utils.AppError
import com.apkat.app.utils.SafeLog
import android.content.Context

/**
 * Session reset and in-app account deletion (contract §3, §10). There is no sign-in screen and
 * no sign-out: the app always runs on a silent anonymous Firebase session.
 */
class AccountUseCases(
    private val context: Context,
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val session: SessionCoordinator,
    private val localStore: LocalStore,
) {
    /**
     * Drops the local session after Firebase reports the account gone. Sets presence offline,
     * stops listeners and background sync; the app gate then signs in anonymously again.
     */
    suspend fun resetSession() {
        session.stop()
        AppUsageSharing.stop(context, auth.currentUid)
        ContactsSharing.stop(context, auth.currentUid)
        PhoneSharing.stop(context, auth.currentUid)
        SyncScheduler.cancelAll(context)
        localStore.clearAccountState()
        auth.signOut()
    }

    /**
     * Deletes users/{uid} and commands/{uid}, then the anonymous Firebase Auth account. The app
     * gate then signs in anonymously with a fresh UID and starts the first-run flow again.
     */
    suspend fun deleteAccount() {
        val uid = auth.currentUid ?: throw AppError.AuthExpired()
        session.stopForDeletion()
        AppUsageSharing.stop(context, null)
        ContactsSharing.stop(context, null)
        PhoneSharing.stop(context, null)
        SyncScheduler.cancelAll(context)
        try {
            users.deleteAccountData(uid)
        } catch (e: Exception) {
            // Nothing was deleted (the delete is atomic): resume the session and background sync
            // so the app keeps working, then report.
            session.start(uid)
            SyncScheduler.schedulePeriodic(context)
            throw e
        }
        // The data is gone. If Firebase refuses to delete the anonymous Auth user (e.g. it wants
        // a recent sign-in), drop the session anyway: an anonymous account with no data and no
        // way to sign back in to it is inert.
        runCatching { auth.deleteAuthUser() }
            .onFailure { SafeLog.w("Account", "anonymous auth user not deleted (${it.javaClass.simpleName})") }
        auth.signOut()
    }
}
