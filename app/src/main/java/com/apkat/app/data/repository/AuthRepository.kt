package com.apkat.app.data.repository

import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.utils.AppError
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Firebase Email/Password authentication. The Auth UID is the user ID everywhere in the
 * database. The app never signs in as an admin and holds no admin credentials.
 */
class AuthRepository(private val auth: FirebaseAuth) {

    /** Why the user was last signed out (e.g. session expired), shown on the sign-in screen. */
    private val _signOutReason = MutableStateFlow<String?>(null)
    val signOutReason: StateFlow<String?> = _signOutReason.asStateFlow()

    val currentUser: FirebaseUser? get() = auth.currentUser
    val currentUid: String? get() = auth.currentUser?.uid

    val authState: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged { a, b -> a?.uid == b?.uid }

    suspend fun signIn(email: String, password: String) {
        _signOutReason.value = null
        auth.signInWithEmailAndPassword(email.trim(), password).awaitOrThrow(30_000)
    }

    suspend fun signUp(email: String, password: String) {
        _signOutReason.value = null
        auth.createUserWithEmailAndPassword(email.trim(), password).awaitOrThrow(30_000)
    }

    /** Always succeeds from the caller's view, so the UI cannot reveal whether an account exists. */
    suspend fun sendPasswordReset(email: String) {
        runCatching { auth.sendPasswordResetEmail(email.trim()).awaitOrThrow(30_000) }
            .onFailure { if (AppError.from(it) is AppError.Offline) throw AppError.Offline() }
    }

    suspend fun reauthenticate(password: String) {
        val user = auth.currentUser ?: throw AppError.AuthExpired()
        val email = user.email ?: throw AppError.AuthExpired()
        user.reauthenticate(EmailAuthProvider.getCredential(email, password)).awaitOrThrow(30_000)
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

    fun signOut(reason: String? = null) {
        _signOutReason.value = reason
        auth.signOut()
    }

    fun clearSignOutReason() {
        _signOutReason.value = null
    }
}
