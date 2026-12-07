package com.apkat.app.utils

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.database.DatabaseException

/** User-presentable errors. Messages never contain personal data or server internals. */
sealed class AppError(val userMessage: String) : Exception(userMessage) {
    class Offline : AppError("You're offline. Check your connection and try again.")
    class Timeout : AppError("The server didn't respond in time. Check your connection and try again.")
    class PermissionDenied : AppError("The server refused this change. If this keeps happening, sign out and sign in again.")
    class AuthExpired : AppError("Your session has expired. Please sign in again.")
    class RecentLoginRequired : AppError("For your security, enter your password again to continue.")
    class InvalidCredentials : AppError("The email or password is incorrect.")
    class EmailInUse : AppError("An account already exists with this email. Sign in instead.")
    class WeakPassword : AppError("Choose a stronger password (at least 6 characters).")
    class TooManyRequests : AppError("Too many attempts. Wait a moment and try again.")
    class Invalid(message: String) : AppError(message)
    class Unknown : AppError("Something went wrong. Please try again.")

    companion object {
        fun from(t: Throwable): AppError = when (t) {
            is AppError -> t
            is FirebaseNetworkException -> Offline()
            is FirebaseTooManyRequestsException -> TooManyRequests()
            is FirebaseAuthRecentLoginRequiredException -> RecentLoginRequired()
            is FirebaseAuthInvalidUserException -> AuthExpired()
            is FirebaseAuthWeakPasswordException -> WeakPassword()
            is FirebaseAuthInvalidCredentialsException -> InvalidCredentials()
            is FirebaseAuthUserCollisionException -> EmailInUse()
            is FirebaseAuthException -> Unknown()
            is DatabaseException -> fromDatabaseMessage(t.message)
            else -> fromDatabaseMessage(t.message)
        }

        private fun fromDatabaseMessage(message: String?): AppError {
            val m = message?.lowercase().orEmpty()
            return when {
                "permission" in m -> PermissionDenied()
                "offline" in m || "network" in m || "disconnected" in m -> Offline()
                "auth" in m && "token" in m -> AuthExpired()
                else -> Unknown()
            }
        }
    }
}
