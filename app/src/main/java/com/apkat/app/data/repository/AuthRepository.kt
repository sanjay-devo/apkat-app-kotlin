package com.apkat.app.data.repository

import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.utils.AppError
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Silent Firebase Anonymous Authentication. There is no sign-in or sign-up screen: on first
 * launch the app calls signInAnonymously() and Firebase persists that session on the device.
 * The anonymous Auth UID is the user ID everywhere in the database, so the Security Rules
 * (`auth.uid === $uid`) work unchanged. The app never signs in as an admin and holds no admin
 * credentials.
 *
 * Limitation: uninstalling the app or clearing its data discards the anonymous session, and the
 * next launch creates a new UID (a new user record in the dashboard).
 */
class AuthRepository(private val auth: FirebaseAuth) {

    private val signInLock = Mutex()

    val currentUser: FirebaseUser? get() = auth.currentUser
    val currentUid: String? get() = auth.currentUser?.uid

    val authState: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged { a, b -> a?.uid == b?.uid }

    /**
     * Returns the current UID, signing in anonymously first when there is no session. Calls are
     * serialised so concurrent callers never create two anonymous accounts.
     */
    suspend fun ensureSignedIn(): String = signInLock.withLock {
        auth.currentUser?.uid ?: run {
            val result = auth.signInAnonymously().awaitOrThrow(30_000)
            result.user?.uid ?: auth.currentUser?.uid ?: throw AppError.AuthUnavailable()
        }
    }

    /**
     * Returns false only when Firebase says the account no longer exists or was disabled.
     * Network failures keep the session (the app shows its offline state instead).
     */
    suspend fun validateSession(): Boolean {
        val user = auth.currentUser ?: return false
        return try {
            user.reload().awaitOrThrow(10_000)
            true
        } catch (e: AppError.AuthExpired) {
            false
        } catch (e: FirebaseAuthInvalidUserException) {
            false
        } catch (e: Exception) {
            true
        }
    }

    suspend fun deleteAuthUser() {
        val user = auth.currentUser ?: return
        user.delete().awaitOrThrow(30_000)
    }

    /**
     * Drops the local session (used only after account deletion or when Firebase reports the
     * account gone). The app gate then signs in anonymously again with a fresh UID.
     */
    fun signOut() {
        auth.signOut()
    }
}
