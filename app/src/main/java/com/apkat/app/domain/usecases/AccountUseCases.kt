package com.apkat.app.domain.usecases

import com.apkat.app.data.repository.AuthRepository
import com.apkat.app.data.repository.LocalStore
import com.apkat.app.data.repository.UserRepository
import com.apkat.app.services.synchronization.SyncScheduler
import com.apkat.app.utils.AppError
import android.content.Context

/** Sign-out and in-app account deletion (contract §3, §10). */
class AccountUseCases(
    private val context: Context,
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val session: SessionCoordinator,
    private val localStore: LocalStore,
) {
    /** Sets presence offline, stops listeners and background sync, then signs out. */
    suspend fun signOut() {
        session.stop()
        SyncScheduler.cancelAll(context)
        localStore.clearAccountState()
        auth.signOut()
    }

    /**
     * Re-authenticates first (so deletion cannot fail half-way on "recent login required"),
     * then deletes users/{uid} and commands/{uid}, then the Firebase Auth account.
     */
    suspend fun deleteAccount(password: String) {
        val uid = auth.currentUid ?: throw AppError.AuthExpired()
        auth.reauthenticate(password)
        session.stopForDeletion()
        SyncScheduler.cancelAll(context)
        users.deleteAccountData(uid)
        auth.deleteAuthUser()
        auth.signOut("Your account and its data were deleted.")
    }
}
